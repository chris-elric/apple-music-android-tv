### Fixes
- **Back from a music video (MusicKit)**: the song now comes back — same queue, same song, the second you left — as it already did with the native player.
- **Album descriptions**: the side panel is a little more compact so the description fits on the TV, and when Apple's first answer comes without notes they are asked for again (then from the US store as a last resort). The **Description** button appears as soon as there is one.
- **First load no longer hangs**: the native player's codecs, secure decoders, FFmpeg and Widevine are opened in the background shortly after start; hls.js is ready before the first animated cover; an animated cover starts after a few seconds of buffer instead of waiting for the whole clip; the Now Playing cover lookup no longer downloads Apple web pages one after another.
- **Animated covers on album pages**: always played with hls.js — the WebView's own HLS player painted the whole screen black at the end and did not loop.
- **Cover | Video switch** finds more videos: songs with featured artists ("A & B", "feat.") and videos titled "Artist - Title (Lyric Video)".
- **Artist motion portraits and logos** no longer depend on how fast the page opened: the same artist shows them every time.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
