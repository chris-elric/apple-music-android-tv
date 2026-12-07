# Changelog

Newest first. Versions follow `versionName` in `AndroidManifest.xml`.

## 1.1.0 — 2026-12-06

### Now Playing, redone
- New full-screen **Now Playing** in the style of AirPlay Speaker: a slowly drifting, softly blurred colour field taken from the cover, SF Pro typography, controls on a glass panel that hide by themselves.
- **Lyrics engine**: Apple Music word-by-word lyrics first, then QQ Music, NetEase, LRCLIB, BetterLyrics, Kugou and lyrics.ovh as fallbacks. Backing vocals are sung in their own smaller style and highlighted word by word. Translation and romanization lines (Apple's own first), lyrics delay (±3 s), consistent CJK fonts.
- **Animated covers**: found through the catalogue API and the album page, downloaded **once** and looped from memory, so there is no network traffic or stutter while it plays. The quality is chosen to match the screen (no 2160 px clip on a 1080 px TV), the stills under it are not drawn and the glass panel uses a light blur while it plays.
- While an animated cover is being looked for, the full-screen view shows dark grey with a spinning ring; the blur is built **once** from a frame of the video (no double build, no seam). Without a video the still cover and its blur are used.
- Sharpest cover of the exact edition (up to 3000 px), explicit-version preference, 5-second seek.
- Layout switch (Settings): full-screen cover, or the classic layout that follows the Apple TV screenshots.

### The rest of the app
- Apple-style interface: tinted dynamic background, translucent navigation pill, glass tiles, SF Pro everywhere.
- Personalised **Home**, **Radio** and **Browse**; artist pages show all albums.
- Settings: cover diagnostics screen (what was searched and what was found).

### Fixes
- Animated cover froze or stopped the music after switching tabs: the video is released when leaving Now Playing and restarted on return.
- Black flashes around the cover, buffer stalls, `hls manifestLoadError`, error 4.
- A vertical seam where the video met the colour field (the darkening layer sits above both now).
- Backing vocals, title cut off in Top Songs, lyrics position in the classic layout, layout toggle not applying.

## 1.0.9

Last upstream release before this fork (see the original project's releases).
