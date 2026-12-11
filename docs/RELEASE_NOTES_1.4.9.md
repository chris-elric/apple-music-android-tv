### Fixes
- **Animated cover quality**: at most 1080 px, which is what the screen has — the 2160 px picture (chosen because the size sum came out at ~1190) was what the TV couldn't decode and what caused the old first-start lag. Quality only steps down for a clip that keeps dropping frames for about 10 seconds (not in its first 8 seconds), once, never below 720, and for that clip only — 1.4.6 stepped down after 3 seconds again and again, down to 360, for the whole session.
- **Album and playlist buttons** no longer overlap their neighbour when focused: they grow in the row (taller and wider) instead of zooming over the next button.
- **Artist motion portraits**: the video arrived before the artist page was on screen and was dropped; it now waits for the page and starts.
- **Developer options → Start timeline** shows, for each artist opened, whether Apple sent a logo and an animated video, and what happened to them.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
