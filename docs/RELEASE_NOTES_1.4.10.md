### Animation quality
- **Settings → Animation quality**, one setting per place, for animated covers and artist portraits only (music videos are unchanged):
  - **Thumbnails (Home and lists)** — Automatic 720p
  - **Cover on the album page** — Automatic 960p (720p when the cover has no 960)
  - **Player** — Automatic 1080p
  - **Artist profile video** — Automatic 1080p
- Each can be **forced** to 360, 480, 720, 960, 1080, 1440 or 2160p (← → or OK). Automatic takes that height if Apple has it, else the nearest below, and may step one rung down for a clip that keeps dropping frames; forced takes that height (or the nearest one there is) and never steps down.
- Heights are counted in p (the shorter side), so a 16:9 artist video at 1080p is 1920×1080. The start timeline shows, for each cover, what was asked, what was used and which heights Apple had.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
