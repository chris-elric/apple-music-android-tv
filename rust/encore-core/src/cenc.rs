//! Common Encryption details of Apple's streams: Widevine PSSH boxes and their key IDs, the license challenge
//! a key belongs to, and the `tenc` boxes of fMP4 init segments whose default key ID has to be put right
//! (Apple's Atmos tracks name the shared default key; some init segments carry an all-zero one).

pub type Kid = [u8; 16];

/// Widevine's DRM system ID (edef8ba9-79d6-4ace-a3c8-27dcd51d21ed).
pub const WIDEVINE_SYSTEM_ID: Kid = [
    0xed, 0xef, 0x8b, 0xa9, 0x79, 0xd6, 0x4a, 0xce, 0xa3, 0xc8, 0x27, 0xdc, 0xd5, 0x1d, 0x21, 0xed,
];

fn u32_at(b: &[u8], at: usize) -> Option<u32> {
    let s = b.get(at..at + 4)?;
    Some(u32::from_be_bytes([s[0], s[1], s[2], s[3]]))
}

fn is_pssh_box(b: &[u8]) -> bool {
    b.len() >= 32 && &b[4..8] == b"pssh"
}

fn kid(b: &[u8]) -> Kid {
    let mut k = [0u8; 16];
    k.copy_from_slice(&b[..16]);
    k
}

pub fn find(hay: &[u8], needle: &[u8]) -> Option<usize> {
    if needle.is_empty() || hay.len() < needle.len() {
        return None;
    }
    hay.windows(needle.len()).position(|w| w == needle)
}

/// A version-0 Widevine `pssh` box whose data is WidevinePsshData { algorithm: AESCTR, key_id: kid }.
pub fn widevine_pssh(kid: &[u8]) -> Vec<u8> {
    let mut data = vec![0x08, 0x01, 0x12, kid.len() as u8];
    data.extend_from_slice(kid);
    let size = 32 + data.len();
    let mut b = Vec::with_capacity(size);
    b.extend_from_slice(&(size as u32).to_be_bytes());
    b.extend_from_slice(b"pssh");
    b.extend_from_slice(&[0, 0, 0, 0]);
    b.extend_from_slice(&WIDEVINE_SYSTEM_ID);
    b.extend_from_slice(&(data.len() as u32).to_be_bytes());
    b.extend_from_slice(&data);
    b
}

/// Every 16-byte key ID in a Widevine PSSH: a full `pssh` box (v1: the key ID list in the box header; v0, or v1
/// without a list: field 2 of the WidevinePsshData protobuf, with or without field 1 before it), bare
/// WidevinePsshData, or a bare 16-byte key ID. Empty when none is found.
pub fn kids_from_pssh(raw: &[u8]) -> Vec<Kid> {
    let mut kids = Vec::new();
    if raw.len() == 16 {
        kids.push(kid(raw));
        return kids;
    }
    let (mut start, mut end) = (0usize, raw.len());
    if is_pssh_box(raw) {
        let mut pos = 28usize;
        if raw[8] >= 1 {
            let count = u32_at(raw, 28).unwrap_or(0) as u64;
            pos = 32;
            let mut i = 0u64;
            while i < count && pos + 16 <= raw.len() {
                kids.push(kid(&raw[pos..]));
                pos += 16;
                i += 1;
            }
            if !kids.is_empty() {
                return kids;
            }
        }
        let Some(size) = u32_at(raw, pos) else { return kids };
        start = pos + 4;
        end = raw.len().min(start.saturating_add(size as usize));
    }
    // WidevinePsshData in protobuf wire format: key_id is field 2, length-delimited.
    let varint = |p: &mut usize| -> Option<u64> {
        let mut v = 0u64;
        let mut shift = 0;
        loop {
            if *p >= end || shift > 28 {
                return None;
            }
            let b = raw[*p];
            *p += 1;
            v |= ((b & 0x7f) as u64) << shift;
            if b & 0x80 == 0 {
                return Some(v);
            }
            shift += 7;
        }
    };
    let mut p = start;
    while p < end {
        let Some(tag) = varint(&mut p) else { break };
        let (field, wire) = (tag >> 3, tag & 7);
        match wire {
            0 => {
                while p < end {
                    let b = raw[p];
                    p += 1;
                    if b & 0x80 == 0 {
                        break;
                    }
                }
            }
            2 => {
                let Some(len) = varint(&mut p) else { break };
                let len = len as usize;
                if p + len > end {
                    break;
                }
                if field == 2 && len == 16 {
                    kids.push(kid(&raw[p..]));
                }
                p += len;
            }
            1 => p += 8,
            5 => p += 4,
            _ => break,
        }
    }
    // An unexpected layout: the first 0x12 0x10 <16 bytes> run.
    if kids.is_empty() {
        let mut i = start;
        while i + 18 <= end {
            if raw[i] == 0x12 && raw[i + 1] == 0x10 {
                kids.push(kid(&raw[i + 2..]));
                break;
            }
            i += 1;
        }
    }
    kids
}

/// Does this key (a PSSH box, bare PSSH data or a bare key ID) appear in a license challenge, by its data or by
/// one of its key IDs? The CDM's challenge carries the PSSH data verbatim.
pub fn challenge_matches(challenge: &[u8], key: &[u8]) -> bool {
    let mut data = key;
    if is_pssh_box(key) {
        let mut off = 28usize;
        if key[8] > 0 {
            let Some(n) = u32_at(key, off) else { return false };
            for i in 0..n as usize {
                let at = off + 4 + 16 * i;
                let Some(k) = key.get(at..at + 16) else { return false };
                if find(challenge, k).is_some() {
                    return true;
                }
            }
            off += 4 + 16 * n as usize;
        }
        let Some(size) = u32_at(key, off) else { return false };
        let size = size as usize;
        if size == 0 || off + 4 + size > key.len() {
            return false;
        }
        data = &key[off + 4..off + 4 + size];
    }
    if data.len() >= 8 && find(challenge, data).is_some() {
        return true;
    }
    // WidevinePsshData key_id fields (tag 0x12, length 16)
    let mut i = 0;
    while i + 18 <= data.len() {
        if data[i] == 0x12 && data[i + 1] == 0x10 && find(challenge, &data[i + 2..i + 18]).is_some() {
            return true;
        }
        i += 1;
    }
    false
}

fn tenc_at(data: &[u8], i: usize) -> bool {
    &data[i..i + 4] == b"tenc"
}

/// How many `tenc` boxes the data holds (each box is 28 bytes from its type on; a match skips past it).
pub fn count_tenc(data: &[u8]) -> usize {
    let mut n = 0;
    let mut i = 0;
    while data.len() >= 28 && i <= data.len() - 28 {
        if tenc_at(data, i) {
            n += 1;
            i += 28;
        } else {
            i += 1;
        }
    }
    n
}

/// One rewritten `tenc` box: its position among them, the key ID it had and the one it got.
pub struct TencChange {
    pub index: usize,
    pub before: Kid,
    pub after: Kid,
}

/// FocalSonic's FixAtmosKeyId: every `tenc` box gets a key ID. A segment with a single box takes the key ID of the
/// #EXT-X-KEY above its #EXT-X-MAP when that is known (`mapped`); otherwise the boxes take `key_map`'s IDs in order,
/// and `default` past its end. Rewritten in place.
pub fn fix_tenc(data: &mut [u8], key_map: &[Kid], mapped: Option<&Kid>, default: &Kid) -> Vec<TencChange> {
    let mut changes = Vec::new();
    let total = count_tenc(data);
    if total == 0 {
        return changes;
    }
    let mut index = 0;
    let mut i = 0;
    while i <= data.len() - 28 {
        if !tenc_at(data, i) {
            i += 1;
            continue;
        }
        let with = match mapped {
            Some(k) if total == 1 => *k,
            _ => *key_map.get(index).unwrap_or(default),
        };
        let before = kid(&data[i + 12..]);
        data[i + 12..i + 28].copy_from_slice(&with);
        changes.push(TencChange { index, before, after: with });
        index += 1;
        i += 28;
    }
    changes
}

/// Apple's init segments can carry an all-zero default key ID in `tenc`: the CDM then asks for key 000…0, which no
/// license holds. The real one goes in its place. Returns how many were fixed; the data is rewritten in place.
pub fn patch_zero_tenc(data: &mut [u8], kid: &Kid) -> usize {
    let mut fixed = 0;
    let mut i = 0;
    while data.len() >= 28 && i <= data.len() - 28 {
        if !tenc_at(data, i) {
            i += 1;
            continue;
        }
        if data[i + 12..i + 28].iter().all(|&b| b == 0) {
            data[i + 12..i + 28].copy_from_slice(kid);
            fixed += 1;
        }
        i += 28;
    }
    fixed
}

pub fn hex(b: &[u8]) -> String {
    b.iter().map(|x| format!("{x:02x}")).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    const DEFAULT_PSSH_B64: &str = "AAAAOHBzc2gAAAAA7e+LqXnWSs6jyCfc1R0h7QAAABgSEAAAAAAAAAAAczEvZTEgICBI88aJmwY=";

    #[test]
    fn default_atmos_kid_matches_byte_34() {
        let p = crate::b64::decode(DEFAULT_PSSH_B64).unwrap();
        let kids = kids_from_pssh(&p);
        assert_eq!(kids.len(), 1);
        assert_eq!(&kids[0][..], &p[34..50]);
        assert_eq!(hex(&kids[0]), "000000000000000073312f6531202020");
    }

    #[test]
    fn built_box_round_trips() {
        let k: Kid = *b"0123456789abcdef";
        let b = widevine_pssh(&k);
        assert_eq!(b.len(), 52);
        assert_eq!(kids_from_pssh(&b), vec![k]);
        assert_eq!(kids_from_pssh(&k), vec![k]);
        // the challenge carries the PSSH data verbatim
        let mut challenge = vec![1, 2, 3];
        challenge.extend_from_slice(&b[32..]);
        challenge.extend_from_slice(&[9, 9]);
        assert!(challenge_matches(&challenge, &b));
        assert!(!challenge_matches(&[0u8; 64], &b));
    }

    #[test]
    fn v1_box_lists_kids() {
        let (a, c): (Kid, Kid) = ([1; 16], [2; 16]);
        let mut b = Vec::new();
        b.extend_from_slice(&0u32.to_be_bytes());
        b.extend_from_slice(b"pssh");
        b.extend_from_slice(&[1, 0, 0, 0]);
        b.extend_from_slice(&WIDEVINE_SYSTEM_ID);
        b.extend_from_slice(&2u32.to_be_bytes());
        b.extend_from_slice(&a);
        b.extend_from_slice(&c);
        b.extend_from_slice(&0u32.to_be_bytes());
        let n = b.len() as u32;
        b[..4].copy_from_slice(&n.to_be_bytes());
        assert_eq!(kids_from_pssh(&b), vec![a, c]);
        let mut ch = vec![0u8; 10];
        ch.extend_from_slice(&c);
        assert!(challenge_matches(&ch, &b));
    }

    #[test]
    fn tenc_rewrites() {
        let mut seg = vec![0u8; 8];
        let tenc_box = |kid: Kid| {
            let mut t = b"tenc".to_vec();
            t.extend_from_slice(&[0; 8]);
            t.extend_from_slice(&kid);
            t
        };
        seg.extend(tenc_box([0; 16]));
        seg.extend(vec![7u8; 5]);
        seg.extend(tenc_box([5; 16]));
        assert_eq!(count_tenc(&seg), 2);
        let mut z = seg.clone();
        assert_eq!(patch_zero_tenc(&mut z, &[9; 16]), 1);
        assert_eq!(&z[20..36], &[9; 16]);
        assert_eq!(&z[53..69], &[5; 16]);
        let ch = fix_tenc(&mut seg, &[[1; 16], [2; 16]], Some(&[3; 16]), &[4; 16]);
        assert_eq!(ch.len(), 2);
        assert_eq!(&seg[20..36], &[1; 16]);
        assert_eq!(&seg[53..69], &[2; 16]);
        let mut one = tenc_box([0; 16]);
        fix_tenc(&mut one, &[[1; 16]], Some(&[3; 16]), &[4; 16]);
        assert_eq!(&one[12..28], &[3; 16]);
        let mut three = [tenc_box([0; 16]), tenc_box([0; 16]), tenc_box([0; 16])].concat();
        fix_tenc(&mut three, &[[1; 16]], None, &[4; 16]);
        assert_eq!(&three[68..84], &[4; 16]);
        let mut short = vec![1u8; 10];
        assert!(fix_tenc(&mut short, &[], None, &[4; 16]).is_empty());
    }
}
