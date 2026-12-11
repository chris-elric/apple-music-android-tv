### Artist logos
- Logos are shown **as Apple sends them**: a transparent logo (Apple's musicContentColorLogoTrimmed, already trimmed and in the artist's colours) is no longer redrawn, so it keeps its real colour (Taylor Swift's grey-blue instead of white).
- Logos were being **thrown away** (Olivia Rodrigo, Ed Maverick): the redraw judged thin or script lettering "not text". Only a logo flattened on a plain background is processed now, keeping the lettering's own colours and accepting thin strokes; a logo the app can't analyse is shown as it is instead of dropped.
- Opening an artist no longer **freezes the interface** for ~0.6 s: the transparency check looks at a 64 px copy, and any processing is done on a smaller picture.
- The start timeline says why a logo wasn't shown, and how many times "logo" appears in an artist's public page.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
