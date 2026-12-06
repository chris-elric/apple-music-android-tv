// Now Playing, in the look of Airplay Speaker: the cover fills the left of the screen and dissolves into a
// blurred colour field made from the same cover (which drifts slowly); the title, the word-synced lyrics
// (with Apple's translation under each line when it sends one) and the controls sit on the right, set in
// SF Pro Display. The controls live on a frosted-glass panel that appears on the first key and fades away
// again after a few seconds, leaving only the cover, the title and the lyrics.
// All sizes are in "1080p pixels" (--u = one of them), so the screen looks the same on any TV resolution.
// Built for a Mali-G31: everything that is blurred or faded is painted once per song into a canvas (the
// fade into the colour field is baked into the cover's own pixels: no mask layer), the colour field is a
// 128x72 texture stretched by the GPU and moved at 10 Hz by paused animations, lyrics advance on timers
// aimed at the next word instead of a per-frame loop. When nothing changes, nothing runs.
(function () {
  'use strict';
  const T = window.__tv;
  if (!T) return;
  const h = T.h;
  const LEAD_MS = 200;                                        // lyrics a touch early read as in sync
  const CHROME_MS = 5000;

  const LYRICS_PREF = 'amtv.lyrics';                          // on unless switched off ('0'); off shows Up next

  const AMB_W = 128, AMB_H = 72;                              // the colour field: tiny, stretched by the GPU
  const PANE = 0.62;                                          // the sharp cover owns the left 62 % of the screen
  // Where the cover is still opaque on its way into the colour field, as a share of the screen's width.
  const PANE_FADE = [[0.28, 1], [0.32, 0.98], [0.36, 0.91], [0.40, 0.78], [0.44, 0.58], [0.48, 0.34], [0.52, 0.14], [0.56, 0.03], [0.60, 0]];

  // SF Pro Display: three files in assets/fonts/ (served as /amtv/…, see MainActivity and NOTICE). Should one
  // be missing the system font takes its place and nothing else changes.
  (function () {
    if (document.getElementById('amtv-sfpro')) return;
    const faces = [['Regular', 400], ['Medium', 500], ['Bold', 700]];
    const st = document.createElement('style');
    st.id = 'amtv-sfpro';
    st.textContent = faces.map((f) => '@font-face{font-family:"SF Pro Display";src:url(/amtv/SF-Pro-Display-' + f[0]
      + '.otf) format("opentype");font-weight:' + f[1] + ';font-display:swap}').join('');
    document.head.append(st);
    try { faces.forEach((f) => document.fonts.load(f[1] + ' 16px "SF Pro Display"').catch(() => {})); } catch (e) {}
  })();

  T.css(`
.np { background: #08090d; isolation: isolate; --u: .5px; --acc: 168,176,255; --tint: 22,24,44; --paper: 255,255,255;
  font-family: "SF Pro Display", "AMTV Brand", Roboto, "Noto Sans", system-ui, sans-serif; -webkit-font-smoothing: antialiased; }
.np .amb { position: absolute; inset: 0; overflow: hidden; z-index: 0; }
.np .amb canvas { position: absolute; inset: 0; width: 100%; height: 100%; }
.np .amb .bloom { opacity: .48; }
.np .shade { position: absolute; inset: 0; z-index: 1; background:
  linear-gradient(180deg, rgba(0,0,0,.34), rgba(0,0,0,.1) 38%, rgba(0,0,0,.06) 70%, rgba(0,0,0,.42)),
  linear-gradient(90deg, rgba(0,0,0,.14), rgba(0,0,0,.012) 48%, rgba(0,0,0,.17)),
  radial-gradient(ellipse at 50% 50%, rgba(255,255,255,.055), transparent 46%, rgba(0,0,0,.1)); }
.np .pane { position: absolute; left: 0; top: 0; width: 62%; height: 100%; z-index: 2; opacity: 0; transition: opacity .9s ease; }
.np .pane.on { opacity: 1; }
.np .pane.top { z-index: 3; }
.np .vid { position: absolute; left: 0; top: 0; width: 62%; height: 100%; object-fit: cover; z-index: 3; opacity: 0; transition: opacity .9s ease; background: #000; }
.np .vid.on { opacity: 1; }
.np .band { position: absolute; left: 0; top: 0; width: 62%; height: 100%; z-index: 3; pointer-events: none; }
.np .side { position: absolute; inset: 0; z-index: 4; background:
  linear-gradient(90deg, rgba(0,0,0,0) 44%, rgba(0,0,0,.02) 50%, rgba(0,0,0,.08) 56%, rgba(0,0,0,.2) 64%, rgba(0,0,0,.33) 74%, rgba(0,0,0,.43) 88%, rgba(0,0,0,.47)),
  linear-gradient(90deg, transparent 40%, rgba(var(--tint), .16)); }
.np .page { position: absolute; inset: 0; padding: 0; transition: none; z-index: 5; }

/* title, artist, Dolby Atmos */
.np .head { position: absolute; left: 58.5%; right: calc(70 * var(--u)); top: calc(112 * var(--u)); }
.np .live { display: inline-block; background: rgba(255,255,255,.9); color: rgba(0,0,0,.82); font-size: calc(20 * var(--u)); font-weight: 700;
  letter-spacing: .14em; padding: calc(3 * var(--u)) calc(14 * var(--u)); border-radius: 99px; margin-bottom: calc(14 * var(--u)); }
.np .ti, .np .ar { transition: opacity .25s ease; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; text-align: left; }
.np .ti { padding: 2px 0 calc(6 * var(--u)); font-size: calc(39 * var(--u)); line-height: calc(46 * var(--u)); font-weight: 700; letter-spacing: -.01em;
  color: rgb(var(--paper)); text-shadow: 0 2px 14px rgba(0,0,0,.35); }
.np .sub { display: flex; align-items: center; gap: calc(20 * var(--u)); margin-top: calc(2 * var(--u)); }
.np .ar { flex: 0 1 auto; min-width: 0; padding: 1px 0 3px; font-size: calc(26 * var(--u)); line-height: calc(34 * var(--u)); font-weight: 500;
  color: rgba(var(--paper), .82); }
.np .atm { flex: none; display: flex; align-items: center; color: rgba(var(--paper), .78); }
.np .atm svg { display: block; height: calc(26 * var(--u)); width: calc(26 * var(--u) * 265 / 36); }
.np .marq { text-overflow: clip; }
.np .marq > span { display: inline-block; will-change: transform; transition: opacity .35s; }
.np .swap { opacity: 0; }
.np .clock { position: absolute; right: calc(56 * var(--u)); top: calc(48 * var(--u)); font-size: calc(30 * var(--u)); font-weight: 500;
  color: rgba(var(--paper), .8); transition: opacity .45s ease; }
.np.idle .clock { opacity: 0; transition: opacity .9s ease; }

/* the controls: a frosted-glass panel that blurs whatever is behind it, only while it is shown */
.np .foot { position: absolute; left: calc(58.5% - 40 * var(--u)); right: calc(3.9% - 40 * var(--u)); bottom: calc(48 * var(--u));
  padding: calc(34 * var(--u)) calc(40 * var(--u)) calc(26 * var(--u)); border-radius: calc(54 * var(--u));
  background: linear-gradient(180deg, rgba(255,255,255,.17), rgba(255,255,255,.07)), rgba(var(--tint), .3);
  -webkit-backdrop-filter: blur(calc(40 * var(--u))) saturate(1.7); backdrop-filter: blur(calc(40 * var(--u))) saturate(1.7);
  border: 1px solid rgba(255,255,255,.2);
  box-shadow: 0 calc(26 * var(--u)) calc(80 * var(--u)) rgba(0,0,0,.36), inset 0 1px 0 rgba(255,255,255,.3);
  opacity: 1; visibility: visible; transform: none;
  transition: opacity .45s ease, transform .6s cubic-bezier(.2,.8,.2,1); }
.np.idle .foot { opacity: 0; visibility: hidden; transform: translateY(calc(26 * var(--u)));
  transition: opacity .9s ease, transform .9s ease, visibility 0s linear .9s; }
.np.noanim .foot { transition: none !important; }
.np .tr { display: flex; justify-content: space-between; align-items: center; }
.np .tb { width: calc(84 * var(--u)); height: calc(84 * var(--u)); border-radius: 50%; display: flex; align-items: center; justify-content: center;
  color: rgba(var(--paper), .92); background: rgba(255,255,255,.13); box-shadow: inset 0 0 0 1px rgba(255,255,255,.14);
  transition: transform .18s cubic-bezier(.2,.8,.2,1), background .18s, color .18s, box-shadow .18s; }
.np .tb .ic { font-size: calc(42 * var(--u)); }
.np .tb.big { width: calc(108 * var(--u)); height: calc(108 * var(--u)); }
.np .tb.big .ic { font-size: calc(56 * var(--u)); }
.np .tb.sm { width: calc(70 * var(--u)); height: calc(70 * var(--u)); color: rgba(var(--paper), .72); }
.np .tb.sm .ic { font-size: calc(34 * var(--u)); }
.np .tb.on { background: rgba(255,255,255,.27); color: #fff; box-shadow: inset 0 0 0 1px rgba(255,255,255,.32); }
.np .tb.focus { transform: scale(1.14); background: rgba(255,255,255,.95); color: #0b0c10; box-shadow: 0 calc(14 * var(--u)) calc(36 * var(--u)) rgba(0,0,0,.4); }
.np .pr { margin-top: calc(26 * var(--u)); padding: calc(10 * var(--u)) 0; }
.np .bar { height: calc(7 * var(--u)); min-height: 3px; border-radius: 99px; background: rgba(255,255,255,.28); overflow: hidden; transition: height .15s; }
.np .pr.focus .bar { height: calc(13 * var(--u)); }
.np .fill { height: 100%; background: rgba(255,255,255,.96); transform-origin: 0 50%; transform: scaleX(0); }
.np .tm { display: flex; justify-content: space-between; font-size: calc(22 * var(--u)); font-weight: 500; color: rgba(var(--paper), .72);
  margin-top: calc(10 * var(--u)); font-variant-numeric: tabular-nums; }

/* lyrics: the line being sung sits at 44 % of the height, as on Apple's own screens */
.np .right { position: absolute; left: 58.5%; right: 3.9%; top: calc(236 * var(--u)); bottom: calc(30 * var(--u)); overflow: hidden;
  -webkit-mask-image: linear-gradient(180deg, transparent, #000 10%, #000 84%, transparent); mask-image: linear-gradient(180deg, transparent, #000 10%, #000 84%, transparent); }
.np .lyr { position: absolute; left: 0; right: 0; top: 0; transition: transform .45s cubic-bezier(.2, .72, .2, 1); will-change: transform; }
.np .ln { font-size: calc(72 * var(--u)); line-height: 1.17; font-weight: 700; letter-spacing: -.012em; margin: 0 0 calc(76 * var(--u));
  color: rgba(var(--paper), .42); transform: scale(.934); transform-origin: 0 50%; transition: transform .3s, color .25s, filter .35s; }
.np .ln.act { transform: none; color: rgba(var(--paper), .5); }
.np .ln.act.lt { color: rgba(var(--paper), .98); }
.np .ln.duet { text-align: right; transform-origin: 100% 50%; }
.np .ln.plain { transform: scale(.92); color: rgba(var(--paper), .6); }
.np .ln .w { white-space: pre; }
.np .ln.act .w.sung { color: rgba(var(--paper), .98); }
.np .ln.act .w.cur { color: transparent; -webkit-background-clip: text; background-clip: text;
  background-image: linear-gradient(90deg, rgba(var(--paper), .98) 45%, rgba(var(--paper), .5) 55%); background-size: 220% 100%; background-position: 100% 0; }
.np .ln .xl.xr { font-weight: 500; font-style: normal; opacity: .85; margin-top: .2em; }
.np .ln .xl + .xl { margin-top: .12em; }
.np .ln .xl { display: block; font-size: .5em; line-height: 1.2; font-weight: 700; letter-spacing: 0; margin-top: .26em; color: rgba(var(--paper), .5); }
.np .ln.act .xl { color: rgba(var(--paper), .8); }
.np .ln .bgv { display: block; font-size: .6em; font-weight: 500; color: rgba(var(--paper), .35); margin-top: .1em; }
.np .ln.act .bgv { color: rgba(var(--paper), .7); }
.np .ln.b1 { filter: blur(calc(3.2 * var(--u))); }
.np .ln.b2 { filter: blur(calc(5 * var(--u))); }
.np .ln.b3 { filter: blur(calc(7 * var(--u))); }
.np .ln.b4 { filter: blur(calc(9 * var(--u))); }
.np .upn { position: absolute; left: 0; right: 0; top: 0; }
.np .upn h3 { font-size: calc(24 * var(--u)); font-weight: 700; letter-spacing: .09em; text-transform: uppercase; color: rgba(var(--paper), .54);
  margin: 0 0 calc(24 * var(--u)); }
.np .upn .qi { padding: calc(14 * var(--u)) 0; }
.np .upn .qa, .np .upn .qb { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.np .upn .qa { font-size: calc(36 * var(--u)); line-height: 1.25; font-weight: 700; color: rgba(var(--paper), .92); }
.np .upn .qb { font-size: calc(26 * var(--u)); font-weight: 500; color: rgba(var(--paper), .58); margin-top: 2px; }
.np .empty { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; color: rgba(var(--paper), .5); font-size: calc(36 * var(--u)); }
.np .float { will-change: transform; }
`);

  // ---------------------------------------------------------------- colour helpers

  const hexRgb = (c) => {
    const m = /^#?([0-9a-f]{6})/i.exec(c || '');
    const n = m ? parseInt(m[1], 16) : 0x1c1c1e;
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  };
  // A dark cover still gets a visible accent: lifted until its brightest channel reaches 0.52.
  const lift = (c) => {
    const mx = Math.max(c[0], c[1], c[2]) / 255;
    if (mx >= 0.52) return c;
    const k = 0.52 / Math.max(mx, 0.1);
    return c.map((v) => Math.min(255, Math.round(v * k)));
  };
  const mixRgb = (a, b, t) => a.map((v, i) => Math.round(v + (b[i] - v) * t));

  // ---------------------------------------------------------------- lyrics: Apple TTML → lines of words

  const ms = (v) => {
    if (!v) return NaN;
    const p = String(v).replace(/s$/, '').split(':').map(Number);
    return Math.round(1000 * p.reduce((acc, x) => acc * 60 + x, 0));
  };
  const isSpan = (n) => n.nodeType === 1 && /(^|:)span$/.test(n.nodeName);
  const isBg = (n) => /x-bg/.test(n.getAttribute('ttm:role') || n.getAttribute('role') || '');

  // Leaf timed spans, each knowing whether a word break follows. Syllables of one word are adjacent
  // spans with no whitespace between them ("fa","vo","rite"): merged back into words.
  function leaves(node, out) {
    const kids = [...node.childNodes];
    kids.forEach((c, i) => {
      if (!isSpan(c) || isBg(c)) return;
      if ([...c.childNodes].some((k) => isSpan(k) && !isBg(k))) return leaves(c, out);
      let ends = /\s$/.test(c.textContent);
      for (let j = i + 1; j < kids.length && !ends; j++) {
        if (isSpan(kids[j])) break;
        if (kids[j].nodeType === 3 && /\s/.test(kids[j].textContent)) ends = true;
      }
      out.push({ s: ms(c.getAttribute('begin')), e: ms(c.getAttribute('end')), t: c.textContent, ends });
    });
    return out;
  }
  function merge(entries) {
    const out = [];
    for (let i = 0; i < entries.length; i++) {
      const w = Object.assign({}, entries[i]);
      while (!w.ends && i + 1 < entries.length) { const n = entries[++i]; w.t += n.t; w.e = n.e; w.ends = n.ends; }
      w.t = w.t.trim();
      if (w.t) out.push(w);
    }
    return out.length === 1 && entries.length > 3 ? entries.map((e) => Object.assign({}, e, { t: e.t.trim() })) : out;
  }

  function parseTTML(xml) {
    const doc = new DOMParser().parseFromString(xml, 'application/xml');
    const ps = [...doc.getElementsByTagName('p')];
    const lead = ps.length && ps[0].getAttribute('ttm:agent');
    // Apple puts the translation in the head, keyed by the line ("L1"…), when the request asked for a language.
    const trs = {};
    [...doc.getElementsByTagName('translation')].forEach((t) => {
      [...t.getElementsByTagName('text')].forEach((x) => { if (x.getAttribute('for')) trs[x.getAttribute('for')] = x.textContent.trim(); });
    });
    const rms = {};
    [...doc.getElementsByTagName('transliteration')].forEach((t) => {
      [...t.getElementsByTagName('text')].forEach((x) => { if (x.getAttribute('for') && !rms[x.getAttribute('for')]) rms[x.getAttribute('for')] = x.textContent.replace(/\s+/g, ' ').trim(); });
    });
    return ps.map((p) => {
      const line = { s: ms(p.getAttribute('begin')), e: ms(p.getAttribute('end')), words: merge(leaves(p, [])), bg: null };
      if (isNaN(line.s)) line.s = -1;
      if (isNaN(line.e)) line.e = line.s >= 0 ? line.s + 5000 : -1;
      line.rm = rms[p.getAttribute('itunes:key')] || '';
      const agent = p.getAttribute('ttm:agent');
      line.duet = !!(lead && agent && agent !== lead);
      line.tr = trs[p.getAttribute('itunes:key')] || '';
      const bg = [...p.getElementsByTagName('*')].find((n) => isSpan(n) && isBg(n));
      if (bg) {
        const bw = merge(leaves(bg, []));
        line.bg = { s: ms(bg.getAttribute('begin')) || (bw[0] && bw[0].s), e: ms(bg.getAttribute('end')) || (bw.length && bw[bw.length - 1].e),
          text: bw.length ? bw.map((w) => w.t).join(' ') : bg.textContent.trim() };
      }
      if (!line.words.length) line.text = p.textContent.replace(/\s+/g, ' ').trim();   // line-timed lyrics
      return line;
    }).filter((l) => l.words.length || l.text);
  }

  T.parseTTML = parseTTML;
  // ---------------------------------------------------------------- the screen

  T.screens.nowFull = function (s) {
    s.el.classList.add('full', 'np');
    s.ghostNav = true;
    const mk = T.mk();

    // Layers, bottom to top: the colour field, a soft shade, the cover (two canvases, for the cross-fade),
    // the tint and scrim on the lyrics side, then the page with everything that is read or pressed.
    const ambBase = h('canvas', { class: 'base', width: AMB_W, height: AMB_H });
    const ambBloom = h('canvas', { class: 'bloom', width: AMB_W, height: AMB_H });
    const paneA = h('canvas', 'pane'), paneB = h('canvas', 'pane');
    s.el.insertBefore(h('div', 'amb', ambBase, ambBloom), s.page);
    s.el.insertBefore(h('div', 'shade'), s.page);
    s.el.insertBefore(paneA, s.page);
    s.el.insertBefore(paneB, s.page);
    s.el.insertBefore(h('div', 'side'), s.page);

    const ti = h('div', 'ti'), live = h('div', 'live', 'LIVE');
    const ar = h('div', 'ar');                                 // just a caption: focus skips it
    const atm = h('div', 'atm');
    atm.append(T.atmosLogo());
    atm.hidden = true;
    const btn = (icon, cls, run) => h('div', { class: 'tb f ' + (cls || ''), onok: run }, T.icon(icon));
    const bShuffle = btn('shuffle', 'sm', () => { mk.shuffleMode = mk.shuffleMode ? 0 : 1; sync(); T.toast(mk.shuffleMode ? T.t('Перемешивание включено') : T.t('Перемешивание выключено')); });
    const bPrev = btn('prev', '', () => (mk.currentPlaybackTime > 8 ? mk.seekToTime(0) : mk.skipToPreviousItem()));
    const bPlay = btn('pause', 'big', () => (mk.playbackState === 2 ? mk.pause() : mk.play()));
    const bNext = btn('next', '', () => mk.skipToNextItem());
    // Favourite = Apple's own star: POST/DELETE /v1/me/favorites, state from the song's rating (1).
    let favId = '';
    const bFav = btn('favorite', 'sm fav', async () => {
      if (!favId) return;
      const on = !bFav.classList.contains('on');
      try {
        await T.setFavorite(favId, on);
        bFav.classList.toggle('on', on);
        T.toast(on ? T.t('Добавлено в избранное') : T.t('Убрано из избранного'));
      } catch (e) { T.toast(T.t('Не получилось: ') + T.plain(e && (e.errorCode || e.message))); }
    });
    T.onFavorite = (id, on) => { if (id === favId) bFav.classList.toggle('on', on !== false); };
    const bRepeat = btn('repeat', 'sm', () => { mk.repeatMode = (mk.repeatMode + 1) % 3; sync(); T.toast([T.t('Повтор выключен'), T.t('Повтор песни'), T.t('Повтор всего')][mk.repeatMode]); });
    let showLyr = true;
    try { showLyr = localStorage.getItem(LYRICS_PREF) !== '0'; } catch (e) {}
    const bLyr = btn('lyrics', 'sm', () => {
      showLyr = !showLyr;
      try { localStorage.setItem(LYRICS_PREF, showLyr ? '1' : '0'); } catch (e) {}
      bLyr.classList.toggle('on', showLyr);
      loadLyrics();
    });
    bLyr.classList.toggle('on', showLyr);
    const fill = h('div', 'fill'), tNow = h('span', null, '0:00'), tDur = h('span', null, '0:00');
    const pr = h('div', { class: 'pr f row', onok: () => bPlay._onok() }, h('div', 'bar', fill), h('div', 'tm', tNow, tDur));
    const foot = h('div', 'foot', h('div', 'tr row', bFav, bShuffle, bPrev, bPlay, bNext, bRepeat, bLyr), pr);
    const head = h('div', 'head', live, ti, h('div', 'sub', ar, atm));
    const lyr = h('div', 'lyr'), right = h('div', 'right', lyr);
    const empty = h('div', 'empty', T.t('Сейчас ничего не играет'));
    const clock = h('div', 'clock');
    s.page.append(head, right, foot, empty, clock);

    // Everything is sized from the screen's height: --u is one pixel of a 1080p screen, whatever the TV reports.
    function applyScale() {
      const hh = window.innerHeight || 540;
      s.el.style.setProperty('--u', Math.max(0.45, Math.min(2.2, hh / 1080)).toFixed(4) + 'px');
    }
    try { document.fonts.ready.then(() => { marquee(ti); marquee(ar); }); } catch (e) {}   // measured again once SF Pro is in
    applyScale();

    // Seek with left/right on the bar.
    // Scrubbing: every press moves a target by 10 s, shown at once; the one real seek follows 0.6 s
    // after the last press (a seek per press made the player stall and stutter through the tunnel).
    let scrubTo = null, scrubTimer = 0, seekingTo = null, seekUntil = 0;
    pr._onkey = (k) => {
      if (k !== 'left' && k !== 'right') return false;
      const dur = mk.currentPlaybackDuration || 0;
      if (!dur) return true;
      const from = scrubTo != null ? scrubTo : seekingTo != null ? seekingTo : pos() / 1000;
      scrubTo = Math.max(0, Math.min(dur - 1, from + (k === 'right' ? 10 : -10)));
      fill.style.transition = 'transform .25s ease-out';      // the knob glides to the new spot
      fill.style.transform = 'scaleX(' + (scrubTo / dur) + ')';
      tNow.textContent = T.dur(scrubTo * 1000);
      tDur.textContent = '-' + T.dur((dur - scrubTo) * 1000);
      clearTimeout(scrubTimer);
      scrubTimer = setTimeout(() => {
        const t = scrubTo;
        scrubTo = null;
        // The player needs a second or so to get there and keeps reporting the old time meanwhile:
        // trust the target until it arrives (or 6 s pass), or the next press counts from the old spot.
        seekingTo = t;
        seekUntil = performance.now() + 6000;
        jump(t * 1000);
        mk.seekToTime(t);
        progress();
      }, 600);
      return true;
    };

    // ---- idle chrome: controls fade after a while, the first key only brings them back
    let idleTimer = 0;
    const idle = () => s.el.classList.contains('idle');
    function goIdle() {
      s.el.classList.add('idle');
      if (s.el.contains(T.cur())) T.focus(bPlay);              // back from idle lands on play/pause
    }
    const wake = () => {
      s.el.classList.remove('idle');
      lastFill = -1;
      paintProgress();
      clearTimeout(idleTimer);
      idleTimer = setTimeout(goIdle, T.cur() === pr ? 15000 : CHROME_MS);   // more time while scrubbing
    };
    s.onkey = (k) => {
      if (k === 'back') return false;
      if (idle()) {
        if (k === 'left' || k === 'right') {                   // controls hidden: arrows switch tracks
          if (k === 'right') mk.skipToNextItem();
          else if (mk.currentPlaybackTime > 8) mk.seekToTime(0);
          else mk.skipToPreviousItem();
          return true;
        }
        wake();
        return k === 'ok' || k === 'hold';                     // OK only shows them; Up/Down also move on
      }
      wake();
      return false;
    };
    s.marquee = marquee;                                       // (for tools/cdp.mjs experiments)
    s.onshow = () => {
      applyScale();
      if (lyricsStamp !== T.cfg.stamp) { lyricsStamp = T.cfg.stamp; loadLyrics(); }
      clockTick();
      marquee(ti);
      marquee(ar);
      driftStep();
      if (T.calmNext) {
        // Opened because something started playing: cover and captions only, controls on the first key.
        T.calmNext = false;
        clearTimeout(idleTimer);
        s.el.classList.add('noanim');
        goIdle();
        T.focus(bPlay);
        requestAnimationFrame(() => requestAnimationFrame(() => s.el.classList.remove('noanim')));
      } else wake();
      // Arriving by the tab bar keeps focus up there; Play is where Down will land.
      if (!s.el.contains(T.cur())) { if (T.inNav()) s.focusEl = bPlay; else T.focus(bPlay); }
      relayout();
    };

    // ---- clock in the corner, once a minute
    let clockTimer = 0;
    function clockTick() {
      const d = new Date();
      clock.textContent = d.getHours() + ':' + String(d.getMinutes()).padStart(2, '0');
      clearTimeout(clockTimer);
      clockTimer = setTimeout(clockTick, (60 - d.getSeconds()) * 1000 + 50);
    }

    // ---- playback clock: anchored to the player, interpolated between its updates
    // MusicKit rounds currentPlaybackTime to whole seconds (its default timing mode): anchoring on it
    // pulled the bar and the time back by up to half a second every few seconds. The player under it
    // keeps the exact time, so that is read instead. Should it be missing (another MusicKit build), the
    // clock re-anchors only when the rounded second turns over: the true time is then just past the half.
    let anchorPos = 0, anchorWall = 0;
    const playing = () => mk.playbackState === 2;
    const pos = () => anchorPos + (playing() ? performance.now() - anchorWall : 0);
    function exactTime() {
      try {
        const mip = mk._mediaItemPlayback, p = mip && (mip._currentPlayer || (mip.getCurrentPlayer && mip.getCurrentPlayer()));
        const t = p && p._currentTime;
        if (typeof t === 'number' && isFinite(t) && Math.abs(t - (mk.currentPlaybackTime || 0)) <= 0.75) return t;
      } catch (e) {}
      return null;
    }
    const playerTime = () => { const t = exactTime(); return t != null ? t : mk.currentPlaybackTime || 0; };
    function anchor(ms) { anchorPos = ms != null ? ms : playerTime() * 1000; anchorWall = performance.now(); }
    // A seek or another song: the clock moves there and the screen follows, backwards included.
    function jump(ms) { anchor(ms); shownPos = -1; }

    // Progress: the bar and the time are painted by the shared tick (see driftStep), only while the
    // controls are on screen and only when the fill moved a quarter pixel or more. A CSS transition
    // across the whole song kept the page restyling 60 times a second, hidden controls included.
    // What the bar and the time show never steps back by a correction: it waits for the clock instead.
    let lastFill = -1, shownPos = -1;
    function shown() {
      const p = pos();
      if (seekingTo == null && shownPos >= 0 && p < shownPos && shownPos - p < 1500) return shownPos;
      shownPos = p;
      return p;
    }
    function paintProgress() {
      if (scrubTo != null || idle()) return;
      const dur = (mk.currentPlaybackDuration || 0) * 1000, at = shown();
      const f = dur ? Math.min(1, at / dur) : 0;
      if (Math.abs(f - lastFill) * 320 >= 0.25) {
        lastFill = f;
        fill.style.transform = 'scaleX(' + f.toFixed(4) + ')';
      }
      const now = T.dur(at);
      if (tNow.textContent !== now) tNow.textContent = now;
      const left = dur ? '-' + T.dur(Math.max(0, dur - at)) : '';
      if (tDur.textContent !== left) tDur.textContent = left;
    }
    function progress() {
      if (scrubTo != null) return;
      const dur = (mk.currentPlaybackDuration || 0) * 1000;
      fill.style.transition = 'none';
      tDur.textContent = dur ? '-' + T.dur(dur) : '';
      lastFill = -1;
      paintProgress();
    }

    // ---- the cover and the colour field behind it
    // The cover is drawn once per song into a canvas as big as its pane, and its right edge is made
    // transparent in the same pass (destination-in): the dissolve into the colour field costs nothing
    // while it is on screen, where a CSS mask would redraw a full-height layer.
    function drawPane(cv, img) {
      const dpr = window.devicePixelRatio || 1;
      const W = Math.min(1280, Math.round((window.innerWidth || 960) * PANE * dpr));
      const H = Math.min(1080, Math.round((window.innerHeight || 540) * dpr));
      if (cv.width !== W) cv.width = W;
      if (cv.height !== H) cv.height = H;
      const x = cv.getContext('2d');
      x.globalCompositeOperation = 'source-over';
      x.clearRect(0, 0, W, H);
      x.imageSmoothingQuality = 'high';
      const sc = Math.max(W / img.width, H / img.height), sw = W / sc, sh = H / sc;
      x.drawImage(img, (img.width - sw) / 2, (img.height - sh) / 2, sw, sh, 0, 0, W, H);
      const g = x.createLinearGradient(0, 0, W / PANE, 0);     // across the whole screen, not just the pane
      g.addColorStop(0, 'rgba(0,0,0,1)');
      PANE_FADE.forEach((p) => g.addColorStop(p[0], 'rgba(0,0,0,' + p[1] + ')'));
      x.globalCompositeOperation = 'destination-in';
      x.fillStyle = g;
      x.fillRect(0, 0, W, H);
      x.globalCompositeOperation = 'source-over';
    }

    // The same cover, blurred once on a tiny canvas; stretched over the screen it reads as a heavy blur.
    function softOf(img) {
      const c = document.createElement('canvas');
      c.width = AMB_W;
      c.height = AMB_H;
      const x = c.getContext('2d');
      x.fillStyle = '#08090d';
      x.fillRect(0, 0, AMB_W, AMB_H);
      x.imageSmoothingQuality = 'high';
      x.filter = 'blur(10px) saturate(1.35)';
      const m = 28;                                            // overscan: a blur fades out towards the edges
      const dw = AMB_W + 2 * m, dh = AMB_H + 2 * m;
      const sc = Math.max(dw / img.width, dh / img.height), sw = dw / sc, sh = dh / sc;
      x.drawImage(img, (img.width - sw) / 2, (img.height - sh) / 2, sw, sh, -m, -m, dw, dh);
      x.filter = 'none';
      // The field is always dimmed (type must read on it) and more so when the cover is light, as Apple does it.
      const px = x.getImageData(0, 0, AMB_W, AMB_H).data;
      let sum = 0;
      for (let i = 0; i < px.length; i += 4) sum += 0.2126 * px[i] + 0.7152 * px[i + 1] + 0.0722 * px[i + 2];
      const lum = sum / (px.length / 4) / 255, k = Math.min(0.7, 0.3 + Math.max(0, lum - 0.4));
      x.fillStyle = 'rgba(8,9,13,' + k.toFixed(3) + ')';
      x.fillRect(0, 0, AMB_W, AMB_H);
      return c;
    }

    // The field cross-fades to the next song's colours (1.65 s), two copies of it: the second one is
    // mirrored, smaller in alpha and scaled and drifting differently, which gives the depth.
    let ambRaf = 0;
    function setAmbient(soft) {
      const from = document.createElement('canvas');
      from.width = AMB_W;
      from.height = AMB_H;
      from.getContext('2d').drawImage(ambBase, 0, 0);
      const cb = ambBase.getContext('2d'), ck = ambBloom.getContext('2d');
      const t0 = performance.now();
      cancelAnimationFrame(ambRaf);
      const step = (now) => {
        const k = Math.min(1, (now - t0) / 1650), a = 1 - Math.pow(1 - k, 3);
        cb.globalAlpha = 1;
        cb.drawImage(from, 0, 0);
        cb.globalAlpha = a;
        cb.drawImage(soft, 0, 0);
        ck.save();
        ck.translate(AMB_W, 0);
        ck.scale(-1, 1);
        ck.globalAlpha = 1;
        ck.drawImage(from, 0, 0);
        ck.globalAlpha = a;
        ck.drawImage(soft, 0, 0);
        ck.restore();
        cb.globalAlpha = 1;
        if (k < 1) ambRaf = requestAnimationFrame(step);
      };
      ambRaf = requestAnimationFrame(step);
    }

    // The accent and the tint of the lyrics side come from the cover's own colour (Apple sends it with it).
    function setColors(art) {
      const base = lift(hexRgb(art && art.bgColor));
      s.el.style.setProperty('--acc', mixRgb(base, [255, 255, 255], 0.6).join(','));
      s.el.style.setProperty('--tint', base.join(','));
    }

    let paneFront = paneA, artFor = '', curImg = null, paneTimer = 0;
    let vidEl = null, bandEl = null;
    function dropVideo() {
      if (vidEl) { vidEl._stop && vidEl._stop(); vidEl.remove(); vidEl = null; }
      if (bandEl) { bandEl.remove(); bandEl = null; }
    }
    // The band that carries the video's right edge into the colour field: the same field, opaque exactly
    // where the cover fades (static; the sharp video sits under it).
    function drawBand(img) {
      const b = h('canvas', 'band');
      const dpr = window.devicePixelRatio || 1;
      const W = Math.min(1280, Math.round((window.innerWidth || 960) * PANE * dpr)), H = Math.min(1080, Math.round((window.innerHeight || 540) * dpr));
      b.width = W; b.height = H;
      const x = b.getContext('2d');
      x.drawImage(ambBase, 0, 0, AMB_W * PANE, AMB_H, 0, 0, W, H);
      const g = x.createLinearGradient(0, 0, W / PANE, 0);
      g.addColorStop(0, 'rgba(0,0,0,0)');
      PANE_FADE.forEach((p) => g.addColorStop(p[0], 'rgba(0,0,0,' + (1 - p[1]).toFixed(3) + ')'));
      x.globalCompositeOperation = 'destination-in';
      x.fillStyle = g;
      x.fillRect(0, 0, W, H);
      return b;
    }
    // After the cover: the exact edition's sharpest still (catalogue, up to 2048 px), then its animated cover.
    function upgradeArt(np, key) {
      T.art2.still(np).then(async (urls) => {
        for (const u of urls) {
          if (itemKey !== key) return;
          const ok = await new Promise((res) => { const im = new Image(); im.onload = () => res(im); im.onerror = () => res(null); im.src = u; });
          if (!ok) continue;
          if (itemKey !== key) return;
          showImg(ok, 'hq:' + u, false);
          break;
        }
      }).catch(() => {});
      if (!T.cfg.get('anim')) return;
      T.art2.motion(np).then((m) => {
        if (!m || itemKey !== key) return;
        const v = T.art2.video(m.video, () => { dropVideo(); });
        v.className = 'vid';
        vidEl = v;
        s.el.insertBefore(v, s.page.previousSibling || s.page);
        v.addEventListener('playing', () => {
          if (vidEl !== v || itemKey !== key) return;
          bandEl = drawBand();
          s.el.insertBefore(bandEl, s.page.previousSibling || s.page);
          requestAnimationFrame(() => { v.classList.add('on'); });
        }, { once: true });
      }).catch(() => {});
    }
    function showImg(img, url, ambient) {
      curImg = img;
      const back = paneFront === paneA ? paneB : paneA, old = paneFront;
      drawPane(back, img);
      clearTimeout(paneTimer);
      back.classList.add('on', 'top');                         // fades in over the old one…
      old.classList.remove('top');
      paneTimer = setTimeout(() => old.classList.remove('on'), 1000);   // …which goes once it is covered
      paneFront = back;
      if (ambient) setAmbient(softOf(img));
    }
    function paintArtwork(art, np) {
      const url = T.art(art, 1080);
      if (!url) return;
      setColors(art);
      if (url === artFor) return;
      artFor = url;
      dropVideo();
      if (np) setTimeout(() => upgradeArt(np, itemKey), 400);
      const img = new Image();
      img.onload = () => {
        if (artFor !== url) return;                            // a newer song already asked
        showImg(img, url, true);
      };
      img.onerror = () => { if (artFor === url) artFor = ''; };
      img.src = url;
    }

    // ---- the colour field drifts: two layers on slow paths (a Lissajous of periods around 30 s).
    // An offset moved step by step from script. Chromium redoes the whole page's layering after any
    // inline transform change (~1 ms on this box, ten times a second), but moves a layer driven by an
    // animation directly: so each value is a paused animation whose clock is set instead. Translate,
    // rotate and scale are separate properties, so each has its own, and the four never override each other.
    function dial(el, key, from, to, fmt) {
      const an = el.animate([{ [key]: fmt(from) }, { [key]: fmt(to) }], { duration: 1000, fill: 'both' });
      an.pause();
      const set = (v) => { an.currentTime = ((v - from) / (to - from)) * 1000; };
      set((from + to) / 2);
      return set;
    }
    const dials = (el, ax, ay, ar, s0, ds) => ({
      x: dial(el, 'translate', -ax, ax, (v) => v + '% 0'),
      y: dial(el, 'transform', -ay, ay, (v) => 'translateY(' + v + '%)'),
      r: dial(el, 'rotate', -ar, ar, (v) => v + 'deg'),
      s: dial(el, 'scale', s0 - ds, s0 + ds, String),
    });
    const ambA = dials(ambBase, 2.8, 3.2, 0.9, 1.22, 0.036);
    const ambB = dials(ambBloom, 2.6, 3.9, 1.6, 1.42, 0.054);
    function ambStep(t) {
      const a = 2 * Math.PI * t / 30, b = a + Math.PI * 0.73;
      ambA.x(2.71 * Math.cos(a * 0.87));
      ambA.y(3.15 * Math.sin(a * 0.69));
      ambA.r(0.85 * Math.sin(a * 0.57));
      ambA.s(1.22 + 0.034 * Math.sin(a * 0.71));
      ambB.x(-2.5 * Math.sin(b * 0.76));
      ambB.y(3.9 * Math.cos(b * 0.63));
      ambB.r(-1.55 * Math.cos(b * 0.49));
      ambB.s(1.42 + 0.052 * Math.cos(b * 0.53));
    }

    // ---- lyrics
    let lines = null, lineEls = [], active = -1, tickTimer = 0, lyricsId = '', loadSeq = 0, lyricsStamp = T.cfg.stamp;
    // Translation / romanization arrived after the lines: add them under each line without restarting anything.
    function refresh(list) {
      if (lines !== list) return;
      list.forEach((l, i) => {
        const el = lineEls[i];
        if (!el) return;
        el.querySelectorAll('.xl').forEach((x) => x.remove());
        const anchorEl = el.querySelector('.bgv');
        const add = (cls, txt) => { if (txt) { const x = h('span', cls, txt); anchorEl ? el.insertBefore(x, anchorEl) : el.append(x); } };
        add('xl xr', l.rm);
        add('xl', l.tr);
      });
      if (!list.plainOnly) scrollTo(active >= 0 ? active : Math.max(0, lines.findIndex((l) => l.s > pos())), false);
    }
    function showLyrics(list) {
      lines = list;
      list.plainOnly = list.every((l) => !(l.s >= 0));
      active = -1;
      lineEls = list.map((l) => {
        const el = h('div', 'ln' + (l.duet ? ' duet' : '') + (l.s >= 0 ? '' : ' plain') + (l.words.length ? '' : ' lt'));
        if (l.words.length) l.words.forEach((w, i) => { el.append(w.el = h('span', 'w', w.t)); if (i < l.words.length - 1) el.append(' '); });
        else el.append(l.text);
        if (l.rm) el.append(h('span', 'xl xr', l.rm));
        if (l.tr) el.append(h('span', 'xl', l.tr));
        if (l.bg) el.append(h('span', 'bgv', l.bg.text));
        return el;
      });
      lyr.replaceChildren(...lineEls);
      if (list.plainOnly) { lineEls.forEach((el) => el.classList.add('plain')); plainScroll(); return; }
      blurAround(0);
      scrollTo(0, false);
      tick();
    }

    // Lines far from the one being sung go soft, like Apple's: set when the line changes, never per frame.
    function blurAround(c) {
      lineEls.forEach((el, i) => {
        // Only the lines that can be on screen (about seven) get a blurred layer: the rest stay plain.
        const d = Math.abs(i - c), b = d > 6 ? '' : d >= 4 ? 'b4' : d >= 3 ? 'b3' : d >= 2 ? 'b2' : d >= 1 ? 'b1' : '';
        if (el._b === b) return;
        if (el._b) el.classList.remove(el._b);
        if (b) el.classList.add(b);
        el._b = b;
      });
    }

    function upNext() {
      lines = null;
      const items = (mk.queue && mk.queue.items) || [], at = (mk.queue && mk.queue.position) || 0;
      const next = items.slice(at + 1, at + 8);
      lyr.style.transform = '';
      lyr.replaceChildren(next.length ? h('div', 'upn', h('h3', null, T.t('Далее')), next.map((it) =>
        h('div', 'qi', h('div', 'qa', it.title || (it.attributes && it.attributes.name) || ''),
          h('div', 'qb', it.artistName || (it.attributes && it.attributes.artistName) || '')))) : '');
    }

    function scrollTo(i, animate) {
      const el = lineEls[i];
      const y = el ? el.offsetTop - (s.el.clientHeight * 0.438 - right.offsetTop) : 0;
      lyr.style.transition = animate === false ? 'none' : '';
      lyr.style.transform = 'translateY(' + (-y) + 'px)';
    }

    // Lyrics without timing: they glide up slowly, one linear move that ends together with the song.
    function plainScroll() {
      if (!lines || !lines.plainOnly) return;
      const dur = (mk.currentPlaybackDuration || 0) * 1000;
      const first = lineEls[0] ? lineEls[0].offsetTop : 0, anchorY = s.el.clientHeight * 0.438 - right.offsetTop;
      const range = Math.max(0, lyr.offsetHeight - first - s.el.clientHeight * 0.3);
      const p = dur > 0 ? Math.max(0, Math.min(1, pos() / dur)) : 0;
      const at = (f) => 'translateY(' + (-(first - anchorY + range * f)) + 'px)';
      lyr.style.transition = 'none';
      lyr.style.transform = at(p);
      if (playing() && dur > 0 && p < 1) {
        void lyr.offsetWidth;
        lyr.style.transition = 'transform ' + Math.max(100, dur - pos()) + 'ms linear';
        lyr.style.transform = at(1);
      }
    }

    // Light the line and words due now, then sleep until the next word or line changes anything.
    function tick() {
      clearTimeout(tickTimer);
      if (!lines || s.el.hidden) return;
      if (lines.plainOnly) return plainScroll();
      const t = pos() + LEAD_MS + T.lyr.delay();
      let passed = -1;
      for (let i = 0; i < lines.length; i++) { if (lines[i].s >= 0 && lines[i].s <= t) passed = i; else if (lines[i].s > t) break; }
      const L = lines[passed];
      const now = L && t <= Math.max(L.e, L.bg ? L.bg.e || 0 : 0) + 250 ? passed : -1;
      if (now !== active) {
        if (active >= 0) {
          lineEls[active].classList.remove('act');
          lines[active].words.forEach((w) => { w.el.className = 'w'; w.el.style.transition = ''; w.el.style.backgroundPosition = ''; });
        }
        active = now;
        lineEls.forEach((el, i) => el.classList.toggle('past', i < passed && i !== active));
        if (active >= 0) lineEls[active].classList.add('act');
        if (passed >= 0) { blurAround(active >= 0 ? active : passed); scrollTo(active >= 0 ? active : passed); }
      }
      let next = Infinity;
      if (active >= 0) {
        for (const w of lines[active].words) {
          const st = t >= w.e ? 'sung' : t >= w.s ? 'cur' : '';
          if (w.state !== st) {
            w.state = st;
            w.el.className = 'w' + (st ? ' ' + st : '');
            if (st === 'cur' && playing()) {
              // The wipe across this word is one CSS transition timed to the word.
              w.el.style.transition = 'none';
              w.el.style.backgroundPosition = '100% 0';
              void w.el.offsetWidth;
              w.el.style.transition = 'background-position ' + Math.max(50, w.e - t) + 'ms linear';
              w.el.style.backgroundPosition = '0 0';
            }
          }
          if (w.s > t) next = Math.min(next, w.s);
          else if (w.e > t) next = Math.min(next, w.e);
        }
        next = Math.min(next, Math.max(L.e, L.bg ? L.bg.e || 0 : 0) + 251);
      }
      const nl = lines.find((l) => l.s > t);
      if (nl) next = Math.min(next, nl.s);
      if (playing() && next < Infinity) tickTimer = setTimeout(tick, Math.max(20, next - t));
    }

    // ---- track changes flow: the new cover dissolves over the old one, the captions fade through
    function swapText(el, text) {
      if (el.textContent === text) return;
      if (!el.textContent) { el.textContent = text; marquee(el); return; }
      el.classList.add('swap');
      clearTimeout(el._swap);
      el._swap = setTimeout(() => { el.textContent = text; el.classList.remove('swap'); marquee(el); }, 250);
    }

    // A caption too long for its line: rest 3 s, glide to its end (30 px/s), rest 3 s, fade back to
    // the start. Moved by the same tick as the floating (below), so the two never add up frames;
    // a 60 fps CSS marquee doubled the box's CPU while it moved. Short captions don't move at all.
    const MARQ_SPEED = 30, MARQ_REST = 3000, MARQ_FADE = 400;
    const marqs = new Map();                                   // caption → {span, d, phase, at}
    function marquee(el) {
      const text = el.textContent;
      marqs.delete(el);
      el.classList.remove('marq');
      if (el.firstElementChild) el.textContent = text;
      if (!text || el.clientWidth === 0 || el.scrollWidth <= el.clientWidth + 1) return;
      const cs = getComputedStyle(el), span = h('span', null, text);
      el.replaceChildren(span);
      el.classList.add('marq');
      const d = Math.ceil(span.offsetWidth - (el.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight)));
      marqs.set(el, { span, d, move: mover(span, 'x', d), phase: 'rest', at: performance.now() });
      driftStep();
    }
    // Returns true while some caption is gliding (the tick then runs twice as often).
    function marqStep(now) {
      let gliding = false;
      for (const m of marqs.values()) {
        const t = now - m.at;
        if (m.phase === 'rest' && t >= MARQ_REST) { m.phase = 'glide'; m.at = now; }
        else if (m.phase === 'glide') {
          const x = Math.min(m.d, MARQ_SPEED * t / 1000);
          m.move(-x);
          if (x >= m.d) { m.phase = 'end'; m.at = now; }
        } else if (m.phase === 'end' && t >= MARQ_REST) { m.phase = 'fade'; m.at = now; m.span.style.opacity = '0'; }
        else if (m.phase === 'fade' && t >= MARQ_FADE) {
          m.move(0);
          m.span.style.opacity = '1';
          m.phase = 'rest';
          m.at = now;
        }
        if (m.phase === 'glide') gliding = true;
      }
      return gliding;
    }

    // ---- what is playing
    let itemKey = '';
    async function onItem() {
      const np = mk.nowPlayingItem;
      empty.hidden = !!np;
      head.hidden = right.hidden = foot.hidden = !np;
      if (!np) return;
      const a = np.attributes || {};
      const key = np.id + '|' + (a.name || np.title);
      const art = a.artwork || np.artwork;
      const traits = a.audioTraits || np.audioTraits || [];
      const atmNow = traits.includes('atmos') || traits.includes('spatial');
      if (atmNow) atm.hidden = false;
      swapText(ti, a.name || np.title || '');
      swapText(ar, a.artistName || np.artistName || a.curatorName || '');
      live.hidden = !(np.isLiveRadioStation || (np.type === 'stations' && a.isLive) || np.playbackType === 4);
      if (key === itemKey) return;
      itemKey = key;
      atm.hidden = !atmNow;
      if (!atmNow) T.lyr.atmos(np).then((v) => { if (itemKey === key) atm.hidden = !v; });
      paintArtwork(art, np);
      favId = np.songId || (a.playParams && a.playParams.catalogId) || (/^\d+$/.test(np.id) ? np.id : '');
      bFav.classList.remove('on');
      bFav.hidden = !favId;
      if (favId) T.isFavorite(favId).then((on) => { if (favId === (np.songId || (a.playParams && a.playParams.catalogId) || np.id)) bFav.classList.toggle('on', on); });
      sync();
      return loadLyrics();
    }

    // Lyrics only when switched on: otherwise nothing is fetched and nothing ticks (Up next fills the space).
    async function loadLyrics() {
      clearTimeout(tickTimer);
      lines = null;
      lyricsId = '';
      lyr.replaceChildren();
      const np = mk.nowPlayingItem;
      if (!np) return;
      if (!showLyr) return upNext();
      const a = np.attributes || {};
      const id = np.songId || (a.playParams && a.playParams.catalogId) || (/^\d+$/.test(np.id) ? np.id : '');
      lyricsId = id;
      const mine = ++loadSeq;
      const res = await T.lyr.load(np, (r) => { if (mine === loadSeq && lines && r.lines === lines) refresh(r.lines); });
      if (mine !== loadSeq || !showLyr) return;
      lyricsStamp = T.cfg.stamp;
      if (res && res.lines.length) return showLyrics(res.lines);
      upNext();
    }

    function sync() {
      bPlay.replaceChildren(T.icon(playing() ? 'pause' : 'play'));
      bShuffle.classList.toggle('on', !!mk.shuffleMode);
      bRepeat.classList.toggle('on', !!mk.repeatMode);
    }

    let lastAnchor = 0, lastSecond = -1;
    T.on('nowPlayingItemDidChange', () => { jump(); lastSecond = -1; onItem(); progress(); }, s);
    T.on('playbackStateDidChange', () => { if (seekingTo == null) anchor(); sync(); progress(); tick(); }, s);
    T.on('playbackTimeDidChange', () => {
      if (seekingTo != null) {
        if (Math.abs(playerTime() - seekingTo) < 2 || performance.now() > seekUntil) seekingTo = null;
        else return;
      }
      // Re-anchor only when the clock is off (or every 5 s): the interpolated clock is smoother.
      let at = exactTime(), near = 120;
      if (at == null) {
        const r = mk.currentPlaybackTime || 0, turned = r === lastSecond + 1;
        if (r === lastSecond) return;
        lastSecond = r;
        at = turned ? r - 0.375 : r;                          // timeupdate comes every 250 ms: mid-window
        near = turned ? 200 : 650;
      }
      const off = Math.abs(pos() - at * 1000);
      if (off > near || performance.now() - lastAnchor > 5000) {
        anchor(at * 1000);
        lastAnchor = performance.now();
        if (off > 1000) { shownPos = -1; progress(); if (lines) { active = -1; lines.forEach((l) => l.words.forEach((w) => { w.state = null; })); } tick(); }
      }
    }, s);
    T.on('queueItemsDidChange', () => { if (!lines) upNext(); }, s);

    function relayout() { anchor(); onItem().then(() => { progress(); tick(); }); }
    // An offset moved step by step from script (see the colour field above). Across goes on `translate`,
    // up/down on `transform`, so the two never override each other.
    function mover(el, axis, reach) {
      reach = Math.max(1, reach);
      const at = (v) => axis === 'x' ? { translate: v + 'px 0' } : { transform: 'translateY(' + v + 'px)' };
      const an = el.animate([at(-reach), at(reach)], { duration: 1000, fill: 'both' });
      an.pause();
      const move = (v) => { an.currentTime = (v / reach + 1) * 500; };   // v: -reach…reach px
      move(0);
      return move;
    }

    // Burn-in care: the title block and the clock float together, on one slow path (two sines, periods of
    // a minute or two). Ten sub-pixel steps a second on two GPU layers read as a smooth drift, at the
    // cost of ten composites a second — not a 60 fps animation. The same tick moves the colour field.
    // (The title's padding leaves room for its shadow: overflow:hidden, needed for the ellipsis, clips.)
    const FLOAT_X = 12, FLOAT_Y = 8, FLOAT_PX = 97, FLOAT_PY = 131;   // reach (px), periods (s)
    const floaters = [head, clock].map((el) => {
      el.classList.add('float');
      return { mx: mover(el, 'x', FLOAT_X), my: mover(el, 'y', FLOAT_Y) };
    });
    const floatFrom = performance.now() - Math.random() * 3600e3;
    let driftTimer = 0;
    function driftStep() {
      clearTimeout(driftTimer);
      if (s.el.hidden || !s.el.isConnected) return;
      const t = (performance.now() - floatFrom) / 1000;
      const x = FLOAT_X * Math.sin(2 * Math.PI * t / FLOAT_PX), y = FLOAT_Y * Math.sin(2 * Math.PI * t / FLOAT_PY + 1.3);
      for (const f of floaters) { f.mx(x); f.my(y); }
      ambStep(t);
      paintProgress();
      driftTimer = setTimeout(driftStep, marqStep(performance.now()) ? 50 : 100);
    }

    let resizeTimer = 0;
    const onResize = () => {
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(() => {
        applyScale();
        if (curImg) drawPane(paneFront, curImg);
        marquee(ti);
        marquee(ar);
      }, 200);
    };
    window.addEventListener('resize', onResize);

    s.ondrop = () => {
      clearTimeout(idleTimer); clearTimeout(clockTimer); clearTimeout(tickTimer); clearTimeout(driftTimer);
      clearTimeout(resizeTimer); clearTimeout(paneTimer); cancelAnimationFrame(ambRaf);
      window.removeEventListener('resize', onResize);
      dropVideo(); loadSeq++;
    };
    relayout();
    s.focusEl = bPlay;
  };

  // Starting something from anywhere: go to Now Playing.
  // One screen, two layouts: the full-screen animated one (this file) or the standard one (tv_player_std.js),
  // chosen in Settings. Rebuilt whenever Now Playing is opened, so a change applies at once.
  T.screens.now = function (s, params) {
    return (T.cfg.get('full') ? T.screens.nowFull : T.screens.nowStd)(s, params);
  };
  T.onPlay = () => { T.calmNext = true; T.tab('now', true); };

})();
