### Native interface
- The interface is no longer a web page: rewritten in **Kotlin** (Android views) with a **Rust** core. Apple's page is used only to sign in and to keep the session.
- New look: liquid-glass tab bar, cards, buttons and menus; its own icon set; tiles that rise and lean when focused; new sizes and margins.
- **Album, playlist, search, artist and settings pages** redesigned: the album's buttons under its cover, a top result and genres in search, a full-screen photo and the latest release on the artist page, settings with an explanation beside them.
- Optional **glass refraction** (Settings, Android 13 or newer).
- Controls have names for screen readers (TalkBack).

### Now Playing
- The controls sit on one glass card, with the Cover | Video switch, shuffle, repeat and lyrics; Up Next shows covers.
- Full-screen cover or classic layout. The slow drift of texts is now an option (OLED protection).

### AirPlay receiver
- Send music from an iPhone, iPad or Mac: it plays in the same Now Playing screen. AirPlay 1 (lossless ALAC, 16 bits) or AirPlay 2, with two engines to choose from.

### Playback
- Music goes on **in the background**, with the remote's keys. Back on Home asks whether to close encore completely.
- Animated covers start sooner and keep to the chosen quality.

### Good to know
- It installs over 1.4.15. Check Settings after updating: the native app keeps its own.
- If Dolby Atmos drops to AAC on songs that worked before, check that nothing is recording or casting the TV's screen: Android then refuses the Atmos output.
- The AirPlay settings and the "close encore" question are only in Spanish for now.

### Thanks
This version uses free software by other people: megarohas (the original project, MIT), FocalSonic by SamsidParty (the Dolby Atmos path, GPL-3.0), shairplay-rust by metaneutrons (AirPlay, LGPL-3.0), openairplay2 by Stefan Arentz (AirPlay 2, MIT), AndroidX Media3 (Apache 2.0) and FFmpeg (LGPL). The full list is in the README and NOTICE.
