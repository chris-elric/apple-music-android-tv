//! Apple's animated covers are fMP4 HLS: an init part plus fragments, often byte ranges of one file. Put back
//! together they are an ordinary MP4 the WebView loops by itself. This picks the picture size from the master
//! playlist and lists the requests that rebuild the file; the Kotlin side downloads them into a cached file.

use crate::url::resolve;

#[derive(Debug, Clone, PartialEq)]
pub struct Variant {
    pub w: u32,
    pub h: u32,
    pub codecs: String,
    pub bandwidth: u64,
    pub uri: String,
}

impl Variant {
    /// The height in p: the shorter side (1080 for 1080×1080 and for 1920×1080).
    pub fn size(&self) -> u32 {
        if self.w > 0 && self.h > 0 {
            self.w.min(self.h)
        } else if self.h > 0 {
            self.h
        } else {
            self.w
        }
    }
}

fn digits_after<'a>(s: &'a str, key: &str) -> Option<&'a str> {
    let mut from = 0;
    while let Some(i) = s[from..].find(key) {
        let at = from + i;
        // BANDWIDTH must start an attribute (not AVERAGE-BANDWIDTH)
        let ok = at == 0 || matches!(s.as_bytes()[at - 1], b':' | b',');
        let rest = &s[at + key.len()..];
        let n = rest.bytes().take_while(|c| c.is_ascii_digit()).count();
        if ok && n > 0 {
            return Some(&rest[..n]);
        }
        from = at + key.len();
    }
    None
}

fn quoted<'a>(s: &'a str, key: &str) -> Option<&'a str> {
    let i = s.find(&format!("{key}=\""))? + key.len() + 2;
    let rest = &s[i..];
    let q = rest.find('"')?;
    (q > 0).then(|| &rest[..q])
}

fn resolution(s: &str) -> (u32, u32) {
    let Some(i) = s.find("RESOLUTION=") else { return (0, 0) };
    let rest = &s[i + 11..];
    let w: String = rest.chars().take_while(|c| c.is_ascii_digit()).collect();
    let after = &rest[w.len()..];
    let Some(after) = after.strip_prefix('x') else { return (0, 0) };
    let h: String = after.chars().take_while(|c| c.is_ascii_digit()).collect();
    match (w.parse(), h.parse()) {
        (Ok(w), Ok(h)) => (w, h),
        _ => (0, 0),
    }
}

pub fn variants(master: &str, base: &str) -> Vec<Variant> {
    let ls: Vec<&str> = master.split('\n').map(|l| l.strip_suffix('\r').unwrap_or(l)).collect();
    let mut out = Vec::new();
    for (i, a) in ls.iter().enumerate() {
        if !a.starts_with("#EXT-X-STREAM-INF") {
            continue;
        }
        let (w, h) = resolution(a);
        let codecs = quoted(a, "CODECS").unwrap_or("").to_string();
        let bandwidth = digits_after(a, "BANDWIDTH=").and_then(|d| d.parse().ok()).unwrap_or(0);
        let mut j = i + 1;
        while j < ls.len() && (ls[j].trim().is_empty() || ls[j].starts_with('#')) {
            j += 1;
        }
        if j < ls.len() {
            out.push(Variant { w, h, codecs, bandwidth, uri: resolve(ls[j].trim(), base) });
        }
    }
    out
}

pub struct Pick {
    pub variant: Variant,
    /// Every H.264 size there is, smallest first (for the log).
    pub sizes: Vec<u32>,
}

/// The rung for a place that wants [need] p. Automatic: that height if Apple has it, else the nearest below it
/// (never heavier), else the smallest there is. Forced: that height, else the nearest one. Never above [cap]
/// (lowered for one clip when it proved too heavy) unless nothing fits. H.264 only; None when there is none.
pub fn pick(master: &str, base: &str, need: u32, forced: bool, cap: u32) -> Option<Pick> {
    let cap = if cap == 0 { u32::MAX } else { cap };
    let mut avc: Vec<Variant> = variants(master, base)
        .into_iter()
        .filter(|v| {
            let c = v.codecs.to_ascii_lowercase();
            c.is_empty() || c.contains("avc1") || c.contains("avc3")
        })
        .collect();
    if avc.is_empty() {
        return None;
    }
    avc.sort_by(|a, b| a.size().cmp(&b.size()).then(b.bandwidth.cmp(&a.bandwidth)));
    let mut sizes: Vec<u32> = avc.iter().map(Variant::size).collect();
    sizes.dedup();
    let fits: Vec<&Variant> = avc.iter().filter(|v| v.size() <= cap).collect();
    let pool: Vec<&Variant> = if fits.is_empty() { vec![&avc[0]] } else { fits };
    let mut v = pool.iter().find(|v| v.size() == need).copied();
    if v.is_none() && forced {
        // forced and not there: the biggest below it (the setting is a ceiling), else the smallest above
        v = pool.iter().filter(|x| x.size() < need).last().copied().or_else(|| pool.iter().find(|x| x.size() > need).copied());
    }
    let v = v.or_else(|| pool.iter().filter(|x| x.size() < need).last().copied()).unwrap_or(pool[0]);
    Some(Pick { variant: v.clone(), sizes })
}

#[derive(Debug, Clone, PartialEq)]
pub struct Request {
    pub url: String,
    /// Inclusive byte range, or the whole file.
    pub range: Option<(u64, u64)>,
}

#[derive(Debug, PartialEq)]
pub enum PlanError {
    Encrypted,
    NoInitPart,
}

fn byte_range(br: Option<&str>, last: u64) -> Option<(u64, u64)> {
    let br = br?;
    let mut it = br.splitn(2, '@');
    let len: u64 = it.next()?.trim().parse().ok()?;
    let start = match it.next() {
        Some(off) => off.trim().parse().ok()?,
        None => last,
    };
    Some((start, (start + len).saturating_sub(1)))
}

/// The requests that rebuild a media playlist's clip as one MP4: its init part, then every fragment, byte ranges of
/// one file that run on without a gap merged into one request. An encrypted clip or one without an init part
/// (TS segments) cannot be taken this way.
pub fn plan(media: &str, url: &str) -> Result<Vec<Request>, PlanError> {
    let ls: Vec<&str> = media.split('\n').map(|l| l.strip_suffix('\r').unwrap_or(l)).collect();
    for l in &ls {
        let mut from = 0;
        while let Some(i) = l[from..].find("#EXT-X-KEY:") {
            if !l[from + i..].contains("METHOD=NONE") {
                return Err(PlanError::Encrypted);
            }
            from += i + 1;
        }
    }
    let map = ls
        .iter()
        .find_map(|l| l.find("#EXT-X-MAP:").map(|i| &l[i + 11..]))
        .filter(|m| !m.is_empty())
        .ok_or(PlanError::NoInitPart)?;
    let map_uri = quoted(map, "URI").ok_or(PlanError::NoInitPart)?;
    let mut parts = vec![Request { url: resolve(map_uri, url), range: byte_range(quoted(map, "BYTERANGE"), 0) }];
    let mut last_end: Vec<(String, u64)> = Vec::new();
    let mut br: Option<String> = None;
    for line in &ls {
        if let Some(r) = line.strip_prefix("#EXT-X-BYTERANGE:") {
            br = Some(r.trim().to_string());
            continue;
        }
        if line.trim().is_empty() || line.starts_with('#') {
            continue;
        }
        let u = resolve(line.trim(), url);
        let last = last_end.iter().find(|(k, _)| *k == u).map(|(_, e)| *e).unwrap_or(0);
        let r = byte_range(br.as_deref(), last);
        if let Some((_, end)) = r {
            match last_end.iter_mut().find(|(k, _)| *k == u) {
                Some(e) => e.1 = end + 1,
                None => last_end.push((u.clone(), end + 1)),
            }
        }
        parts.push(Request { url: u, range: r });
        br = None;
    }
    let mut reqs: Vec<Request> = Vec::new();
    for q in parts {
        if let Some(prev) = reqs.last_mut() {
            if let (true, Some((ps, pe)), Some((qs, qe))) = (prev.url == q.url, prev.range, q.range) {
                if qs == pe + 1 {
                    prev.range = Some((ps, qe));
                    continue;
                }
            }
        }
        reqs.push(q);
    }
    Ok(reqs)
}

#[cfg(test)]
mod tests {
    use super::*;

    const MASTER: &str = "#EXTM3U\n\
#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=1,BANDWIDTH=900000,RESOLUTION=720x720,CODECS=\"avc1.64001f\"\nP720.m3u8\n\
#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1080x1080,CODECS=\"avc1.640028\"\nP1080.m3u8\n\
#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1080x1080,CODECS=\"hvc1.2.4.L123\"\nH1080.m3u8\n\
#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=360x360,CODECS=\"avc1.64001e\"\nP360.m3u8\n\
#EXT-X-STREAM-INF:BANDWIDTH=9000000,RESOLUTION=2160x2160,CODECS=\"avc1.640033\"\n\nP2160.m3u8\n";
    const BASE: &str = "https://mvod.itunes.apple.com/itunes-assets/x/master.m3u8";

    #[test]
    fn picks_like_the_settings_say() {
        let p = |need, forced, cap| pick(MASTER, BASE, need, forced, cap).unwrap().variant.size();
        assert_eq!(p(1080, false, 0), 1080);
        assert_eq!(p(960, false, 0), 720); // album: no 960 → 720
        assert_eq!(p(960, true, 0), 720); // forced: a ceiling — the biggest below it
        assert_eq!(p(100, false, 0), 360); // nothing below: the smallest
        assert_eq!(p(1080, false, 1079), 720); // lowered for one clip
        assert_eq!(p(1080, false, 100), 360); // nothing fits: the smallest
        assert_eq!(p(2000, true, 0), 1080);
        assert_eq!(p(100, true, 0), 360); // forced, nothing below: the smallest above
        let pk = pick(MASTER, BASE, 1080, false, 0).unwrap();
        assert_eq!(pk.sizes, vec![360, 720, 1080, 2160]);
        assert_eq!(pk.variant.uri, "https://mvod.itunes.apple.com/itunes-assets/x/P1080.m3u8");
        assert_eq!(pk.variant.bandwidth, 3000000);
        assert!(pick("#EXTM3U\n#EXT-X-STREAM-INF:RESOLUTION=1x1,CODECS=\"hvc1\"\na\n", BASE, 1, false, 0).is_none());
    }

    #[test]
    fn plans_byte_ranges() {
        let media = "#EXTM3U\n#EXT-X-MAP:URI=\"clip.mp4\",BYTERANGE=\"800@0\"\n#EXTINF:2,\n#EXT-X-BYTERANGE:1000@800\nclip.mp4\n\
#EXTINF:2,\n#EXT-X-BYTERANGE:500\nclip.mp4\n#EXTINF:2,\n#EXT-X-BYTERANGE:100@5000\nclip.mp4\n#EXTINF:2,\nother.mp4\n";
        let u = "https://h.example/a/P.m3u8";
        let r = plan(media, u).unwrap();
        assert_eq!(
            r,
            vec![
                Request { url: "https://h.example/a/clip.mp4".into(), range: Some((0, 2299)) },
                Request { url: "https://h.example/a/clip.mp4".into(), range: Some((5000, 5099)) },
                Request { url: "https://h.example/a/other.mp4".into(), range: None },
            ]
        );
        assert_eq!(plan("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"x\"\n", u), Err(PlanError::Encrypted));
        assert_eq!(plan("#EXTM3U\n#EXT-X-KEY:METHOD=NONE\na.ts\n", u), Err(PlanError::NoInitPart));
    }
}
