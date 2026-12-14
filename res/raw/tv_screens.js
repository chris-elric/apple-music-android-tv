// Screens of the TV interface: tabs (home, browse, radio, library, search, settings) and detail pages
// (album, playlist, artist, room). Each builder gets a screen {el, page, off} and fills s.page.
(function () {
  'use strict';
  const T = window.__tv;
  if (!T) return;
  const h = T.h, S = T.screens;
  const rel = (x, k) => (x && x.relationships && x.relationships[k] && x.relationships[k].data) || [];
  const attrs = (x) => (x && x.attributes) || {};
  const notVideo = (x) => !/uploaded-videos/.test((x && x.type) || '');
  const isVideo = (x) => /music-videos/.test((x && x.type) || '');

  T.css(`
.spot { flex: none; width: var(--w, 300px); transition: transform .15s ease-out; }
.spot .lb { height: 58px; overflow: hidden; }
.spot .bd { font-size: 10px; font-weight: 700; letter-spacing: 1.1px; color: rgba(255,255,255,.6); text-transform: uppercase; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.spot .tt { font-size: 15px; font-weight: 700; margin-top: 3px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.spot .st { font-size: 12px; color: rgba(255,255,255,.6); margin-top: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.spot .art { position: relative; width: var(--w, 300px); height: calc(var(--w, 300px) / 1.78); border-radius: 16px; overflow: hidden; background: rgba(255,255,255,.1); margin-top: 8px; box-shadow: 0 8px 22px rgba(0,0,0,.3); }
.spot .art img, .spot .art .noart { width: 100%; height: 100%; object-fit: cover; }
.spot .blurb { position: absolute; left: 0; right: 0; bottom: 0; padding: 26px 10px 8px; font-size: 10.5px; line-height: 1.35;
  background: linear-gradient(transparent, rgba(0,0,0,.8)); display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.spot.focus { transform: scale(1.05); }
.spot.focus .art { box-shadow: 0 14px 32px rgba(0,0,0,.5), 0 0 0 3px rgba(255,255,255,.9); }
.more .art { display: flex; align-items: center; justify-content: center; font-size: 30px; color: rgba(255,255,255,.6); }

/* Glass tiles: songs in three rows that slide sideways together. */
.gts { margin-bottom: 18px; }
.gts .vp { padding: 5px 0; }
.gt { flex: none; width: 300px; height: 66px; display: flex; align-items: center; gap: 12px; padding: 7px 14px 7px 7px; border-radius: 16px;
  background: rgba(255,255,255,.14); -webkit-backdrop-filter: blur(22px); backdrop-filter: blur(22px); transition: transform .15s, background-color .15s, color .15s; }
.gt img, .gt .noart { width: 52px; height: 52px; border-radius: 10px; flex: none; object-fit: cover; }
.gt .tx { flex: 1; min-width: 0; }
.gt .a { font-size: 14px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.gt .b { font-size: 12px; margin-top: 2px; color: rgba(255,255,255,.62); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.gt.focus { background: rgba(255,250,242,.96); color: #000; transform: scale(1.04); box-shadow: 0 10px 26px rgba(0,0,0,.35); }
.gt.focus .b { color: rgba(0,0,0,.55); }

.chips { display: flex; gap: 10px; padding: 0 48px 6px; flex-wrap: wrap; }
.chip { display: inline-flex; align-items: center; gap: 7px; padding: 9px 18px; border-radius: 999px; background: rgba(255,255,255,.16); -webkit-backdrop-filter: blur(18px); backdrop-filter: blur(18px);
  font-size: 13px; transition: transform .15s, background-color .15s, color .15s; }
.chip .ic { font-size: 15px; }
.chip.sel { background: rgba(255,255,255,.34); color: #fff; font-weight: 600; }
.chip.focus { background: #fff; color: #000; transform: scale(1.06); }
.grid { display: flex; gap: 18px; padding: 10px 48px 6px; }
.cols2 { display: flex; gap: 12px; padding: 0 36px; }
.cols2 .item { flex: 1; min-width: 0; }

.detail .side { position: absolute; left: 56px; top: 22px; width: 300px; }
.detail .side .cover { width: 286px; height: 286px; border-radius: 18px; overflow: hidden; background: rgba(255,255,255,.1); box-shadow: 0 18px 46px rgba(0,0,0,.45); }
.detail .side .cover img { width: 100%; height: 100%; object-fit: cover; }
.detail .side .nm { font-size: 24px; font-weight: 700; letter-spacing: -.4px; margin-top: 16px; line-height: 1.22; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.detail .side .by { font-size: 15px; color: rgba(255,255,255,.78); margin-top: 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.detail .side .meta { font-size: 13px; color: rgba(255,255,255,.6); margin-top: 6px; }
.detail .side .nt { font-size: 12px; color: rgba(255,255,255,.62); margin-top: 10px; line-height: 1.45; display: -webkit-box; -webkit-line-clamp: 4; -webkit-box-orient: vertical; overflow: hidden; }
.detail .side .cover { position: relative; }
/* "More": the whole description in a sheet (the side panel can't scroll) */
.more { display: inline-flex; align-items: center; gap: 6px; margin-top: 10px; padding: 6px 14px; border-radius: 999px; font-size: 12px; font-weight: 700;
  letter-spacing: .02em; color: rgba(255,255,255,.88); background: rgba(255,255,255,.12); border: 1px solid rgba(255,255,255,.12);
  -webkit-backdrop-filter: blur(20px); backdrop-filter: blur(20px); transition: transform .15s, background .15s; }
.more i { display: inline-flex; gap: 3px; }
.more i b { width: 4px; height: 4px; border-radius: 50%; background: currentColor; display: block; }
.more.focus { background: rgba(255,250,242,.96); color: #111; transform: scale(1.06); }
.more[hidden] { display: none; }
.detail .page { margin-left: 430px; padding-right: 48px; }
.detail .list { padding: 6px 0; }
.item .pop { width: 6px; height: 6px; border-radius: 50%; background: rgba(255,255,255,.6); flex: none; margin-right: -8px; }
.item .pop.off { visibility: hidden; }

.hero { position: relative; height: 230px; margin: -24px 0 18px; overflow: hidden; }
.hero img { width: 100%; height: 100%; object-fit: cover; object-position: center 30%; }
.hero .sh { position: absolute; inset: 0; background: linear-gradient(rgba(0,0,0,.05), rgba(0,0,0,.3) 55%, rgba(12,12,14,.92)); }
.hero .tx { position: absolute; left: 48px; right: 48px; bottom: 16px; }
.hero .nm { font-size: 38px; font-weight: 800; letter-spacing: -.5px; }
.hero .fx { font-size: 12.5px; color: rgba(255,255,255,.75); margin-top: 4px; }
/* Artist: the photo runs full width from the very top, under a navigation pill that fades away */
.artist .page { padding-top: 0; }
/* Artist header: the photo (or its motion portrait) dissolves into the page's own colour, which comes from the
   artist's artwork (T.tint), instead of ending on a dark band. */
.hero.big { height: 400px; margin: 0 0 6px; overflow: visible; }
.hero.big .media { position: absolute; inset: 0; overflow: hidden;
  -webkit-mask-image: linear-gradient(#000 0%, #000 46%, rgba(0,0,0,.5) 70%, rgba(0,0,0,.12) 86%, transparent 96%);
  mask-image: linear-gradient(#000 0%, #000 46%, rgba(0,0,0,.5) 70%, rgba(0,0,0,.12) 86%, transparent 96%); }
.hero.big .media img, .hero.big .media .mot { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; object-position: center 30%; }
.hero.big .media img { opacity: 0; transform: scale(1.06); transition: opacity .7s ease, transform 2.4s cubic-bezier(.2,.7,.2,1); }
.hero.big .media img.on { opacity: 1; transform: none; }
.hero.big .media img.sq { object-position: center 22%; }
.hero.big .scrim { position: absolute; left: 0; bottom: -45%; width: 75%; height: 110%; pointer-events: none;
  background: radial-gradient(ellipse 70% 60% at 8% 55%, rgba(0,0,0,.34), transparent 100%); }
.hero.big .logo { display: block; max-width: 56%; max-height: 120px; object-fit: contain; object-position: left bottom;
  filter: drop-shadow(0 4px 18px rgba(0,0,0,.35)); opacity: 0; transition: opacity .5s; }
.hero.big .logo.on { opacity: 1; }
.artist .bio { -webkit-line-clamp: 2; margin-bottom: 4px; }
.artist .biorow { margin: 0 48px 14px; }
.hero.big .sh { display: none; background:
  linear-gradient(180deg, rgba(0,0,0,.45) 0%, rgba(0,0,0,0) 26%),
  linear-gradient(180deg, rgba(12,12,14,0) 40%, rgba(12,12,14,.55) 70%, rgba(12,12,14,.96) 100%); }
.hero.big .tx { left: 56px; right: 56px; bottom: 22px; }
.hero.big .nm { font-size: 54px; font-weight: 800; letter-spacing: -1px; line-height: 1.04; text-shadow: 0 2px 18px rgba(0,0,0,.35); }
.hero.big .fx { font-size: 14px; margin-top: 8px; color: rgba(255,255,255,.82); }
.bio { margin: 0 48px 16px; font-size: 12.5px; line-height: 1.5; color: rgba(255,255,255,.7); display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; max-width: 760px; }

.sbox { margin: 0 48px 12px; width: 480px; height: 42px; border-radius: 14px; background: rgba(255,255,255,.16); -webkit-backdrop-filter: blur(20px); backdrop-filter: blur(20px); display: flex; align-items: center;
  padding: 0 16px; font-size: 15px; color: rgba(255,255,255,.65); transition: transform .15s; }
.sbox.focus { transform: scale(1.03); background: rgba(255,250,242,.96); color: #000; }
.sbox.focus input { color: #000; }
/* Find in this list: a button that turns into a text field on OK */
.btn.fbox input { background: transparent; border: 0; outline: 0; color: inherit; font: inherit; width: 100%; min-width: 0; padding: 0; margin-left: 10px; }
.btn.fbox .q { max-width: 160px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-left: 8px; }
/* the buttons over a list: Play with its word, the others round icons that open into their label when focused */
.btns.acts { justify-content: flex-start; align-items: center; gap: 8px; padding: 8px 0 10px; }
.btns.acts > .btn { transform-origin: left center; transition: background .18s, color .18s, padding .26s cubic-bezier(.3,.7,.3,1), height .26s cubic-bezier(.3,.7,.3,1), box-shadow .18s; }
.btns.acts > .btn.focus { transform: none; }
.btns.acts > .btn.red { height: 42px; }
.btns.acts > .btn.red.focus { height: 48px; padding: 0 22px 0 18px; }
.btns.acts > .btn.ico.focus { height: 48px; padding: 0 20px 0 16px; }
.btns.acts > * { flex-shrink: 0; }
.btns.acts .btn.red { padding: 10px 16px; }
.btn.ico { height: 42px; min-width: 42px; padding: 0 13px; gap: 0; justify-content: center; box-sizing: border-box;
  transition: transform .18s, background .18s, color .18s, padding .25s ease; }
.btn.ico .ic { font-size: 17px; }
.btn.ico .lb { max-width: 0; opacity: 0; overflow: hidden; white-space: nowrap; transition: max-width .26s cubic-bezier(.3,.7,.3,1), opacity .2s ease, margin .26s cubic-bezier(.3,.7,.3,1); }
.btn.ico.focus { padding: 0 18px 0 15px; }
.btn.ico.focus .lb { max-width: var(--lbw, 120px); opacity: 1; margin-left: 8px; }
.btns.finding > :not(.fbox) { display: none; }
.btns.finding .fbox { flex: 0 1 300px; justify-content: flex-start; padding: 0 20px; }
.msg.nofind { margin: 8px 48px; }
.sbox input { all: unset; flex: 1; color: #fff; font-size: 15px; caret-color: #fff; }
.set .item { margin: 0; padding: 16px 56px; border-radius: 0; font-size: 18px; font-weight: 500; }
.set .item .b { font-size: 13px; }
.set .item.focus { background: #fff; box-shadow: none; }
.set .item .ck { width: 11px; height: 20px; margin: -6px 4px 0 18px; border: solid currentColor; border-width: 0 3px 3px 0; transform: rotate(45deg); flex: none; opacity: 0; }
.set .item .ck.on { opacity: 1; }
.set .sethd { padding: 26px 56px 8px; font-size: 13px; font-weight: 700; letter-spacing: .08em; text-transform: uppercase; color: rgba(255,255,255,.5); }
`);

  // ---------------------------------------------------------------- shared pieces

  // A shelf of songs: OK plays all of them starting from the chosen one.
  function songShelf(title, songs) {
    songs = songs.filter((x) => x && x.attributes);
    if (!songs.length) return null;
    const rows = [[], [], []];
    songs.slice(0, 30).forEach((x, i) => {
      const a = attrs(x), t = h('div', { class: 'gt f', onok: () => T.playSongs(songs, i), onhold: () => T.itemMenu(x) },
        T.img(T.art(a.artwork, 112), 'th'),
        h('div', 'tx', h('div', 'a', a.name || '', a.contentRating === 'explicit' ? T.icon('explicit', 'ex') : null), h('div', 'b', a.artistName || '')));
      t._tint = a.artwork && a.artwork.bgColor;
      rows[i % 3].push(t);
    });
    return h('section', 'gts', title ? h('h2', null, title) : null,
      rows.filter((r) => r.length).map((r, i) => h('div', Object.assign({ class: 'vp row' }, i ? {} : { 'data-snap': '1' }), h('div', 'track', r))));
  }

  T.playSongs = async function (songs, i) {
    if (T.wantsNativeAudio && T.wantsNativeAudio() && songs[i || 0]) return T.playNativeQueue(songs, i || 0);
    const mk = T.mk(), el = T.cur();
    T.busy(true, el);
    try {
      mk.shuffleMode = 0;
      await mk.setQueue({ songs: songs.map((x) => x.id), startWith: i || 0, startPlaying: true });
      if (mk.playbackState !== 2) await mk.play();
      T.onPlay && T.onPlay(songs[i || 0]);
    } catch (e) {
      console.log('amtv playSongs', e);
      T.play(songs[i || 0]);
    } finally {
      T.busy(false, el);
    }
  };

  // Spotlight: wide editorial cards with a label block above (keeps every image on one line).
  function spotCard(el) {
    const a = attrs(el), ct = rel(el, 'contents')[0];
    if (!ct) return null;
    const ca = attrs(ct), ea = Object.assign({}, ca.editorialArtwork, a.editorialArtwork);
    const wide = ea.subscriptionHero || ea.superHeroWide || ea.storeFlowcase || ea.staticDetailSquare || ca.artwork || a.artwork;
    const notes = ca.editorialNotes || {};
    return h('div', { class: 'spot f', onok: () => T.activate(ct), onhold: () => T.itemMenu(ct) },
      h('div', 'lb', h('div', 'bd', a.designBadge || (ct.type === 'stations' ? T.t('Радио') : '')),
        h('div', 'tt', T.title(ct)), h('div', 'st', ca.artistName || ca.curatorName || notes.tagline || '')),
      h('div', { class: 'art', style: 'background:' + T.color(wide) },
        T.img(T.art(wide, 600, 338)), a.designTag || notes.short ? h('div', 'blurb', T.plain(a.designTag || notes.short)) : null));
  }

  function spotShelf(title, els) {
    const cards = els.map(spotCard).filter(Boolean);
    if (!cards.length) return null;
    return h('section', 'shelf row', title ? h('h2', null, title) : null,
      h('div', 'vp', h('div', { class: 'track', style: '--w:300px' }, cards)));
  }

  function moreCard(item) {
    return h('div', { class: 'card more f', onok: () => T.open('room', { item }) },
      h('div', 'art', T.icon('chevron')), h('div', 't1', T.t('Ещё')));
  }

  // An editorial grouping/room's children → shelves (spotlights, songs, albums/playlists/stations).
  function editorial(children) {
    const out = [];
    for (const k of children) {
      const a = attrs(k), title = a.name || a.title || '';
      const kids = rel(k, 'children'), contents = rel(k, 'contents').filter(notVideo);
      if (kids.length && rel(kids[0], 'contents').length) { out.push(spotShelf(title, kids)); continue; }
      if (!contents.length) continue;
      if (contents.every((x) => x.type === 'songs')) { out.push(songShelf(title, contents)); continue; }
      if (contents.every(isVideo)) { out.push(T.shelf(title, contents, { w: 220, h: 124 })); continue; }
      const shelf = T.shelf(title, contents, { w: 130 });
      if (shelf && k.type === 'editorial-elements' && contents.length >= 10) shelf.querySelector('.track').append(moreCard(k));
      out.push(shelf);
    }
    return out.filter(Boolean);
  }

  // Load, render, and handle errors the same way everywhere.
  function load(s, fn) {
    T.loading(s);
    const run = () => { return fn().then((nodes) => {
      s.page.replaceChildren(...[].concat(nodes).flat(Infinity).filter(Boolean));
      if (!s.page.querySelector('.f')) T.empty(s, T.t('Здесь пока пусто'));
      T.ready(s);
    }).catch((e) => T.fail(s, e, () => { T.loading(s); run(); })); };
    run();
  }

  // ---------------------------------------------------------------- tabs

  // Each source may fail on its own (no subscription, a region without the feature): what works is shown.
  const soft = (p) => p.catch((e) => { console.log('amtv soft', e && (e.errorCode || e.message)); return null; });
  const chartShelves = async () => {
    const r = await soft(T.api('/v1/catalog/{sf}/charts', { types: 'songs,albums,playlists', limit: 20 }, 0, true));
    const res = (r && r.results) || {};
    const out = [];
    const songs = res.songs && res.songs[0] && res.songs[0].data, albums = res.albums && res.albums[0] && res.albums[0].data,
      pls = res.playlists && res.playlists[0] && res.playlists[0].data;
    if (songs && songs.length) out.push(songShelf(T.t('Топ песен'), songs));
    if (albums && albums.length) out.push(T.shelf(T.t('Топ альбомов'), albums, { w: 160 }));
    if (pls && pls.length) out.push(T.shelf(T.t('Топ плейлистов'), pls, { w: 160 }));
    return out;
  };

  // The account's own shelves (history, library, stations): each is optional.
  const personal = async (want) => {
    const jobs = {
      recent: ['/v1/me/recent/played', { limit: 10 }, T.t('Недавно прослушано'), 140],
      heavy: ['/v1/me/history/heavy-rotation', { limit: 10 }, T.t('Часто слушаете'), 140],
      lib: ['/v1/me/library/playlists', { limit: 25, sort: '-dateAdded' }, T.t('Ваши плейлисты'), 140],
      added: ['/v1/me/library/recently-added', { limit: 20 }, T.t('Недавно добавлено'), 140],
      stations: ['/v1/me/recent/radio-stations', { limit: 20 }, T.t('Ваши станции'), 140],
    };
    const got = await Promise.all(want.map((k) => soft(T.api(jobs[k][0], jobs[k][1]))));
    return want.map((k, i) => {
      const items = ((got[i] && got[i].data) || []).filter((x) => x && x.attributes && notVideo(x));
      return items.length ? T.shelf(jobs[k][2], items, { w: jobs[k][3] }) : null;
    }).filter(Boolean);
  };

  S.home = function (s) {
    load(s, async () => {
      const r = await soft(T.api('/v1/me/recommendations', { limit: 20, 'include[personal-recommendation]': 'contents' }, 0, true));
      const recs = (r && r.data) || [];
      const rows = recs.map((x) => ({ title: T.title(x), kind: attrs(x).kind, items: rel(x, 'contents').filter(notVideo) }))
        .filter((x) => x.items.length);
      // "Top picks": the lead item of each recommendation row, captioned with that row's title.
      const seen = new Set(), picks = [];
      for (const x of rows) {
        if (x.kind !== 'music-recommendations' || /made for you/i.test(x.title)) continue;
        const it = x.items.find((i) => !seen.has(i.id));
        if (it) { seen.add(it.id); picks.push(Object.assign({}, it, { _sub: x.title })); }
        if (picks.length >= 10) break;
      }
      const out = [];
      if (picks.length >= 3) {
        const shelf = T.shelf(T.t('Лучшее для вас'), picks, { w: 180 });
        if (shelf) [...shelf.querySelectorAll('.t2')].forEach((t, i) => { t.textContent = picks[i]._sub; });
        out.push(shelf);
      }
      const mine = await personal(['recent', 'heavy', 'lib', 'added']);
      out.push(...mine);
      for (const x of rows) out.push(x.items.every((i) => i.type === 'songs') ? songShelf(x.title, x.items)
        : x.items.every(isVideo) ? T.shelf(x.title, x.items, { w: 220, h: 124 })
        : T.shelf(x.title, x.items, { w: /made for you/i.test(x.title) ? 160 : 130 }));
      const mvCharts = await soft(T.api('/v1/catalog/{sf}/charts', { types: 'music-videos', limit: 15 }, 0, true));
      const mvList = mvCharts && mvCharts.results && mvCharts.results['music-videos']
        && mvCharts.results['music-videos'][0] && mvCharts.results['music-videos'][0].data;
      if (mvList && mvList.length) out.push(T.shelf(T.t('Клипы'), mvList, { w: 220, h: 124 }));
      // No personal rows (no history yet, or the account's recommendations are unavailable): the catalog's own.
      if (out.filter(Boolean).length < 2) out.push(...await chartShelves());
      if (out.filter(Boolean).length < 2) {
        const g = await soft(T.api('/v1/editorial/{sf}/groupings', { name: 'music', platform: 'web', include: 'tabs', extend: 'editorialArtwork', 'limit[contents]': 12 }, 0, true));
        const tabs = g && g.data && g.data[0] && rel(g.data[0], 'tabs')[0];
        if (tabs) out.push(...editorial(rel(tabs, 'children')));
      }
      return out;
    });
  };

  S.browse = function (s) {
    load(s, async () => {
      const g = await soft(T.api('/v1/editorial/{sf}/groupings', { name: 'music', platform: 'web', include: 'tabs',
        extend: 'editorialArtwork', 'art[url]': 'f', 'limit[contents]': 12 }, 0, true));
      const tab = g && g.data && g.data[0] && rel(g.data[0], 'tabs')[0];
      const rr = await soft(T.api('/v1/me/recommendations', { limit: 12 }, 0, true));
      const mixes = ((rr && rr.data) || []).filter((x) => /made for you|mix|station|for you/i.test(T.title(x)));
      const out = mixes.map((x) => { const it = rel(x, 'contents').filter(notVideo); return it.length ? T.shelf(T.title(x), it, { w: 160 }) : null; }).filter(Boolean);
      if (tab) out.push(...editorial(rel(tab, 'children')));
      if (out.filter(Boolean).length < 2) out.push(...await chartShelves());
      return out;
    });
  };

  S.radio = function (s) {
    load(s, async () => {
      const out = await personal(['stations']);
      const g = await soft(T.api('/v1/editorial/{sf}/groupings/168577', { platform: 'web', include: 'tabs',
        extend: 'editorialArtwork', 'limit[contents]': 12 }, 0, true));
      const tab = g && g.data && g.data[0] && rel(g.data[0], 'tabs')[0];
      if (tab) out.push(...editorial(rel(tab, 'children').filter((k) => !/watch interviews/i.test(attrs(k).name || ''))));
      if (out.filter(Boolean).length < 1) {
        // The editorial page is not served: live stations and the genre stations straight from the catalog.
        const live = await soft(T.api('/v1/catalog/{sf}/stations', { 'filter[featured]': 'apple-music-live-radio', limit: 12 }, 0, true));
        if (live && live.data) out.push(T.shelf(T.t('Радио Apple Music'), live.data, { w: 160 }));
        if (!out.filter(Boolean).length) throw new Error(T.t('Радио недоступно в вашем регионе'));
      }
      return out;
    });
  };

  // "See all" pages: editorial rooms (a flat list) and groupings (shelves).
  S.room = function (s, p) {
    const x = p.item;
    load(s, async () => {
      const out = [h('h1', null, T.title(x) || attrs(x).name || '')];
      let items = rel(x, 'contents').filter(notVideo);
      try {
        const r = (await T.api('/v1/editorial/{sf}/rooms/' + x.id, { include: 'contents', extend: 'editorialArtwork',
          'limit[contents]': 100, platform: 'web' })).data[0];
        if (r) { out[0].textContent = T.title(r) || out[0].textContent; items = rel(r, 'contents').filter(notVideo); }
      } catch (e) { console.log('amtv room', e); }
      if (items.every((i) => i.type === 'songs')) out.push(songShelf('', items));
      else out.push(grid(items, 5, 146));
      return out;
    });
  };

  // Cards in rows of n, every row a focus row.
  function grid(items, n, w) {
    const rows = [];
    for (let i = 0; i < items.length; i += n) {
      rows.push(h('div', { class: 'grid row', style: '--w:' + w + 'px' }, items.slice(i, i + n).map((x) => T.card(x, { w }))));
    }
    return rows;
  }

  // Library: a row of section chips, the chosen section below.
  const LIB = [
    ['recent', T.t('Недавно добавленные'), '/v1/me/library/recently-added', { limit: 25 }],
    ['playlists', T.t('Плейлисты'), '/v1/me/library/playlists', { limit: 100, include: 'catalog' }],
    ['albums', T.t('Альбомы'), '/v1/me/library/albums', { limit: 100 }],
    ['artists', T.t('Артисты'), '/v1/me/library/artists', { limit: 100, include: 'catalog' }],
    ['songs', T.t('Песни'), '/v1/me/library/songs', { limit: 100 }],
  ];
  const LIB_ICON = { recent: 'recent', playlists: 'playlists', albums: 'albums', artists: 'artists', songs: 'songs' };
  S.library = function (s) {
    const body = h('div');
    const chips = h('div', 'chips row', LIB.map(([id, label]) => h('div', { class: 'chip f', onok: (el) => pick(id, el) }, T.icon(LIB_ICON[id]), label)));
    let section = null, all = [], query = '';
    // Find in the open section (title, artist, curator), from the same row as the section chips.
    const find = findButton((q) => { query = q; show(); });
    chips.append(find);
    s.page.append(chips, body);
    const matches = (x) => {
      if (!query) return true;
      const a = attrs(x);
      return fold([T.title(x), a.artistName, a.curatorName, a.albumName].filter(Boolean).join(' ')).includes(query);
    };
    function show() {
      const items = all.filter(matches);
      if (!all.length) return body.replaceChildren(h('div', 'msg', T.t('Пусто')));
      if (!items.length) return body.replaceChildren(h('div', 'msg', T.t('Ничего не найдено')));
      if (section === 'songs') body.replaceChildren(h('div', 'list', twoColumns(items, (x, i) => T.playSongs(items, i))));
      else body.replaceChildren(...grid(items, 5, 146));
    }
    function pick(id, chip) {
      section = id;
      chips.querySelectorAll('.chip').forEach((c, i) => c.classList.toggle('sel', LIB[i][0] === id));
      const [, , path, params] = LIB.find((l) => l[0] === id);
      body.replaceChildren(h('div', 'skel', [1, 2, 3, 4, 5].map(() => h('div'))));
      T.busy(true, chip);
      T.api(path, params, 60e3).finally(() => T.busy(false, chip)).then(async (r) => {
        if (section !== id) return;
        let items = (r.data || []).filter(notVideo);
        if (id === 'artists') items = await withArtistArt(items);
        all = items;
        show();
        T.ready(s);
      }).catch((e) => body.replaceChildren(h('div', 'msg err', T.t('Не удалось загрузить: ') + T.plain(e && (e.errorCode || e.message)))));
    }
    pick('recent');
    T.ready(s);
  };

  // Library artists come without pictures; the catalog has them (20 per request).
  async function withArtistArt(items) {
    const ids = items.map((x) => rel(x, 'catalog')[0] && rel(x, 'catalog')[0].id).filter(Boolean);
    const art = {};
    for (let i = 0; i < ids.length; i += 20) {
      try {
        const r = await T.api('/v1/catalog/{sf}/artists', { ids: ids.slice(i, i + 20).join(',') });
        for (const a of r.data || []) art[a.id] = attrs(a).artwork;
      } catch (e) { break; }
    }
    return items.map((x) => {
      const c = rel(x, 'catalog')[0];
      return c ? Object.assign({}, c, { attributes: Object.assign({}, attrs(c), { artwork: art[c.id] || attrs(c).artwork }) }) : x;
    });
  }

  // Song rows two to a line: one column wastes the width of a TV.
  function twoColumns(songs, onok) {
    const rows = [];
    for (let i = 0; i < songs.length; i += 2) {
      rows.push(h('div', 'cols2 row', songs.slice(i, i + 2).map((x, j) => songRow(x, i + j, onok, { art: true }))));
    }
    return rows;
  }

  function songRow(x, i, onok, opt) {
    const a = attrs(x);
    opt = opt || {};
    return h('div', { class: 'item f' + (opt.row ? ' row' : ''), 'data-id': x.id, 'data-cid': (a.playParams && a.playParams.catalogId) || '',
      onok: () => onok(x, i), onhold: () => T.itemMenu(x) },
      opt.pop != null ? h('i', 'pop' + (opt.pop ? '' : ' off')) : null,
      opt.num ? h('span', 'n', a.trackNumber || i + 1) : null,
      opt.art ? T.img(T.art(a.artwork, 80), 'th') : null,
      h('div', 'tx', h('div', 'a', a.name || '', a.contentRating === 'explicit' ? T.icon('explicit', 'ex') : null), opt.sub !== false ? h('div', 'b', [a.artistName, opt.album ? a.albumName : null].filter(Boolean).join(' — ')) : null),
      h('span', 'd', a.durationInMillis ? T.dur(a.durationInMillis) : ''));
  }
  T.songRow = songRow;

  // ---- Find in a list (album, playlist, library section): OK turns the button into a field, the TV keyboard
  // comes up, and onQuery gets the text as it is typed (accents and case ignored). Back/↑/↓ leave the field.
  const fold = (t) => String(t || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
  // A round button's label opens to exactly its own width, so the one closing and the one opening move together.
  const fitLabel = (el) => {
    const lb = el.querySelector('.lb, .q');
    if (lb) el.style.setProperty('--lbw', Math.ceil(lb.scrollWidth) + 'px');
  };
  T.fitLabel = fitLabel;

  function findButton(onQuery) {
    const input = h('input', { type: 'search', enterkeyhint: 'search', autocomplete: 'off', spellcheck: 'false',
      placeholder: T.t('Найти в списке') });
    const shown = () => (input.value.trim()
      ? [T.icon('search'), h('span', 'q', input.value.trim())]
      : [T.icon('search'), h('span', 'lb', T.t('Найти'))]);
    let editing = false, timer = 0;
    const btn = h('div', { class: 'btn ico f fbox', onfocus: fitLabel, onok: () => {
      if (!editing) {
        editing = true;
        btn.replaceChildren(T.icon('search'), input);
        const row = btn.closest('.btns');
        if (row) row.classList.add('finding');
      }
      input.focus();
      T.native.keyboard();
    } }, ...shown());
    const stop = () => {
      if (!editing) return;
      editing = false;
      input.blur();
      const row = btn.closest('.btns');
      if (row) row.classList.remove('finding');
      btn.replaceChildren(...shown());
    };
    btn._onkey = (k) => {
      if (k === 'back' && editing) { stop(); return true; }
      if (k === 'down' || k === 'up') stop();
      return false;
    };
    input.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(() => onQuery(fold(input.value)), 250); });
    input.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); onQuery(fold(input.value)); stop(); } });
    return btn;
  }
  // Hides the rows of a song list that do not match; a line says so when nothing does.
  function filterRows(list, q) {
    let shownN = 0;
    for (const r of list.children) {
      if (r.classList.contains('nofind')) continue;
      const ok = !q || fold(r.textContent).includes(q);
      r.hidden = !ok;
      if (ok) shownN++;
    }
    let none = list.querySelector('.nofind');
    if (!shownN) { if (!none) list.append(h('div', 'msg nofind', T.t('Ничего не найдено'))); }
    else if (none) none.remove();
  }
  T.findButton = findButton;

  // Mark the playing track in any list on this screen.
  function markNow(s) {
    const upd = () => {
      const np = T.p().nowPlayingItem;
      const id = np && np.id, cid = np && (np.songId || (np.attributes && np.attributes.playParams && np.attributes.playParams.catalogId));
      s.el.querySelectorAll('.item[data-id]').forEach((r) => r.classList.toggle('now', !!id && (r.dataset.id === id || r.dataset.id === cid || r.dataset.cid === id)));
    };
    T.on('nowPlayingItemDidChange', upd, s);
    upd();
  }

  // ---------------------------------------------------------------- search

  const HISTORY = 'amtv.search';
  const history = {
    get() { try { return JSON.parse(localStorage.getItem(HISTORY)) || []; } catch (e) { return []; } },
    add(t) {
      const l = [t].concat(this.get().filter((x) => x.toLowerCase() !== t.toLowerCase())).slice(0, 12);
      try { localStorage.setItem(HISTORY, JSON.stringify(l)); } catch (e) {}
    },
    del(t) { try { localStorage.setItem(HISTORY, JSON.stringify(this.get().filter((x) => x !== t))); } catch (e) {} },
  };

  S.search = function (s) {
    const input = h('input', { type: 'search', placeholder: T.t('Артисты, альбомы, песни…'), enterkeyhint: 'search' });
    const label = h('span', null, T.t('Поиск — нажмите OK, чтобы ввести'));
    const box = h('div', { class: 'sbox f row', onok: edit }, label);
    const body = h('div');
    s.page.append(h('h1', null, T.t('Поиск')), box, body);
    let timer = 0, seq = 0, editing = false;

    // The box is a button until OK: focusing a field on its own would pop the keyboard on every visit.
    function edit() {
      if (!editing) { editing = true; box.replaceChildren(input); }
      input.focus();
      T.native.keyboard();
    }
    function stop() {
      if (!editing) return;
      editing = false;
      input.blur();
      if (!input.value) box.replaceChildren(label);
    }
    box._onkey = (k) => {
      if (k === 'back' && editing && document.activeElement) { stop(); return true; }
      if (k === 'down' || k === 'up') stop();
      return false;
    };
    input.addEventListener('input', () => {
      clearTimeout(timer);
      timer = setTimeout(() => run(input.value.trim()), 400);
    });
    input.addEventListener('keydown', (e) => {
      if (e.key !== 'Enter') return;
      e.preventDefault();
      const t = input.value.trim();
      if (t.length >= 2) { history.add(t); run(t); }
      stop();
    });

    function recents() {
      const list = history.get();
      body.replaceChildren(...[list.length ? h('h2', { style: 'margin-top:10px' }, T.t('Недавние')) : null,
        list.length ? h('div', 'chips row', list.map((t) => h('div', { class: 'chip f',
          onok: () => { input.value = t; editing = true; box.replaceChildren(input); run(t); },
          onhold: () => { history.del(t); recents(); T.toast(T.t('Удалено из истории')); } }, t))) : null,
        h('div', { class: 'msg', style: 'margin-top:24px' }, T.t('Удерживайте OK на чём угодно — появится меню.'))].filter(Boolean));
    }

    async function run(term) {
      const my = ++seq;
      if (term.length < 2) return recents();
      try {
        const r = (await T.api('/v1/catalog/{sf}/search', { term, types: 'artists,songs,music-videos,albums,playlists,stations', limit: 15 })).results || {};
        if (my !== seq) return;
        const songs = (r.songs && r.songs.data) || [];
        const nodes = [
          T.shelf(T.t('Артисты'), (r.artists && r.artists.data) || [], { w: 110, round: true }),
          songs.length ? h('h2', { style: 'margin-top:8px' }, T.t('Песни')) : null,
          songs.length ? h('div', 'list', twoColumns(songs.slice(0, 10), (x, i) => T.playSongs(songs, i))) : null,
          T.shelf(T.t('Клипы'), (r['music-videos'] && r['music-videos'].data) || [], { w: 220, h: 124 }),
          T.shelf(T.t('Альбомы'), (r.albums && r.albums.data) || []),
          T.shelf(T.t('Плейлисты'), (r.playlists && r.playlists.data) || []),
          T.shelf(T.t('Станции'), (r.stations && r.stations.data) || []),
        ].filter(Boolean);
        body.replaceChildren(...(nodes.length ? nodes : [h('div', 'msg', T.t('Ничего не нашлось'))]));
      } catch (e) {
        if (my === seq) body.replaceChildren(h('div', 'msg err', T.t('Поиск не удался: ') + T.plain(e && (e.errorCode || e.message))));
      }
    }
    recents();
    T.ready(s);
  };

  // ---------------------------------------------------------------- settings

  S.settings = function (s) {
    const mk = T.mk();
    const item = (label, sub, run) => h('div', { class: 'item f row', onok: run }, h('div', 'tx', h('div', 'a', label), sub ? h('div', 'b', sub) : null));
    const cfg = T.cfg, onoff = (v) => (v ? T.t('Вкл') : T.t('Выкл'));
    // A card whose value changes with OK, and with left/right when it has a range.
    const card = (label, value, ok, adjust, check) => {
      const b = h('div', 'b', value());
      const ck = check ? h('span', 'ck') : null;
      const sync = () => { b.textContent = value(); if (ck) ck.classList.toggle('on', !!check()); };
      const el = h('div', { class: 'item f row', onok: () => { ok && ok(); sync(); } }, h('div', 'tx', h('div', 'a', label), b), ck);
      sync();
      el._onkey = (k) => {
        if (!adjust || (k !== 'left' && k !== 'right')) return false;
        adjust(k === 'right' ? 1 : -1);
        sync();
        return true;
      };
      return el;
    };
    const toggle = (label, key, hint) => card(label, () => onoff(cfg.get(key)) + (hint ? ' · ' + hint : ''), () => cfg.set(key, !cfg.get(key)), () => cfg.set(key, !cfg.get(key)), () => cfg.get(key));
    const cycle = (label, key, opts) => card(label, () => (opts.find((o) => o[0] === cfg.get(key)) || opts[0])[1], () => {
      const i = opts.findIndex((o) => o[0] === cfg.get(key));
      cfg.set(key, opts[(i + 1) % opts.length][0]);
    }, (d) => {
      const i = Math.max(0, opts.findIndex((o) => o[0] === cfg.get(key)));
      cfg.set(key, opts[(i + d + opts.length) % opts.length][0]);
    });
    // Text values (token, language code) are typed in place, like the search box; Enter keeps, Back drops.
    const typed = (label, key, secret, shown) => {
      const input = h('input', { type: secret ? 'password' : 'text', enterkeyhint: 'done', autocomplete: 'off', spellcheck: 'false' });
      const b = h('div', 'b', shown());
      let editing = false;
      const el = h('div', { class: 'item f row', onok: () => {
        if (editing) return;
        editing = true;
        input.value = secret ? '' : String(cfg.get(key));
        b.replaceChildren(input);
        input.focus();
        T.native.keyboard();
      } }, h('div', 'tx', h('div', 'a', label), b));
      const done = (save) => {
        if (!editing) return;
        editing = false;
        if (save) cfg.set(key, input.value.trim());
        input.blur();
        b.replaceChildren(shown());
      };
      input.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); done(true); } });
      el._onkey = (k) => {
        if (k === 'back' && editing) { done(false); return true; }
        if ((k === 'up' || k === 'down') && editing) done(true);
        return false;
      };
      return el;
    };
    // Subtitle style: a summary of the current one; OK opens the style menu, whose preview line shows each change.
    const subItem = () => {
      const b = h('div', 'b', T.subStyle ? T.subStyle.summary() : '');
      const el = h('div', { class: 'item f row', onok: () => T.subStyle && T.subStyle.menu() },
        h('div', 'tx', h('div', 'a', T.t('Стиль субтитров')), b));
      if (T.subStyle) s.off.push(T.subStyle.listen(() => { b.textContent = T.subStyle.summary(); }));
      return el;
    };
    const now = [
      typed(T.t('Токен Musixmatch'), 'mxm', true, () => (cfg.get('mxm') ? T.t('Задан') : T.t('Не задан — для перевода, если его нет у Apple'))),
      cycle(T.t('Дополнительная строка'), 'extra', [['none', T.t('Нет')], ['translation', T.t('Перевод')], ['romanization', T.t('Романизация')], ['both', T.t('Романизация и перевод')]]),
      typed(T.t('Язык перевода'), 'trlang', false, () => String(cfg.get('trlang'))),
      card(T.t('Задержка текста'), () => (cfg.get('delay') > 0 ? '+' : '') + cfg.get('delay') + ' ' + T.t('мс') + '  ‹ ›', null, (d) => cfg.set('delay', cfg.get('delay') + d * 50)),
      toggle(T.t('Предпочитать версии Explicit'), 'explicit'),
      toggle(T.t('Анимированные обложки'), 'anim'),
      toggle(T.t('Показывать следующую песню'), 'nextUp'),
      toggle(T.t('Анимированные миниатюры'), 'motionUi', T.t('Обложки и портреты оживают в карточках, альбомах и у артистов (больше трафика)')),
      toggle(T.t('Логотип артиста'), 'artistLogo', T.t('Имя в фирменном начертании, если артист загрузил его в Apple Music')),
      // Animated covers only (music videos have their own quality in the player).
      h('div', 'sethd', T.t('Качество анимаций')),
      ...[['thumb', 'Миниатюры (главная и списки)'], ['album', 'Обложка на странице альбома'], ['player', 'Плеер'], ['artist', 'Видео в профиле артиста']].map(([place, label]) => {
        const [key, def] = T.art2.QUALITY[place];
        return cycle(T.t(label), key, [['auto', T.t('Автоматически') + ' (' + def + 'p)'],
          ...['360', '480', '720', '960', '1080', '1440', '2160'].map((p) => [p, p + 'p · ' + T.t('принудительно')])]);
      }),
      toggle(T.t('Полноэкранная обложка'), 'full'),
      toggle('Dolby Atmos', 'atmos', T.t('Пространственное аудио (E-AC-3 JOC)')),
      cycle(T.t('Качество звука'), 'audioQuality', [
        ['aac_64', 'HE-AAC 64 kbps'],
        ['aac_256', T.t('AAC 256 кбит/с (Стандарт)')],
        ['alac_lossless', 'Lossless (ALAC 24-bit / 48 kHz)'],
        ['alac_hires', 'Hi-Res Lossless (ALAC 24-bit / 192 kHz)'],
        ['highest', T.t('Максимальное (Авто Hi-Res)')],
      ]),
      h('div', 'sethd', T.t('Клипы')),
      cycle(T.t('Видеоплеер'), 'videoEngine', [
        ['musickit', T.t('MusicKit — веб-плеер Apple')],
        ['native', T.t('Встроенный — Media3 (экспериментальный)')],
      ]),
      cycle(T.t('Поля вокруг видео'), 'videoBars', [
        ['black', T.t('Чёрные')],
        ['gray', T.t('Серые')],
        ['white', T.t('Белые')],
        ['blur', T.t('Размытая обложка видео')],
      ]),
      subItem(),
      typed(T.t('Свой шрифт субтитров'), 'subfont', false,
        () => (cfg.get('subfont') ? cfg.get('subfont') : T.t('Не задан — имя шрифта, установленного на ТВ'))),
    ];
    s.page.append(h('h1', null, T.t('Настройки')), h('div', 'list set',
      item(T.t('Режим сайта'), T.t('Сайт Apple Music с курсором. «Назад» вернёт сюда.'), () => T.site()),
      // Every language under its own name: the item can be found from any of them, and each is one step away.
      item(T.t('Язык'), T.LANGS.map((l) => l[1]).join(' · '), () => T.menu(T.t('Язык'), T.LANGS.map(([id, name]) => (
        { label: name, on: id === T.lang, run: () => { if (id !== T.lang) T.setLang(id); } })))),
      ...now,
      // Developer options: shown only after OK seven times on the Settings tab (tv_core.js, devTap).
      ...(cfg.get('devMenu') ? [
        h('div', 'sethd', T.t('Для разработчиков')),
        toggle(T.t('Статистика воспроизведения'), 'stats', T.t('Формат, кодек и битрейт поверх экрана')),
        toggle(T.t('Подробная диагностика воспроизведения'), 'verboseDiag', T.t('Показывать шаги DRM, ключи и ошибки поверх плеера')),
        item(T.t('Диагностика обложек'), T.t('Что нашлось для анимированной обложки'), () => T.menu(T.t('Диагностика обложек'),
          (T.art2.diag.length ? T.art2.diag.slice(-12) : [T.t('Пока пусто — включите песню')]).map((l) => ({ label: l, run: () => {} })))),
        item(T.t('Хронология запуска'), T.t('Шаги первого запуска и подвисания интерфейса'), () => {
          const lines = T.tl && T.tl.list.length ? T.tl.list.slice() : [T.t('Пока пусто — включите песню')];
          const body = h('div', 'cred', ...lines.map((l) => h('div', 'crr', h('span', null, l))));
          T.sheet(T.t('Хронология запуска'), 'encore', body);
        }),
        item(T.t('Журнал диагностики DRM'), T.t('Последние события Media3 / Widevine / Atmos'), () => {
          const raw = (T.native.getPlaybackDiag && T.native.getPlaybackDiag()) || '';
          const lines = raw ? raw.split('\n').slice(-18) : [T.t('Пока пусто — включите песню')];
          T.menu(T.t('Журнал диагностики DRM'), lines.map((l) => ({ label: l, run: () => {} })));
        }),
        item(T.t('Скрыть параметры разработчика'), T.t('Снова: семь раз OK на вкладке настроек'), () => {
          cfg.set('devMenu', false);
          T.toast(T.t('Параметры разработчика скрыты'));
          if (T.rebuildTab) T.rebuildTab('settings');
        }),
      ] : []),
      item(T.t('Обновить данные'), T.t('Сбросить кэш подборок и медиатеки'), () => { T.forget(''); T.toast(T.t('Кэш сброшен')); }),
      item(T.t('Выйти из Apple ID'), null, () => T.menu(T.t('Выйти из Apple ID?'), [
        { label: T.t('Отмена'), run: () => {} },
        { label: T.t('Выйти'), run: () => mk.unauthorize().then(() => location.reload()) }]))),
      h('div', { class: 'msg', style: 'margin-top:30px;font-size:13px' },
        T.t('Регион: ') + T.sf().toUpperCase() + T.t(' · Apple Music в браузере, интерфейс для пульта.')));
    T.ready(s);
  };

  // ---------------------------------------------------------------- detail pages

  // The same first requests the album/playlist pages make (same keys → served from the cache).
  T.prefetch = function (x) {
    const quiet = (p) => p.catch(() => {});
    if (x.type === 'albums' && /^\d+$/.test(x.id)) {
      quiet(T.api('/v1/catalog/{sf}/albums/' + x.id, { include: 'artists' }));
      quiet(T.api('/v1/catalog/{sf}/albums/' + x.id + '/tracks', { limit: 100, extend: 'popularity' }));
    } else if (x.type === 'playlists' || x.type === 'library-playlists') {
      const lib = /^p\./.test(x.id);
      const base = lib ? '/v1/me/library/playlists/' + x.id : '/v1/catalog/{sf}/playlists/' + x.id;
      quiet(T.api(base, {}));
      quiet(T.api(base + '/tracks', { limit: 100, include: lib ? 'catalog' : undefined }));
    }
  };

  function detailFrame(s, x, by, onBy) {
    s.el.classList.add('detail');
    const a = attrs(x);
    s.tint = a.artwork && a.artwork.bgColor;
    const side = h('div', 'side',
      h('div', { class: 'cover', style: 'background:' + T.color(a.artwork) }, T.img(T.art(a.artwork, 460))),
      h('div', 'nm', T.title(x)), by ? h('div', 'by', by) : null, h('div', 'meta'), h('div', 'nt'));
    s.el.insertBefore(side, s.page);
    setNotes(side, x, a);
    return side;
  }
  // The side panel shows four lines; when there is more, a "More" pill (↑ from the buttons) opens all of it.
  const fullNotes = (a) => {
    const n = a && (a.editorialNotes || a.description);
    return !n ? '' : typeof n === 'string' ? n : (n.standard || n.short || '');
  };
  function setNotes(side, x, a) {
    const nt = side.querySelector('.nt');
    const short = T.plain(T.notes(a)), full = T.plain(fullNotes(a));
    nt.textContent = short || full;
    side._sheet = full ? () => T.sheet(T.title(x), a.artistName || a.curatorName || '', full, a.artwork) : null;
  }
  // Animated thumbnails: the album's / playlist's motion cover over the still in the side panel.
  function sideMotion(s, side, x) {
    if (!T.motionUi || !T.motionUi.on()) return;
    T.motionUi.find(x, 'square').then((url) => {
      if (!url || s.closed) return;
      s.off.push(T.motionUi.play(side.querySelector('.cover'), url, 'album'));
    });
  }

  // opt.list: the song list to search in (adds a Find button); opt.artist: the album's artist (a button to their page).
  function actions(x, tracks, opt) {
    opt = opt || {};
    const ico = (icon, label, run) => h('div', { class: 'btn ico f', onok: run, onfocus: fitLabel }, T.icon(icon), h('span', 'lb', label));
    return h('div', 'btns acts row',
      h('div', { class: 'btn red f', onok: () => T.play(x) }, T.icon('play'), T.t('Слушать')),
      ico('shuffle', T.t('Перемешать'), () => T.play(x, { shuffle: true })),
      opt.artist ? ico('person', T.t('Артист'), () => T.open('artist', { item: opt.artist })) : null,
      opt.list ? findButton((q) => filterRows(opt.list, q)) : null,
      opt.info && opt.info._sheet ? h('div', { class: 'btn ico f info', onok: () => opt.info._sheet(), onfocus: fitLabel }, T.icon('info'), h('span', 'lb', T.t('Описание'))) : null,
      ico('more', T.t('Ещё'), () => T.itemMenu(x)));
  }

  // Album: catalog id (numeric) or library (l.…, resolved to the catalog when it has one).
  S.album = function (s, p) {
    let x = p.item;
    const side = detailFrame(s, x, attrs(x).artistName);
    load(s, async () => {
      if (/^l\./.test(x.id)) {
        const lib = (await T.api('/v1/me/library/albums/' + x.id, { include: 'catalog,tracks' })).data[0];
        const c = rel(lib, 'catalog')[0];
        if (c) x = c;
        else {
          const ltracks = rel(lib, 'tracks');
          const llist = h('div', 'list', ltracks.map((t, i) => songRow(t, i, (_, j) => (T.wantsNativeAudio && T.wantsNativeAudio() ? T.playNativeQueue(ltracks, j) : T.play(lib, { startWith: j })), { num: true, sub: false, row: true })));
          return [actions(lib, ltracks, { list: llist }), llist];
        }
      }
      const [al, tr, more] = await Promise.all([
        T.api('/v1/catalog/{sf}/albums/' + x.id, { include: 'artists' }),
        T.api('/v1/catalog/{sf}/albums/' + x.id + '/tracks', { limit: 100, extend: 'popularity' }),
        // More around the album: its videos, more by the artist, where it appears, what else you may like.
        soft(T.api('/v1/catalog/{sf}/albums/' + x.id, { views: 'related-videos,more-by-artist,appears-on,you-might-also-like,other-versions' })),
      ]);
      const album = al.data[0], a = attrs(album);
      const tracks = (tr.data || []).filter((t) => t.type === 'songs');
      const albumVideos = (tr.data || []).filter((t) => /music-videos/.test(t.type || ''));
      const mv = (more && more.data && more.data[0] && more.data[0].views) || {};
      const mview = (k) => (mv[k] && mv[k].data) || [];
      sideMotion(s, side, album);
      side.querySelector('.meta').textContent = [String(a.releaseDate || '').slice(0, 4), (a.genreNames || [])[0], tracks.length + T.t(' песен')]
        .filter(Boolean).join(' · ');
      setNotes(side, album, a);
      if (!fullNotes(a)) {
        // Some answers come without the notes: asked again for them, then in the US store (English) as a last resort.
        (async () => {
          for (const [sf, params] of [[null, { extend: 'editorialNotes' }], ['us', {}]]) {
            const r = await soft(T.api('/v1/catalog/' + (sf || '{sf}') + '/albums/' + album.id, params, 60 * 60e3));
            const na = r && r.data && r.data[0] && r.data[0].attributes;
            if (na && fullNotes(na)) {
              if (s.closed) return;
              setNotes(side, album, Object.assign({}, a, { editorialNotes: na.editorialNotes, description: na.description }));
              const row = s.page.querySelector('.btns.acts');
              if (row && side._sheet && !row.querySelector('.info')) {
                const b = h('div', { class: 'btn ico f info', onok: () => side._sheet(), onfocus: fitLabel }, T.icon('info'), h('span', 'lb', T.t('Описание')));
                const more = row.lastElementChild;
                row.insertBefore(b, more);
              }
              return;
            }
          }
          T.art2 && T.art2.log('album ' + album.id + ': no notes (' + Object.keys(a).join(',').slice(0, 160) + ')');
        })();
      }
      const artist = rel(album, 'artists')[0];
      if (artist) {
        const by = side.querySelector('.by');
        if (by) by.textContent = a.artistName;
      }
      // Popular dots: top quarter of this album by Apple's popularity, at most 5, above the median.
      const pops = tracks.map((t) => attrs(t).popularity).filter((v) => v != null).sort((m, n) => n - m);
      const cut = pops.length >= 4 ? Math.max(pops[Math.min(4, Math.floor(pops.length / 4))], pops[Math.floor(pops.length / 2)] + 1e-9) : Infinity;
      const list = tracks.map((t, i) => songRow(t, i, (_, j) => (T.wantsNativeAudio && T.wantsNativeAudio() ? T.playNativeQueue(tracks, j) : T.play(album, { startWith: j })),
        { num: true, sub: attrs(t).artistName !== a.artistName, row: true, pop: attrs(t).popularity >= cut }));
      // The artist is a button up with the others (it used to sit below the last track only).
      const listEl = h('div', 'list', list);
      const vids = new Map();
      for (const v of albumVideos.concat(mview('related-videos'))) if (!vids.has(v.id)) vids.set(v.id, v);
      const out = [actions(album, tracks, { list: listEl, artist, info: side }), listEl,
        T.shelf(T.t('Клипы'), [...vids.values()], { w: 220, h: 124 }),
        T.shelf(T.t('Ещё от ') + (a.artistName || ''), mview('more-by-artist')),
        T.shelf(T.t('Другие версии'), mview('other-versions')),
        T.shelf(T.t('Входит в'), mview('appears-on')),
        T.shelf(T.t('Вам может понравиться'), mview('you-might-also-like')),
      ].filter(Boolean);
      markNow(s);
      return out;
    });
  };

  S.playlist = function (s, p) {
    const x = p.item;
    const side = detailFrame(s, x, attrs(x).curatorName || (rel(x, 'catalog')[0] && attrs(rel(x, 'catalog')[0]).curatorName));
    load(s, async () => {
      const lib = /^p\./.test(x.id);
      const base = lib ? '/v1/me/library/playlists/' + x.id : '/v1/catalog/{sf}/playlists/' + x.id;
      const pl = (await T.api(base, {})).data[0];
      // The first 500 songs show at once; a longer playlist (Favourite Songs can hold thousands) goes on
      // loading page by page afterwards, rows appended and the count updated (it used to stop at 500).
      const params = { limit: 100, include: lib ? 'catalog' : undefined };
      let tracks = [], next = base + '/tracks', guard = 0;
      while (next && guard++ < 5) {
        const r = await T.api(next, next.includes('offset') ? {} : params);
        tracks = tracks.concat((r.data || []).filter(notVideo));
        next = r.next;
      }
      const a = attrs(pl);
      const meta = side.querySelector('.meta');
      const count = () => { meta.textContent = tracks.length + T.t(' песен') + (next ? '…' : ''); };
      count();
      setNotes(side, pl, a);
      if (!lib) sideMotion(s, side, pl);
      const row = (t, i) => songRow(t, i, (_, j) => (T.wantsNativeAudio && T.wantsNativeAudio() ? T.playNativeQueue(tracks, j) : T.play(pl, { startWith: j })), { art: true, row: true, album: true });
      const list = tracks.map(row);
      markNow(s);
      const listEl = h('div', 'list', list);
      if (next) (async () => {
        while (next && guard++ < 200 && s.el.isConnected) {          // stops if the screen is closed
          let r = null;
          try { r = await T.api(next, {}); } catch (e) { break; }
          const more = ((r && r.data) || []).filter(notVideo);
          const from = tracks.length;
          tracks.push(...more);                                // the same array: the queue sees every song
          next = r && r.next;
          listEl.append(...more.map((t, k) => row(t, from + k)));
          count();
          await new Promise((res) => setTimeout(res, 60));     // let the TV breathe between pages
        }
        next = null;
        count();
        markNow(s);
      })();
      return [actions(pl, tracks, { list: listEl, info: side }), listEl];
    });
  };

  // The artist's picture at the size the screen shows it: editorial banners keep their own shape (no
  // stretching a 460 px strip), the square photo is fetched square and cropped by CSS around the face.
  function heroImage(art) {
    if (!art || !art.url) return null;
    const W = Math.min(2400, Math.round((window.innerWidth || 960) * (window.devicePixelRatio || 2)));
    const ratio = art.width && art.height ? art.width / art.height : 1;
    const wide = ratio > 1.3;
    const w = Math.min(W, art.width || W), hgt = wide ? Math.round(w / ratio) : w;
    const url = art.url.replace('{w}', w).replace('{h}', hgt).replace('{c}', wide ? 'sr' : 'bb').replace('{f}', 'jpg');
    const img = h('img', { class: wide ? '' : 'sq', src: url, decoding: 'async', alt: '' });
    img.onload = () => img.classList.add('on');
    if (img.complete && img.naturalWidth) img.classList.add('on');
    return img;
  }

  // The artist's logo (a transparent picture of their name, Apple Music for Artists since iOS 27): not in the
  // documented attributes, so any editorial artwork whose key says logo / wordmark is taken.
  // An artist's logo in the API answer: an artwork under a logo-named key (musicContentColorLogoTrimmed in
  // editorialArtwork, or inside hero…), at any depth.
  function findLogo(obj, depth) {
    if (!obj || typeof obj !== 'object' || (depth || 0) > 5) return null;
    for (const k of Object.keys(obj)) {
      const v = obj[k];
      if (/logo|wordmark|nameart|typography/i.test(k) && v && typeof v === 'object' && v.url) return { key: k, art: v };
    }
    for (const k of Object.keys(obj)) {
      const v = obj[k];
      if (v && typeof v === 'object') { const f = findLogo(v, (depth || 0) + 1); if (f) return f; }
    }
    return null;
  }
  // A logo address from Apple's template, at up to 2400 px wide (1500 was soft on the TV), with the crop code and
  // format given: some of these keep the transparency, others come back laid on white.
  function logoUrl(art, c, f) {
    if (!art || !art.url) return null;
    const w = Math.min(art.width || 2400, 2400), hh = art.width && art.height ? Math.round(w * art.height / art.width) : Math.round(w * 0.4);
    return art.url.replace('{w}', w).replace('{h}', hh).replace('{c}', c == null ? 'bb' : c).replace('{f}', f || 'png');
  }
  // The public artist page carries the header's data (artistDetailHeader → artistLogo) in its serialized data.
  function logoFromPage(html) {
    if (!html) return null;
    if (!/"artistLogo/.test(html) && /&quot;artistLogo/.test(html)) html = html.replace(/&quot;/g, '"');
    const re = /"(?:artistLogo|musicContentColorLogoTrimmed|[A-Za-z]*[Ll]ogo[A-Za-z]*)"\s*:\s*\{/g;
    let m;
    while ((m = re.exec(html))) {
      const chunk = html.slice(m.index, m.index + 1500);
      const u = /"url"\s*:\s*"([^"]+)"/.exec(chunk);
      if (!u) continue;
      const url = u[1].replace(/\\u002F/gi, '/').replace(/\\\//g, '/');
      if (!/^https:\/\/[a-z0-9.-]*mzstatic\.com\//.test(url)) continue;
      const w = /"width"\s*:\s*(\d+)/.exec(chunk), hh = /"height"\s*:\s*(\d+)/.exec(chunk);
      return { url, width: w ? +w[1] : 0, height: hh ? +hh[1] : 0 };
    }
    return null;
  }
  // What the page said, per artist: a logo for 3 days, "none" for 1 day (pages are megabytes; not every visit).
  function logoMemo(id, url) {
    const k = 'amtv.logo2.' + id;
    try {
      if (url === undefined) {
        const v = JSON.parse(localStorage.getItem(k) || 'null');
        if (!v || Date.now() - v.t > (v.u ? 3 : 1) * 864e5) return undefined;
        return v.u || null;
      }
      localStorage.setItem(k, JSON.stringify({ u: url, t: Date.now() }));
    } catch (e) { /* storage unavailable */ }
    return undefined;
  }

  // Apple's logo as Apple sends it. The same template can be asked for in several ways, and some come back laid on
  // white (white lettering then vanishes: Olivia Rodrigo's "OR"). Each is looked at in a 64 px copy and the first
  // that is still transparent is shown untouched, in its own colours. Only if all are flattened is the background
  // removed (keeping the lettering's colours). Resolves { src, note }; src null when nothing can be shown.
  function cleanLogo(art) {
    const tries = [];
    const add = (label, url) => { if (url && !tries.some((t) => t.url === url)) tries.push({ label, url }); };
    // Some templates come with the ending already fixed (".../{w}x{h}bb.jpg"): a JPEG has no transparency, so the
    // last segment is rewritten here rather than through the template's {c}/{f}.
    const base = logoUrl(art, 'bb', 'png');
    const seg = /^(.*\/)(\d+)x(\d+)[^/]*$/.exec(base || '');
    if (seg) {
      const [, dir, w, hh] = seg;
      add('png', dir + w + 'x' + hh + '.png');
      add('bb.png', dir + w + 'x' + hh + 'bb.png');
      add('bb.webp', dir + w + 'x' + hh + 'bb.webp');
    } else add('png', base);
    // The source file the thumbnails are made from (any type; one the browser can't open just fails).
    const m = /^https:\/\/is\d-ssl\.mzstatic\.com\/image\/thumb\/(.+)\/[^/]+$/i.exec(art.url || '');
    if (m) {
      add('original-us', 'https://a5.mzstatic.com/us/r1000/0/' + m[1]);
      add('original', 'https://a1.mzstatic.com/r1000/0/' + m[1]);
    }
    // The app looks at them (native, see Logos): no canvas work in the page, and the answer is kept on disk, so an
    // artist seen before shows the logo at once. Without the app's side, the page does it itself as before.
    const nat = window.AmtvNative;
    if (nat && nat.logo) {
      return new Promise((done) => {
        const wait = cleanLogo.wait = cleanLogo.wait || new Map();
        const id = cleanLogo.n = (cleanLogo.n || 0) + 1;
        wait.set(id, done);
        if (!window.__amtvLogo) window.__amtvLogo = (i, r) => { const w = wait.get(i); if (w) { wait.delete(i); w(r); } };
        try { nat.logo(id, String(art.url || ''), JSON.stringify(tries)); } catch (e) { wait.delete(id); done(null); }
      }).then((r) => r || { src: null, note: 'sin respuesta de la app' });
    }
    const log = ['plantilla …' + String(art.url || '').split('/').slice(-2).join('/').slice(-48)];
    const load = (url) => new Promise((done) => {
      const im = new Image();
      im.crossOrigin = 'anonymous';
      im.onload = () => done(im);
      im.onerror = () => done(null);
      im.src = url + (url.includes('?') ? '&' : '?') + 'amtv=logo';
    });
    const transparent = (im) => {
      const sw = 64, sh = Math.max(1, Math.round(64 * im.naturalHeight / Math.max(1, im.naturalWidth)));
      const t = document.createElement('canvas');
      t.width = sw; t.height = sh;
      const tg = t.getContext('2d');
      tg.drawImage(im, 0, 0, sw, sh);
      const tp = tg.getImageData(0, 0, sw, sh).data;
      let clear = 0;
      for (let i = 3; i < tp.length; i += 4) if (tp[i] < 245) clear++;
      return clear / (sw * sh) > 0.04;
    };
    return (async () => {
      let flat = null, unread = null;
      for (const t of tries) {
        const im = await load(t.url);
        if (!im) { log.push(t.label + ': no cargó'); continue; }
        let tr;
        try { tr = transparent(im); } catch (e) { log.push(t.label + ': sin analizar'); unread = unread || t; continue; }
        if (tr) { log.push(t.label + ': transparente ✓'); return { src: im.src, note: log.join(' · ') }; }
        log.push(t.label + ': opaco');
        if (!flat) flat = im;
      }
      if (flat) {
        const r = unflatten(flat);
        if (r.src) return { src: r.src, note: log.join(' · ') + ' → fondo quitado' };
        if (!unread) return { src: null, note: log.join(' · ') + ' → ' + r.note };
      }
      if (unread) return { src: unread.url, note: log.join(' · ') + ' → se muestra sin analizar' };
      return { src: null, note: log.join(' · ') || 'sin direcciones' };
    })();
  }
  // A logo laid on a plain background: the corners' colour is the background, each pixel's distance from it its
  // opacity, and its colour what it was before being laid on it. Up to 1600 px, so it stays sharp.
  function unflatten(im) {
    try {
      const sc = Math.min(1, 1600 / Math.max(1, im.naturalWidth));
      const W = Math.max(1, Math.round(im.naturalWidth * sc)), H = Math.max(1, Math.round(im.naturalHeight * sc));
      const c = document.createElement('canvas');
      c.width = W; c.height = H;
      const g = c.getContext('2d');
      g.drawImage(im, 0, 0, W, H);
      const d = g.getImageData(0, 0, W, H), px = d.data, n = W * H;
      const at = (x, y) => (y * W + x) * 4;
      const cs = [at(1, 1), at(W - 2, 1), at(1, H - 2), at(W - 2, H - 2)];
      const bg = [0, 1, 2].map((k) => cs.reduce((sum, i) => sum + px[i + k], 0) / 4);
      let ink = 0;
      for (let i = 0; i < px.length; i += 4) {
        const dist = Math.max(Math.abs(px[i] - bg[0]), Math.abs(px[i + 1] - bg[1]), Math.abs(px[i + 2] - bg[2])) / 255;
        const al = Math.max(0, Math.min(1, (dist - 0.05) / 0.25));
        if (al > 0.5) ink++;
        if (al > 0) for (let k = 0; k < 3; k++) px[i + k] = Math.max(0, Math.min(255, Math.round((px[i + k] - bg[k] * (1 - al)) / al)));
        px[i + 3] = Math.round(al * 255);
      }
      if (!ink) return { src: null, note: 'imagen vacía (letras del mismo color que el fondo)' };
      if (ink / n > 0.85) return { src: null, note: 'parece una foto, no letras' };
      let x0 = W, y0 = H, x1 = -1, y1 = -1;
      for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) if (px[(y * W + x) * 4 + 3] > 24) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
      g.putImageData(d, 0, 0);
      const o = document.createElement('canvas');
      o.width = x1 - x0 + 1; o.height = y1 - y0 + 1;
      o.getContext('2d').drawImage(c, x0, y0, o.width, o.height, 0, 0, o.width, o.height);
      return { src: o.toDataURL('image/png'), note: 'ok' };
    } catch (e) { return { src: null, note: 'sin analizar' }; }
  }


  S.artist = function (s, p) {
    let x = p.item;
    s.el.classList.add('full', 'artist');
    s.ghostNav = true;
    load(s, async () => {
      if (/^r\./.test(x.id)) {
        const lib = (await T.api('/v1/me/library/artists/' + x.id, { include: 'catalog' })).data[0];
        x = rel(lib, 'catalog')[0] || x;
      }
      const VIEWS = 'top-songs,top-music-videos,latest-release,full-albums,singles,featured-playlists,similar-artists';
      // The same extras music.apple.com's own artist page asks for (hero, keyColor…), where artist logos can sit;
      // if this store refuses one of them, the earlier request.
      let r;
      try {
        r = (await T.api('/v1/catalog/{sf}/artists/' + x.id, { views: VIEWS,
          extend: 'artistBio,bornOrFormed,origin,editorialArtwork,editorialVideo,extendedAssetUrls,hasBiographyContent,hero,keyColor,plainEditorialNotes' })).data[0];
      } catch (e) {
        r = (await T.api('/v1/catalog/{sf}/artists/' + x.id, { views: VIEWS, extend: 'editorialArtwork,editorialVideo,artistBio,bornOrFormed,origin' })).data[0];
      }
      const a = attrs(r), v = r.views || {};
      const view = (k) => (v[k] && v[k].data) || [];
      const ea = a.editorialArtwork || {};
      const heroArt = ea.superHeroWide || ea.storeFlowcase || ea.bannerUber || a.artwork;
      if (a.artwork && a.artwork.bgColor) { s.tint = '#' + a.artwork.bgColor; T.tint(s.tint); }
      const facts = [a.origin, a.bornOrFormed, (a.genreNames || [])[0]].filter(Boolean).join(' · ');
      const top = view('top-songs');
      // The view holds only the first handful: the full discography is paged from the artist's own albums.
      const every = async (path, params) => {
        let got = [], next = path, guard = 0;
        while (next && guard++ < 8) {
          const q = await soft(T.api(next, next.includes('offset') ? {} : params));
          if (!q) break;
          got = got.concat(q.data || []);
          next = q.next;
        }
        return got;
      };
      // Music videos too: the view has only the top handful (Olivia Rodrigo's "drop dead" was missing although
      // Search found it); the artist's own music-videos relationship has them all, a page at a time.
      const [all, allVideos] = await Promise.all([
        every('/v1/catalog/{sf}/artists/' + x.id + '/albums', { limit: 100 }),
        every('/v1/catalog/{sf}/artists/' + x.id + '/music-videos', { limit: 25 }),
      ]);
      const vidById = new Map();
      for (const mv of view('top-music-videos')) vidById.set(mv.id, mv);              // the top ones first
      const byNewest = (m, n) => String(attrs(n).releaseDate || '').localeCompare(String(attrs(m).releaseDate || ''));
      for (const mv of allVideos.slice().sort(byNewest)) if (!vidById.has(mv.id)) vidById.set(mv.id, mv);
      const videos = [...vidById.values()];
      const byId = new Map();
      for (const al of view('full-albums').concat(all)) if (!byId.has(al.id)) byId.set(al.id, al);
      const albums = [...byId.values()], isSingle = (al) => attrs(al).isSingle || /- (single|ep)$/i.test(attrs(al).name || '');
      const full = albums.filter((al) => !isSingle(al) && !attrs(al).isCompilation), singles = albums.filter(isSingle);
      const comps = albums.filter((al) => !isSingle(al) && attrs(al).isCompilation);
      const byDate = (m, n) => String(attrs(n).releaseDate || '').localeCompare(String(attrs(m).releaseDate || ''));
      full.sort(byDate); singles.sort(byDate); comps.sort(byDate);
      // The header: photo (or, with Animated thumbnails, the motion portrait) melting into the page colour, the
      // name — in the artist's own lettering when Settings → Artist logo is on and Apple has one.
      const media = h('div', 'media', heroImage(heroArt));
      const nameEl = h('div', 'nm', a.name);
      const apiLogo = findLogo(a);
      T.art2 && T.art2.log('artist ' + x.id + ' editorialArtwork: ' + Object.keys(ea).join(',') + (apiLogo ? ' → logo ' + apiLogo.key : ''));
      T.tl && T.tl('artista ' + a.name + ': logotipo en la API ' + (apiLogo ? 'sí (' + apiLogo.key + ')' : 'no')
        + ', video ' + (a.editorialVideo ? 'sí (' + Object.keys(a.editorialVideo).join(',') + ')' : 'no viene en la respuesta'));
      // The public artist page, fetched once and only when the answer lacked something (logo or motion).
      let pageP = null;
      const page = () => pageP || (pageP = T.net('https://music.apple.com/' + T.sf() + '/artist/' + x.id, 8000).then((html) => {
        T.tl && T.tl('artista ' + a.name + ': página pública ' + (html ? Math.round(html.length / 1024) + ' KB, "logo" ' + ((html.match(/logo/gi) || []).length) + ' veces' : 'sin respuesta'));
        return html || '';
      }));
      if (T.cfg.get('artistLogo')) {
        (async () => {
          let art = apiLogo && apiLogo.art, from = 'API';
          if (!art) {
            const known = logoMemo(x.id);
            if (known !== undefined) { art = known; from = 'memoria'; }
            else { const html = await page(); art = logoFromPage(html); from = 'página pública'; if (html) logoMemo(x.id, art || ''); }
          }
          if (!art) { T.tl && T.tl('artista ' + a.name + ': sin logotipo (' + from + ')'); return; }
          const res = await cleanLogo(art);
          const src = res.src;
          T.tl && T.tl('artista ' + a.name + ': logotipo de ' + from + ' ' + (src ? 'mostrado (' + res.note + ')' : 'no mostrado: ' + res.note));
          if (!src || s.closed) return;
          const img = h('img', { class: 'logo', alt: a.name, src });
          img.onload = () => { nameEl.replaceChildren(img); requestAnimationFrame(() => img.classList.add('on')); };
        })();
      }
      if (T.motionUi && T.motionUi.on()) {
        T.motionUi.find(r, 'wide').then(async (url) => {
          let from = 'API';
          if (!url) { const m = T.art2.motionFromHtml(await page()); url = m && m.video; from = 'página pública'; }
          T.tl && T.tl('artista ' + a.name + ': ' + (url ? 'video encontrado (' + from + '), arranca' : 'sin video animado'));
          if (url && !s.closed) s.off.push(T.motionUi.play(media, url, 'artist'));
        });
      }
      const bioText = T.plain(a.artistBio || fullNotes(a));
      return [
        h('div', 'hero big', media, h('div', 'scrim'),
          h('div', 'tx', nameEl, facts ? h('div', 'fx', facts) : null)),
        bioText ? h('div', 'bio', bioText) : null,
        bioText && bioText.length > 160 ? h('div', 'biorow row', h('div', { class: 'more f', onok: () => T.sheet(a.name, facts, bioText, a.artwork) },
          T.t('Об артисте'))) : null,
        top.length ? h('div', { class: 'btns row', style: 'margin: 0 48px 8px' },
          h('div', { class: 'btn red f', onok: () => T.playSongs(top, 0) }, T.icon('play'), T.t('Популярное')),
          h('div', { class: 'btn f', onok: () => { T.mk().shuffleMode = 1; T.playSongs(top.slice().sort(() => Math.random() - 0.5), 0); } }, T.icon('shuffle'), T.t('Перемешать'))) : null,
        songShelf(T.t('Популярные песни'), top),
        T.shelf(T.t('Клипы'), videos, { w: 220, h: 124 }),
        T.shelf(T.t('Последний релиз'), view('latest-release'), { w: 160 }),
        T.shelf(T.t('Альбомы'), full),
        T.shelf(T.t('Синглы и EP'), singles.length ? singles : view('singles')),
        T.shelf(T.t('Сборники'), comps),
        T.shelf(T.t('Плейлисты'), view('featured-playlists')),
        T.shelf(T.t('Похожие артисты'), view('similar-artists'), { w: 110, round: true }),
      ];
    });
  };
})();
