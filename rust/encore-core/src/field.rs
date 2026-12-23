//! Now Playing's colour field (tv_player.js softOf): the cover itself, shrunk, box-blurred and saturated, cropped to
//! the screen's shape, blurred again at its final size with a whisper of noise against banding, then tinted toward the
//! lyrics side and darkened by an eased black ramp (lighter covers a little more). RGBA in, RGBA out.

pub const OUT_W: usize = 576;
pub const OUT_H: usize = 324;

/// Box blur of radius `r`, `rounds` times (horizontal then vertical each round), edges held; alpha set opaque.
pub fn box_blur(px: &mut [u8], w: usize, h: usize, r: usize, rounds: usize) {
    if w == 0 || h == 0 {
        return;
    }
    let mut tmp = vec![0u8; px.len()];
    let win = (2 * r + 1) as f32;
    // one pass over `lines` lines of `len` pixels; `step_in` between pixels, `step_line` between lines (in bytes)
    let pass = |src: &[u8], dst: &mut [u8], len: usize, lines: usize, step_in: usize, step_line: usize| {
        for ln in 0..lines {
            let o = ln * step_line;
            for c in 0..3 {
                let at = |i: isize| -> f32 { src[o + (i.clamp(0, len as isize - 1) as usize) * step_in + c] as f32 };
                let mut sum = 0f32;
                for k in -(r as isize)..=(r as isize) {
                    sum += at(k);
                }
                for i in 0..len {
                    // Uint8ClampedArray assignment rounds half to even; plain rounding is within a hair of it
                    dst[o + i * step_in + c] = (sum / win).round().clamp(0.0, 255.0) as u8;
                    sum += at(i as isize + r as isize + 1) - at(i as isize - r as isize);
                }
            }
            for i in 0..len {
                dst[o + i * step_in + 3] = 255;
            }
        }
    };
    for _ in 0..rounds {
        pass(px, &mut tmp, w, h, 4, w * 4);
        pass(&tmp, px, h, w, w * 4, 4);
    }
}

/// Bilinear sample of the source rectangle (sx, sy, sw, sh) of `src` (w×h) into `dw`×`dh`.
fn crop_scale(src: &[u8], w: usize, h: usize, sx: f32, sy: f32, sw: f32, sh: f32, dw: usize, dh: usize) -> Vec<u8> {
    let mut out = vec![0u8; dw * dh * 4];
    for y in 0..dh {
        let fy = (sy + (y as f32 + 0.5) * sh / dh as f32 - 0.5).clamp(0.0, (h - 1) as f32);
        let y0 = fy.floor() as usize;
        let y1 = (y0 + 1).min(h - 1);
        let ty = fy - y0 as f32;
        for x in 0..dw {
            let fx = (sx + (x as f32 + 0.5) * sw / dw as f32 - 0.5).clamp(0.0, (w - 1) as f32);
            let x0 = fx.floor() as usize;
            let x1 = (x0 + 1).min(w - 1);
            let tx = fx - x0 as f32;
            for c in 0..4 {
                let p = |xx: usize, yy: usize| src[(yy * w + xx) * 4 + c] as f32;
                let top = p(x0, y0) * (1.0 - tx) + p(x1, y0) * tx;
                let bot = p(x0, y1) * (1.0 - tx) + p(x1, y1) * tx;
                out[(y * dw + x) * 4 + c] = (top * (1.0 - ty) + bot * ty).round() as u8;
            }
        }
    }
    out
}

/// Linear gradient alpha/colour along x (0..1) through `stops` (position, value), padded at the ends.
fn ramp(stops: &[(f32, f32)], x: f32) -> f32 {
    if x <= stops[0].0 {
        return stops[0].1;
    }
    for wv in stops.windows(2) {
        let (a, b) = (wv[0], wv[1]);
        if x <= b.0 {
            let t = (x - a.0) / (b.0 - a.0).max(1e-6);
            return a.1 + (b.1 - a.1) * t;
        }
    }
    stops[stops.len() - 1].1
}

/// The field from the cover already drawn `w` px wide (192) and `h` tall (48–384). `classic`: the classic layout
/// (more saturation, softer ramp). Returns OUT_W×OUT_H RGBA.
pub fn soft_field(cover: &[u8], w: usize, h: usize, classic: bool, seed: u32) -> Vec<u8> {
    let mut px = cover.to_vec();
    // 1) box blur r14 ×2, then saturation around Rec.709 luma; the average colour is measured before it
    box_blur(&mut px, w, h, 14, 2);
    let sat = if classic { 1.4f32 } else { 1.12 };
    let (mut r, mut g, mut b) = (0f64, 0f64, 0f64);
    for p in px.chunks_exact_mut(4) {
        let (pr, pg, pb) = (p[0] as f32, p[1] as f32, p[2] as f32);
        let y = 0.2126 * pr + 0.7152 * pg + 0.0722 * pb;
        r += pr as f64;
        g += pg as f64;
        b += pb as f64;
        p[0] = (y + (pr - y) * sat).clamp(0.0, 255.0).round() as u8;
        p[1] = (y + (pg - y) * sat).clamp(0.0, 255.0).round() as u8;
        p[2] = (y + (pb - y) * sat).clamp(0.0, 255.0).round() as u8;
    }
    let n = (w * h).max(1) as f64;
    let avg = [(r / n) as f32, (g / n) as f32, (b / n) as f32];
    let lum = (0.2126 * avg[0] + 0.7152 * avg[1] + 0.0722 * avg[2]) / 255.0;

    // 2) cropped to the screen's shape (centre), like ContentScale.Crop
    let sc = (OUT_W as f32 / w as f32).max(OUT_H as f32 / h as f32);
    let (sw, sh) = (OUT_W as f32 / sc, OUT_H as f32 / sc);
    let mut out = crop_scale(&px, w, h, (w as f32 - sw) / 2.0, (h as f32 - sh) / 2.0, sw, sh, OUT_W, OUT_H);

    // 3) a wider blur at the final size melts the pixel steps
    box_blur(&mut out, OUT_W, OUT_H, 22, 2);

    // 4) Airplay's scrims: a faint tint of the cover's own colour toward the lyrics, then an eased black ramp —
    //    worked out in full precision and rounded once, with ±1.5 grain added last: rounded at each step, a dark
    //    field's ramps fell into a few flat values, and stretched over the screen those read as wide vertical bands.
    //    The grain fades out toward black, so a black cover's field stays pure black (no lit specks beside it).
    let f = if classic { 0.55f32 } else { 1.0 };
    let extra = (lum - 0.55).max(0.0) * 0.4;
    let black: Vec<(f32, f32)> = [(0.44f32, 0.0f32), (0.5, 0.012), (0.56, 0.05), (0.64, 0.12), (0.74, 0.19), (0.88, 0.24), (1.0, 0.26)]
        .iter()
        .map(|&(x, a)| (x, (a * f + extra * (x + 0.25).min(1.0)).min(0.7)))
        .collect();
    let mut s = seed | 1;
    for x in 0..OUT_W {
        let fx = x as f32 / OUT_W as f32;
        let ta = ramp(&[(0.4, 0.0), (1.0, 0.16)], fx);
        let tk = ramp(&[(0.4, 1.0), (1.0, 0.5)], fx);
        let ba = ramp(&black, fx);
        let tint = [avg[0] * tk, avg[1] * tk, avg[2] * tk];
        for y in 0..OUT_H {
            let i = (y * OUT_W + x) * 4;
            s ^= s << 13;
            s ^= s >> 17;
            s ^= s << 5;
            let r = (s as f32 / u32::MAX as f32) - 0.5;
            let mut v = [0f32; 3];
            for c in 0..3 {
                v[c] = (out[i + c] as f32 * (1.0 - ta) + tint[c] * ta) * (1.0 - ba);
            }
            let bright = v[0].max(v[1]).max(v[2]);
            let nz = r * 3.0 * ((bright - 1.0) / 12.0).clamp(0.0, 1.0);
            for c in 0..3 {
                out[i + c] = (v[c] + nz).round().clamp(0.0, 255.0) as u8;
            }
            out[i + 3] = 255;
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn blur_keeps_flat_colour_and_spreads_an_edge() {
        let (w, h) = (40, 10);
        let mut px: Vec<u8> = (0..w * h).flat_map(|i| if i % w < 20 { [200, 100, 50, 255] } else { [0, 0, 0, 255] }).collect();
        box_blur(&mut px, w, h, 3, 1);
        assert_eq!(&px[0..4], &[200, 100, 50, 255]); // far from the edge: unchanged
        let mid = px[(5 * w + 20) * 4];
        assert!(mid > 60 && mid < 140, "{mid}");
    }

    #[test]
    fn field_is_full_size_opaque_and_darker_on_the_right() {
        let (w, h) = (192, 192);
        let cover: Vec<u8> = (0..w * h).flat_map(|_| [180u8, 120, 90, 255]).collect();
        let f = soft_field(&cover, w, h, false, 7);
        assert_eq!(f.len(), OUT_W * OUT_H * 4);
        assert!(f.chunks_exact(4).all(|p| p[3] == 255));
        let at = |x: usize| f[(160 * OUT_W + x) * 4] as i32;
        assert!(at(10) > at(OUT_W - 5) + 20, "{} {}", at(10), at(OUT_W - 5));
    }
}
