//! Relative references in playlists resolved against the playlist's address (RFC 3986 §5.2, the cases HLS uses).

fn has_scheme(s: &str) -> bool {
    let Some(colon) = s.find(':') else { return false };
    let scheme = &s[..colon];
    !scheme.is_empty()
        && scheme.as_bytes()[0].is_ascii_alphabetic()
        && scheme.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'+' || c == b'-' || c == b'.')
}

fn remove_dots(path: &str) -> String {
    let mut out: Vec<&str> = Vec::new();
    let segs: Vec<&str> = path.split('/').collect();
    let last = segs.len().saturating_sub(1);
    for (i, s) in segs.iter().enumerate() {
        match *s {
            "." => {
                if i == last {
                    out.push("");
                }
            }
            ".." => {
                if out.len() > 1 {
                    out.pop();
                }
                if i == last {
                    out.push("");
                }
            }
            _ => out.push(s),
        }
    }
    out.join("/")
}

pub fn resolve(rel: &str, base: &str) -> String {
    let rel = rel.trim();
    if has_scheme(rel) {
        return rel.to_string();
    }
    let scheme_end = base.find("://").map(|i| i + 3).unwrap_or(0);
    let authority_end = base[scheme_end..].find('/').map(|i| i + scheme_end).unwrap_or(base.len());
    let authority_end = base[scheme_end..authority_end].find(['?', '#']).map(|i| i + scheme_end).unwrap_or(authority_end);
    let origin = &base[..authority_end];
    if let Some(r) = rel.strip_prefix("//") {
        return format!("{}{}", &base[..scheme_end], r);
    }
    let path_and_rest = &base[authority_end..];
    let path_end = path_and_rest.find(['?', '#']).unwrap_or(path_and_rest.len());
    let base_path = &path_and_rest[..path_end];
    if rel.is_empty() {
        return base.split('#').next().unwrap_or(base).to_string();
    }
    if rel.starts_with('?') {
        return format!("{origin}{base_path}{rel}");
    }
    if rel.starts_with('#') {
        return format!("{origin}{}{rel}", path_and_rest.split('#').next().unwrap_or(""));
    }
    let (rel_path, rel_rest) = match rel.find(['?', '#']) {
        Some(i) => (&rel[..i], &rel[i..]),
        None => (rel, ""),
    };
    let merged = if rel_path.starts_with('/') {
        rel_path.to_string()
    } else {
        let dir = match base_path.rfind('/') {
            Some(i) => &base_path[..=i],
            None => "/",
        };
        format!("{dir}{rel_path}")
    };
    format!("{origin}{}{rel_rest}", remove_dots(&merged))
}

#[cfg(test)]
mod tests {
    use super::resolve;

    #[test]
    fn hls_cases() {
        let b = "https://mvod.itunes.apple.com/itunes-assets/HLS/a/b/P1.m3u8?x=1";
        assert_eq!(resolve("c/seg.mp4", b), "https://mvod.itunes.apple.com/itunes-assets/HLS/a/b/c/seg.mp4");
        assert_eq!(resolve("../seg.mp4", b), "https://mvod.itunes.apple.com/itunes-assets/HLS/a/seg.mp4");
        assert_eq!(resolve("/x/y.mp4", b), "https://mvod.itunes.apple.com/x/y.mp4");
        assert_eq!(resolve("https://other.example/z.mp4", b), "https://other.example/z.mp4");
        assert_eq!(resolve("//cdn.example/z", b), "https://cdn.example/z");
        assert_eq!(resolve("seg.mp4?t=2", b), "https://mvod.itunes.apple.com/itunes-assets/HLS/a/b/seg.mp4?t=2");
        assert_eq!(resolve("./a/./b/../c.mp4", "https://h.example/p/q.m3u8"), "https://h.example/p/a/c.mp4");
        assert_eq!(resolve("x.mp4", "https://h.example"), "https://h.example/x.mp4");
    }
}
