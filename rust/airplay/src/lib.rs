//! libairplay.so — encore's AirPlay receiver.
//!
//! The protocol is shairplay-rust (LGPL-3.0-or-later; kept in this shared library of its own so it stays
//! replaceable). This crate adds what the app needs around it:
//! - the audio out through AAudio, straight from here (no trip through the Java VM per buffer), with a jitter
//!   buffer and "stuffing" — one frame left out or played twice now and then — so the TV's audio clock follows
//!   the sender's without the buffer slowly running empty or full (the way Shairport Sync keeps sync);
//! - the volume on the "dasl tapered" curve (AirPlay's -30…0 → 10 dB per doubling), as Shairport Sync does;
//! - events for the app (metadata, cover, progress, volume, flush, connection) through one Kotlin listener;
//! - remote control of the sender (DACP), and a check of whether the PTP ports (319/320) can be opened here.
//!
//! mDNS is left to the app (Android's NsdManager): the library's own announcement is switched off and the TXT
//! records it would have published are handed over instead.

use std::collections::VecDeque;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicU32, Ordering};
use std::sync::{Arc, Mutex};

use jni::objects::{GlobalRef, JByteArray, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlongArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::{JNIEnv, JavaVM};
use shairplay::{AirPlayMode, AudioFormat, AudioHandler, AudioSession, PairingStore, RaopServer, RemoteCommand, RemoteControl, TrackMetadata};

// ---------------------------------------------------------------------------------------------------------------
// Pairing keys kept on disk: an iPhone paired once (AirPlay 2) is recognised after a restart, not paired anew.

struct FilePairingStore {
    dir: std::path::PathBuf,
    keys: Mutex<std::collections::HashMap<String, [u8; 32]>>,
}

fn hex(b: &[u8]) -> String {
    b.iter().map(|x| format!("{x:02x}")).collect()
}

fn unhex32(s: &str) -> Option<[u8; 32]> {
    if s.len() != 64 {
        return None;
    }
    let mut o = [0u8; 32];
    for i in 0..32 {
        o[i] = u8::from_str_radix(&s[i * 2..i * 2 + 2], 16).ok()?;
    }
    Some(o)
}

impl FilePairingStore {
    fn new(dir: &str) -> Self {
        let dir = std::path::PathBuf::from(dir);
        let _ = std::fs::create_dir_all(&dir);
        let mut keys = std::collections::HashMap::new();
        if let Ok(t) = std::fs::read_to_string(dir.join("pairings.txt")) {
            for line in t.lines() {
                if let Some((id, k)) = line.split_once(' ') {
                    if let Some(k) = unhex32(k.trim()) {
                        keys.insert(id.to_string(), k);
                    }
                }
            }
        }
        FilePairingStore { dir, keys: Mutex::new(keys) }
    }
    fn save(&self, keys: &std::collections::HashMap<String, [u8; 32]>) {
        let t: String = keys.iter().map(|(id, k)| format!("{id} {}\n", hex(k))).collect();
        let tmp = self.dir.join("pairings.tmp");
        if std::fs::write(&tmp, t).is_ok() {
            let _ = std::fs::rename(tmp, self.dir.join("pairings.txt"));
        }
    }
}

impl PairingStore for FilePairingStore {
    fn get(&self, device_id: &str) -> Option<[u8; 32]> {
        self.keys.lock().ok()?.get(device_id).copied()
    }
    fn put(&self, device_id: &str, public_key: [u8; 32]) {
        if let Ok(mut k) = self.keys.lock() {
            k.insert(device_id.to_string(), public_key);
            self.save(&k);
        }
    }
    fn remove(&self, device_id: &str) {
        if let Ok(mut k) = self.keys.lock() {
            k.remove(device_id);
            self.save(&k);
        }
    }
    fn has_any_pairing(&self) -> bool {
        self.keys.lock().map(|k| !k.is_empty()).unwrap_or(false)
    }
    fn load_identity(&self) -> Option<[u8; 32]> {
        std::fs::read_to_string(self.dir.join("identity.txt")).ok().and_then(|t| unhex32(t.trim()))
    }
    fn save_identity(&self, seed: [u8; 32]) {
        let _ = std::fs::write(self.dir.join("identity.txt"), hex(&seed));
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Events to Kotlin

struct Listener {
    vm: JavaVM,
    obj: GlobalRef,
}

impl Listener {
    /// `onEvent(kind, a, b, c, n1, n2, n3)` on the listener; called from the library's threads (attached as daemons).
    fn event(&self, kind: &str, a: &str, b: &str, c: &str, n1: i64, n2: i64, n3: i64) {
        let _ = catch_unwind(AssertUnwindSafe(|| {
            let Ok(mut env) = self.vm.attach_current_thread_as_daemon() else { return };
            let (Ok(k), Ok(sa), Ok(sb), Ok(sc)) = (env.new_string(kind), env.new_string(a), env.new_string(b), env.new_string(c)) else {
                return;
            };
            let _ = env.call_method(
                self.obj.as_obj(),
                "onEvent",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;JJJ)V",
                &[JValue::Object(&k), JValue::Object(&sa), JValue::Object(&sb), JValue::Object(&sc), JValue::Long(n1), JValue::Long(n2), JValue::Long(n3)],
            );
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
            let _ = env.delete_local_ref(k);
            let _ = env.delete_local_ref(sa);
            let _ = env.delete_local_ref(sb);
            let _ = env.delete_local_ref(sc);
        }));
    }

    fn art(&self, bytes: &[u8]) {
        let _ = catch_unwind(AssertUnwindSafe(|| {
            let Ok(mut env) = self.vm.attach_current_thread_as_daemon() else { return };
            let Ok(arr) = env.byte_array_from_slice(bytes) else { return };
            let _ = env.call_method(self.obj.as_obj(), "onArt", "([B)V", &[JValue::Object(&arr)]);
            if env.exception_check().unwrap_or(false) {
                let _ = env.exception_clear();
            }
            let _ = env.delete_local_ref(arr);
        }));
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Audio out

/// What the output shares with the session feeding it.
struct Shared {
    ring: Mutex<VecDeque<f32>>,
    channels: AtomicU32,
    rate: AtomicU32,
    /// Linear gain × 1e6 (from the sender's volume).
    gain: AtomicU32,
    /// Playing (the jitter buffer had filled once since the last flush).
    started: AtomicBool,
    /// Frames handed to AAudio since the session began (what the sender's clock has been played up to).
    frames_out: AtomicI64,
    underruns: AtomicU32,
    stuffed: AtomicI64,
    /// Target fill of the jitter buffer, in frames.
    target: AtomicU32,
}

impl Shared {
    fn new() -> Self {
        Shared {
            ring: Mutex::new(VecDeque::with_capacity(44100 * 2 * 4)),
            channels: AtomicU32::new(2),
            rate: AtomicU32::new(44100),
            gain: AtomicU32::new(1_000_000),
            started: AtomicBool::new(false),
            frames_out: AtomicI64::new(0),
            underruns: AtomicU32::new(0),
            stuffed: AtomicI64::new(0),
            target: AtomicU32::new(44100 * 35 / 100),
        }
    }
}

#[cfg(target_os = "android")]
mod out {
    use super::*;
    use ndk::audio::{AudioCallbackResult, AudioFormat as AFormat, AudioPerformanceMode, AudioSharingMode, AudioStream, AudioStreamBuilder, AudioUsage, Clockid};

    pub struct Out {
        pub stream: AudioStream,
    }
    // SAFETY: an AAudio stream handle may be used from any thread (start/stop/timestamp are thread-safe in AAudio);
    // the Rust wrapper only lacks the marker because it holds a raw pointer.
    unsafe impl Send for Out {}

    pub fn open(sh: Arc<Shared>, rate: u32, channels: u32) -> Result<Out, String> {
        let cb_sh = sh.clone();
        let mut since_stuff: u32 = 0;
        let stream = AudioStreamBuilder::new()
            .map_err(|e| format!("{e:?}"))?
            .format(AFormat::PCM_Float)
            .channel_count(channels as i32)
            .sample_rate(rate as i32)
            .sharing_mode(AudioSharingMode::Shared)
            .performance_mode(AudioPerformanceMode::None)
            .usage(AudioUsage::Media)
            .data_callback(Box::new(move |_s: &AudioStream, data: *mut std::ffi::c_void, frames: i32| {
                let ch = cb_sh.channels.load(Ordering::Relaxed).max(1) as usize;
                let n = frames.max(0) as usize * ch;
                // SAFETY: AAudio hands a buffer of `frames` frames of `channels` f32 samples.
                let buf = unsafe { std::slice::from_raw_parts_mut(data as *mut f32, n) };
                let gain = cb_sh.gain.load(Ordering::Relaxed) as f32 / 1e6;
                let mut ring = match cb_sh.ring.lock() {
                    Ok(r) => r,
                    Err(_) => {
                        buf.fill(0.0);
                        return AudioCallbackResult::Continue;
                    }
                };
                let target = cb_sh.target.load(Ordering::Relaxed) as usize * ch;
                if !cb_sh.started.load(Ordering::Relaxed) {
                    if ring.len() >= target {
                        cb_sh.started.store(true, Ordering::Relaxed);
                    } else {
                        buf.fill(0.0);
                        return AudioCallbackResult::Continue;
                    }
                }
                // Stuffing: at most one frame every 4 callbacks, only when the buffer is off its target by more than
                // 20 ms either way — too full: one frame is left out; too empty: one is played twice.
                since_stuff += 1;
                let tol = (cb_sh.rate.load(Ordering::Relaxed) as usize / 50) * ch;
                if since_stuff >= 4 && ring.len() > target + tol && ring.len() >= ch {
                    for _ in 0..ch {
                        ring.pop_front();
                    }
                    cb_sh.stuffed.fetch_sub(1, Ordering::Relaxed);
                    since_stuff = 0;
                }
                let mut i = 0;
                if since_stuff >= 4 && ring.len() + tol < target && ring.len() >= ch && n >= ch {
                    for c in 0..ch {
                        buf[c] = ring.get(c).copied().unwrap_or(0.0) * gain;
                    }
                    i = ch;
                    cb_sh.stuffed.fetch_add(1, Ordering::Relaxed);
                    since_stuff = 0;
                }
                let mut short = false;
                while i < n {
                    match ring.pop_front() {
                        Some(v) => buf[i] = v * gain,
                        None => {
                            buf[i] = 0.0;
                            short = true;
                        }
                    }
                    i += 1;
                }
                if short {
                    cb_sh.underruns.fetch_add(1, Ordering::Relaxed);
                    cb_sh.started.store(false, Ordering::Relaxed); // fill up again before going on
                }
                cb_sh.frames_out.fetch_add(frames as i64, Ordering::Relaxed);
                AudioCallbackResult::Continue
            }))
            .open_stream()
            .map_err(|e| format!("{e:?}"))?;
        stream.request_start().map_err(|e| format!("{e:?}"))?;
        Ok(Out { stream })
    }

    impl Out {
        /// (frame position, its time in ns, CLOCK_MONOTONIC) of the frame now leaving the speaker.
        pub fn presented(&self) -> Option<(i64, i64)> {
            self.stream.timestamp(Clockid::Monotonic).ok().map(|t| (t.frame_position, t.time_nanoseconds))
        }
        pub fn written(&self) -> i64 {
            self.stream.frames_read()
        }
    }

    impl Drop for Out {
        fn drop(&mut self) {
            let _ = self.stream.request_stop();
        }
    }
}

#[cfg(not(target_os = "android"))]
mod out {
    use super::*;
    pub struct Out;
    pub fn open(_sh: Arc<Shared>, _rate: u32, _channels: u32) -> Result<Out, String> {
        Err("AAudio only on Android".into())
    }
    impl Out {
        pub fn presented(&self) -> Option<(i64, i64)> {
            None
        }
        pub fn written(&self) -> i64 {
            0
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// The receiver

struct Receiver {
    rt: tokio::runtime::Runtime,
    server: RaopServer,
}

struct Global {
    listener: Option<Arc<Listener>>,
    shared: Arc<Shared>,
    out: Option<out::Out>,
    remote: Option<Arc<dyn RemoteControl>>,
}

static RECEIVER: Mutex<Option<Receiver>> = Mutex::new(None);
static GLOBAL: Mutex<Option<Global>> = Mutex::new(None);

fn with_global<T>(f: impl FnOnce(&mut Global) -> T) -> Option<T> {
    GLOBAL.lock().ok().and_then(|mut g| g.as_mut().map(f))
}

fn listener() -> Option<Arc<Listener>> {
    with_global(|g| g.listener.clone()).flatten()
}

/// AirPlay volume (-30…0 dB, -144 = mute) → linear gain on the "dasl tapered" curve: 10 dB per doubling of the
/// slider's position, so the control feels even across its range.
fn gain_of(airplay_db: f32) -> f32 {
    if airplay_db <= -30.0 {
        return 0.0;
    }
    let pos = ((airplay_db + 30.0) / 30.0).clamp(0.0, 1.0);
    if pos <= 0.0 {
        return 0.0;
    }
    let db = (10.0 * pos.log2()).max(-60.0);
    10f32.powf(db / 20.0)
}

struct Handler;

impl AudioHandler for Handler {
    fn audio_init(&self, format: AudioFormat) -> Box<dyn AudioSession> {
        let rate = format.sample_rate.max(8000);
        let ch = format.channels.max(1) as u32;
        let opened = with_global(|g| {
            let sh = g.shared.clone();
            sh.channels.store(ch, Ordering::Relaxed);
            sh.rate.store(rate, Ordering::Relaxed);
            sh.target.store(rate * 35 / 100, Ordering::Relaxed);
            sh.started.store(false, Ordering::Relaxed);
            sh.frames_out.store(0, Ordering::Relaxed);
            if let Ok(mut r) = sh.ring.lock() {
                r.clear();
            }
            g.out = None;
            match out::open(sh.clone(), rate, ch) {
                Ok(o) => {
                    g.out = Some(o);
                    Ok(())
                }
                Err(e) => Err(e),
            }
        });
        if let Some(l) = listener() {
            match opened {
                Some(Err(e)) => l.event("error", &format!("salida de audio: {e}"), "", "", 0, 0, 0),
                _ => l.event("session", "", "", "", rate as i64, ch as i64, 0),
            }
        }
        let shared = with_global(|g| g.shared.clone()).unwrap_or_else(|| Arc::new(Shared::new()));
        Box::new(Session { shared })
    }

    fn on_volume(&self, volume: f32) {
        let g = gain_of(volume);
        with_global(|gl| gl.shared.gain.store((g * 1e6) as u32, Ordering::Relaxed));
        if let Some(l) = listener() {
            l.event("volume", "", "", "", (volume * 100.0) as i64, (g * 1000.0) as i64, 0);
        }
    }

    fn on_metadata(&self, m: &TrackMetadata) {
        if let Some(l) = listener() {
            l.event(
                "meta",
                m.title.as_deref().unwrap_or(""),
                m.artist.as_deref().unwrap_or(""),
                m.album.as_deref().unwrap_or(""),
                m.duration_ms.unwrap_or(0) as i64,
                m.track_number.unwrap_or(0) as i64,
                m.disc_number.unwrap_or(0) as i64,
            );
        }
    }

    fn on_coverart(&self, coverart: &[u8]) {
        if let Some(l) = listener() {
            l.art(coverart);
        }
    }

    fn on_progress(&self, start: u32, current: u32, end: u32) {
        // The frames played when the progress arrived, so the app can count on from there with the audio clock.
        let played = with_global(|g| g.shared.frames_out.load(Ordering::Relaxed)).unwrap_or(0);
        if let Some(l) = listener() {
            l.event("progress", "", "", &played.to_string(), start as i64, current as i64, end as i64);
        }
    }

    fn on_remote_control(&self, remote: Arc<dyn RemoteControl>) {
        let n = remote.available_commands().len();
        with_global(|g| g.remote = Some(remote));
        if let Some(l) = listener() {
            l.event("remote", "", "", "", n as i64, 0, 0);
        }
    }

    fn on_client_connected(&self, addr: &str) {
        if let Some(l) = listener() {
            l.event("connected", addr, "", "", 0, 0, 0);
        }
    }

    fn on_client_disconnected(&self, addr: &str) {
        with_global(|g| {
            g.out = None;
            g.remote = None;
            if let Ok(mut r) = g.shared.ring.lock() {
                r.clear();
            }
        });
        if let Some(l) = listener() {
            l.event("disconnected", addr, "", "", 0, 0, 0);
        }
    }

    fn on_error(&self, error: &shairplay::ShairplayError) {
        if let Some(l) = listener() {
            l.event("error", &error.to_string(), "", "", 0, 0, 0);
        }
    }
}

struct Session {
    shared: Arc<Shared>,
}

impl AudioSession for Session {
    fn audio_process(&mut self, samples: &[f32]) {
        if let Ok(mut r) = self.shared.ring.lock() {
            // Never more than 4 s queued (a sender running far ahead, or the output stalled): the oldest goes.
            let cap = self.shared.rate.load(Ordering::Relaxed) as usize * self.shared.channels.load(Ordering::Relaxed) as usize * 4;
            r.extend(samples.iter().copied());
            while r.len() > cap {
                r.pop_front();
            }
        }
    }

    fn audio_flush(&mut self) {
        // Pause, seek or a new track: what is queued goes at once (no stale audio after the sender pauses).
        if let Ok(mut r) = self.shared.ring.lock() {
            r.clear();
        }
        self.shared.started.store(false, Ordering::Relaxed);
        if let Some(l) = listener() {
            l.event("flush", "", "", "", 0, 0, 0);
        }
    }
}

/// `mode` 1 = AirPlay 1 (classic, lossless ALAC), 2 = AirPlay 2 (buffered; its PTP clock only "heard" when the
/// ports can be opened — without them the sender waits a little longer before it starts, then plays).
fn start_receiver(name: &str, hwaddr: Vec<u8>, port: u16, mode: i32, store_dir: &str) -> Result<String, String> {
    stop_receiver();
    // The library's own mDNS is skipped when CI is set: the app announces the service with NsdManager.
    std::env::set_var("CI", "1");
    let rt = tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .thread_name("airplay")
        .enable_all()
        .build()
        .map_err(|e| e.to_string())?;
    let mut server = RaopServer::builder()
        .name(name)
        .hwaddr(hwaddr)
        .port(port)
        .max_clients(4)
        .mode(if mode == 2 { AirPlayMode::AirPlay2 } else { AirPlayMode::AirPlay1 })
        .pairing_store(Arc::new(FilePairingStore::new(store_dir)))
        .build(Arc::new(Handler))
        .map_err(|e| e.to_string())?;
    rt.block_on(server.start()).map_err(|e| e.to_string())?;
    let info = server.service_info();
    let json = service_json(&info);
    if let Ok(mut r) = RECEIVER.lock() {
        *r = Some(Receiver { rt, server });
    }
    Ok(json)
}

fn stop_receiver() {
    let taken = RECEIVER.lock().ok().and_then(|mut r| r.take());
    if let Some(mut r) = taken {
        r.rt.block_on(r.server.stop());
        r.rt.shutdown_timeout(std::time::Duration::from_millis(500));
    }
    with_global(|g| {
        g.out = None;
        g.remote = None;
    });
}

fn esc(s: &str) -> String {
    let mut o = String::with_capacity(s.len() + 2);
    for c in s.chars() {
        match c {
            '"' => o.push_str("\\\""),
            '\\' => o.push_str("\\\\"),
            c if (c as u32) < 0x20 => o.push_str(&format!("\\u{:04x}", c as u32)),
            c => o.push(c),
        }
    }
    o
}

fn txt_json(txt: &[(String, String)]) -> String {
    let parts: Vec<String> = txt.iter().map(|(k, v)| format!("\"{}\":\"{}\"", esc(k), esc(v))).collect();
    format!("{{{}}}", parts.join(","))
}

fn service_json(info: &shairplay::AirPlayServiceInfo) -> String {
    format!(
        "{{\"raopName\":\"{}\",\"airplayName\":\"{}\",\"port\":{},\"raopTxt\":{},\"airplayTxt\":{}}}",
        esc(&info.raop_name),
        esc(&info.airplay_name),
        info.port,
        txt_json(&info.raop_txt),
        txt_json(&info.airplay_txt)
    )
}

/// Whether this process may open the PTP ports AirPlay 2's synchronised audio uses (319/320, below 1024).
fn probe_ports() -> String {
    let mut res = Vec::new();
    for p in [319u16, 320] {
        let r = match std::net::UdpSocket::bind(("0.0.0.0", p)) {
            Ok(_) => "sí".to_string(),
            Err(e) => format!("no ({})", e.kind()),
        };
        res.push(format!("{p}: {r}"));
    }
    res.join(" · ")
}

// ---------------------------------------------------------------------------------------------------------------
// JNI: com.megarohas.amtv.airplay.AirPlayNative

fn guard<T>(fallback: T, f: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(f)).ok().flatten().unwrap_or(fallback)
}

/// Starts the receiver (an earlier one is stopped). Answers the service's mDNS data as JSON, or "error: …".
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_airplay_AirPlayNative_start<'l>(
    mut env: JNIEnv<'l>,
    _c: JClass<'l>,
    name: JString<'l>,
    hwaddr: JByteArray<'l>,
    port: jint,
    mode: jint,
    store_dir: JString<'l>,
    listener_obj: JObject<'l>,
) -> jstring {
    let r = guard(String::from("error: no arrancó"), || {
        let name: String = env.get_string(&name).ok()?.into();
        let hw = env.convert_byte_array(&hwaddr).ok()?;
        let dir: String = env.get_string(&store_dir).ok()?.into();
        let vm = env.get_java_vm().ok()?;
        let obj = env.new_global_ref(&listener_obj).ok()?;
        if let Ok(mut g) = GLOBAL.lock() {
            let shared = g.as_ref().map(|x| x.shared.clone()).unwrap_or_else(|| Arc::new(Shared::new()));
            *g = Some(Global { listener: Some(Arc::new(Listener { vm, obj })), shared, out: None, remote: None });
        }
        Some(match start_receiver(&name, hw, port.clamp(1024, 65535) as u16, mode, &dir) {
            Ok(j) => j,
            Err(e) => format!("error: {e}"),
        })
    });
    env.new_string(r).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_airplay_AirPlayNative_stop<'l>(_env: JNIEnv<'l>, _c: JClass<'l>) {
    guard((), || {
        stop_receiver();
        Some(())
    });
}

/// Remote control of the sender: 0 play, 1 pause, 2 next, 3 previous, 4 stop. False when there is no remote.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_airplay_AirPlayNative_command<'l>(_env: JNIEnv<'l>, _c: JClass<'l>, cmd: jint) -> jboolean {
    let ok = guard(false, || {
        let remote = with_global(|g| g.remote.clone()).flatten()?;
        let c = match cmd {
            0 => RemoteCommand::Play,
            1 => RemoteCommand::Pause,
            2 => RemoteCommand::NextTrack,
            3 => RemoteCommand::PreviousTrack,
            _ => RemoteCommand::Stop,
        };
        Some(remote.send_command(c).is_ok())
    });
    if ok {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

/// The audio clock: [frames handed out, presented frame position, its time (ns, monotonic), frames queued,
/// underruns, frames stuffed (+ doubled / − dropped), rate, playing (1/0)].
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_airplay_AirPlayNative_clock<'l>(env: JNIEnv<'l>, _c: JClass<'l>) -> jlongArray {
    let v = guard(vec![0i64; 8], || {
        with_global(|g| {
            let sh = &g.shared;
            let ch = sh.channels.load(Ordering::Relaxed).max(1) as i64;
            let queued = sh.ring.lock().map(|r| r.len() as i64 / ch).unwrap_or(0);
            let (pos, t) = g.out.as_ref().and_then(|o| o.presented()).unwrap_or((0, 0));
            let _ = g.out.as_ref().map(|o| o.written());
            vec![
                sh.frames_out.load(Ordering::Relaxed),
                pos,
                t,
                queued,
                sh.underruns.load(Ordering::Relaxed) as i64,
                sh.stuffed.load(Ordering::Relaxed),
                sh.rate.load(Ordering::Relaxed) as i64,
                if sh.started.load(Ordering::Relaxed) { 1 } else { 0 },
            ]
        })
    });
    match env.new_long_array(v.len() as i32) {
        Ok(arr) => {
            let _ = env.set_long_array_region(&arr, 0, &v);
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

/// "319: sí · 320: no (PermissionDenied)" — whether AirPlay 2's PTP ports can be opened by this app.
#[no_mangle]
pub extern "system" fn Java_com_megarohas_amtv_airplay_AirPlayNative_probePorts<'l>(env: JNIEnv<'l>, _c: JClass<'l>) -> jstring {
    let s = guard(String::from("?"), || Some(probe_ports()));
    env.new_string(s).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn volume_curve() {
        assert_eq!(gain_of(-144.0), 0.0);
        assert!((gain_of(0.0) - 1.0).abs() < 1e-6);
        // -15 → half the slider → -10 dB
        assert!((20.0 * gain_of(-15.0).log10() + 10.0).abs() < 0.01);
    }
}
