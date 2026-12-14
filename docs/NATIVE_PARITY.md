# Native interface parity inventory

Everything the JavaScript interface (res/raw/*.js) does, written down before it is rebuilt in Kotlin (native-ui
branch). Each line is one behaviour; `[ ]` → not yet native, `[x]` → native and checked against the JS.
Line numbers refer to the JS at the start of the port (commit d64e23e).

## tv_core.js — shell, language, icons, API, backdrop, busy spinner

### Diagnostics timeline (T.tl) — lines 15–42
- [ ] `tl(msg)`: list of "+<seconds since page start, 1 decimal> s  <msg>", kept to the last 120.
- [ ] `tl.first(key, msg)`: adds msg only the first time for that key.
- [ ] Long tasks ≥ 400 ms logged as "UI bloqueada <ms> ms" (native: main-thread stalls via Choreographer frame gap / Looper).
- [ ] Frame gaps > 900 ms while visible logged as "pantalla congelada <ms> ms", at most 60 times.

### Language — lines 45–78
- [ ] Strings are written in Russian in code; tables map Russian → each language; English fallback, then the Russian key.
- [ ] Language = Settings choice (stored `amtv.lang`), else system (zh only Simplified: hant/-tw/-hk/-mo → en), else English.
- [ ] `t(ru, ...args)`: each `%s` replaced in order by the args.
- [ ] Settings language list = LANGS, each under its own name; 'ru' always known.
- [ ] Changing language reloads the interface behind the splash.
- [ ] Splash follows the same language (native prefs "lang").

### Helpers — lines 80–122
- [ ] Artwork URL template: `{w}`, `{h}` (defaults to w), `{f}` → jpg; exactly the shown size (rounded).
- [ ] Missing art → "noart" placeholder.
- [ ] `color(art)`: `#bgColor` else `#1c1c1e`.
- [ ] `title(x)`: attributes.name, else title; object titles use `stringForDisplay`.
- [ ] `notes(a)`: editorialNotes or description; string or `.short` or `.standard`.
- [ ] `plain(s)`: strip HTML tags.
- [ ] `dur(ms)`: m:ss rounded seconds.

### Icons — lines 124–208
- [ ] Own 24×24 glyph set (paths): play, pause, next, prev, shuffle, repeat, favorite (star), queue, lyrics, more (3 dots),
      plus, info, person, video, search, home, new (4 squares), radio, albums, playlists, recent, songs, artists (mic),
      explicit (E badge), chevron, settings (8 rounded teeth).
- [ ] brand.js may bring its own icons (brand.icons) and font; borrowing Apple's glyphs is opt-in (borrowIcons) — native:
      brand icons only (no page to borrow from).
- [ ] `prev` drawn as mirrored `next` when only Apple's next exists.

### API — lines 210–259
- [ ] Storefront = MusicKit storefrontId, else 'us'; `{sf}` in paths.
- [ ] GET with both tokens; in-memory promise cache keyed by path+params; TTL default 5 min; failures not cached.
- [ ] Retries: up to 2 more on 50x / "upstream" errors, waiting 400 ms × attempt.
- [ ] `persist`: kept on disk between launches (home, browse, radio): stored copy shown at once, fresh copy fetched
      quietly and replaces the stored one.
- [ ] `forget(prefix)`: drops cache entries (memory + disk) by path prefix.

### Shell look — lines 261–420
- [ ] Font: SF Pro Display (Regular ≤400, Medium 500, Bold ≥600) from assets/fonts, brand font optional; fallbacks
      Roboto / Noto (CJK, Devanagari, Arabic, Thai, Hebrew). letter-spacing −0.003em. Text colour #f2f2f5.
- [ ] Layers bottom→top: tint (backdrop), nav (tabs bar), stage (screens), toast, layer (menus/dialogs), busy spinner,
      diagnostics panel.
- [ ] Diagnostics panel (verbose playback diag setting): title "Подробная диагностика воспроизведения", last 14 lines;
      colours: error lines ([ERROR] [DRM_REFUSED] [DRM_INJECT_ERR] [ATMOS_MISS]), warn ([FALLBACK] [ATMOS_FP]),
      ok ([DRM_OK] [DRM_INJECT] [ATMOS_OK]).
- [ ] Backdrop tint: two layers cross-fading in .7 s to the focused item's artwork colour. Colour band: grey-ish
      (max−min < 24) → q·0.5+20; light (luma > .55) → scaled to luma .55; dark (luma < .18) → q·1.8+22 (max 255).
      Gradient: radial 130%×80% at 30% −10% from 0.9× colour to transparent at 70%, over linear 180° 0.55× → 0.2×.
      Base #0c0c0e; initial colour #2c3048.
- [ ] Busy spinner (Apple-style 8 spokes, rotated 45° each, opacity 1 − k·0.11), shown only after 120 ms; on the
      pressed card/row/button (faded under it, inside its .art if any) or mid-screen; auto-clears after 25 s; counted.
- [ ] Nav bar: top, 64 px tall, centred, transparent; "ghost" nav fades out (.4 s) when it has no focus.

### Styles (CSS) — lines 406–543 (sizes in CSS px at 1280×720 viewport → scale to screen: 1 css px = width/1280 px)
- [ ] Tabs pill: gap 6, padding 5/7, fully rounded, white 16% + blur 28; tab: padding 8×18, 13 px medium, white 78%;
      icon 15 px. Selected: white 94% bg, black, 600. Nav focused and selected-not-focused: white 26%, white text.
      Focused tab: white bg, black, scale 1.08, shadow 0 6 18 black 30%. Label width reserved for its bold self.
      Transitions .15 s (bg, colour, scale), weight .25 s.
- [ ] "Now playing" tab has a 3-bar equalizer (bars 2 px wide, gap 2, 11 px tall, white 55%; current colour when playing).
- [ ] Screen: below the 64 px nav (or full screen); entering screen fades in opacity .25 s ease-out over the old one.
- [ ] Page: padding top 24, bottom 100; slides with transform .25 s ease-out.
- [ ] h1 26 px bold −0.4 tracking, margins 4/48/18. h2 20 px bold −0.2, margin 0 48 2, ellipsis.
- [ ] Shelf: margin-bottom 18; viewport padding 12 top /10 bottom; track gap 14, side padding 48, slides .22 s ease-out.
- [ ] Card: width var (default 130), art radius 14, bg white 10%, shadow 0 6 18 black 28%; round variant (artists).
      t1 margin-top 8, 13 px 600 ellipsis; t2 11 px white 58%. Focus: scale 1.09 (.15 s), art shadow 0 14 30 black 50% +
      2 px white 90% ring. Badge top-left 6/6, 9 px bold, black 45% blurred, radius 5, padding 2×6.
- [ ] Buttons (.btn): padding 10×22, pill, white 20% blur 20, 14 px 600, icon 16, gap 8. "red" = white 92% black text.
      Focus: scale 1.08, white bg, black, shadow 0 8 22 black 40% + 3 px white 35% ring. Row of buttons gap 14.
- [ ] List items: padding 9×14, radius 14, 14 px; focus bg rgb(255,250,242) 96%, black text, secondary black 55%,
      shadow 0 8 22 black 25%. Number column 24 px right-aligned white 50% 13 px; thumb 44×44 radius 8;
      second line 11.5 px white 60%; duration 12 px white 60%; explicit mark 10 px. Now-playing row: bold title with a
      7 px dot before it.
- [ ] Message 16 px white 60% (error #ff6b5e), margin 60/48. Skeleton: 130×130 radius 14 white 8% tiles, gap 14.
- [ ] Busy spinner box 64×64 radius 16 rgba(50,50,56,.8), fades .15 s; spokes 3×9 radius 2 white, rotate in 8 steps per
      .9 s. Mini spinner 40 px round black 55% (×0.7 on buttons/chips/rows); spoke 3×7.
      While loading: card art 45% opacity; row/button/chip content 40%.
- [ ] Toast: bottom 36, centred, rgba(60,60,66,.72) blur 24, padding 12×22, radius 16, 15 px, max 70% wide,
      slides up 20 px + fades .2 s.
- [ ] Diagnostics panel: left/bottom 24, max 78% width, rgba(10,10,14,.84), 1 px white 18% border, radius 12, padding
      10×14, monospace 11 px line 1.38 #e5e5ea; head #ff9f0a bold 11.5; err #ff6961 600, warn #ffd60a, ok #30d158.
- [ ] Layer (menus/dialogs): black 60% over everything, centred.
- [ ] Menu: 360 wide, max 440 tall, rgba(50,50,56,.78) blur 34, radius 22, padding 10; header 13 px #999 with a
      bottom line #2e2e30; item padding 12×16 radius 12 15 px; focus white 94% black; "on" items show a check mark.
- [ ] Sheet (description/credits): 620 wide, max 440, radius 26, padding 22/26/8, rgba(46,46,52,.74) blur 40,
      border white 12%, shadow 0 30 80 black 50%. Header: 56×56 art radius 10, title 19 px bold, sub 13 px white 60%,
      line under. Body scrolls with faded top/bottom edges; paragraphs 15 px line 1.6 white 86%.
      Credits: section heads 11 px bold uppercase tracking .12em white 50%; rows name 15 px 600 + role 12.5 px white 58%.
- [ ] Animated thumbnail over the still: fades in .6 s.

### Focus engine — lines 545–669
- [ ] One focused element; leaving calls its onblur; entering its onfocus; artwork colour tints the backdrop.
- [ ] Rows remember their last focused item (shelves come back to it).
- [ ] Horizontal shelf scrolling: keep focused card inside with pad 48 and the next card peeking 70 px; clamp to ends.
- [ ] Vertical page scrolling: shelves and "snap" rows land 12 px from the top; a titled block keeps its heading in
      view; other rows stay ≥70 px from top/bottom edges; the page's first row scrolls back to the very top (so a
      header above it shows); clamp to page height.
- [ ] Up/down: next/previous row that has something focusable; entering a row picks its remembered item (shelves) or
      the item horizontally closest to the current one (only items on screen). Up from the first row → tab bar.
      Down from the tab bar → the screen's last focused item, else its first.
- [ ] Inside a menu/dialog layer, up/down move only within it.
- [ ] Left/right within a row; in the tab bar between tabs. Past either end of a row (rows of ≥ 2 items, no dialog
      open): switch to the neighbouring visible tab, focus straight into its content.

### Tabs, screens, back — lines 671–
- [ ] Tabs in order: Now Playing (hidden until something plays; label "Сейчас играет" + equalizer), Home "Главная"
      (home icon), Browse "Обзор" (new icon), Radio "Радио", Library "Медиатека" (albums icon), Search "Поиск",
      Settings (icon only).
- [ ] A tab opens 500 ms after focus rests on it (no OK needed); OK opens at once.
- [ ] Developer options: OK 7 times within 1.5 s gaps on the Settings tab toggles `devMenu`; from the 3rd tap a toast
      counts down ("Параметры разработчика: ещё N" / "Скрыть параметры разработчика: ещё N"); at 7: toast
      "Параметры разработчика включены"/"…скрыты" and the Settings tab is rebuilt.
- [ ] Each tab has its own stack of screens; the previous non-now/non-settings tab is remembered (prevTab).
- [ ] Screen builders fill the page possibly later and call ready(s); a screen that fails shows an error message.
- [ ] Showing a screen: the previous one gets onhide (stops what it plays); the new one fades in over it (.25 s, the
      old hidden after 270 ms); the backdrop takes the screen's tint or its focused item's or #2c3048; the video screen
      hides the backdrop and makes the page transparent; ghost nav per screen; focus goes to the remembered item or
      the first; onshow called.
- [ ] ready(s): if this is the waiting detail page → reveal it; if not the active screen, remember it was early;
      on the very first screen, or when focus is lost/elsewhere: focus its first item and lift the splash.
- [ ] tab(id): cancels a waiting open; Now tab becomes visible when asked for; switching remembers prevTab, builds the
      tab's root screen once, marks it selected; focuses content when asked or when focus was not in the nav.
- [ ] rebuildTab(id): drop all its screens and build again (if it was showing, show it again with focus in content).
- [ ] Detail pages (open): stay hidden behind the pressed card (spinner on it) until data arrives, then appear whole;
      8 s at most; another open, a tab switch or Back drops the waiting one.
- [ ] Revealed detail page is pushed on its tab's stack only if still on the same tab.
- [ ] Dropping a screen runs its cleanups (off handlers) and ondrop.
- [ ] Back, in order: close an open menu/dialog → cancel a waiting detail page → the focused item's own back handler →
      pop the tab's stack (fade back, drop the old one after 300 ms) → on Home with focus in the tab bar: leave the app
      (false) → on Now Playing: back to the previous tab with content focus → any other tab: go to Home (content) →
      on Home content: focus the tab bar.
- [ ] Keys: any key wakes the equalizer; ignored while the interface is hidden; the active screen's onkey first (Now
      Playing waking its controls), then the focused item's onkey (not for Back); ok → onok; hold → onhold else onok.

### Toast, notice, next-up card, menus — lines 882–1021
- [ ] Toast: text, 2.6 s.
- [ ] Notice card (top centre, 28 px from top): optional icon block (with a divider), title 16 px 600, subtitle 13 px
      white 66%; rgba(44,44,50,.62) blur 34, radius 20, border white 12%, shadow; enters from −16 px scale .98
      (opacity .35 s, transform .45 s overshoot cubic-bezier(.2,.9,.25,1.15)); leaves after 5.2 s (or given ms);
      re-showing restarts the entrance. Icon block: "from" format struck through (−8° line), arrow, chip (12 px bold,
      white 92% bg, dark text).
- [ ] Next-up card (setting nextUp): bottom-right 40/40, 380 wide, in the last min(15 s, 25% of the song) and while
      > 0.8 s are left, when playing, not a video, not on the video screen, not on Repeat One; next item = position+1
      or the first with Repeat All. Cover 64×64 radius 12; label "Далее" uppercase 10.5 px bold with a 3-bar animated
      equalizer (bars 2.5 px, 3↔10 px, 1.1 s, delays −.35/−.7 s); title 16 px bold; "artist · album" 12.5 px white 66%.
      Glass: gradient 120° from cover colour 38% to rgba(40,40,46,.55) at 60%; border white 14%; radius 22; enters from
      +28 px x scale .97 (.4 s / .55 s overshoot). Hidden on item change.
- [ ] Menu: title + items; the current option ticked and focused first; OK within 600 ms of opening ignored (the held OK's
      release); picking closes the menu then runs the item. Closing returns focus to where it was (or the screen's first).
- [ ] Loading skeleton: two rows of six tiles.
- [ ] Failure: "Не удалось загрузить. <error>" in red, optional "Повторить" button; still counts as ready.
- [ ] Empty message line.

### Building blocks — lines 1023–1103
- [ ] Shelf: optional title (h2) + track of cards; card width default 130 (or given), optional height; nothing → no shelf.
- [ ] Card: music videos 220×124 by default; wide art option (editorialArtwork superHeroWide / subscriptionHero);
      artwork from attributes or from relationships.catalog; subtitle = given, else artistName, curatorName, "Станция"
      for stations; round for artists; badges LIVE (live stations) and VIDEO; artwork at 2× the shown size; tint =
      artwork bgColor. OK → activate; hold → item menu; focus → dwell.
- [ ] Dwell: 350 ms on a card prefetches its page (stations: warm connections); with animated thumbnails on, albums and
      playlists come alive after 900 ms (one at a time; stops when focus leaves).
- [ ] Sheet for long text: header art 160, title, subtitle; paragraphs split on newlines; ↑/↓ scroll 70% of its height
      smoothly; ←/→ swallowed; OK/Back closes.
- [ ] Activate by type: music videos → video screen; songs/library songs/stations → play; albums → album; playlists →
      playlist; artists → artist; rooms/groupings/multirooms/curators/editorial-elements → room; otherwise toast
      "Это пока не открывается: <type>".

### Native queue (T.nat) — lines 1105–
- [ ] Queue = items in play order + position. Shuffle on: songs after the current one shuffled once (order kept so
      prev/next walk it); off: back to the original order from the current song (items added meanwhile kept at the end).
- [ ] Repeat: 0 off, 1 one, 2 all. Next when the song ended by itself on Repeat One → same song; past the end: stop
      unless Repeat All (then from the start, reshuffled if shuffle is on).
- [ ] Previous: after 8 s → restart the song; else the previous item; at the first → restart.
- [ ] Play Next inserts after the current; Play Later appends; the original order (for un-shuffle) is updated too.
- [ ] New queue from items + index: with shuffle the chosen song first, the rest shuffled.
- [ ] Starting item i: stop MusicKit, mark native active, now-playing item = item + title/artistName/songId(catalogId:
      playParams.catalogId, or a numeric id), state 1 (loading), time 0, duration from durationInMillis; playAudio with
      id, catalogId, type, storefront, tokens, atmos setting, …
      audioQuality setting (default aac_256). Then events nowPlayingItem/queueItems/playbackState changed; onPlay hook.
- [ ] Snapshot/restore playback around a music video (Cover|Video switch): native: items + position + second; restore
      starts the same item and seeks to the second (if > 2 s) once it plays (150 ms after "playing").
- [ ] Player events: state (playing → 2, else paused 3; first "suena" timeline line), progress (pos/dur ms → s),
      ended → next (ended=true), fallback (Atmos → AAC): mark noAtmos, update time, notice with struck "Dolby Atmos"
      logo → AAC chip, title "Dolby Atmos недоступен для этой песни", sub either
      "Apple отдаёт Atmos этой песни только своим устройствам (FairPlay) — играем в AAC" (reason fairplay) or
      "Продолжаем в AAC с того же места".
- [ ] play(x, {startWith, shuffle, from, el}): videos → video screen; unknown types toast "Не умею играть <type>";
      spinner on the pressed element; failures toast "Не получилось включить: <error>". (Native UI: everything plays
      in the native player; songs of albums/playlists as a native queue starting at startWith, shuffled if asked;
      stations need the station queue — see stage 3.)
- [ ] songsOf(x): a song is itself; albums/playlists: all tracks, catalog `/v1/catalog/{sf}/<kind>/<id>/tracks` or
      library `/v1/me/library/<kind>/<id>/tracks` (library if type library-* or id starts l./p.), limit 100, following
      `next` up to 60 pages; music videos left out.
- [ ] playNext(x, later): into the native queue; if nothing plays: start a queue with them. Toasts
      "Сыграет следующим" / "Добавлено в конец очереди"; failure "Не получилось: <error>".
- [ ] Item menu (held OK): "Слушать"; albums/playlists + "Перемешать"; playable non-stations + "Сыграть следующим",
      "В конец очереди"; songs/albums/playlists/music-videos + "Добавить в медиатеку"; songs + "Станция по песне"
      (station ra.<songId>). Title = item title.
- [ ] Writes go straight to amp-api with both tokens (no cache): send(method, path, params) → JSON or null (202/204);
      error carries the HTTP status.
- [ ] Favourite = personalRating 1: read GET /v1/catalog/{sf}/songs?ids=<id>&fields[songs]=personalRating;
      set POST / DELETE /v1/me/favorites?ids[songs]=<id>.
- [ ] Add to library: POST /v1/me/library?ids[<type>]=<id>; forget library cache; toasts "Добавлено в медиатеку" /
      "Не получилось добавить: <error>"; spinner on the focused element.
- [ ] Equalizer on the Now tab: rest heights .55/1/.73; live only while playing, the bar visible, and a key pressed in
      the last 60 s: 8 steps/s, height .6 + .2·sin(2π·f1·t + i·2.1) + .2·sin(2π·f2·t + i), f = (1.31,.47) (.97,1.61)
      (1.73,.59), bars scale from .2 to 1.
- [ ] Now tab shows "playing" (states 1/2); keep-screen-on while states 1, 2, 6, 8; the tab appears once something has
      played (or while on it).
- [ ] Launch command (`--es play <id>`): type by prefix ra.→station, pl.→playlist, p.→library playlist, l.→library
      album, i.→library song, else album. Runs once booted and signed in; splash stays up with lines
      "Загружаю «%s»…", "Буферизую звук…", "Включаю станцию…", "Пробую ещё раз…", "Получаю треки станции…" /
      "Получаю треки…"; up to 3 tries (wait 800 ms at the first if the app just started, 2.5 s between tries), each
      waits up to 10 s for playback to start; success → Now Playing tab (calm controls); else toast
      "Не получилось включить".
- [ ] Remote commands (`--es cmd`): next, prev (restart after 8 s), pause, play, toggle, favorite (toast
      "Добавлено в избранное: <name>", or "Нечего добавить в избранное" when nothing plays), unfavorite (only if it was
      a favourite; toast "Убрано из избранного: <name>"); failures "Не получилось: <error>".

### Show / boot / sign-in — lines 1564–1842
- [ ] Splash lifts only after the first real screen has drawn two frames (+50 ms); not while a launch command runs.
- [ ] Boot status lines: "Проверяю вход в Apple ID…", then "Собираю главную…" or "Нужен вход в Apple ID".
- [ ] Warm-up 4 s after boot, only when nothing plays (retry every 10 s, 12 tries, else timeline "precalentamiento:
      omitido (siempre ocupado)"): timeline "precalentamiento: inicia", native warmUp, its report 30 s later.
- [ ] Storefront: GET /v1/me/storefront → account storefront (2 letters), remembered; if different from the one in use,
      switch and rebuild every screen but Now Playing (cache cleared). A launch command waits for this check.
- [ ] Signed out later (Apple ended the session): 3 s grace; first try to recover the session (at most every 2 min);
      else pause, show sign-in, toast "Вход в Apple Music слетел — войдите снова".
- [ ] Sign-in screen: full screen, no tabs; "Apple Music" title (top 150, centred), line "Откроется вход Apple: ↑ ↓ —
      выбрать поле или кнопку, OK — ввести или нажать.", button "Войти" (white). One Apple window at a time; closed
      without signing in → back here after 2.5 s with toast "Вход не завершён — попробуйте ещё раз". Signed in → toast
      "Вы вошли в Apple Music", screens built, storefront checked.
- [ ] Diagnostics report (for bug reports): version, path, uptime, UA, languages, sign-in state (no tokens), cookie
      names, the sign-in log, failed Apple requests.

## tv_screens.js — tabs and detail pages

### Styles — lines 13–135
- [ ] Spotlight card (editorial): width 300 (var); label block 58 px tall: badge 10 px bold uppercase tracking 1.1 white 60%,
      title 15 px bold, subtitle 12 px white 60% (all ellipsis); art 300×(300/1.78), radius 16, margin-top 8, shadow 0 8 22
      black 30%; blurb over the art bottom (gradient to black 80%, 10.5 px, line 1.35, 2 lines). Focus: scale 1.05 + art
      shadow 0 14 32 black 50% + 3 px white 90% ring.
- [ ] "More" card: art shows a chevron 30 px white 60%, label "Ещё".
- [ ] Song tiles (gts): three rows sliding sideways together; tile 300×66, radius 16, padding 7/14/7/7, white 14% blur
      22, art 52×52 radius 10, title 14 px 600 (+ explicit mark), artist 12 px white 62%. Focus: rgb(255,250,242) 96%,
      black, scale 1.04, shadow 0 10 26 black 35%. Only the first of the three rows "snaps".
- [ ] Chips: gap 10, side padding 48, wrap; chip padding 9×18, pill, white 16% blur 18, 13 px, icon 15; selected: white
      34%, 600; focus: white bg, black, scale 1.06.
- [ ] Grid: rows of cards, gap 18, padding 10/48/6. Two columns of song rows: gap 12, side padding 36.
- [ ] Detail page (album/playlist): side panel left 56, top 22, width 300: cover 286×286 radius 18 shadow 0 18 46 black
      45%; name 24 px bold −0.4 line 1.22 two lines; by-line 15 px white 78%; meta 13 px white 60% (margin 6); notes
      12 px white 62% line 1.45 four lines (margin 10). The list sits right: margin-left 430, padding-right 48.
      Popularity dot (6 px, white 60%) before popular tracks.
- [ ] "More" pill (old style, now the Description button): kept only as reference.
- [ ] Hero (rooms): 230 tall; artist hero "big": 400 tall, image covers, positioned 30% (square portraits 22%), masked
      to fade: black to 46%, .5 at 70%, .12 at 86%, transparent at 96%; image enters opacity .7 s + scale 1.06→1 over
      2.4 s; scrim radial at left bottom; artist logo max 56% wide, max 120 tall, bottom-left, drop shadow, fades .5 s;
      name 54 px 800 −1 tracking line 1.04 shadow; facts line 14 px white 82%; text block left/right 56, bottom 22.
- [ ] Bio: 12.5 px line 1.5 white 70%, 3 lines (artist page: 2), max 760 wide, margin 0 48 16.
- [ ] Search box: 480×42, radius 14, white 16% blur, 15 px white 65%; focus: scale 1.03, rgb(255,250,242) 96%, black.
- [ ] "Find" button turns into a text field on OK (query shown up to 160 px); while finding the other buttons hide and
      the field grows to 300.
- [ ] Action buttons over a list: Play (white, with its word, 42 tall, 48 when focused, padding 0 22 0 18) then round
      42×42 icon buttons (icon 17) whose label opens to its measured width (--lbw) when focused (max-width .26 s
      cubic-bezier(.3,.7,.3,1), opacity .2 s, margin-left 8), padding 0 20 0 16 focused, 48 tall; they grow in layout,
      no scale; left-aligned, gap 8.
- [ ] Settings list rows: padding 16×56, square, 18 px 500, second line 13 px; focus white bg; check mark 11×20 3 px;
      section heads 13 px bold uppercase tracking .08em white 50%, padding 26/56/8.

### Shared pieces — lines 137–224
- [ ] Song shelf: up to 30 songs in three rows (song i in row i%3); OK plays all the shelf's songs from that one;
      hold → item menu; tint = artwork colour.
- [ ] playSongs(songs, i): native queue from i.
- [ ] Spotlight from an editorial element: its first content; wide art = editorialArtwork subscriptionHero / superHeroWide
      / storeFlowcase / staticDetailSquare / artwork (element's art merged over content's); badge = designBadge (or
      "Радио" for stations); title; subtitle artistName / curatorName / tagline; blurb designTag / notes.short; art
      600×338.
- [ ] Editorial children → shelves: a child with children that have contents → spotlight shelf; all songs → song shelf;
      all videos → 220×124 shelf; else 130 shelf (+ "Ещё" card opening the room when an editorial-element has ≥ 10).
      Uploaded videos left out everywhere.
- [ ] Loading → skeleton; then the built rows; nothing focusable → "Здесь пока пусто"; failure → error + retry.

### Home — lines 226–296
- [ ] Optional sources: each may fail alone (shown what works).
- [ ] Recommendations `/v1/me/recommendations?limit=20&include[personal-recommendation]=contents` (persisted).
- [ ] "Лучшее для вас" (w 180): the lead item of each music-recommendations row (not "made for you"), not repeated,
      max 10, captioned with its row's title; only when ≥ 3.
- [ ] Personal shelves (w 140): "Недавно прослушано" /v1/me/recent/played?limit=10; "Часто слушаете"
      /v1/me/history/heavy-rotation?limit=10; "Ваши плейлисты" /v1/me/library/playlists?limit=25&sort=-dateAdded;
      "Недавно добавлено" /v1/me/library/recently-added?limit=20. (Radio: "Ваши станции"
      /v1/me/recent/radio-stations?limit=20.)
- [ ] Then each recommendation row: all songs → song shelf; all videos → video shelf; else cards (w 160 for "made for
      you", else 130).
- [ ] "Клипы": music-video chart (limit 15) as a video shelf.
- [ ] Fewer than 2 shelves → charts ("Топ песен" song shelf, "Топ альбомов" w160, "Топ плейлистов" w160, limit 20);
      still fewer → the editorial "music" grouping's first tab.

### Browse — lines 298–310
- [ ] Editorial grouping name=music platform=web include=tabs extend=editorialArtwork art[url]=f limit[contents]=12.
- [ ] Recommendations (limit 12) whose title matches made for you/mix/station/for you → shelves w 160, first.
- [ ] Then the grouping tab's editorial shelves; fewer than 2 → charts.

### Radio — lines 312–327
- [ ] "Ваши станции", then editorial grouping 168577 (without "watch interviews"); if nothing: live stations
      (filter[featured]=apple-music-live-radio, limit 12) "Радио Apple Music" w 160; still nothing → error
      "Радио недоступно в вашем регионе".

### Room ("see all") — lines 329–353
- [ ] Title = item title; contents from /v1/editorial/{sf}/rooms/<id>?include=contents&extend=editorialArtwork
      &limit[contents]=100&platform=web (falls back to the item's own contents); all songs → song shelf; else grid of
      5 per row, card w 146.

### Library — lines 355–417
- [ ] Section chips (with icons): "Недавно добавленные" (recently-added, 25), "Плейлисты" (playlists 100 include
      catalog), "Альбомы" (albums 100), "Артисты" (artists 100 include catalog), "Песни" (songs 100); then "Find".
- [ ] Picking a chip: selected style, skeleton, spinner on the chip, cache 60 s; artists get catalog artwork (ids in
      batches of 20) and open as catalog artists; songs in two columns (OK plays the filtered list from there); others
      grid 5 × w 146. Empty → "Пусто"; filtered to nothing → "Ничего не найдено"; error → "Не удалось загрузить: <e>".
- [ ] Find filters by title, artist, curator, album (accent/case folded).
- [ ] Opens on "recent".
- [ ] Two columns of song rows (with art 80), each row of two a focus row.

### Song row — lines 428–439
- [ ] Optional popularity dot (or its empty space), optional number (trackNumber or index+1), optional art (80), title
      (+ explicit mark), second line "artist — album" (album only when asked; can be off), duration m:ss. OK → given
      action (index); hold → item menu. Rows carry id and catalogId to mark the playing song.

### Find in a list — lines 441–498
- [ ] Round "Найти" button (search icon); OK turns it into a text field (placeholder "Найти в списке") and opens the
      keyboard; the typed text (accent/case-folded) filters 250 ms after typing, Enter filters and leaves; Back leaves
      the field (keeping the text), ↑/↓ leave it. With text, the button shows the query (up to 160 px) instead of
      "Найти". While editing, the row's other buttons hide.
- [ ] Filtering a song list hides non-matching rows (by their whole text); none → "Ничего не найдено" line.
- [ ] The playing song is marked in every list of the screen (by id, catalogId), updated on item change.

### Search — lines 511–592
- [ ] History: last 12 terms (case-insensitive dedupe, newest first), stored; hold on a term deletes it (toast
      "Удалено из истории").
- [ ] Title "Поиск"; box (a button until OK, label "Поиск — нажмите OK, чтобы ввести"; placeholder
      "Артисты, альбомы, песни…"); typing searches 400 ms after; Enter (≥ 2 chars) saves to history and searches.
- [ ] Empty/short term → "Недавние" chips + hint "Удерживайте OK на чём угодно — появится меню." (margin-top 24).
- [ ] Results (types artists,songs,music-videos,albums,playlists,stations; limit 15): "Артисты" round w 110; "Песни"
      (first 10, two columns; OK plays the 15 songs from there); "Клипы" 220×124; "Альбомы"; "Плейлисты"; "Станции".
      Nothing → "Ничего не нашлось"; error "Поиск не удался: <e>". Only the latest search's answer is shown.

### Settings — lines 594–736 (keys and defaults: see tv_lyrics DEF)
- [ ] Rows: label + value line; OK changes; ←/→ adjust ranges/cycles; toggles show "Вкл"/"Выкл" (+ " · hint") and a
      check mark.
- [ ] Typed values edited in place (password field for secrets): Enter keeps, Back drops, ↑/↓ keep.
- [ ] Order: "Настройки" title; "Режим сайта" ("Сайт Apple Music с курсором. «Назад» вернёт сюда.") — native: drop or
      keep as WebView mode (decide); "Язык" (all names joined " · "; menu of languages, current ticked);
      "Токен Musixmatch" (secret; "Задан" / "Не задан — для перевода, если его нет у Apple");
      "Дополнительная строка" none/translation/romanization/both ("Нет", "Перевод", "Романизация",
      "Романизация и перевод"); "Язык перевода" (typed); "Задержка текста" ±50 ms with ←/→ ("+N мс  ‹ ›");
      "Предпочитать версии Explicit"; "Анимированные обложки"; "Показывать следующую песню"; "Анимированные миниатюры"
      (hint "Обложки и портреты оживают в карточках, альбомах и у артистов (больше трафика)"); "Логотип артиста"
      (hint "Имя в фирменном начертании, если артист загрузил его в Apple Music"); head "Качество анимаций": thumb
      "Миниатюры (главная и списки)", album "Обложка на странице альбома", player "Плеер", artist
      "Видео в профиле артиста" — each "Автоматически (<def>p)" or 360/480/720/960/1080/1440/2160 "p · принудительно";
      "Полноэкранная обложка"; "Dolby Atmos" ("Пространственное аудио (E-AC-3 JOC)"); "Качество звука": HE-AAC 64 kbps,
      "AAC 256 кбит/с (Стандарт)", "Lossless (ALAC 24-bit / 48 kHz)", "Hi-Res Lossless (ALAC 24-bit / 192 kHz)",
      "Максимальное (Авто Hi-Res)"; head "Клипы": "Видеоплеер" musickit/native (native UI: always native),
      "Поля вокруг видео" black/gray/white/blur ("Чёрные", "Серые", "Белые", "Размытая обложка видео");
      "Стиль субтитров" (summary; opens the style menu with a preview line); "Свой шрифт субтитров" (typed;
      "Не задан — имя шрифта, установленного на ТВ").
- [ ] Developer section (devMenu): "Для разработчиков"; "Статистика воспроизведения" ("Формат, кодек и битрейт поверх
      экрана"); "Подробная диагностика воспроизведения" ("Показывать шаги DRM, ключи и ошибки поверх плеера");
      "Диагностика обложек" ("Что нашлось для анимированной обложки"; last 12 lines or "Пока пусто — включите песню");
      "Хронология запуска" ("Шаги первого запуска и подвисания интерфейса"; sheet titled so, sub "encore");
      "Журнал диагностики DRM" ("Последние события Media3 / Widevine / Atmos"; last 18 lines);
      "Скрыть параметры разработчика" ("Снова: семь раз OK на вкладке настроек").
- [ ] "Обновить данные" ("Сбросить кэш подборок и медиатеки"; toast "Кэш сброшен"); "Выйти из Apple ID" (menu
      "Выйти из Apple ID?": "Отмена" / "Выйти" → sign out and restart).
- [ ] Footer 13 px: "Регион: <SF>" + " · Apple Music в браузере, интерфейс для пульта." (native: reword later).

### Detail pages — lines 738–
- [ ] Prefetch on dwell: album (catalog numeric): /albums/<id>?include=artists and /albums/<id>/tracks?limit=100
      &extend=popularity; playlists: catalog /playlists/<id> or library /me/library/playlists/<id> (p.…) and its
      /tracks?limit=100 (library: include=catalog).
- [ ] Side panel: cover 460 px art, name, by-line, meta, notes (short notes, or full); tint = artwork colour.
      Description sheet when full notes exist: title, artist/curator, full text, art.
- [ ] Animated cover over the side cover (motionUi on): place "album".
- [ ] Action buttons: "Слушать" (white) → play; "Перемешать" → play shuffled; "Артист" (person) → artist page (when
      known); "Найти" (when a list); "Описание" (info; when there is a description); "Ещё" (more) → item menu.

### Album — lines 799–873
- [ ] Library album (l.…): /v1/me/library/albums/<id>?include=catalog,tracks → its catalog album if any; else a plain
      numbered list of its tracks (no second line) + buttons with Find.
- [ ] Catalog: /albums/<id>?include=artists, /albums/<id>/tracks?limit=100&extend=popularity, and (optional)
      /albums/<id>?views=related-videos,more-by-artist,appears-on,you-might-also-like,other-versions.
- [ ] Meta: year · first genre · "<n> песен" (" песен" appended to the count).
- [ ] Notes missing → ask again with extend=editorialNotes, then the US store (1 h cache); found → set notes and add the
      "Описание" button before "Ещё".
- [ ] Popular dots: popularity ≥ cut, cut = max(pops[min(4, ⌊n/4⌋)], median + ε) when ≥ 4 values (sorted desc).
- [ ] Tracks: numbered, second line only when the track's artist differs from the album's; OK plays the album's songs
      from that track.
- [ ] Under the list: "Клипы" (album videos + related videos, unique) 220×124; "Ещё от <artist>"; "Другие версии";
      "Входит в"; "Вам может понравиться".
- [ ] Buttons: Play, Shuffle, Artist (the album's first artist), Find, Description, More.

### Playlist — lines 875–919
- [ ] Library (p.…) or catalog; by-line = curatorName (or the catalog playlist's).
- [ ] First 500 songs (5 pages of 100) shown at once; the rest keeps loading page by page (up to 200 pages, 60 ms
      apart, stops when the screen closes), rows appended, count "<n> песен…" while loading. The queue sees every song.
- [ ] Rows with art and "artist — album"; OK plays the playlist's songs from there.
- [ ] Animated cover only for catalog playlists.

### Artist — lines 921–1213
- [ ] Full-screen page (no top margin), ghost tab bar.
- [ ] Library artist (r.…) → its catalog artist.
- [ ] /artists/<id>?views=top-songs,top-music-videos,latest-release,full-albums,singles,featured-playlists,
      similar-artists&extend=artistBio,bornOrFormed,origin,editorialArtwork,editorialVideo,extendedAssetUrls,
      hasBiographyContent,hero,keyColor,plainEditorialNotes (fallback extend=editorialArtwork,editorialVideo,artistBio,
      bornOrFormed,origin).
- [ ] Tint = artwork colour. Hero art = editorialArtwork superHeroWide / storeFlowcase / bannerUber / artwork. Hero
      image size: screen width × density (max 2400, ≤ art width); wide (ratio > 1.3) keeps its ratio with crop "sr";
      square "bb" cropped around the face (position 22%).
- [ ] Facts line: origin · bornOrFormed · first genre.
- [ ] All albums paged (/artists/<id>/albums limit 100, up to 8 pages) merged with full-albums view; all videos
      (/artists/<id>/music-videos limit 25, 8 pages): top videos first, then the rest newest first.
- [ ] Single = isSingle or name ends "- Single"/"- EP"; compilations = isCompilation; each group newest first.
- [ ] Logo (setting artistLogo): from the API (any logo/wordmark/nameart/typography key, depth ≤ 5), else remembered
      (3 days a logo, 1 day "none"), else the public artist page (artistLogo / *Logo* object's mzstatic url, width,
      height; &quot; decoded); then cleaned (see Logos.kt); replaces the name, fades in. Timeline lines for each step.
- [ ] Logo URL: up to 2400 wide, height by ratio (or 0.4×), crop/format given. Variants: <w>x<h>.png, bb.png, bb.webp;
      originals a5.mzstatic.com/us/r1000/0/<path>, a1.mzstatic.com/r1000/0/<path>.
- [ ] Motion portrait (animated thumbnails on): from the API (wide) else the public page; place "artist".
- [ ] Bio = artistBio or full notes (plain); shown 2 lines; longer than 160 chars → "Об артисте" pill opening the sheet
      (title name, sub facts, art).
- [ ] Buttons (when top songs): "Популярное" (white, plays top songs) and "Перемешать" (shuffled top songs).
- [ ] Shelves: "Популярные песни" (song shelf), "Клипы" 220×124, "Последний релиз" w160, "Альбомы", "Синглы и EP"
      (or the singles view), "Сборники", "Плейлисты" (featured), "Похожие артисты" round w110.

## Settings store (tv_lyrics.js DEF, lines 15–50)
- [ ] Keys and defaults: mxm '' · extra 'none' · trlang 'es' · delay 0 · explicit true · anim true · full true ·
      atmos false · audioQuality 'aac_256' · stats false · videoEngine 'musickit' (native UI: native) · subfont '' ·
      verboseDiag false · videoScale 'fit' · devMenu false · videoBars 'black' · motionUi false · artistLogo false ·
      nextUp false · motionQThumb/Album/Player/Artist 'auto'.
- [ ] Stored as amtv.<key> (booleans '1'/'0'). delay clamped ±3000 and rounded to 50; trlang trimmed, lower-case,
      ≤ 12 chars, default 'es'.
- [ ] Side effects: explicit/trlang/extra/mxm → lyrics cache forgotten; explicit → animated-cover cache forgotten;
      full → Now Playing rebuilt; stats → overlay on/off; subfont → subtitle style refreshed; atmos/audioQuality →
      native audio settings; devMenu off → stats and verboseDiag off too.
- [ ] Migration: the native app reads the existing values once from the WebView's localStorage (amtv.*), so the
      user's settings carry over.

## tv_player.js — Now Playing (lines 1–1537)
Sizes in 1080p pixels: u = screen height / 1080 (clamped .45–2.2 of a CSS px → native: height/1080 of a device px).
- [ ] Two layouts: full (setting full, default; "Airplay Speaker" look) and classic/std (Apple TV lyrics screen).
- [ ] Background #08090d; colour field = the cover blurred into a 576×324 texture stretched to the screen, drifting
      slowly (moved at 10 Hz); dark grey #1b1c21 until the cover's field exists; a "bloom" layer.
- [ ] Shade: top 16% black fading by 22%, bottom 20% black from 78%.
- [ ] Full layout: the sharp cover owns the left 62% of the screen and fades into the field with opacity stops (share of
      screen width → opacity): .28→1, .32→.98, .36→.91, .40→.78, .44→.58, .48→.34, .52→.14, .56→.03, .60→0; two
      canvases cross-fade .9 s on song change; side gradient (transparent 40% → tint 12%).
- [ ] Waiting for the animated cover: ring 84 u (6 u border white 16%, top white 85%) spinning 1 s at 31%/50%.
- [ ] Animated cover video over the left 62% (full: clipped 3.5% at its right edge), fades .9 s; while it plays the
      stills and the side layer are not drawn; the glass blur lighter (14 u).
- [ ] Head (full): left 58.5%, right 70 u, top 112 u: LIVE pill (white 90%, dark text, 20 u bold tracking .14em,
      padding 3×14 u, margin-bottom 14 u); title 39 u / line 46 u bold −.01em, text shadow; sub row gap 20 u: artist 26 u
      / 34 u medium white 82%; Dolby Atmos logo 26 u tall (265:36) white 78% when Atmos plays. Long title/artist
      scroll as a marquee (fade swap).
- [ ] Clock top-right (56 u / 48 u), 30 u medium white 80%; fades out when idle (full layout only).
- [ ] Controls (full): glass panel left 58.5% − 40 u, right 3.9% − 40 u, bottom 48 u, padding 34/40/26 u, radius 54 u,
      white 17%→7% gradient over tint 30%, blur 40 u saturate 1.7, border white 20%, shadow 0 26 80 u black 36% +
      inset top line; idle: fades and drops 26 u (.9 s), else .45 s / .6 s.
      Row: favourite (sm), shuffle (sm), previous, play/pause (big), next, repeat (sm), lyrics (sm), more (sm), spread
      across. Buttons round 84 u (icon 42), big 108 (56), small 70 (34, white 72%); bg white 13% + 1 px inset white 14%;
      "on" white 27% (+ inset 32%); focus scale 1.14, white 95%, dark #0b0c10, shadow 0 14 36 u black 40%.
      Progress: margin-top 26 u, padding 10 u; bar 7 u (min 3 px; 13 u focused) white 28%, fill white 96%;
      times 22 u medium white 72% tabular, elapsed left, "-remaining" right.
- [ ] Classic layout: cover 27.5% of width, left 9.5%, top 20.5%, radius 16 u, shadow; title/artist centred under it
      (36/44 u, 30/38 u white 66%); lyrics right (left 43.7% − 70 u, right 4.5% − 40 u, top 30%, bottom 3%);
      controls bottom-right without glass: row fav, shuffle, prev, play, next, repeat (68 u, big 84 white), progress,
      second row lyrics, queue, more; accent colour (cover colour lifted to max channel ≥ .52) on fill and lyrics.
- [ ] Buttons: shuffle toggles (toast "Перемешивание включено"/"…выключено"); previous (restart after 8 s); play/pause;
      next; favourite (star; on/off via favorites API; toasts "Добавлено в избранное"/"Убрано из избранного"; failure
      "Не получилось: <e>"); repeat cycles off/one/all (toasts "Повтор выключен", "Повтор песни", "Повтор всего");
      lyrics toggles lyrics ↔ Up next (stored amtv.lyrics, default on); classic: lyrics and queue buttons.
- [ ] "•••" menu (title = song): "Создать станцию" (ra.<songId>), "Перейти к альбому", "Перейти к артисту" (one → page;
      several → menu "Артист"), "Показать авторов".
- [ ] Credits sheet "Авторы песни" (sub "song · artist", art): /v1/catalog/{sf}/songs/<id>/credits sections (title,
      people "name" + roles); else built: "Исполнение" (artist, "Исполнитель"), "Авторы песни" (lyrics writers +
      composerName split on , &), "О записи" (album "Альбом", label "Лейбл", year "Год", genres except Music/Música
      "Жанр", ISRC, copyright). Nothing → toast "Нет сведений об авторах".
- [ ] Cover|Video switch (when the song has a music video): pill at left 58.5%, top 34 u (hidden when idle); knob slides
      .32 s overshoot; labels "Обложка" (songs icon) / "Видео" (video icon) 24 u 650; OK → snapshot playback, open the
      video screen with resume; toast after 900 ms "«Назад» — вернуться к песне".
- [ ] Song info for the switch and menu: /songs/<id>?include=albums,artists and /songs/<id>/music-videos (30 min cache);
      none linked → search music videos by title+first artist, then title (limit 25), keeping only real matches (title
      variants without "(…)", "[…]", " - …" tails; any of the song's artists); pick the official one (scores: lyric 40,
      visualizer/audio/sped up/slowed/8d 30, live/acoustic/session/performance/behind/making of/teaser/trailer 20,
      vertical 10, official −5, title not the song's +3; lowest wins, ties by order).
- [ ] Scrubbing on the progress bar: ←/→ move a target 5 s (shown at once, fill glides .25 s, times update); the one
      real seek 600 ms after the last press; the target is trusted until reached (6 s max).
- [ ] Idle: controls hide after 5 s (15 s while on the progress bar); going idle moves focus to play/pause; with
      controls hidden ←/→ change tracks (← restarts after 8 s), OK/hold only wake, ↑/↓ wake and move. Back is not
      swallowed.
- [ ] Leaving the screen stops its animated cover (restarted 300 ms after coming back).
- [ ] "Сейчас ничего не играет" when nothing plays (36 u white 50%, centred).
- [ ] Clock "H:MM" (no leading zero on hours), updated on the minute.
- [ ] Playback clock interpolated between player updates (anchor + wall time while playing); shown position never steps
      back by < 1.5 s corrections (except while seeking); progress painted ≤ 10×/s only while controls show and when the
      fill moved ≥ ¼ px of 320.
- [ ] Cover pane (full): cover cropped to cover the pane (≤ 1280×1080 device px), alpha faded by PANE_FADE across the
      whole screen width (stops at x/screen); classic: square centre crop (27.5% of width, ≤ 1100 px).
- [ ] Colour field ("soft"): cover drawn 192 px wide × proportional height (48–384), box blur radius 14 ×2 (edges
      held), saturation 1.12 (classic 1.4) around Rec.709 luma; average colour and luma measured; cropped (centre) to
      576×324; box blur radius 22 ×2; ±1.5 noise; tint gradient from 40% (avg, alpha 0) to 100% (avg×.5, alpha .16);
      black ramp stops (x → alpha·f + extra·min(1, x + .25), max .7): .44→0, .5→.012, .56→.05, .64→.12, .74→.19,
      .88→.24, 1→.26 with f = 1 (classic .55), extra = max(0, luma − .55)·.4. (Rust: encore-core render.)
- [ ] Field cross-fades to a new song over 1.65 s (ease-out cubic).
- [ ] Field pose drifts with period 40 s: x = 1.3%·cos(.87a), y = 1.5%·sin(.69a), rotation .08°·sin(.57a),
      scale 1.08 + .018·sin(.71a), a = 2πt/40 (held at 0/0/0/1.08 while an animated cover's band is shown).
- [ ] Burn-in drift of the head, the lyrics column and the clock (classic: head, lyrics, cover): x = 12 px·sin(2πt/97),
      y = 8 px·sin(2πt/131 + 1.3), t from a random point in the last hour; 10 steps/s (20 while a marquee runs); held
      while an animated cover plays (full).
- [ ] Accent colours: bg luma; base = cover colour lifted to max channel ≥ .52; --acc = base mixed 60% toward white;
      --tint = base.
- [ ] New cover: drawn into the back canvas, faded in over the old (.9 s), old hidden after 1 s; field rebuilt from it.
      With animated covers on (full layout): only dark grey #1b1c21 + the ring while the animated cover is looked for
      (25 s at most, then the still).
- [ ] Opened because something started playing (calmNext): controls hidden at once (no animation), focus on play;
      otherwise controls shown. Arriving from the tab bar keeps focus there (Play is where Down lands).
