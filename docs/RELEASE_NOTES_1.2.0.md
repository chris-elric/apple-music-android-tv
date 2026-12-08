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

> The APK is signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall the old one first (you will sign in again).
