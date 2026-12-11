### Animated covers, done differently
- An animated cover is now **downloaded once, whole**, at the size of the box it is shown in (a small tile takes a small picture; Now Playing a large one), put together into one file in memory and **looped by the browser** from there — no streaming engine running, no clip cut halfway, nothing fetched again. The same clip seen again (a tile, then its album) comes from memory.
- The short **black flash** when a clip stopped is gone: the video is hidden before it is emptied.
- 1.4.4's "start after 6 seconds" is undone (it cut long clips in half and broke the Now Playing cover); the streaming path, used only for clips that can't be taken whole, waits for the whole clip again as before.
- Album pages no longer decode a full-screen picture for a small cover, which is what made them lag.
- Artist motion portraits: any animated flavour Apple gives the artist is used, not only the usual names; the names are logged in the developer diagnostics.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
