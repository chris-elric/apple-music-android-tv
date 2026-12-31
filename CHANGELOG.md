# Changelog

Newest first. Versions follow `versionName` in `AndroidManifest.xml`.

## 2.0.0 — 2026-12-31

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

## 1.4.15 — 2026-12-12

### Artist logos
- **More logos appear** (Olivia Rodrigo, Ed Maverick, My Chemical Romance…): some of Apple's logo addresses come with their ending already fixed as `bb.jpg`; a JPEG has no transparency, and the app's alternatives came out identical to it, so only one opaque copy was ever tried. The app now rewrites the ending itself (png, bb.png, bb.webp) and also tries the source file whatever its type — Kali Uchis's logo already showed through that source file.
- The start timeline shows the end of each logo's template, to see the shape Apple used.

## 1.4.14 — 2026-12-11

### Artist logos
- **White logos now appear** (Olivia Rodrigo's "OR"): the address the app built made Apple's image server lay the logo on white, so white lettering vanished. The app now asks for the same logo in several ways (no crop code, bb.png, bb.webp, the original file) and uses the first one that is still transparent, untouched and in its own colours. Only if all come back flattened is the background removed.
- **Sharper logos**: asked for at up to 2400 px wide (was 1500), and processed at up to 1600 px (was 800).
- The start timeline lists, for each artist, which addresses were tried and which one worked.

## 1.4.13 — 2026-12-11

### Artist logos
- Logos are shown **as Apple sends them**: a transparent logo (Apple's musicContentColorLogoTrimmed, already trimmed and in the artist's colours) is no longer redrawn, so it keeps its real colour (Taylor Swift's grey-blue instead of white).
- Logos were being **thrown away** (Olivia Rodrigo, Ed Maverick): the redraw judged thin or script lettering "not text". Only a logo flattened on a plain background is processed now, keeping the lettering's own colours and accepting thin strokes; a logo the app can't analyse is shown as it is instead of dropped.
- Opening an artist no longer **freezes the interface** for ~0.6 s: the transparency check looks at a 64 px copy, and any processing is done on a smaller picture.
- The start timeline says why a logo wasn't shown, and how many times "logo" appears in an artist's public page.

## 1.4.12 — 2026-12-11

### Artist logos for more artists
- The artist is now asked for with the same extras music.apple.com's own artist page uses (hero, keyColor…), and a logo is looked for anywhere in the answer, not only in one field.
- When the answer has none, the artist's public Apple Music page is read once, in the background (8 s at most), for the logo in its header data — that is where logos uploaded through Apple Music for Artists show up. The same page also supplies the artist's motion portrait when the answer lacks it.
- What the page said is remembered per artist (a logo for 3 days, "no logo" for 1 day), so the page is not downloaded on every visit.
- Developer options → Start timeline says, for each artist, where the logo and the video came from (API, public page or memory) or why there is none.

## 1.4.11 — 2026-12-11

### Fix
- **Album and playlist buttons**: moving between them no longer makes the row jump to the right and back. Each label opens to exactly its own width, at the same speed going in and out and in step with the button's padding, so the one closing and the one opening move together and the focused button stretches in place.

## 1.4.10 — 2026-12-11

### Animation quality
- **Settings → Animation quality**, one setting per place, for animated covers and artist portraits only (music videos are unchanged):
  - **Thumbnails (Home and lists)** — Automatic 720p
  - **Cover on the album page** — Automatic 960p (720p when the cover has no 960)
  - **Player** — Automatic 1080p
  - **Artist profile video** — Automatic 1080p
- Each can be **forced** to 360, 480, 720, 960, 1080, 1440 or 2160p (← → or OK). Automatic takes that height if Apple has it, else the nearest below, and may step one rung down for a clip that keeps dropping frames; forced takes that height (or the nearest one there is) and never steps down.
- Heights are counted in p (the shorter side), so a 16:9 artist video at 1080p is 1920×1080. The start timeline shows, for each cover, what was asked, what was used and which heights Apple had.

## 1.4.9 — 2026-12-11

### Fixes
- **Animated cover quality**: at most 1080 px, which is what the screen has — the 2160 px picture (chosen because the size sum came out at ~1190) was what the TV couldn't decode and what caused the old first-start lag. Quality only steps down for a clip that keeps dropping frames for about 10 seconds (not in its first 8 seconds), once, never below 720, and for that clip only — 1.4.6 stepped down after 3 seconds again and again, down to 360, for the whole session.
- **Album and playlist buttons** no longer overlap their neighbour when focused: they grow in the row (taller and wider) instead of zooming over the next button.
- **Artist motion portraits**: the video arrived before the artist page was on screen and was dropped; it now waits for the page and starts.
- **Developer options → Start timeline** shows, for each artist opened, whether Apple sent a logo and an animated video, and what happened to them.

## 1.4.8 — 2026-12-11

### Fix
- **The TV interface did not start in 1.4.6 and 1.4.7** (no sign-in screen, no menus): the new start timeline was placed before the interface object existed, which stopped the whole script at load. It now comes after it; everything else from 1.4.6 and 1.4.7 is unchanged.

## 1.4.7 — 2026-12-11

### Album and playlist buttons
- The row starts at the left again, with **Play** lined up with the song list; the focused button opens out **to the right**, moving only the buttons after it. Play grows from its left edge so it never crosses the list's line.
- **Artist** has a person icon (the microphone looked like a voice option).

## 1.4.6 — 2026-12-11

### Animated covers and the first-start lag
- **Quality as before 1.4.5**: animated covers are again chosen for the screen, not for the box they are shown in.
- **No more minutes of lag on the first cover**: the old streaming path only stepped down one quality level after 4 stalls in 25 seconds, level by level, while the whole app lagged — and kept the lowest level for the session, which is why everything after the first was smooth. Now the whole clip is in memory before it plays (no stalls), and if this TV drops frames at that quality it steps down **once, at once**, and only then.
- **Warm-up only while nothing plays**: the native player's codecs and DRM, and hls.js, are prepared when no song or cover is playing, so they never compete with the first one.
- **Developer options → Start timeline**: every step of the first start (hls.js, the cover's quality, download size and time, first frame, songs asked/playing, warm-up times) and every moment the interface froze, with the second it happened.

## 1.4.5 — 2026-12-11

### Animated covers, done differently
- An animated cover is now **downloaded once, whole**, at the size of the box it is shown in (a small tile takes a small picture; Now Playing a large one), put together into one file in memory and **looped by the browser** from there — no streaming engine running, no clip cut halfway, nothing fetched again. The same clip seen again (a tile, then its album) comes from memory.
- The short **black flash** when a clip stopped is gone: the video is hidden before it is emptied.
- 1.4.4's "start after 6 seconds" is undone (it cut long clips in half and broke the Now Playing cover); the streaming path, used only for clips that can't be taken whole, waits for the whole clip again as before.
- Album pages no longer decode a full-screen picture for a small cover, which is what made them lag.
- Artist motion portraits: any animated flavour Apple gives the artist is used, not only the usual names; the names are logged in the developer diagnostics.

## 1.4.4 — 2026-12-11

### Fixes
- **Back from a music video (MusicKit)**: the song now comes back — same queue, same song, the second you left — as it already did with the native player.
- **Album descriptions**: the side panel is a little more compact so the description fits on the TV, and when Apple's first answer comes without notes they are asked for again (then from the US store as a last resort). The **Description** button appears as soon as there is one.
- **First load no longer hangs**: the native player's codecs, secure decoders, FFmpeg and Widevine are opened in the background shortly after start; hls.js is ready before the first animated cover; an animated cover starts after a few seconds of buffer instead of waiting for the whole clip; the Now Playing cover lookup no longer downloads Apple web pages one after another.
- **Animated covers on album pages**: always played with hls.js — the WebView's own HLS player painted the whole screen black at the end and did not loop.
- **Cover | Video switch** finds more videos: songs with featured artists ("A & B", "feat.") and videos titled "Artist - Title (Lyric Video)".
- **Artist motion portraits and logos** no longer depend on how fast the page opened: the same artist shows them every time.

## 1.4.3 — 2026-12-10

### Fixes
- **Cover | Video switch** now appears for songs whose video Apple doesn't link to the song (often lyric videos and separate releases, e.g. "Honeybee"): when none is linked, the catalogue's music videos are searched by title and artist and only a real match is used. The official video still comes first.
- Artist page: the button reads just **About the artist**, without the three dots.

## 1.4.2 — 2026-12-10

### Fixes
- **Cover | Video switch** picks the **official music video** when a song has several. Lyric videos, visualizers, audio-only, live and other versions are only used when there is no official one; among equals, the one titled like the song wins.

## 1.4.1 — 2026-12-10

### Fixes
- **Artist logo**: it showed as a white box (the picture can arrive flattened on a plain background). The background is now removed and the lettering drawn in white, trimmed to its edges; if the picture can't be read, the name stays as text.
- **Animated covers on album and playlist pages** loop again: they played once, cut to black for a second and fell back to the still. If the player gives up, the clip disappears at once over the still and is tried again.
- **Album and playlist buttons**: Play keeps its word; Shuffle, Artist, Find, Description and More are round icons that open into their label when focused, centred over the list. While typing in Find, the field takes the row instead of running off the screen. Add to Library is in More.
- **Album description**: the "More" link sat below the bottom of the TV screen and could not be reached; the full description now opens from the **Description** (ⓘ) button in the row.

## 1.4.0 — 2026-12-10

### Now Playing
- **Cover | Video switch**: when the song playing has a music video, a glass switch appears above the cover (in the fullscreen layout, top left of the title). Choose **Video** and the music video plays; press **Back** and the song comes back — same queue, same song, the second you left it.
- **"•••" button** next to Lyrics and Queue, with:
  - **Create Station** from the song,
  - **Go to Album**,
  - **Go to Artist** (a choice when the song has several),
  - **View Credits**: a glass sheet with Apple's credits where the catalogue has them, otherwise the songwriters, composer, album, label, year, genre and ISRC.

## 1.3.1 — 2026-12-10

### Next song
- **Settings → Show the next song** (off by default): in the last seconds of a song, a glass card slides into the bottom-right corner with what plays next — cover, title, artist · album — tinted by the cover's colour. It stays away during videos, when paused and on Repeat One, and leaves when the song changes.

### Fixes
- **Up Next** in the player: the "UP NEXT" title sat under the soft top edge of the lyrics pane and only half of it showed; the list now starts lower and reads whole.

## 1.3.0 — 2026-12-10

### Albums and artists, fuller
- **Album pages** now go on after the songs: the album's **music videos**, **More by** the artist, **Other versions**, **Appears on** and **You might also like**.
- A **More** button (↑ from the buttons) opens the whole description of an album or playlist in a glass sheet — the side panel only shows four lines and cannot scroll. Artists get the same for their biography: **About the artist**.
- **Artist header**: a taller photo that melts into the page's own colour (taken from the artist's artwork) instead of ending on a dark band.
- **Artist logo** (Settings, optional): the artist's name in their own lettering, when they have uploaded one to Apple Music (iOS 27 artist logos). Apple doesn't document it in its API, so it appears where Apple's data carries it.

### Animated thumbnails
- **Settings → Animated thumbnails** (off by default): album and playlist covers come alive on the tile you rest on and in the album page, and the artist header plays the artist's motion portrait. One clip at a time on tiles; uses more data.

### Queue
- **Shuffle keeps its order**: the songs still to come are shuffled once, Previous and Next walk that order (it used to pick a new random song at every Next), and turning Shuffle off goes back to the original order from the song playing.
- **Play Next / Add to the end of the queue** now really add to the queue that is playing (with Dolby Atmos or Lossless on they went to a queue nobody heard); an album or playlist adds all its songs.

### Videos and lists
- **Settings → Videos → Around the video**: black (default), grey, white or the video's cover blurred, for pictures that are not 16:9.
- Album pages: the artist button has a short fixed label, so a long name no longer pushes Find off the screen.
- Playlists with more than 500 songs (Favourite Songs) load all of them: the first 500 show at once, the rest follow, and the count is right.

## 1.2.0 — 2026-12-08

### Now called encore
- New name, **encore**, and a new look: a note inside an "again" loop, made of liquid glass, on the **Aurora** colours (pink → violet → blue). New TV banner, themed (monochrome) icon and wordmark.
- New start screen: soft colour drifts slowly behind the icon, a band of light sweeps across it, then the name and what the app is doing.
- New application ID `com.chriselric.encore`: it installs next to an older AMTV, so you sign in once more.

### Music videos, in a real player
- **Built-in player (Media3 / ExoPlayer)** for Apple Music videos: up to **1080p H.264** with Widevine, subtitles in your own style, Quality menu, Pause, ±10 s.
- **Picture** menu in both video players: **Original** (the whole frame in its own proportions — 4:3 videos are no longer stretched), **Zoom** (fills the screen, edges cropped) or **Stretch**. Remembered.
- The player tries several ways before giving up (the TV's own Widevine level, then L3 at a lower resolution, then another stream) and says what it is doing on screen instead of spinning.
- The MusicKit (web) video player works again: the video plays at full resolution, the controls are on top, and it has its own Quality menu.

### Dolby Atmos and Lossless
- **Dolby Atmos** (E-AC-3 JOC, passed through to your receiver or soundbar) and **ALAC Lossless / Hi-Res** through the built-in player (Settings → Dolby Atmos, Audio quality).
- Every Atmos variant is checked for a Widevine key, in both of the forms Apple uses. Songs whose Atmos Apple offers only to its own devices (FairPlay) play in AAC with a clear notice instead of an error.
- **Developer options**, hidden from everyday use: press OK **seven times** on the Settings tab to show playback statistics (codec, bitrate, decoder, output), detailed playback diagnostics (DRM steps, keys, errors), the cover diagnostics and the DRM log. Seven more hide them again.

### Everyday things
- **Find** in albums, playlists (Favourite Songs included) and every Library section: type a few letters and the list filters as you type.
- Album pages: the **artist** is a button at the top, next to Play and Shuffle.
- Lyrics, like Apple Music: **three dots** fill up during the intro and every instrumental pause, and the **credits** (songwriters, where the lyrics come from) close the lyrics.
- Artist pages: a full-width, full-resolution photo that the navigation no longer covers, and it comes back when you scroll up again; **every** music video of the artist is listed, not only the top handful.

### Fixes
- **Sign-in had to be done two or three times.** One Apple window at a time; closing it without finishing brings you back to the sign-in screen; a fresh session replaces a stale one left on the site; a session that drops right after signing in is recovered once.
- The "This is how subtitles will look" sample stayed on screen over the video.
- Now Playing could come back without its cover (only the colour field) after visiting another tab while an animated cover played.
- Music videos stayed grey (the hidden site's page background covered the picture), kept loading for ever, or failed with "Provided content key is not in license" (Apple's init segments carry an all-zero key ID).
- Atmos songs of the same album played in AAC (the track key in its bare ISO-23001-7 form was not recognised).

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
