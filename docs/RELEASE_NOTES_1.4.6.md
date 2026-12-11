### Animated covers and the first-start lag
- **Quality as before 1.4.5**: animated covers are again chosen for the screen, not for the box they are shown in.
- **No more minutes of lag on the first cover**: the old streaming path only stepped down one quality level after 4 stalls in 25 seconds, level by level, while the whole app lagged — and kept the lowest level for the session, which is why everything after the first was smooth. Now the whole clip is in memory before it plays (no stalls), and if this TV drops frames at that quality it steps down **once, at once**, and only then.
- **Warm-up only while nothing plays**: the native player's codecs and DRM, and hls.js, are prepared when no song or cover is playing, so they never compete with the first one.
- **Developer options → Start timeline**: every step of the first start (hls.js, the cover's quality, download size and time, first frame, songs asked/playing, warm-up times) and every moment the interface froze, with the second it happened.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
