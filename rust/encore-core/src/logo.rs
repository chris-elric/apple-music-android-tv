//! Artist logos. Apple's logo templates can be asked for in several ways, and some come back laid on a plain
//! background (white lettering then vanishes). Each candidate is looked at in a small copy: the first that is
//! still transparent is shown as Apple sent it. Only if every one is flattened is the background taken out,
//! keeping the lettering's own colours. Pixels are RGBA, 4 bytes each, row by row.

/// The share of pixels that are clearly see-through (alpha under 245).
pub fn clear_ratio(rgba: &[u8]) -> f32 {
    let n = rgba.len() / 4;
    if n == 0 {
        return 0.0;
    }
    let clear = rgba.chunks_exact(4).filter(|p| p[3] < 245).count();
    clear as f32 / n as f32
}

/// Transparent enough to be shown as it is (more than 4 % see-through).
pub fn is_transparent(rgba: &[u8]) -> bool {
    clear_ratio(rgba) > 0.04
}

#[derive(Debug, PartialEq)]
pub enum Unflatten {
    /// Cropped to the lettering: width, height, premultiplied RGBA (what an Android ARGB_8888 bitmap holds).
    Logo { w: u32, h: u32, rgba: Vec<u8> },
    /// The lettering has the background's colour: nothing would be left.
    Empty,
    /// Nearly every pixel differs from the corners: a photo, not lettering.
    Photo,
}

fn round(v: f32) -> u8 {
    (v + 0.5).floor().clamp(0.0, 255.0) as u8
}

/// A logo laid on a plain background: the corners' colour is the background, each pixel's distance from it its
/// opacity, and its colour what it was before being laid on it. `rgba` is straight (an opaque picture).
pub fn unflatten(rgba: &[u8], w: u32, h: u32) -> Unflatten {
    let (w, h) = (w as usize, h as usize);
    let n = w * h;
    if n == 0 || rgba.len() < n * 4 {
        return Unflatten::Empty;
    }
    let at = |x: usize, y: usize| (y * w + x) * 4;
    let (x0, x1) = (1.min(w - 1), w.saturating_sub(2));
    let (y0, y1) = (1.min(h - 1), h.saturating_sub(2));
    let corners = [at(x0, y0), at(x1, y0), at(x0, y1), at(x1, y1)];
    let bg: [f32; 3] = std::array::from_fn(|k| corners.iter().map(|&i| rgba[i + k] as f32).sum::<f32>() / 4.0);

    let mut out = vec![0u8; n * 4];
    let mut ink = 0usize;
    for (src, dst) in rgba.chunks_exact(4).take(n).zip(out.chunks_exact_mut(4)) {
        let dist = (0..3).map(|k| (src[k] as f32 - bg[k]).abs()).fold(0.0f32, f32::max) / 255.0;
        let al = ((dist - 0.05) / 0.25).clamp(0.0, 1.0);
        if al > 0.5 {
            ink += 1;
        }
        let a = round(al * 255.0);
        for k in 0..3 {
            let straight = if al > 0.0 { round((src[k] as f32 - bg[k] * (1.0 - al)) / al) } else { src[k] };
            // premultiplied by the 8-bit alpha that is stored
            dst[k] = round(straight as f32 * a as f32 / 255.0);
        }
        dst[3] = a;
    }
    if ink == 0 {
        return Unflatten::Empty;
    }
    if ink as f32 / n as f32 > 0.85 {
        return Unflatten::Photo;
    }
    let (mut bx0, mut by0, mut bx1, mut by1) = (w, h, 0usize, 0usize);
    let mut any = false;
    for y in 0..h {
        for x in 0..w {
            if out[at(x, y) + 3] > 24 {
                any = true;
                bx0 = bx0.min(x);
                bx1 = bx1.max(x);
                by0 = by0.min(y);
                by1 = by1.max(y);
            }
        }
    }
    if !any {
        return Unflatten::Empty;
    }
    let (cw, ch) = (bx1 - bx0 + 1, by1 - by0 + 1);
    let mut crop = Vec::with_capacity(cw * ch * 4);
    for y in by0..=by1 {
        crop.extend_from_slice(&out[at(bx0, y)..at(bx1, y) + 4]);
    }
    Unflatten::Logo { w: cw as u32, h: ch as u32, rgba: crop }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn canvas(w: usize, h: usize, bg: [u8; 3]) -> Vec<u8> {
        (0..w * h).flat_map(|_| [bg[0], bg[1], bg[2], 255]).collect()
    }

    #[test]
    fn transparency_probe() {
        let mut px = canvas(10, 10, [0, 0, 0]);
        assert!(!is_transparent(&px));
        for p in px.chunks_exact_mut(4).take(5) {
            p[3] = 0;
        }
        assert!(is_transparent(&px));
    }

    #[test]
    fn black_lettering_on_white() {
        let (w, h) = (20, 10);
        let mut px = canvas(w, h, [255, 255, 255]);
        for y in 3..6 {
            for x in 5..12 {
                let i = (y * w + x) * 4;
                px[i..i + 3].copy_from_slice(&[0, 0, 0]);
            }
        }
        match unflatten(&px, w as u32, h as u32) {
            Unflatten::Logo { w, h, rgba } => {
                assert_eq!((w, h), (7, 3));
                assert!(rgba.chunks_exact(4).all(|p| p == [0, 0, 0, 255]));
            }
            other => panic!("{other:?}"),
        }
        assert_eq!(unflatten(&canvas(8, 8, [255, 255, 255]), 8, 8), Unflatten::Empty);
    }

    #[test]
    fn photo_is_refused() {
        let (w, h) = (10, 10);
        let mut px = canvas(w, h, [0, 0, 0]);
        for (i, p) in px.chunks_exact_mut(4).enumerate() {
            let (x, y) = (i % w, i / w);
            if !(x == 1 || x == w - 2) || !(y == 1 || y == h - 2) {
                p[..3].copy_from_slice(&[200, 100, 50]);
            }
        }
        assert_eq!(unflatten(&px, 10, 10), Unflatten::Photo);
    }
}
