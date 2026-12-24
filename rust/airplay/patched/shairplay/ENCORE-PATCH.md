# encore's changes to shairplay 0.13.0

Source: https://github.com/metaneutrons/shairplay-rust (crates.io `shairplay` 0.13.0), LGPL-3.0-or-later.
Tests, examples and docs were left out; the library code is unchanged except for:

1. `src/net/features.rs`: `REALTIME_ONLY` — when set, the AirPlay 2 features advertised (mDNS and `/info`) drop
   buffered audio (bit 40) and PTP (bit 41), so senders send realtime ALAC (stream type 96) timed by NTP.
2. `src/raop/handlers_ap2.rs` (`setup_initial`): when a sender asks for `timingProtocol = NTP` (audio-only build),
   an NTP timing socket is bound and answered, as the library already does for its legacy video path.
