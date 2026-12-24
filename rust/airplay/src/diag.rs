//! What the AirPlay libraries say about the network — connections, requests, pairing, errors — handed to the app
//! (its "Diagnóstico de AirPlay"), so a sender that sees the TV but can't use it shows where it stops.
//!
//! shairplay speaks through `tracing`, openairplay2 through `log`: both are caught here. Only the protocol's own
//! modules at debug level (connections and each request), everything else from info up.

use std::fmt::Write as _;
use std::sync::atomic::{AtomicU64, AtomicUsize, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

/// Lines sent in the current second, to keep a flood (one per audio packet) out of the app.
static SECOND: AtomicU64 = AtomicU64::new(0);
static SENT: AtomicUsize = AtomicUsize::new(0);
const PER_SECOND: usize = 150;

fn wanted(level_rank: u8, target: &str) -> bool {
    // 1 error · 2 warn · 3 info · 4 debug · 5 trace
    let ours = target.starts_with("shairplay::net::server")
        || target.starts_with("shairplay::raop::handlers")
        || target.starts_with("shairplay::raop::connection")
        || target.starts_with("shairplay::crypto::pairing")
        || target.starts_with("openairplay2");
    level_rank <= 3 || (ours && level_rank == 4)
}

fn send(level: &str, target: &str, msg: &str) {
    let now = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    if SECOND.swap(now, Ordering::Relaxed) != now {
        SENT.store(0, Ordering::Relaxed);
    }
    if SENT.fetch_add(1, Ordering::Relaxed) >= PER_SECOND {
        return;
    }
    let short = target.rsplit("::").next().unwrap_or(target);
    if let Some(l) = crate::listener() {
        l.event("trace", level, short, &msg.chars().take(300).collect::<String>(), 0, 0, 0);
    }
}

// --- log (openairplay2) -------------------------------------------------------------------------------------------

struct Logs;

impl log::Log for Logs {
    fn enabled(&self, m: &log::Metadata) -> bool {
        wanted(m.level() as u8, m.target())
    }
    fn log(&self, r: &log::Record) {
        if self.enabled(r.metadata()) {
            send(r.level().as_str(), r.target(), &r.args().to_string());
        }
    }
    fn flush(&self) {}
}

// --- tracing (shairplay) ------------------------------------------------------------------------------------------

struct Traces;

struct Fields(String);

impl tracing::field::Visit for Fields {
    fn record_debug(&mut self, f: &tracing::field::Field, v: &dyn std::fmt::Debug) {
        if f.name() == "message" {
            let _ = write!(self.0, "{v:?} ");
        } else {
            let _ = write!(self.0, "{}={v:?} ", f.name());
        }
    }
    fn record_str(&mut self, f: &tracing::field::Field, v: &str) {
        if f.name() == "message" {
            let _ = write!(self.0, "{v} ");
        } else {
            let _ = write!(self.0, "{}={v} ", f.name());
        }
    }
}

fn rank(l: &tracing::Level) -> u8 {
    match *l {
        tracing::Level::ERROR => 1,
        tracing::Level::WARN => 2,
        tracing::Level::INFO => 3,
        tracing::Level::DEBUG => 4,
        _ => 5,
    }
}

impl tracing::Subscriber for Traces {
    fn enabled(&self, m: &tracing::Metadata<'_>) -> bool {
        wanted(rank(m.level()), m.target())
    }
    fn new_span(&self, _: &tracing::span::Attributes<'_>) -> tracing::span::Id {
        tracing::span::Id::from_u64(1)
    }
    fn record(&self, _: &tracing::span::Id, _: &tracing::span::Record<'_>) {}
    fn record_follows_from(&self, _: &tracing::span::Id, _: &tracing::span::Id) {}
    fn event(&self, e: &tracing::Event<'_>) {
        let mut f = Fields(String::new());
        e.record(&mut f);
        let m = e.metadata();
        send(m.level().as_str(), m.target(), f.0.trim_end());
    }
    fn enter(&self, _: &tracing::span::Id) {}
    fn exit(&self, _: &tracing::span::Id) {}
}

/// Installed once, before the first receiver starts.
pub fn install() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| {
        static LOGS: Logs = Logs;
        if log::set_logger(&LOGS).is_ok() {
            log::set_max_level(log::LevelFilter::Debug);
        }
        let tr = tracing::subscriber::set_global_default(Traces).is_ok();
        // shairplay's wire, straight (not through any logging setup)
        let _ = shairplay::net::NET_HOOK.set(|s| send("INFO", "red", s));
        // which paths reach the app on this device: three test lines
        send("INFO", "diag", &format!("diagnóstico de red activo (tracing {})", if tr { "sí" } else { "no" }));
        tracing::info!(target: "shairplay::net::server", "prueba: llega por tracing");
        log::info!(target: "openairplay2::diag", "prueba: llega por log");
    });
}

#[cfg(test)]
mod tests {
    #[test]
    fn catches_both() {
        super::install();
        let before = super::SENT.load(std::sync::atomic::Ordering::Relaxed);
        tracing::info!(target: "shairplay::net::server", remote = "1.2.3.4:5", "New connection");
        log::debug!(target: "openairplay2::server", "[peer] connected");
        let after = super::SENT.load(std::sync::atomic::Ordering::Relaxed);
        assert_eq!(after - before, 2, "events reached send()");
    }
}
