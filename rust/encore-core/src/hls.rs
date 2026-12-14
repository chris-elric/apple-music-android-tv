//! Apple's HLS playlists, rewritten for Media3:
//!  - METHOD=ISO-23001-7 (Common Encryption, by its standard's number), which Media3's parser rejects, becomes
//!    SAMPLE-AES-CTR, Media3's name for the same thing (the segments' tenc/schm boxes still decide cenc or cbcs);
//!    such a key with no KEYFORMAT is Apple's Widevine key, and is labelled so.
//!  - Widevine keys given as a bare 16-byte key ID (URI="data:;base64,<KID>") get a PSSH box built around them.
//!  - Music-video masters lose their hvc1/hev1/dvh1/dvhe variants when avc1 ones exist (Apple's web Widevine
//!    license often leaves out the HEVC/HDR content keys).

use crate::{b64, cenc};

pub const WIDEVINE_KEYFORMAT: &str = "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed";

pub struct Rewrite {
    pub text: String,
    pub kept: usize,
    pub dropped: usize,
}

/// Lines as Java's `split("\r?\n")` gives them: trailing empty lines dropped.
fn lines(text: &str) -> Vec<&str> {
    let mut v: Vec<&str> = text.split('\n').map(|l| l.strip_suffix('\r').unwrap_or(l)).collect();
    while v.last() == Some(&"") {
        v.pop();
    }
    v
}

fn drop_hevc(text: &str) -> Option<(String, usize, usize)> {
    if !(text.contains("#EXT-X-STREAM-INF:") && text.contains("avc1")) {
        return None;
    }
    let ls = lines(text);
    let mut out = String::with_capacity(text.len());
    let (mut kept, mut dropped) = (0, 0);
    let mut i = 0;
    while i < ls.len() {
        let line = ls[i];
        if line.starts_with("#EXT-X-STREAM-INF:") {
            let low = line.to_ascii_lowercase();
            if ["hvc1", "hev1", "dvh1", "dvhe"].iter().any(|c| low.contains(c)) {
                dropped += 1;
                if i + 1 < ls.len() && !ls[i + 1].starts_with('#') {
                    i += 1; // its URI line too
                }
                i += 1;
                continue;
            }
            kept += 1;
        }
        out.push_str(line);
        out.push('\n');
        i += 1;
    }
    (dropped > 0).then_some((out, kept, dropped))
}

/// The first URI="data:<meta>,<payload>" attribute of a line: (start, end, meta, payload).
pub fn data_uri_attr(line: &str) -> Option<(usize, usize, &str, &str)> {
    let mut from = 0;
    while let Some(rel) = line[from..].find("URI=\"data:") {
        let start = from + rel;
        let meta_start = start + "URI=\"data:".len();
        let rest = &line[meta_start..];
        let comma = rest.find([',', '"']);
        if let Some(c) = comma.filter(|&c| rest.as_bytes()[c] == b',') {
            let payload = &rest[c + 1..];
            if let Some(q) = payload.find('"') {
                if q > 0 {
                    let end = meta_start + c + 1 + q + 1;
                    return Some((start, end, &rest[..c], &payload[..q]));
                }
            }
        }
        from = start + 1;
    }
    None
}

fn rewrite_key_line(line: &str) -> String {
    let mut line = line.to_string();
    if line.contains("METHOD=ISO-23001-7") {
        line = line.replace("METHOD=ISO-23001-7", "METHOD=SAMPLE-AES-CTR");
        if !line.contains("KEYFORMAT=") {
            line.push_str(&format!(",KEYFORMAT=\"{WIDEVINE_KEYFORMAT}\",KEYFORMATVERSIONS=\"1\""));
        }
    }
    if line.to_ascii_lowercase().contains(WIDEVINE_KEYFORMAT) {
        if let Some((s, e, meta, payload)) = data_uri_attr(&line) {
            if meta.contains("base64") {
                if let Some(kid) = b64::decode(payload).filter(|k| k.len() == 16) {
                    let pssh = b64::encode(&cenc::widevine_pssh(&kid));
                    line = format!("{}URI=\"data:text/plain;base64,{pssh}\"{}", &line[..s], &line[e..]);
                }
            }
        }
    }
    line
}

pub fn rewrite_playlist(text: &str, filter_video_to_avc: bool) -> Rewrite {
    if !text.starts_with("#EXTM3U") {
        return Rewrite { text: text.to_string(), kept: 0, dropped: 0 };
    }
    let (mut text, mut kept, mut dropped) = (text.to_string(), 0, 0);
    if filter_video_to_avc {
        if let Some((t, k, d)) = drop_hevc(&text) {
            text = t;
            kept = k;
            dropped = d;
        }
    }
    // Key lines are rewritten in place; every other byte (line endings included) is kept as it was.
    let mut out = String::with_capacity(text.len() + 256);
    for piece in text.split_inclusive('\n') {
        let body_end = piece.len() - piece.strip_suffix('\n').map(|p| piece.len() - p.len()).unwrap_or(0);
        let body = &piece[..body_end];
        let (content, cr) = match body.strip_suffix('\r') {
            Some(c) => (c, "\r"),
            None => (body, ""),
        };
        if content.starts_with("#EXT-X-KEY:") || content.starts_with("#EXT-X-SESSION-KEY:") {
            out.push_str(&rewrite_key_line(content));
            out.push_str(cr);
            out.push_str(&piece[body_end..]);
        } else {
            out.push_str(piece);
        }
    }
    Rewrite { text: out, kept, dropped }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn method_and_bare_kid() {
        let kid = b64::encode(&[7u8; 16]);
        let src = format!("#EXTM3U\r\n#EXT-X-KEY:METHOD=ISO-23001-7,URI=\"data:;base64,{kid}\"\r\nseg.mp4\r\n");
        let r = rewrite_playlist(&src, false);
        let key = r.text.lines().nth(1).unwrap();
        assert!(key.starts_with("#EXT-X-KEY:METHOD=SAMPLE-AES-CTR,URI=\"data:text/plain;base64,"));
        assert!(key.ends_with(&format!(",KEYFORMAT=\"{WIDEVINE_KEYFORMAT}\",KEYFORMATVERSIONS=\"1\"")));
        let p = data_uri_attr(key).unwrap().3;
        assert_eq!(crate::cenc::kids_from_pssh(&b64::decode(p).unwrap()), vec![[7u8; 16]]);
        assert!(r.text.ends_with("seg.mp4\r\n"));
        assert!(r.text.contains("KEYFORMATVERSIONS=\"1\"\r\nseg.mp4"));
        assert_eq!(rewrite_playlist("not a playlist", true).text, "not a playlist");
    }

    #[test]
    fn hevc_variants_dropped() {
        let src = "#EXTM3U\n#EXT-X-STREAM-INF:CODECS=\"avc1.64001f\"\na.m3u8\n#EXT-X-STREAM-INF:CODECS=\"hvc1.2\"\nb.m3u8\n#EXT-X-STREAM-INF:CODECS=\"dvh1.05\"\nc.m3u8\n";
        let r = rewrite_playlist(src, true);
        assert_eq!((r.kept, r.dropped), (1, 2));
        assert_eq!(r.text, "#EXTM3U\n#EXT-X-STREAM-INF:CODECS=\"avc1.64001f\"\na.m3u8\n");
        assert_eq!(rewrite_playlist(src, false).text, src);
    }
}
