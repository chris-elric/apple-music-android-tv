//! JNI entry points for `com.megarohas.amtv.Core` (Kotlin `object Core`, `@JvmStatic external fun`).
//! Every call is wrapped so that a panic or a JNI error answers "nothing" (null, 0, false or an empty string)
//! instead of taking the app down; the Kotlin side treats that as "could not do it".

use std::panic::{catch_unwind, AssertUnwindSafe};

use encore_core::{cenc, clip, field, hls, logo};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jfloat, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

fn guard<T>(fallback: T, f: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(f)).ok().flatten().unwrap_or(fallback)
}

fn bytes(env: &JNIEnv, a: &JByteArray) -> Option<Vec<u8>> {
    if a.is_null() {
        return None;
    }
    env.convert_byte_array(a).ok()
}

fn kid16(v: &[u8]) -> Option<cenc::Kid> {
    v.get(..16).map(|s| {
        let mut k = [0u8; 16];
        k.copy_from_slice(s);
        k
    })
}

fn write_back(env: &JNIEnv, a: &JByteArray, data: &[u8]) -> Option<()> {
    // SAFETY: u8 and i8 have the same size and alignment.
    let signed = unsafe { std::slice::from_raw_parts(data.as_ptr() as *const i8, data.len()) };
    env.set_byte_array_region(a, 0, signed).ok()
}

fn new_bytes(env: &JNIEnv, data: &[u8]) -> Option<jbyteArray> {
    env.byte_array_from_slice(data).ok().map(|a| a.into_raw())
}

fn string(env: &mut JNIEnv, s: &JString) -> Option<String> {
    if s.is_null() {
        return None;
    }
    env.get_string(s).ok().map(|j| j.into())
}

fn new_string(env: &mut JNIEnv, s: &str) -> Option<jstring> {
    env.new_string(s).ok().map(|j| j.into_raw())
}

/// Rewrites every `tenc` key ID of a segment in place (FixAtmosKeyId). `keyMap` is n×16 bytes, `mapped` 16 bytes
/// or null. Answers a short log ("" when the segment had no tenc box).
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_fixTenc<'l>(
    mut env: JNIEnv<'l>,
    _c: JClass<'l>,
    data: JByteArray<'l>,
    key_map: JByteArray<'l>,
    mapped: JByteArray<'l>,
    default: JByteArray<'l>,
) -> jstring {
    let none = std::ptr::null_mut();
    guard(none, || {
        let mut d = bytes(&env, &data)?;
        let map: Vec<cenc::Kid> = bytes(&env, &key_map)?.chunks_exact(16).filter_map(kid16).collect();
        let mapped = bytes(&env, &mapped).as_deref().and_then(kid16);
        let def = kid16(&bytes(&env, &default)?)?;
        let changes = cenc::fix_tenc(&mut d, &map, mapped.as_ref(), &def);
        if !changes.is_empty() {
            write_back(&env, &data, &d)?;
        }
        let log = changes
            .iter()
            .map(|c| format!("#{}/{} {}->{}", c.index, changes.len(), &cenc::hex(&c.before)[..12], &cenc::hex(&c.after)[..12]))
            .collect::<Vec<_>>()
            .join(" ");
        let log = if changes.is_empty() { log } else { format!("{log}{}", if mapped.is_some() { " (mapped)" } else { " (seq)" }) };
        new_string(&mut env, &log)
    })
}

/// All-zero `tenc` key IDs of an init segment get [kid], in place. Answers how many were fixed.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_patchZeroTenc<'l>(
    env: JNIEnv<'l>,
    _c: JClass<'l>,
    data: JByteArray<'l>,
    kid: JByteArray<'l>,
) -> jint {
    guard(0, || {
        let mut d = bytes(&env, &data)?;
        let k = kid16(&bytes(&env, &kid)?)?;
        let n = cenc::patch_zero_tenc(&mut d, &k);
        if n > 0 {
            write_back(&env, &data, &d)?;
        }
        Some(n as jint)
    })
}

/// Every key ID of a PSSH (box, bare data or bare key ID), n×16 bytes.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_kidsFromPssh<'l>(env: JNIEnv<'l>, _c: JClass<'l>, raw: JByteArray<'l>) -> jbyteArray {
    guard(std::ptr::null_mut(), || {
        let flat: Vec<u8> = cenc::kids_from_pssh(&bytes(&env, &raw)?).concat();
        new_bytes(&env, &flat)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_widevinePssh<'l>(env: JNIEnv<'l>, _c: JClass<'l>, kid: JByteArray<'l>) -> jbyteArray {
    guard(std::ptr::null_mut(), || new_bytes(&env, &cenc::widevine_pssh(&bytes(&env, &kid)?)))
}

#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_challengeMatches<'l>(
    env: JNIEnv<'l>,
    _c: JClass<'l>,
    challenge: JByteArray<'l>,
    key: JByteArray<'l>,
) -> jboolean {
    guard(JNI_FALSE, || {
        let yes = cenc::challenge_matches(&bytes(&env, &challenge)?, &bytes(&env, &key)?);
        Some(if yes { JNI_TRUE } else { JNI_FALSE })
    })
}

/// Apple's playlist made readable for Media3. Answers "<kept> <dropped>\n<playlist>".
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_rewritePlaylist<'l>(
    mut env: JNIEnv<'l>,
    _c: JClass<'l>,
    text: JString<'l>,
    filter_avc: jboolean,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let t = string(&mut env, &text)?;
        let r = hls::rewrite_playlist(&t, filter_avc != JNI_FALSE);
        new_string(&mut env, &format!("{} {}\n{}", r.kept, r.dropped, r.text))
    })
}

/// The animated cover's rung: "<size>\t<uri>\t<sizes, comma-separated>", or "" when there is no H.264 one.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_clipPick<'l>(
    mut env: JNIEnv<'l>,
    _c: JClass<'l>,
    master: JString<'l>,
    base: JString<'l>,
    need: jint,
    forced: jboolean,
    cap: jint,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let m = string(&mut env, &master)?;
        let b = string(&mut env, &base)?;
        let out = match clip::pick(&m, &b, need.max(0) as u32, forced != JNI_FALSE, cap.max(0) as u32) {
            Some(p) => format!(
                "{}\t{}\t{}",
                p.variant.size(),
                p.variant.uri,
                p.sizes.iter().map(u32::to_string).collect::<Vec<_>>().join(",")
            ),
            None => String::new(),
        };
        new_string(&mut env, &out)
    })
}

/// The requests that rebuild a clip: one per line, "<url>\t<start>\t<end>" (-1 -1 for the whole file), or
/// "!encrypted" / "!noinit".
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_clipPlan<'l>(
    mut env: JNIEnv<'l>,
    _c: JClass<'l>,
    media: JString<'l>,
    url: JString<'l>,
) -> jstring {
    guard(std::ptr::null_mut(), || {
        let m = string(&mut env, &media)?;
        let u = string(&mut env, &url)?;
        let out = match clip::plan(&m, &u) {
            Ok(reqs) => reqs
                .iter()
                .map(|r| match r.range {
                    Some((s, e)) => format!("{}\t{s}\t{e}", r.url),
                    None => format!("{}\t-1\t-1", r.url),
                })
                .collect::<Vec<_>>()
                .join("\n"),
            Err(clip::PlanError::Encrypted) => "!encrypted".into(),
            Err(clip::PlanError::NoInitPart) => "!noinit".into(),
        };
        new_string(&mut env, &out)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_logoClearRatio<'l>(env: JNIEnv<'l>, _c: JClass<'l>, rgba: JByteArray<'l>) -> jfloat {
    guard(-1.0, || Some(logo::clear_ratio(&bytes(&env, &rgba)?)))
}

/// The background taken out of a flattened logo. Answers [0, w(4 BE), h(4 BE), premultiplied RGBA…], [1] when
/// nothing would be left, [2] when it looks like a photo; null on failure.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_logoUnflatten<'l>(
    env: JNIEnv<'l>,
    _c: JClass<'l>,
    rgba: JByteArray<'l>,
    w: jint,
    h: jint,
) -> jbyteArray {
    guard(std::ptr::null_mut(), || {
        if w <= 0 || h <= 0 {
            return None;
        }
        let px = bytes(&env, &rgba)?;
        let out = match logo::unflatten(&px, w as u32, h as u32) {
            logo::Unflatten::Logo { w, h, rgba } => {
                let mut o = Vec::with_capacity(9 + rgba.len());
                o.push(0);
                o.extend_from_slice(&w.to_be_bytes());
                o.extend_from_slice(&h.to_be_bytes());
                o.extend_from_slice(&rgba);
                o
            }
            logo::Unflatten::Empty => vec![1],
            logo::Unflatten::Photo => vec![2],
        };
        new_bytes(&env, &out)
    })
}

/// So the Kotlin side can tell the library loaded and which build it is.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_version<'l>(mut env: JNIEnv<'l>, _c: JClass<'l>) -> jstring {
    guard(std::ptr::null_mut(), || new_string(&mut env, concat!("encore-core ", env!("CARGO_PKG_VERSION"))))
}

/// Now Playing's colour field from the cover drawn [w]×[h] (192 wide): 576×324 RGBA (tv_player.js softOf).
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_softField<'l>(
    env: JNIEnv<'l>,
    _c: JClass<'l>,
    rgba: JByteArray<'l>,
    w: jint,
    h: jint,
    classic: jboolean,
    seed: jint,
) -> jbyteArray {
    guard(std::ptr::null_mut(), || {
        if w <= 0 || h <= 0 {
            return None;
        }
        let px = bytes(&env, &rgba)?;
        if px.len() < (w * h * 4) as usize {
            return None;
        }
        let out = field::soft_field(&px, w as usize, h as usize, classic != JNI_FALSE, seed as u32);
        new_bytes(&env, &out)
    })
}


// ---- Bitmaps read and written in place (libjnigraphics): no copies through Java arrays.

#[repr(C)]
struct AndroidBitmapInfo {
    width: u32,
    height: u32,
    stride: u32,
    format: i32,
    flags: u32,
}

const ANDROID_BITMAP_FORMAT_RGBA_8888: i32 = 1;

#[link(name = "jnigraphics")]
extern "C" {
    fn AndroidBitmap_getInfo(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject, info: *mut AndroidBitmapInfo) -> i32;
    fn AndroidBitmap_lockPixels(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject, addr: *mut *mut std::ffi::c_void) -> i32;
    fn AndroidBitmap_unlockPixels(env: *mut jni::sys::JNIEnv, bitmap: jni::sys::jobject) -> i32;
}

/// A locked RGBA_8888 bitmap: its pixels as rows of `stride` bytes; unlocked when dropped.
struct Locked {
    env: *mut jni::sys::JNIEnv,
    bmp: jni::sys::jobject,
    ptr: *mut u8,
    info: AndroidBitmapInfo,
}

impl Locked {
    fn new(env: &JNIEnv, bmp: &jni::objects::JObject) -> Option<Locked> {
        let raw = env.get_raw();
        let obj = bmp.as_raw();
        if obj.is_null() {
            return None;
        }
        let mut info = AndroidBitmapInfo { width: 0, height: 0, stride: 0, format: 0, flags: 0 };
        // SAFETY: a live JNIEnv and a Bitmap reference from the caller; the pointer is used only while locked.
        unsafe {
            if AndroidBitmap_getInfo(raw, obj, &mut info) != 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 {
                return None;
            }
            let mut p: *mut std::ffi::c_void = std::ptr::null_mut();
            if AndroidBitmap_lockPixels(raw, obj, &mut p) != 0 || p.is_null() {
                return None;
            }
            Some(Locked { env: raw, bmp: obj, ptr: p as *mut u8, info })
        }
    }

    /// The pixels as one tight RGBA run (copied only if the rows are padded).
    fn tight(&self) -> std::borrow::Cow<'_, [u8]> {
        let w = self.info.width as usize * 4;
        let h = self.info.height as usize;
        let s = self.info.stride as usize;
        // SAFETY: the locked buffer holds `stride * height` bytes.
        let all = unsafe { std::slice::from_raw_parts(self.ptr, s * h) };
        if s == w {
            std::borrow::Cow::Borrowed(all)
        } else {
            let mut v = Vec::with_capacity(w * h);
            for y in 0..h {
                v.extend_from_slice(&all[y * s..y * s + w]);
            }
            std::borrow::Cow::Owned(v)
        }
    }

    fn write(&mut self, data: &[u8]) -> bool {
        let w = self.info.width as usize * 4;
        let h = self.info.height as usize;
        let s = self.info.stride as usize;
        if data.len() < w * h {
            return false;
        }
        // SAFETY: as above, written only within the locked buffer.
        let all = unsafe { std::slice::from_raw_parts_mut(self.ptr, s * h) };
        for y in 0..h {
            all[y * s..y * s + w].copy_from_slice(&data[y * w..y * w + w]);
        }
        true
    }
}

impl Drop for Locked {
    fn drop(&mut self) {
        // SAFETY: locked in new() with the same env and bitmap.
        unsafe {
            AndroidBitmap_unlockPixels(self.env, self.bmp);
        }
    }
}

/// [softField] straight from and into bitmaps: `src` the cover drawn 192 wide (RGBA_8888), `dst` 576×324.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_Core_softFieldInto<'l>(
    env: JNIEnv<'l>,
    _c: JClass<'l>,
    src: jni::objects::JObject<'l>,
    dst: jni::objects::JObject<'l>,
    classic: jboolean,
    seed: jint,
) -> jboolean {
    guard(JNI_FALSE, || {
        let out = {
            let s = Locked::new(&env, &src)?;
            let (w, h) = (s.info.width as usize, s.info.height as usize);
            if w == 0 || h == 0 {
                return None;
            }
            let px = s.tight();
            field::soft_field(&px, w, h, classic != JNI_FALSE, seed as u32)
        };
        let mut d = Locked::new(&env, &dst)?;
        if d.info.width != 576 || d.info.height != 324 {
            return None;
        }
        Some(if d.write(&out) { JNI_TRUE } else { JNI_FALSE })
    })
}
