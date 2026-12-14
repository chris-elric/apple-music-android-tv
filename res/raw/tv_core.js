// TV interface over music.apple.com, driven by the remote through MainActivity:
//   __tv.key('up'|'down'|'left'|'right'|'ok'|'hold'|'back') → true when handled.
// Data comes from the page's own signed-in MusicKit session (MusicKit.getInstance().api.music),
// playback goes through the official player. Nothing here touches streams or tokens.
// Files: tv_i18n.js (translations), tv_core.js (this: shell, focus, navigation, API), tv_screens.js, tv_player.js.
// Re-running them replaces the old interface: `node tools/cdp.mjs run res/raw/tv_i18n.js res/raw/tv_core.js res/raw/tv_screens.js res/raw/tv_player.js`.
(function () {
  'use strict';
  if (window.__tv) try { window.__tv.destroy(); } catch (e) { console.log('amtv destroy', e); }

  const native = window.AmtvNative || { mode() {}, exit() {}, keyboard() {} };

  const T = window.__tv = { screens: {}, native };

  // ---- First-start timeline (developer options): what happened when, seconds since the page started, and every
  // moment the interface froze — to tell which step makes the first song or animated cover hang.
  T.tl = (() => {
    const list = [];
    const add = (m) => {
      list.push('+' + (performance.now() / 1000).toFixed(1) + ' s  ' + m);
      if (list.length > 120) list.splice(0, list.length - 120);
    };
    add.list = list;
    add.once = new Set();
    add.first = (k, m) => { if (!add.once.has(k)) { add.once.add(k); add(m); } };
    return add;
  })();
  try {
    new PerformanceObserver((l) => {
      for (const e of l.getEntries()) if (e.duration >= 400) T.tl('UI bloqueada ' + Math.round(e.duration) + ' ms');
    }).observe({ type: 'longtask', buffered: true });
  } catch (e) { /* no long-task timing here */ }
  (() => {                                                                  // frames that came late (also without longtask)
    let last = performance.now(), frozen = 0;
    const tick = (now) => {
      const gap = now - last;
      last = now;
      if (gap > 900 && !document.hidden) { frozen++; if (frozen <= 60) T.tl('pantalla congelada ' + Math.round(gap) + ' ms'); }
      requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  })();
  const listeners = [];

  // Interface language: the one picked in Settings, else the system's when there is a table for it,
  // else English. Strings are written in Russian in the code; tv_i18n.js maps them to each language.
  const I18N = window.__amtvI18n || { LANGS: [['en', 'English'], ['ru', 'Русский']], en: {} };
  // The app gives the page English, the chosen language and the system's; any other table is asked for when needed.
  const known = (l) => l === 'ru' || !!I18N[l] || (I18N.LANGS || []).some((x) => x[0] === l);
  const tableOf = (l) => {
    if (I18N[l] == null && l !== 'ru') {
      try { I18N[l] = JSON.parse((native.i18n && native.i18n(l)) || '{}'); } catch (e) { I18N[l] = {}; }
    }
    return I18N[l] || {};
  };
  function systemLang() {
    const nl = String(navigator.language || '').toLowerCase(), l = nl.split(/[-_]/)[0];
    if (l === 'zh') return !/hant|-tw|-hk|-mo/.test(nl) && known('zh') ? 'zh' : 'en';   // Simplified only
    return known(l) ? l : 'en';
  }
  let lang = '';
  try { lang = localStorage.getItem('amtv.lang') || ''; } catch (e) {}
  if (!known(lang)) lang = '';
  try { native.lang && native.lang(lang); } catch (e) {}                 // the splash follows the same choice
  if (!lang) lang = systemLang();
  T.lang = lang;
  T.LANGS = I18N.LANGS.filter(([id]) => known(id));                    // each under its own name
  T.t = (ru, ...args) => {
    const table = tableOf(lang), en = I18N.en || {};
    let out = lang === 'ru' ? ru : (table[ru] != null ? table[ru] : (en[ru] != null ? en[ru] : ru));
    for (const a of args) out = out.replace('%s', a);
    return out;
  };
  T.setLang = (l) => {
    try { localStorage.setItem('amtv.lang', l); } catch (e) {}
    try { native.lang && native.lang(l); } catch (e) {}
    if (native.reload) native.reload(); else location.reload();   // the app reloads behind its splash
  };

  // ---------------------------------------------------------------- DOM helpers

  // h('div', 'cls', kids…) or h('div', {class, text, style, onok, onhold, onfocus, onkey, attr…}, kids…)
  function h(tag, a, ...kids) {
    const e = document.createElement(tag);
    if (typeof a === 'string') e.className = a;
    else if (a) for (const k in a) {
      const v = a[k];
      if (v == null || v === false) continue;
      if (k === 'class') e.className = v;
      else if (k === 'text') e.textContent = v;
      else if (k === 'style') e.style.cssText = v;
      else if (k.startsWith('on')) e['_' + k] = v;           // our own handlers, not DOM events
      else e.setAttribute(k, v === true ? '' : v);
    }
    for (const c of kids.flat(Infinity)) if (c != null && c !== false) e.append(c.nodeType ? c : String(c));
    return e;
  }
  T.h = h;

  T.img = (url, cls) => url
    ? h('img', { class: cls, src: url, loading: 'lazy', decoding: 'async', alt: '' })
    : h('div', (cls || '') + ' noart');

  // Apple artwork URLs are templates: …/{w}x{h}bb.{f}. Ask for exactly what the screen shows.
  T.art = (a, px, py) => a && a.url
    ? a.url.replace('{w}', Math.round(px)).replace('{h}', Math.round(py || px)).replace('{f}', 'jpg') : '';
  T.color = (a) => a && a.bgColor ? '#' + a.bgColor : '#1c1c1e';

  T.title = (x) => {
    const a = x && x.attributes || {};
    const t = a.name != null ? a.name : a.title;
    return typeof t === 'object' && t ? (t.stringForDisplay || '') : (t || '');
  };
  T.notes = (a) => {
    const n = a && (a.editorialNotes || a.description);
    return !n ? '' : typeof n === 'string' ? n : (n.short || n.standard || '');
  };
  T.plain = (s) => String(s || '').replace(/<[^>]*>/g, '');
  T.dur = (ms) => {
    const s = Math.round((ms || 0) / 1000);
    return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0');
  };

  // ---------------------------------------------------------------- icons

  // Apple's own glyphs, taken from the page at run time (nothing of theirs is stored here): found by
  // their button's test id or the start of their outline. Missing ones fall back to ours below.
  const OWN = {
    play: 'M8 5v14l11-7z', pause: 'M6 5h4v14H6zm8 0h4v14h-4z',
    next: 'M16 6h2v12h-2zM6 18l8.5-6L6 6z', prev: 'M6 6h2v12H6zm3.5 6 8.5 6V6z',
    shuffle: 'M10.6 9.2 5.4 4 4 5.4l5.2 5.2zM14.5 4l2 2L4 18.6 5.4 20 17.9 7.5l2.1 2.1V4zm.3 9.4-1.4 1.4 3.1 3.1L14.5 20H20v-5.5l-2.1 2.1z',
    repeat: 'M7 7h10v3l4-4-4-4v3H5v6h2zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2z',
    favorite: 'M12 17.3 18.2 21l-1.6-7L22 9.2l-7.2-.6L12 2 9.2 8.6 2 9.2 7.5 14l-1.6 7z',
    queue: 'M4 6h2v2H4zm4 0h12v2H8zM4 11h2v2H4zm4 0h12v2H8zM4 16h2v2H4zm4 0h12v2H8z',
    lyrics: 'M4 4h16a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H8l-4 4V5a1 1 0 0 1 1-1zm3 4v2h10V8zm0 4v2h7v-2z',
    more: 'M6 10.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zm6 0a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zm6 0a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3z',
    plus: 'M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z',
    info: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm-1 8h2v7h-2zm0-3h2v2h-2z',
    person: 'M12 12.2a4.1 4.1 0 1 0 0-8.2 4.1 4.1 0 0 0 0 8.2zm0 1.9c-4.6 0-8 2.3-8 5.2V20h16v-.7c0-2.9-3.4-5.2-8-5.2z',
    video: 'M3 6.5A1.5 1.5 0 0 1 4.5 5h10A1.5 1.5 0 0 1 16 6.5v2.2l5-3.2v13l-5-3.2v2.2a1.5 1.5 0 0 1-1.5 1.5h-10A1.5 1.5 0 0 1 3 17.5z',
    search: 'M15.5 14h-.8l-.3-.3A6.5 6.5 0 1 0 9.5 16a6.5 6.5 0 0 0 4.2-1.6l.3.3v.8l5 5 1.5-1.5zm-6 0a4.5 4.5 0 1 1 0-9 4.5 4.5 0 0 1 0 9z',
    home: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z', new: 'M4 4h7v7H4zm9 0h7v7h-7zM4 13h7v7H4zm9 0h7v7h-7z',
    radio: 'M12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM6.3 6.3l1.5 1.5a6 6 0 0 0 0 8.4l-1.5 1.5a8 8 0 0 1 0-11.4zm11.4 0a8 8 0 0 1 0 11.4l-1.5-1.5a6 6 0 0 0 0-8.4z',
    albums: 'M6 2h12v2H6zM4 5h16v2H4zm-1 3h18v14H3z', playlists: 'M3 6h12v2H3zm0 5h12v2H3zm0 5h8v2H3zm14-5v8l5-4z',
    recent: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zm1 10.4 3.5 2.1-.8 1.3L11 13V7h2z',
    songs: 'M12 3v10.6A4 4 0 1 0 14 17V7h4V3z', artists: 'M12 14a3 3 0 0 0 3-3V5a3 3 0 0 0-6 0v6a3 3 0 0 0 3 3zm5-3a5 5 0 0 1-10 0H5a7 7 0 0 0 6 6.9V21h2v-3.1a7 7 0 0 0 6-6.9z',
    explicit: 'M4 3h16a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zm5 4v10h6v-2h-4v-2h4v-2h-4V9h4V7z',
    chevron: 'm9 6 6 6-6 6-1.4-1.4 4.6-4.6-4.6-4.6z',
    // eight rounded teeth: the old flat-cut ones read as clipped at the edges
    settings: 'M10.25 3.51L10.48 2.61Q10.67 1.89 11.42 1.82A10.2 10.2 0 0 1 12.58 1.82Q13.33 1.89 13.52 2.61L13.75 3.51Q13.94 4.24 14.65 4.45A8 8 0 0 1 15.46 4.79Q16.12 5.14 16.77 4.76L17.56 4.29Q18.21 3.91 18.79 4.39A10.2 10.2 0 0 1 19.61 5.21Q20.09 5.79 19.71 6.44L19.24 7.23Q18.86 7.88 19.21 8.54A8 8 0 0 1 19.55 9.35Q19.76 10.06 20.49 10.25L21.39 10.48Q22.11 10.67 22.18 11.42A10.2 10.2 0 0 1 22.18 12.58Q22.11 13.33 21.39 13.52L20.49 13.75Q19.76 13.94 19.55 14.65A8 8 0 0 1 19.21 15.46Q18.86 16.12 19.24 16.77L19.71 17.56Q20.09 18.21 19.61 18.79A10.2 10.2 0 0 1 18.79 19.61Q18.21 20.09 17.56 19.71L16.77 19.24Q16.12 18.86 15.46 19.21A8 8 0 0 1 14.65 19.55Q13.94 19.76 13.75 20.49L13.52 21.39Q13.33 22.11 12.58 22.18A10.2 10.2 0 0 1 11.42 22.18Q10.67 22.11 10.48 21.39L10.25 20.49Q10.06 19.76 9.35 19.55A8 8 0 0 1 8.54 19.21Q7.88 18.86 7.23 19.24L6.44 19.71Q5.79 20.09 5.21 19.61A10.2 10.2 0 0 1 4.39 18.79Q3.91 18.21 4.29 17.56L4.76 16.77Q5.14 16.12 4.79 15.46A8 8 0 0 1 4.45 14.65Q4.24 13.94 3.51 13.75L2.61 13.52Q1.89 13.33 1.82 12.58A10.2 10.2 0 0 1 1.82 11.42Q1.89 10.67 2.61 10.48L3.51 10.25Q4.24 10.06 4.45 9.35A8 8 0 0 1 4.79 8.54Q5.14 7.88 4.76 7.23L4.29 6.44Q3.91 5.79 4.39 5.21A10.2 10.2 0 0 1 5.21 4.39Q5.79 3.91 6.44 4.29L7.23 4.76Q7.88 5.14 8.54 4.79A8 8 0 0 1 9.35 4.45Q10.06 4.24 10.25 3.51ZM12 8.4a3.6 3.6 0 1 0 0 7.2a3.6 3.6 0 1 0 0 -7.2Z',
  };
  const BY_TESTID = { search: 'search', home: 'home', new: 'new', radio: 'radio', 'recently-added': 'recent', artists: 'artists',
    albums: 'albums', songs: 'songs', 'made-for-you': 'madeforyou', 'all-playlists': 'playlists', 'more-button': 'more',
    'explicit-badge': 'explicit', 'favorite-button': 'favorite', 'header-title': 'chevron' };
  const BY_PATH = { 'M20.767 20.44': 'shuffle', 'M18.14 20.68': 'next', 'M10.345 23.287': 'play', 'M13.293 22.772': 'pause',
    'M9.545 14.272': 'repeat' };
  const brand = window.__amtvBrand || {};
  const apple = Object.assign({}, brand.icons);                  // a build may bring its own glyph set (brand.js)

  function clean(svg) {
    const c = svg.cloneNode(true);
    if (!c.getAttribute('viewBox')) return null;
    for (const a of ['width', 'height', 'class', 'style', 'aria-hidden', 'role', 'focusable']) c.removeAttribute(a);
    c.querySelectorAll('circle').forEach((n) => n.remove());                // the "more" button's backing disc
    for (const n of [c, ...c.querySelectorAll('*')]) {
      if (n.getAttribute('fill') && n.getAttribute('fill') !== 'none') n.removeAttribute('fill');
      n.removeAttribute('fill-opacity');
    }
    return c.outerHTML;
  }

  function harvest() {
    (function walk(r) {
      for (const e of r.querySelectorAll('*')) {
        if (e.shadowRoot && e.id !== 'amtv-tv') walk(e.shadowRoot);
        if (e.tagName !== 'svg' || e.closest('#amtv-tv')) continue;
        const d = (e.querySelector('path') && e.querySelector('path').getAttribute('d')) || '';
        let key = null;
        for (const pre in BY_PATH) if (d.startsWith(pre)) key = BY_PATH[pre];
        for (let p = e, i = 0; !key && p && i < 7; i++) {
          const tid = p.getAttribute && p.getAttribute('data-testid');
          if (tid && BY_TESTID[tid]) key = BY_TESTID[tid];
          p = p.parentElement || (p.getRootNode && p.getRootNode().host);
        }
        if (key && !apple[key]) { const m = clean(e); if (m) apple[key] = m; }
      }
    })(document);
  }

  function paint(el) {
    const name = el.dataset.ic;
    let markup = apple[name], flip = false;
    if (!markup && name === 'prev' && apple.next) { markup = apple.next; flip = true; }   // Apple mirrors "next"
    if (markup) el.dataset.src = 'apple';
    else markup = OWN[name] ? '<svg viewBox="0 0 24 24"><path fill-rule="evenodd" d="' + OWN[name] + '"/></svg>' : '';
    el.innerHTML = markup;
    el.classList.toggle('flip', flip);
  }

  T.icon = (name, cls) => { const el = h('span', { class: 'ic' + (cls ? ' ' + cls : ''), 'data-ic': name }); paint(el); return el; };
  // Swap our stand-ins for Apple's as their interface renders them (startup, then a few retries).
  T.paintIcons = function () {
    if (missingApple()) harvest();
    if (T.root) T.root.querySelectorAll('.ic:not([data-src="apple"])').forEach(paint);
  };
  // Borrowing glyphs from the page at run time is opt-in (brand.borrowIcons); the default is our set.
  const missingApple = () => !!brand.borrowIcons && Object.values(BY_TESTID).concat(Object.values(BY_PATH)).some((k) => !apple[k]);
  if (missingApple()) harvest();

  // ---------------------------------------------------------------- API

  T.mk = () => window.MusicKit && MusicKit.getInstance && MusicKit.getInstance();
  T.sf = () => (T.mk() && T.mk().storefrontId) || 'us';

  // GET through the page's MusicKit (it adds both tokens). Promise cache; failures are not cached.
  // Apple's AMP sometimes answers 500 "Upstream Service Error" (~1 in 10): retried.
  // persist: also kept on the box between launches (home, browse, radio): shown at once on the next
  // start while a fresh copy loads quietly for the time after.
  const cache = new Map(), STORE = 'amtv.api.';
  T.api = function (path, params, ttl, persist) {
    path = path.replace('{sf}', T.sf());
    const key = path + '?' + JSON.stringify(params || {});
    const hit = cache.get(key);
    if (hit && Date.now() - hit.t < (ttl || 5 * 60e3)) return hit.p;
    if (persist && !hit) {
      let stored = null;
      try { stored = JSON.parse(localStorage.getItem(STORE + key)); } catch (e) {}
      if (stored) {
        const p = Promise.resolve(stored);
        cache.set(key, { t: Date.now(), p });
        fetchFresh(key, path, params).then((d) => keep(key, d)).catch(() => {});
        return p;
      }
    }
    const p = fetchFresh(key, path, params);
    cache.set(key, { t: Date.now(), p });
    p.catch(() => cache.delete(key));
    if (persist) p.then((d) => keep(key, d)).catch(() => {});
    return p;
  };
  function keep(key, data) {
    cache.set(key, { t: Date.now(), p: Promise.resolve(data) });
    try { localStorage.setItem(STORE + key, JSON.stringify(data)); } catch (e) { /* quota: just not kept */ }
  }
  function fetchFresh(key, path, params) {
    return (async () => {
      for (let i = 0; ; i++) {
        try { return (await T.mk().api.music(path, params || {})).data; }
        catch (e) {
          if (i >= 2 || !/50\d|upstream/i.test(String(e && (e.errorCode || e.status || e.message)))) throw e;
          await new Promise(r => setTimeout(r, 400 * (i + 1)));
        }
      }
    })();
  }
  T.forget = (prefix) => {
    for (const k of cache.keys()) if (k.startsWith(prefix)) cache.delete(k);
    try { for (const k of Object.keys(localStorage)) if (k.startsWith(STORE + prefix)) localStorage.removeItem(k); } catch (e) {}
  };

  // ---------------------------------------------------------------- shell

  // SF Pro Display for the whole app: every weight the interface asks for lands on one of the three files
  // (light → Regular, 500 → Medium, 600 and up → Bold), so no weight is ever faked by the browser.
  let sfproEl = null;
  (function () {
    if (document.getElementById('amtv-sfpro')) return;
    const st = sfproEl = document.createElement('style');
    st.id = 'amtv-sfpro';
    st.textContent = [['Regular', '100 400'], ['Medium', '500'], ['Bold', '600 900']].map((f) => '@font-face{font-family:"SF Pro Display";src:url(/amtv/SF-Pro-Display-'
      + f[0] + '.otf) format("opentype");font-weight:' + f[1] + ';font-display:swap}').join('');
    document.head.append(st);
    try { ['400', '500', '700'].forEach((w) => document.fonts.load(w + ' 16px "SF Pro Display"').catch(() => {})); } catch (e) { /* ignore */ }
  })();

  const hostCss = document.createElement('style');
  hostCss.id = 'amtv-host-css';
  // Apple's own interface stays loaded (it owns the player) but is never laid out or painted.
  // A build may ship a font in the APK (brand.font; MainActivity serves /amtv/…): no network, first frame.
  const brandFont = (window.__amtvBrand || {}).font;
  hostCss.textContent = (brandFont ? '@font-face{font-family:"AMTV Brand";src:url(/amtv/' + brandFont
      + ') format("woff2");font-weight:1 1000;font-display:block}' : '')
    + '#amtv-tv{position:fixed;inset:0;z-index:2147483646;background:#000;contain:strict;display:none}#amtv-tv.video-on{background:transparent!important}';
  // TV mode on/off is this sheet's media switch, not a class on <html>: the site rewrites <html>'s
  // classes while it starts, which wiped ours and showed its own (signed-out looking) page for a moment.
  // Hidden with display:none, not content-visibility:hidden. Apple's interface still follows the music
  // (its mini player cross-fades every new cover); in a content-visibility subtree such a transition
  // got stuck and kept the page drawing 60 frames a second for minutes after a track change.
  const modeCss = document.createElement('style');
  modeCss.id = 'amtv-mode-css';
  modeCss.textContent = '.body-container{display:none!important}'
    + 'html,body{overflow:hidden!important}#amtv-tv{display:block!important}';
  modeCss.media = 'not all';
  document.head.append(hostCss, modeCss);
  const tvMode = (on) => { modeCss.media = on ? 'all' : 'not all'; };

  const host = h('div', { id: 'amtv-tv' });
  const root = host.attachShadow({ mode: 'open' });
  document.body.append(host);
  T.root = root;
  // The app injects the interface while the site is still starting: if the site's start-up replaces <head> or
  // <body> children, ours are put back (checked for the first minute only).
  (function keep(n) {
    if (!host.isConnected && document.body) document.body.append(host);
    for (const el of [hostCss, modeCss, sfproEl]) if (el && !el.isConnected && document.head) document.head.append(el);
    if (n > 0) setTimeout(() => keep(n - 1), 500);
  })(120);

  const style = h('style');
  root.append(style);
  T.css = (text) => { style.textContent += '\n' + text; };

  const nav = h('nav', 'nav row');
  const stage = h('div', 'stage');
  const toastEl = h('div', 'toast');
  const layer = h('div', 'layer');                          // menus and dialogs
  const spinner = (cls) => h('div', cls, h('div', 'sp', [0, 1, 2, 3, 4, 5, 6, 7].map((k) =>
    h('i', { style: 'transform:rotate(' + k * 45 + 'deg);opacity:' + (1 - k * 0.11).toFixed(2) }))));
  const busyEl = spinner('busy');
  // The backdrop: two layers that cross-fade to the colour of whatever is focused (artwork colour).
  const tintEl = h('div', 'tint', h('div', 'tl'), h('div', 'tl'));
  const diagPanel = h('div', { class: 'diagp', hidden: true });
  root.append(tintEl, nav, stage, toastEl, layer, busyEl, diagPanel);
  T.setDiagOverlay = (on) => {
    diagPanel.hidden = !on;
    if (on && native.getPlaybackDiag) {
      const dump = String(native.getPlaybackDiag() || '');
      if (dump) renderDiagLines(dump.split('\n'));
    }
  };
  function renderDiagLines(lines) {
    if (diagPanel.hidden) return;
    const recent = (lines || []).slice(-14);
    diagPanel.replaceChildren(
      h('div', 'dhd', T.t('Подробная диагностика воспроизведения')),
      ...recent.map((ln) => {
        const cls = /\[ERROR\]|\[DRM_REFUSED\]|\[DRM_INJECT_ERR\]|\[ATMOS_MISS\]/.test(ln) ? 'dl err'
          : /\[FALLBACK\]|\[ATMOS_FP\]/.test(ln) ? 'dl warn'
          : /\[DRM_OK\]|\[DRM_INJECT\]|\[ATMOS_OK\]/.test(ln) ? 'dl ok' : 'dl';
        return h('div', cls, ln);
      })
    );
  }
  window.__amtvDiagEvent = (ev) => {
    if (!ev || !Array.isArray(ev.lines)) return;
    if (T.cfg && T.cfg.get('verboseDiag')) {
      diagPanel.hidden = false;
      renderDiagLines(ev.lines);
    }
  };
  let tintKey = '', tintI = 0;
  const hex3 = (c) => { const m = /^#?([0-9a-f]{6})$/i.exec(String(c || '')); if (!m) return null; const n = parseInt(m[1], 16); return [n >> 16, (n >> 8) & 255, n & 255]; };
  const mixc = (c, k) => 'rgb(' + c.map((v) => Math.round(v * k)).join(',') + ')';
  // Artwork colours run from near-white to near-black: both are pulled into a band that keeps white text readable.
  T.tint = function (color) {
    const c = hex3(color) || [44, 48, 72];
    if (tintKey === c.join()) return;
    tintKey = c.join();
    const mx = Math.max.apply(null, c), mn = Math.min.apply(null, c), l = (0.3 * c[0] + 0.59 * c[1] + 0.11 * c[2]) / 255;
    let v = c;
    if (mx - mn < 24) v = c.map((q) => Math.round(q * 0.5 + 20));                               // grey/white/black cover: a soft slate, not a glare
    else if (l > 0.55) v = c.map((q) => Math.round(q * (0.55 / l)));
    else if (l < 0.18) v = c.map((q) => Math.min(255, Math.round(q * 1.8 + 22)));
    const top = mixc(v, 0.9), mid = mixc(v, 0.55), bot = mixc(v, 0.2);
    tintI ^= 1;
    const el = tintEl.children[tintI], old = tintEl.children[tintI ^ 1];
    el.style.background = 'radial-gradient(130% 80% at 30% -10%, ' + top + ' 0%, transparent 70%), linear-gradient(180deg, ' + mid + ' 0%, ' + bot + ' 100%)';
    el.style.opacity = '1';
    old.style.opacity = '0';
  };
  T.tint('#2c3048');

  // Apple's activity spinner while something we asked for is on its way (shown only past 120 ms):
  // on the card/row/button that was pressed (faded under it), or mid-screen when nothing was.
  let busyN = 0, busyShow = 0, busyGuard = 0;
  function unbusy(el) {
    el._busy = 0;
    clearTimeout(el._busyT);
    clearTimeout(el._busyG);
    el.classList.remove('loading');
    if (el._spin) { el._spin.remove(); el._spin = null; }
  }
  T.busy = function (on, el) {
    if (el && el.nodeType && !nav.contains(el)) {
      if (on) {
        el._busy = (el._busy || 0) + 1;                       // (undefined + 1 is NaN: the spinner never left)
        if (el._busy > 1) return;
        el._busyT = setTimeout(() => {
          el.classList.add('loading');
          (el.querySelector('.art') || el).append(el._spin = spinner('mspin'));
        }, 120);
        el._busyG = setTimeout(() => unbusy(el), 25000);
      } else if (el._busy && --el._busy === 0) unbusy(el);
      return;
    }
    busyN = Math.max(0, busyN + (on ? 1 : -1));
    clearTimeout(busyShow);
    clearTimeout(busyGuard);
    if (busyN) {
      busyShow = setTimeout(() => busyEl.classList.add('on'), 120);
      busyGuard = setTimeout(() => { busyN = 0; busyEl.classList.remove('on'); }, 25000);
    } else busyEl.classList.remove('on');
  };
  T.stage = stage;

  T.css(`
:host { all: initial; }
* { box-sizing: border-box; }
:host, .stage { font-family: "SF Pro Display", "AMTV Brand", Roboto, "Noto Sans", "Noto Sans Devanagari", "Noto Sans CJK JP", "Noto Sans CJK KR", "Noto Sans CJK SC", "Noto Sans Arabic", "Noto Sans Thai", "Noto Sans Hebrew", system-ui, sans-serif; letter-spacing: -.003em; font-synthesis: none; color: #f2f2f5; -webkit-font-smoothing: antialiased; }
.ic { display: inline-flex; width: 1em; height: 1em; flex: none; align-items: center; justify-content: center; }
.ic svg { width: 100%; height: 100%; fill: currentColor; }
.ic.flip svg { transform: scaleX(-1); }
img { display: block; }
[hidden] { display: none !important; }

.tint { position: absolute; inset: 0; background: #0c0c0e; }
.tint .tl { position: absolute; inset: 0; opacity: 0; transition: opacity .7s ease; }
.nav { position: absolute; top: 0; left: 0; right: 0; height: 64px; z-index: 5; display: flex; justify-content: center;
  align-items: center; background: transparent; transition: opacity .4s; }
.nav.ghost:not(:focus-within):not(.has-focus) { opacity: 0; }
.pill { display: flex; gap: 6px; padding: 5px 7px; border-radius: 999px; background: rgba(255,255,255,.16); -webkit-backdrop-filter: blur(28px) saturate(1.6); backdrop-filter: blur(28px) saturate(1.6); box-shadow: 0 6px 24px rgba(0,0,0,.18); }
.tab { padding: 8px 18px; border-radius: 999px; font-size: 13px; font-weight: 500; color: rgba(255,255,255,.78); white-space: nowrap;
  display: flex; align-items: center; gap: 6px; transition: background-color .15s, color .15s, transform .15s, font-weight .25s; }
.tab .ic { font-size: 15px; }
.tab.sel { background: rgba(255,255,255,.94); color: #000; font-weight: 600; }
.nav.has-focus .tab.sel:not(.focus) { background: rgba(255,255,255,.26); color: #fff; }
/* A label is as wide as its bold self, so turning bold (a variable font eases into it) moves nothing. */
.tab .lb { display: inline-flex; flex-direction: column; align-items: center; }
.tab .lb::after { content: attr(data-t); font-weight: 600; height: 0; overflow: hidden; visibility: hidden; }
.tab.focus { background: #fff; color: #000; transform: scale(1.08); box-shadow: 0 6px 18px rgba(0,0,0,.3); }
.eq { display: flex; gap: 2px; align-items: flex-end; height: 11px; }
.eq i { width: 2px; height: 100%; border-radius: 1px; background: rgba(255,255,255,.55); transform-origin: 50% 100%; transition: background-color .3s; }
.playing .eq i { background: currentColor; }

.stage { position: absolute; inset: 0; }
.screen { position: absolute; inset: 64px 0 0 0; overflow: hidden; background: transparent; }
.screen.full { inset: 0; }
.screen.enter { z-index: 3; opacity: 0; }
.screen.enter.in { opacity: 1; transition: opacity .25s ease-out; }
.page { position: relative; padding: 24px 0 100px; transition: transform .25s ease-out; will-change: transform; }

h1 { font-size: 26px; font-weight: 700; letter-spacing: -.4px; margin: 4px 48px 18px; }
h2 { font-size: 20px; font-weight: 700; margin: 0 48px 2px; color: #fff; letter-spacing: -.2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.shelf { margin-bottom: 18px; }
.vp { overflow: hidden; padding: 12px 0 10px; }
.track { position: relative; display: flex; gap: 14px; padding: 0 48px; transition: transform .22s ease-out; }

.card { flex: none; width: var(--w, 130px); transition: transform .15s ease-out; }
.card .art { position: relative; width: var(--w, 130px); height: var(--h, var(--w, 130px)); border-radius: 14px; overflow: hidden; background: rgba(255,255,255,.1); box-shadow: 0 6px 18px rgba(0,0,0,.28); }
.card .art img, .card .art .noart { width: 100%; height: 100%; object-fit: cover; }
.card.round .art { border-radius: 50%; }
.card .t1 { margin-top: 8px; font-size: 13px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.card .t2 { margin-top: 2px; font-size: 11px; color: rgba(255,255,255,.58); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.card.focus { transform: scale(1.09); }
.card.focus .art { box-shadow: 0 14px 30px rgba(0,0,0,.5), 0 0 0 2px rgba(255,255,255,.9); }
.card .badge { position: absolute; left: 6px; top: 6px; font-size: 9px; font-weight: 700; background: rgba(0,0,0,.45); -webkit-backdrop-filter: blur(10px); backdrop-filter: blur(10px); color: #fff; padding: 2px 6px; border-radius: 5px; }
.noart { background: rgba(255,255,255,.12); }

.btn { display: inline-flex; align-items: center; gap: 8px; padding: 10px 22px; border-radius: 999px; background: rgba(255,255,255,.2); -webkit-backdrop-filter: blur(20px); backdrop-filter: blur(20px);
  font-size: 14px; font-weight: 600; transition: transform .15s, background-color .15s, color .15s; }
.btn .ic { font-size: 16px; }
.btn.red { background: rgba(255,255,255,.92); color: #000; }
.btn.focus { transform: scale(1.08); background: #fff; color: #000; box-shadow: 0 8px 22px rgba(0,0,0,.4), 0 0 0 3px rgba(255,255,255,.35); }
.btns { display: flex; gap: 14px; padding: 6px 0; }

.list .item { display: flex; align-items: center; gap: 14px; padding: 9px 14px; border-radius: 14px; font-size: 14px; transition: background-color .12s; }
.list .item.focus { background: rgba(255,250,242,.96); color: #000; box-shadow: 0 8px 22px rgba(0,0,0,.25); }
.list .item.focus .b, .list .item.focus .d, .list .item.focus .n, .list .item.focus .ex { color: rgba(0,0,0,.55); }
.item .ex { font-size: 10px; color: rgba(255,255,255,.6); margin-left: 5px; vertical-align: -1px; }
.item .n { width: 24px; text-align: right; color: rgba(255,255,255,.5); font-size: 13px; flex: none; }
.item .th { width: 44px; height: 44px; border-radius: 8px; flex: none; object-fit: cover; }
.item .tx { flex: 1; min-width: 0; }
.item .a { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.item .b { font-size: 11.5px; color: rgba(255,255,255,.6); margin-top: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.item .d { color: rgba(255,255,255,.6); font-size: 12px; flex: none; }
.item.now .a { font-weight: 700; }
.item.now .a::before { content: ''; display: inline-block; width: 7px; height: 7px; margin-right: 8px; border-radius: 50%; background: currentColor; vertical-align: 1px; }

.msg { margin: 60px 48px; color: rgba(255,255,255,.6); font-size: 16px; }
.msg.err { color: #ff6b5e; }
.skel { display: flex; gap: 14px; padding: 12px 48px; }
.skel div { width: 130px; height: 130px; border-radius: 14px; background: rgba(255,255,255,.08); flex: none; }

.busy { position: absolute; left: 50%; top: 50%; width: 64px; height: 64px; margin: -32px 0 0 -32px; border-radius: 16px; z-index: 15;
  background: rgba(50,50,56,.8); opacity: 0; transition: opacity .15s; pointer-events: none; }
.busy.on { opacity: 1; }
.busy .sp { position: absolute; inset: 0; animation: amtvspin .9s steps(8) infinite; will-change: transform; }
.busy:not(.on) .sp { animation: none; }
.mspin { position: absolute; left: 50%; top: 50%; width: 40px; height: 40px; margin: -20px 0 0 -20px; border-radius: 50%;
  background: rgba(0,0,0,.55); z-index: 2; pointer-events: none; }
.btn .mspin, .chip .mspin, .tb .mspin { transform: scale(.7); }
.mspin .sp { position: absolute; inset: 0; animation: amtvspin .9s steps(8) infinite; will-change: transform; }
.mspin i { position: absolute; left: 18.5px; top: 8px; width: 3px; height: 7px; border-radius: 1.5px; background: #fff; transform-origin: 1.5px 12px; }
.item, .btn, .chip { position: relative; }
.card.loading .art img, .card.loading .art .noart, .spot.loading .art img { opacity: .45; transition: opacity .2s; }
.item.loading > :not(.mspin), .btn.loading > :not(.mspin), .chip.loading > :not(.mspin) { opacity: .4; transition: opacity .2s; }
.busy i { position: absolute; left: 30.5px; top: 14px; width: 3px; height: 9px; border-radius: 2px; background: #fff; transform-origin: 1.5px 18px; }
@keyframes amtvspin { to { transform: rotate(360deg); } }
.toast { position: absolute; left: 50%; bottom: 36px; transform: translate(-50%, 20px); opacity: 0; z-index: 20;
  background: rgba(60,60,66,.72); -webkit-backdrop-filter: blur(24px); backdrop-filter: blur(24px); padding: 12px 22px; border-radius: 16px; font-size: 15px; transition: opacity .2s, transform .2s; max-width: 70%; }
.toast.on { opacity: 1; transform: translate(-50%, 0); }
.diagp { position: absolute; left: 24px; bottom: 24px; max-width: 78%; z-index: 25; pointer-events: none;
  background: rgba(10,10,14,.84); border: 1px solid rgba(255,255,255,.18); border-radius: 12px; padding: 10px 14px;
  font-family: ui-monospace, "Roboto Mono", monospace; font-size: 11px; line-height: 1.38; color: #e5e5ea; }
.diagp .dhd { font-weight: 700; color: #ff9f0a; margin-bottom: 4px; font-size: 11.5px; }
.diagp .dl { white-space: pre-wrap; word-break: break-all; }
.diagp .dl.err { color: #ff6961; font-weight: 600; }
.diagp .dl.warn { color: #ffd60a; }
.diagp .dl.ok { color: #30d158; }

.layer { position: absolute; inset: 0; z-index: 10; display: none; background: rgba(0,0,0,.6); align-items: center; justify-content: center; }
.layer.on { display: flex; }
.menu { width: 360px; max-height: 440px; overflow: hidden; background: rgba(50,50,56,.78); -webkit-backdrop-filter: blur(34px) saturate(1.5); backdrop-filter: blur(34px) saturate(1.5); border-radius: 22px; padding: 10px; }
.menu .hd { font-size: 13px; color: #999; padding: 10px 12px; border-bottom: 1px solid #2e2e30; margin-bottom: 6px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.menu .mi { padding: 12px 16px; border-radius: 12px; font-size: 15px; }
.menu .mi.focus { background: rgba(255,255,255,.94); color: #000; }
.menu .mi.focus.on::after { border-color: #000; }
.menu .mi.on { display: flex; align-items: center; justify-content: space-between; }
.menu .mi.on::after { content: ''; width: 6px; height: 12px; margin: -3px 6px 0 12px; border: solid #fff; border-width: 0 2px 2px 0; transform: rotate(45deg); }
.sheet { width: 620px; max-height: 440px; display: flex; flex-direction: column; border-radius: 26px; padding: 22px 26px 8px;
  background: rgba(46,46,52,.74); -webkit-backdrop-filter: blur(40px) saturate(1.6); backdrop-filter: blur(40px) saturate(1.6);
  border: 1px solid rgba(255,255,255,.12); box-shadow: 0 30px 80px rgba(0,0,0,.5); }
.sheet.focus { transform: none; }
.sheet .shhd { display: flex; align-items: center; gap: 14px; padding-bottom: 14px; border-bottom: 1px solid rgba(255,255,255,.1); }
.sheet .shart { width: 56px; height: 56px; border-radius: 10px; overflow: hidden; flex: none; }
.sheet .shart img { width: 100%; height: 100%; object-fit: cover; }
.sheet .sht { font-size: 19px; font-weight: 700; letter-spacing: -.3px; }
.sheet .shs { font-size: 13px; color: rgba(255,255,255,.6); margin-top: 2px; }
.sheet .shsc { overflow-y: auto; scrollbar-width: none; padding: 14px 2px 6px; -webkit-mask-image: linear-gradient(transparent 0, #000 14px, #000 calc(100% - 26px), transparent 100%); mask-image: linear-gradient(transparent 0, #000 14px, #000 calc(100% - 26px), transparent 100%); }
.sheet .shsc::-webkit-scrollbar { display: none; }
.sheet .shtx p { font-size: 15px; line-height: 1.6; color: rgba(255,255,255,.86); margin: 0 0 12px; }
.sheet .shft { height: 4px; }
.sheet .crh { font-size: 11px; font-weight: 700; letter-spacing: .12em; text-transform: uppercase; color: rgba(255,255,255,.5); margin: 18px 0 6px; }
.sheet .crh:first-child { margin-top: 2px; }
.sheet .crr { display: flex; flex-direction: column; gap: 2px; padding: 8px 0; border-bottom: 1px solid rgba(255,255,255,.07); }
.sheet .crr:last-child { border-bottom: 0; }
.sheet .crr b { font-size: 15px; font-weight: 600; color: rgba(255,255,255,.94); }
.sheet .crr span { font-size: 12.5px; color: rgba(255,255,255,.58); }
/* an animated thumbnail over its still */
.mot { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; opacity: 0; transition: opacity .6s ease; pointer-events: none; }
.mot.on { opacity: 1; }
.card .art { position: relative; }
`);

  // ---------------------------------------------------------------- focus

  let cur = null;
  T.cur = () => cur;
  T.inNav = () => inNav(cur);
  const rowOf = (el) => el && el.closest('.row');
  const screenOf = (el) => el && el.closest('.screen');
  const inNav = (el) => !!el && nav.contains(el);
  // Attached and not inside anything [hidden] — everything focusable is hidden that way here. No
  // offsetParent: it forced a layout per row and per card on every key press.
  const visible = (el) => !!el && el.isConnected && !el.closest('[hidden]');

  T.focus = function focus(el) {
    if (!el) return;
    if (cur && cur !== el) { cur.classList.remove('focus'); cur._onblur && cur._onblur(cur); }
    cur = el;
    el.classList.add('focus');
    if (nav.classList.contains('has-focus') !== inNav(el)) { nav.classList.toggle('has-focus', inNav(el)); eqStep(); }
    const row = rowOf(el);
    if (row) { row._mem = el; ensureX(row, el); }
    const s = active();
    if (s && s.el.contains(el)) { s.focusEl = el; ensureY(s, row || el); }
    if (el._tint) T.tint(el._tint);
    if (T._unfocus && T._unfocusEl !== el) { const u = T._unfocus; T._unfocus = null; T._unfocusEl = null; try { u(); } catch (e) {} }
    el._onfocus && el._onfocus(el);
  };

  // Shelves slide sideways: keep the focused card inside, with the next one peeking.
  function ensureX(row, el) {
    const tr = row.querySelector('.track');
    if (!tr || !tr.contains(el)) return;
    const W = tr.parentNode.clientWidth, pad = 48, peek = 70;
    const last = tr.lastElementChild;
    const max = Math.max(0, last.offsetLeft + last.offsetWidth + pad - W);
    let x = tr._x || 0;
    if (el.offsetLeft - x < pad) x = el.offsetLeft - pad;
    else if (el.offsetLeft + el.offsetWidth - x > W - pad - peek) x = el.offsetLeft + el.offsetWidth - (W - pad - peek);
    x = Math.max(0, Math.min(x, max));
    if (x !== tr._x) { tr._x = x; tr.style.transform = 'translateX(' + (-x) + 'px)'; }
  }

  // Pages slide up: shelves snap to the top (every row lands in the same spot), lists just stay in view.
  function ensureY(s, target) {
    const page = s.page, H = s.el.clientHeight;
    let top = 0;
    for (let e = target; e && e !== page; e = e.offsetParent) top += e.offsetTop;
    const hgt = target.offsetHeight;
    let y = page._y || 0;
    if (target.hasAttribute('data-snap') && target.parentNode !== page) {   // a titled block: its heading stays in view
      let t2 = 0;
      for (let e = target.parentNode; e && e !== page; e = e.offsetParent) t2 += e.offsetTop;
      y = t2 - 12;
    } else if (target.classList.contains('shelf') || target.hasAttribute('data-snap')) y = top - 12;
    else if (top - y < 70) y = top - 70;
    else if (top + hgt - y > H - 70) y = top + hgt - H + 70;
    // The page's first row: back to the very top, so a header above it (the artist's photo) shows
    // again instead of staying scrolled away under the row.
    const f0 = page.querySelector('.f');
    if (f0 && (target === f0 || target.contains(f0)) && top + hgt <= H - 20) y = 0;
    y = Math.max(0, Math.min(y, page.offsetHeight - H));
    if (y !== page._y) { page._y = y; page.style.transform = 'translateY(' + (-y) + 'px)'; }
  }
  T.scrollTop = (s) => { s.page._y = 0; s.page.style.transform = ''; };

  // A row is a .row holding .f items, or a single focusable that is its own row (.row.f).
  function focusables(scope) {
    const list = [...scope.querySelectorAll('.f')];
    if (scope.classList && scope.classList.contains('f')) list.unshift(scope);
    return list.filter(visible);
  }
  const rowsIn = (scope) => [...scope.querySelectorAll('.row')]
    .filter((r) => visible(r) && (r.classList.contains('f') || r.querySelector('.f')));

  // Entering a row: its remembered card (shelves), else whatever sits closest under/over us.
  function pickIn(row, from) {
    if (row.classList.contains('shelf') && row._mem && visible(row._mem)) return row._mem;
    const list = focusables(row);
    if (list.length <= 1) return list[0];
    const fr = from && from.getBoundingClientRect();
    const fx = fr ? (fr.left + fr.right) / 2 : 0;
    let best = null, bd = Infinity;
    for (const e of list) {
      const r = e.getBoundingClientRect();
      if (r.right < 0 || r.left > innerWidth) continue;
      const d = Math.abs((r.left + r.right) / 2 - fx);
      if (d < bd) { bd = d; best = e; }
    }
    return best || list[0];
  }

  function moveV(dir) {
    const s = active();
    if (inNav(cur)) {
      if (dir > 0 && s) T.focus(s.focusEl && visible(s.focusEl) ? s.focusEl : first(s));
      return;
    }
    const scope = layer.classList.contains('on') ? layer : s && s.el;
    if (!scope) return;
    const rows = rowsIn(scope);
    const i = rows.indexOf(rowOf(cur));
    for (let j = i + dir; j >= 0 && j < rows.length; j += dir) {
      const t = pickIn(rows[j], cur);
      if (t) return T.focus(t);
    }
    if (dir < 0 && scope !== layer) focusNav();
  }

  function moveH(dir) {
    const row = rowOf(cur);
    if (!row) return;
    const list = inNav(cur) ? [...nav.querySelectorAll('.f')].filter(visible) : focusables(row);
    const t = list[list.indexOf(cur) + dir];
    if (t) return T.focus(t);
    // Past either end of a row: the neighbouring top tab, straight into its content.
    // A row of one (a track in a list) is not a list to run off: it stays put.
    if (inNav(cur) || list.length < 2 || layer.classList.contains('on')) return;
    const ids = TABS.map((x) => x[0]).filter((id) => !tabEls[id].hidden), i = ids.indexOf(tab) + dir;
    if (i >= 0 && i < ids.length) T.tab(ids[i], true);
  }

  function first(s) {
    const rows = rowsIn(s.el);
    return rows.length ? pickIn(rows[0], null) : null;
  }
  T.first = first;

  // ---------------------------------------------------------------- tabs, screens, back

  const TABS = [['now', T.t('Сейчас играет')], ['home', T.t('Главная'), 'home'], ['browse', T.t('Обзор'), 'new'], ['radio', T.t('Радио'), 'radio'],
    ['library', T.t('Медиатека'), 'albums'], ['search', T.t('Поиск'), 'search'], ['settings', '', 'settings']];
  const pill = h('div', 'pill');
  nav.append(pill);
  const tabEls = {};
  // Tabs open as soon as focus rests on them (no OK needed); the short wait skips the ones passed over.
  let tabTimer = 0;
  // Developer options (statistics, diagnostics, DRM log) stay hidden from everyday use: OK seven times in a row
  // on the Settings tab shows them (a countdown says how many are left), seven more hide them again.
  const DEV_TAPS = 7;
  let devTaps = 0, devTapAt = 0;
  function devTap() {
    const now = Date.now();
    devTaps = now - devTapAt < 1500 ? devTaps + 1 : 1;
    devTapAt = now;
    if (!T.cfg) return;
    const on = !!T.cfg.get('devMenu');
    if (devTaps >= DEV_TAPS) {
      devTaps = 0;
      T.cfg.set('devMenu', !on);
      T.toast(on ? T.t('Параметры разработчика скрыты') : T.t('Параметры разработчика включены'));
      if (T.rebuildTab) T.rebuildTab('settings');
    } else if (devTaps >= 3) {
      T.toast((on ? T.t('Скрыть параметры разработчика: ещё ') : T.t('Параметры разработчика: ещё ')) + (DEV_TAPS - devTaps));
    }
  }
  for (const [id, label, icon] of TABS) {
    const t = h('div', { class: 'tab f', onok: () => { if (id === 'settings') devTap(); T.tab(id); }, onfocus: () => {
      clearTimeout(tabTimer);
      tabTimer = setTimeout(() => { if (cur === t && id !== tab) T.tab(id); }, 500);
    } },
      icon ? T.icon(icon) : null, id === 'now' ? h('span', 'eq', h('i'), h('i'), h('i')) : null,
      label ? h('span', { class: 'lb', 'data-t': label }, label) : null);
    tabEls[id] = t;
    pill.append(t);
  }

  const stacks = {};
  let tab = null, prevTab = 'home';
  const active = () => tab && stacks[tab] && stacks[tab][stacks[tab].length - 1];
  T.active = active;

  function make(name, params) {
    const s = { name, params, el: h('div', 'screen'), page: h('div', 'page'), off: [] };
    s.el.append(s.page);
    s.el.hidden = true;
    stage.append(s.el);
    // Builders fill s.page, possibly later (after loading), and call T.ready(s) when they have.
    try { T.screens[name](s, params || {}); }
    catch (e) { console.log('amtv screen ' + name, e); T.fail(s, e); }
    return s;
  }

  // Screens cross-fade: the new one comes up over the old (opacity only, 0.25 s), then the old hides.
  let shown = null, fadeT = 0;
  function show(s, focusIt) {
    const prev = shown && shown !== s && shown.el.isConnected && !shown.el.hidden ? shown : null;
    if (prev && prev.onhide) prev.onhide();                      // a screen that leaves lets go of what it was playing
    shown = s;
    clearTimeout(fadeT);
    for (const el of stage.children) {
      el.classList.remove('enter', 'in');
      if (el !== s.el && (!prev || el !== prev.el)) el.hidden = true;
    }
    s.el.hidden = false;
    host.classList.toggle('video-on', s.name === 'video');
    // A video plays on a surface behind the page: the hidden site's own (light grey) page background must not
    // paint over it, or the picture stays grey while the sound plays. A sheet of its own, switched like the
    // TV-mode one (the site rewrites <html>'s classes, so no class there).
    let vcss = document.getElementById('amtv-video-css');
    if (!vcss) { vcss = document.createElement('style'); vcss.id = 'amtv-video-css'; document.head.append(vcss); }
    vcss.textContent = s.name === 'video'
      ? 'html,body{background:transparent!important;background-color:transparent!important;background-image:none!important}' : '';
    tintEl.hidden = s.name === 'video';
    T.tint(s.tint || (s.focusEl && s.focusEl._tint) || '#2c3048');
    if (prev) {
      s.el.classList.add('enter');
      void s.el.offsetWidth;
      s.el.classList.add('in');
      fadeT = setTimeout(() => { prev.el.hidden = true; s.el.classList.remove('enter', 'in'); }, 270);
    }
    if (s.ghostNav && !nav.classList.contains('ghost')) {
      nav.style.transition = 'none';
      nav.classList.add('ghost');
      void nav.offsetWidth;
      nav.style.transition = '';
    } else nav.classList.toggle('ghost', !!s.ghostNav);
    if (focusIt) T.focus(s.focusEl && visible(s.focusEl) ? s.focusEl : first(s) || tabEls[tab]);
    s.onshow && s.onshow();
    eqStep();
  }

  // A builder finished rendering: take focus if this screen is up and focus is nowhere useful.
  let bootFocus = true;                                       // the very first screen starts in its content
  T.ready = function (s) {
    if (s === pendingOpen) return s.reveal();
    if (active() !== s) { s.readyEarly = true; return; }
    const wake = bootFocus && inNav(cur);
    if (wake || !cur || !cur.isConnected || !visible(cur) || (!inNav(cur) && !s.el.contains(cur))) {
      bootFocus = false;
      T.splashDone();
      const f = first(s);
      if (f) T.focus(f);
    }
  };

  T.tab = function (id, focusContent) {
    cancelOpen();
    if (id === 'now') tabEls.now.hidden = false;
    if (id !== tab) {
      if (tab && tab !== 'now' && tab !== 'settings') prevTab = tab;
      tab = id;
      if (!stacks[id]) stacks[id] = [make(id)];
      for (const k in tabEls) tabEls[k].classList.toggle('sel', k === id);
    }
    show(active(), focusContent || !inNav(cur));
  };

  // Throw a tab's screens away and build it again (a setting changed what it looks like).
  T.rebuildTab = function (id) {
    const st = stacks[id];
    if (!st) return;
    const here = tab === id;
    if (here) tab = null;
    for (const s of st) drop(s);
    delete stacks[id];
    if (here) T.tab(id, true);
  };

  // A detail page stays behind the card that opened it (spinner on the card) until it has its data,
  // then appears whole; 8 s at most. Another open, a tab switch or Back drops the waiting one.
  let pendingOpen = null;
  function cancelOpen() {
    const p = pendingOpen;
    if (!p) return false;
    pendingOpen = null;
    clearTimeout(p.revealT);
    if (p.from) T.busy(false, p.from);
    drop(p);
    return true;
  }
  T.open = function (name, params) {
    cancelOpen();
    const from = cur, home = tab;
    const s = make(name, params);
    const reveal = () => {
      if (pendingOpen === s) { pendingOpen = null; clearTimeout(s.revealT); if (from) T.busy(false, from); }
      if (tab !== home || s.shown) return;
      s.shown = true;
      stacks[tab].push(s);
      show(s, true);
    };
    if (s.readyEarly) { reveal(); return s; }
    pendingOpen = s;
    s.reveal = reveal;
    s.from = from;
    if (from) T.busy(true, from);
    s.revealT = setTimeout(reveal, 8000);
    return s;
  };

  function drop(s) {
    s.closed = true;
    s.el.remove();
    for (const off of s.off) off();
    s.ondrop && s.ondrop();
  }

  function back() {
    if (layer.classList.contains('on')) { T.closeMenu(); return true; }
    if (cancelOpen()) return true;
    if (cur && cur._onkey && cur._onkey('back')) return true;
    const st = stacks[tab];
    if (st && st.length > 1) {
      const old = st.pop();
      show(active(), true);
      setTimeout(() => drop(old), 300);                         // after it has faded out
      return true;
    }
    if (inNav(cur) && tab === 'home') return false;         // home tab, at the bar: leave the app
    if (tab === 'now') { T.tab(prevTab, true); return true; }
    if (tab !== 'home') { T.tab('home', true); return true; }
    if (!inNav(cur)) { focusNav(); return true; }
    return false;
  }

  function focusNav() { T.focus(tabEls[tab] || tabEls.home); }

  T.key = function (k) {
    try {
      lastKey = Date.now();
      if (!eqLive) eqStep();
      if (!T.visible) return false;
      const s = active();
      if (s && s.onkey && s.onkey(k)) return true;            // e.g. Now Playing waking its controls
      if (k !== 'back' && cur && cur._onkey && cur._onkey(k)) return true;
      switch (k) {
        case 'up': moveV(-1); return true;
        case 'down': moveV(1); return true;
        case 'left': moveH(-1); return true;
        case 'right': moveH(1); return true;
        case 'ok': if (cur && cur._onok) cur._onok(cur); return true;
        case 'hold': if (cur && cur._onhold) cur._onhold(cur); else if (cur && cur._onok) cur._onok(cur); return true;
        case 'back': return back();
      }
    } catch (e) { console.log('amtv key', e); }
    return false;
  };

  // ---------------------------------------------------------------- toast, menus, errors

  let toastTimer = 0;
  T.toast = function (text) {
    toastEl.textContent = text;
    toastEl.classList.add('on');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.remove('on'), 2600);
  };

  // A notice card at the top: icon (an element), a title, a line under it. Slides in, leaves by itself.
  let noticeEl = null, noticeTimer = 0;
  T.notice = function (icon, title, sub, ms) {
    if (!noticeEl) { noticeEl = h('div', 'notice'); toastEl.parentNode.append(noticeEl); }
    noticeEl.replaceChildren(icon ? h('div', 'ni', icon) : null, h('div', 'nt', h('div', 'n1', title), sub ? h('div', 'n2', sub) : null));
    noticeEl.classList.remove('on');
    void noticeEl.offsetWidth;                               // restart the entrance if one is already showing
    noticeEl.classList.add('on');
    clearTimeout(noticeTimer);
    noticeTimer = setTimeout(() => noticeEl.classList.remove('on'), ms || 5200);
  };
  T.css(`
.notice { position: absolute; left: 50%; top: 28px; z-index: 22; display: flex; align-items: center; gap: 16px; max-width: 64%;
  padding: 14px 22px 14px 16px; border-radius: 20px; background: rgba(44,44,50,.62); border: 1px solid rgba(255,255,255,.12);
  -webkit-backdrop-filter: blur(34px) saturate(1.7); backdrop-filter: blur(34px) saturate(1.7); box-shadow: 0 18px 50px rgba(0,0,0,.35);
  opacity: 0; transform: translate(-50%, -16px) scale(.98); pointer-events: none;
  transition: opacity .35s ease, transform .45s cubic-bezier(.2,.9,.25,1.15); }
.notice.on { opacity: 1; transform: translate(-50%, 0) scale(1); }
.notice .ni { display: flex; align-items: center; gap: 10px; padding-right: 16px; border-right: 1px solid rgba(255,255,255,.14); color: #fff; }
.notice .ni svg { height: 15px; width: auto; display: block; }
.notice .ni .from { opacity: .55; position: relative; }
.notice .ni .from::after { content: ''; position: absolute; left: -3px; right: -3px; top: 50%; height: 1.5px; background: currentColor; transform: rotate(-8deg); }
.notice .ni .arr { font-size: 15px; opacity: .6; }
.notice .ni .chip { font-size: 12px; font-weight: 700; letter-spacing: .06em; padding: 4px 9px; border-radius: 8px; background: rgba(255,255,255,.92); color: #1c1c1e; }
.notice .n1 { font-size: 16px; font-weight: 600; }
.notice .n2 { font-size: 13px; color: rgba(255,255,255,.66); margin-top: 3px; }
`);

  // ---- Settings → "Next song" notice: in the last seconds of a song a glass card in the bottom-right corner
  // shows what plays next (cover, title, artist · album). Off during videos, when paused, on Repeat One.
  T.nextUp = (function () {
    let el = null, key = '', shown = false;
    const field = (it, k, ak) => it && (it[k] || (it.attributes && it.attributes[ak || k])) || '';
    function next() {
      const p = T.p(), q = p && p.queue;
      if (!q || !q.items || p.repeatMode === 1) return null;
      const at = q.position || 0;
      return q.items[at + 1] || (p.repeatMode === 2 ? q.items[0] : null);
    }
    function hide() { if (el && shown) { el.classList.remove('on'); shown = false; } }
    function build(it) {
      const art = it.artwork || (it.attributes && it.attributes.artwork);
      const album = field(it, 'albumName');
      const artist = field(it, 'artistName');
      if (!el) { el = h('div', 'nxup'); toastEl.parentNode.append(el); }
      el.replaceChildren(
        h('div', 'nxa', art ? T.img(T.art(art, 144)) : null),
        h('div', 'nxt',
          h('div', 'nxl', h('i', null, h('b'), h('b'), h('b')), T.t('Далее')),
          h('div', 'nx1', field(it, 'title', 'name')),
          h('div', 'nx2', [artist, album].filter(Boolean).join(' · '))));
      if (art && art.bgColor) el.style.setProperty('--nxc', '#' + art.bgColor); else el.style.removeProperty('--nxc');
    }
    function tick() {
      const p = T.p();
      if (!T.cfg || !T.cfg.get('nextUp') || !p) return hide();
      const np = p.nowPlayingItem, dur = p.currentPlaybackDuration || 0, t = p.currentPlaybackTime || 0;
      const scr = T.active && T.active();
      if (!np || p.playbackState !== 2 || !dur || /video/i.test(np.type || '') || (scr && scr.name === 'video')) return hide();
      const left = dur - t, lead = Math.min(15, dur * 0.25);
      const it = left <= lead && left > 0.8 ? next() : null;
      if (!it) return hide();
      const k = (np.id || '') + '>' + (it.id || field(it, 'title', 'name'));
      if (k !== key) { key = k; build(it); }
      if (!shown) { void el.offsetWidth; el.classList.add('on'); shown = true; }
    }
    return {
      init() {
        T.on('playbackTimeDidChange', tick);
        T.on('playbackStateDidChange', tick);
        T.on('nowPlayingItemDidChange', () => { hide(); key = ''; });
      },
      tick, hide,
    };
  })();
  T.css(`
.nxup { position: absolute; right: 40px; bottom: 40px; z-index: 21; width: 380px; display: flex; align-items: center; gap: 14px;
  padding: 12px 18px 12px 12px; border-radius: 22px; overflow: hidden; background: rgba(40,40,46,.66);
  background: linear-gradient(120deg, color-mix(in srgb, var(--nxc, #2c2c32) 38%, transparent), rgba(40,40,46,.55) 60%), rgba(40,40,46,.5);
  border: 1px solid rgba(255,255,255,.14); -webkit-backdrop-filter: blur(36px) saturate(1.7); backdrop-filter: blur(36px) saturate(1.7);
  box-shadow: 0 20px 56px rgba(0,0,0,.42), inset 0 1px 0 rgba(255,255,255,.08); pointer-events: none;
  opacity: 0; transform: translateX(28px) scale(.97); transition: opacity .4s ease, transform .55s cubic-bezier(.2,.9,.25,1.1); }
.nxup.on { opacity: 1; transform: none; }
.nxup .nxa { width: 64px; height: 64px; flex: none; border-radius: 12px; overflow: hidden; background: rgba(255,255,255,.08); box-shadow: 0 6px 18px rgba(0,0,0,.35); }
.nxup .nxa img { width: 100%; height: 100%; object-fit: cover; display: block; }
.nxup .nxt { min-width: 0; flex: 1; }
.nxup .nxl { display: flex; align-items: center; gap: 7px; font-size: 10.5px; font-weight: 700; letter-spacing: .12em; text-transform: uppercase; color: rgba(255,255,255,.6); }
.nxup .nxl i { display: inline-flex; align-items: flex-end; gap: 2px; height: 10px; }
.nxup .nxl i b { width: 2.5px; border-radius: 2px; background: currentColor; display: block; animation: nxeq 1.1s ease-in-out infinite; }
.nxup .nxl i b:nth-child(2) { animation-delay: -.35s; }
.nxup .nxl i b:nth-child(3) { animation-delay: -.7s; }
@keyframes nxeq { 0%, 100% { height: 3px; } 50% { height: 10px; } }
.nxup .nx1 { font-size: 16px; font-weight: 700; letter-spacing: -.2px; margin-top: 4px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.nxup .nx2 { font-size: 12.5px; color: rgba(255,255,255,.66); margin-top: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
`);

  let menuReturn = null, menuOpenedAt = 0;
  // items: [{label, run, on}] — a held OK opens these; its own release must not pick the first item.
  // In a list of options, `on` is the current one: ticked, and where the focus starts.
  T.menu = function (title, items) {
    menuReturn = cur;
    menuOpenedAt = Date.now();
    layer.replaceChildren(h('div', 'menu', title ? h('div', 'hd', title) : null,
      items.map((it) => h('div', { class: 'mi f row' + (it.on ? ' on' : ''), onok: () => {
        if (Date.now() - menuOpenedAt < 600) return;
        T.closeMenu();
        it.run();
      } }, it.label))));
    layer.classList.add('on');
    T.focus(layer.querySelector('.f.on') || layer.querySelector('.f'));
  };
  T.closeMenu = function () {
    layer.classList.remove('on');
    layer.replaceChildren();
    if (menuReturn && menuReturn.isConnected) T.focus(menuReturn);
    else { const s = active(); if (s) T.focus(first(s) || tabEls[tab]); }
  };

  T.loading = (s) => {
    s.page.replaceChildren(h('div', 'skel', [1, 2, 3, 4, 5, 6].map(() => h('div'))),
      h('div', 'skel', [1, 2, 3, 4, 5, 6].map(() => h('div'))));
  };
  T.fail = function (s, e, retry) {
    console.log('amtv fail ' + s.name, e);
    s.page.replaceChildren(...[
      h('div', 'msg err', T.t('Не удалось загрузить. ') + T.plain(e && (e.errorCode || e.message) || '')),
      retry ? h('div', { class: 'row', style: 'margin: 0 48px' }, h('div', { class: 'btn f', onok: retry }, T.t('Повторить'))) : null].filter(Boolean));
    T.ready(s);
  };
  T.empty = (s, text) => { s.page.append(h('div', 'msg', text)); };

  // ---------------------------------------------------------------- shared building blocks

  // A horizontal shelf of cards. items: API resources. opts: {w, h, round, wide}
  T.shelf = function (title, items, opts) {
    opts = opts || {};
    const w = opts.w || 130;
    const cards = items.map((x) => T.card(x, opts)).filter(Boolean);
    if (!cards.length) return null;
    return h('section', 'shelf row', title ? h('h2', null, title) : null,
      h('div', 'vp', h('div', { class: 'track', style: '--w:' + w + 'px' + (opts.h ? ';--h:' + opts.h + 'px' : '') }, cards)));
  };

  T.card = function (x, opts) {
    opts = opts || {};
    const a = x.attributes || {};
    const isVid = /music-videos/.test(x.type || '');
    const w = opts.w || (isVid ? 220 : 130), hh = opts.h || (isVid ? 124 : w);
    const artwork = (opts.wide && (a.editorialArtwork && (a.editorialArtwork.superHeroWide || a.editorialArtwork.subscriptionHero))) || a.artwork
      || (x.relationships && x.relationships.catalog && x.relationships.catalog.data[0] && x.relationships.catalog.data[0].attributes.artwork);
    const sub = opts.sub != null ? opts.sub : (a.artistName || a.curatorName || (x.type === 'stations' ? T.t('Станция') : ''));
    const card = h('div', { class: 'card f' + (opts.round || /artists/.test(x.type) ? ' round' : '') + (isVid ? ' vidcard' : ''),
      style: '--w:' + w + 'px;--h:' + hh + 'px',
      onok: () => T.activate(x), onhold: () => T.itemMenu(x), onfocus: (el) => T.dwell(x, el) },
      h('div', { class: 'art', style: 'background:' + T.color(artwork) },
        T.img(T.art(artwork, w * 2, hh * 2)),
        x.type === 'stations' && a.isLive ? h('span', 'badge', 'LIVE') : null,
        isVid ? h('span', 'badge', 'VIDEO') : null),
      h('div', 't1', T.title(x)), sub ? h('div', 't2', sub) : null);
    card._tint = artwork && artwork.bgColor;
    return card;
  };

  // Resting on a card for a moment fetches what its page needs, so OK opens it from the cache.
  // With Animated thumbnails on, a tile that keeps the focus a moment comes alive (one at a time).
  let dwellT = 0, motionT = 0;
  T.dwell = (x, el) => {
    clearTimeout(dwellT);
    clearTimeout(motionT);
    dwellT = setTimeout(() => {
      try { if (x.type === 'stations') T.warmConnections(); else if (T.prefetch) T.prefetch(x); } catch (e) {}
    }, 350);
    if (!el || !T.motionUi || !T.motionUi.on() || !/albums|playlists/.test(x.type || '')) return;
    motionT = setTimeout(async () => {
      const url = await T.motionUi.find(x, 'square');
      if (!url || cur !== el) return;
      const stop = T.motionUi.play(el.querySelector('.art'), url, 'thumb');
      T._unfocus = stop;
      T._unfocusEl = el;
    }, 900);
  };

  // A sheet for long text (an album's notes, an artist's biography): glass panel, ↑/↓ to read, Back/OK to close.
  T.sheet = function (title, sub, text, art) {
    menuReturn = cur;
    const body = text && text.nodeType ? h('div', 'shtx', text) : h('div', 'shtx', ...String(text || '').split(/\n{2,}|\n/).filter((p) => p.trim()).map((p) => h('p', null, p.trim())));
    const box = h('div', { class: 'sheet f row', onok: () => T.closeMenu() },
      h('div', 'shhd', art ? h('div', 'shart', T.img(T.art(art, 160))) : null,
        h('div', null, h('div', 'sht', title || ''), sub ? h('div', 'shs', sub) : null)),
      h('div', 'shsc', body), h('div', 'shft'));
    box._onkey = (k) => {
      const sc = box.querySelector('.shsc');
      if (k === 'down' || k === 'up') { sc.scrollBy({ top: (k === 'down' ? 1 : -1) * sc.clientHeight * 0.7, behavior: 'smooth' }); return true; }
      if (k === 'left' || k === 'right') return true;
      return false;
    };
    layer.replaceChildren(box);
    layer.classList.add('on');
    T.focus(box);
  };

  // What OK on a card does, by resource type.
  T.activate = function (x) {
    const t = x.type || '';
    if (/^(music-videos|library-music-videos)$/.test(t)) return T.open('video', { item: x });
    if (/^(songs|library-songs)$/.test(t) || t === 'stations') return T.play(x);
    if (/albums/.test(t)) return T.open('album', { item: x });
    if (/playlists/.test(t)) return T.open('playlist', { item: x });
    if (/artists/.test(t)) return T.open('artist', { item: x });
    if (/rooms|groupings|multirooms|curators|editorial-elements/.test(t)) return T.open('room', { item: x });
    T.toast(T.t('Это пока не открывается: ') + t);
  };

  // ---------------------------------------------------------------- playback (official player only)

  const QUEUE_KEY = { albums: 'album', 'library-albums': 'album', playlists: 'playlist', 'library-playlists': 'playlist',
    songs: 'song', 'library-songs': 'song', stations: 'station', 'music-videos': 'musicVideo' };

  const natEv = {};
  const emitNat = (ev) => (natEv[ev] || []).slice().forEach((fn) => { try { fn(); } catch (e) {} });
  const stopMusicKit = () => {
    const mk = T.mk();
    if (!mk) return;
    try { if (mk.stop) mk.stop(); else mk.pause(); } catch (e) { try { mk.pause(); } catch (e2) {} }
  };
  T.stopNativeAudio = () => {
    if (!T.nat.active) return;
    T.nat.active = false;
    T.nat.playbackState = 0;
    try { native.stopAudio && native.stopAudio(); } catch (e) {}
    emitNat('playbackStateDidChange');
  };
  // The built-in player's queue, in the order it will play: queue.items is that order (Up Next reads it),
  // queue.position the song playing. Shuffle shuffles the songs still to come once and keeps that order, so
  // Previous/Next walk it (it used to pick a random song at every Next, and Previous went by the album order);
  // turning it off goes back to the original order from the song playing. Play Next / Play Later insert here.
  const shuffled = (arr) => { const a = arr.slice(); for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return a; };
  let natShuffle = 0, natOrig = [];
  T.nat = {
    active: false,
    playbackState: 0,
    currentPlaybackTime: 0,
    currentPlaybackDuration: 0,
    nowPlayingItem: null,
    get shuffleMode() { return natShuffle; },
    set shuffleMode(v) {
      v = v ? 1 : 0;
      if (v === natShuffle) return;
      natShuffle = v;
      const q = this.queue, items = q.items || [], cur = items[q.position];
      if (!items.length) return;
      if (v) {
        natOrig = items.slice();
        q.items = items.slice(0, q.position + 1).concat(shuffled(items.slice(q.position + 1)));
      } else {
        const back = natOrig.length ? natOrig.concat(items.filter((x) => !natOrig.includes(x))) : items.slice();
        q.items = back;
        q.position = Math.max(0, back.indexOf(cur));
      }
      emitNat('queueItemsDidChange');
    },
    repeatMode: 0,
    queue: { items: [], position: 0 },
    addEventListener(ev, fn) { (natEv[ev] = natEv[ev] || []).push(fn); },
    removeEventListener(ev, fn) { if (natEv[ev]) natEv[ev] = natEv[ev].filter((f) => f !== fn); },
    play() { if (native.audioPlay) native.audioPlay(); else if (native.videoToggle && this.playbackState !== 2) native.videoToggle(); },
    pause() { if (native.audioPause) native.audioPause(); else if (native.videoToggle && this.playbackState === 2) native.videoToggle(); },
    seekToTime(sec) {
      this.currentPlaybackTime = Math.max(0, sec);
      if (native.audioSeekTo) native.audioSeekTo(Math.round(this.currentPlaybackTime * 1000));
      emitNat('playbackTimeDidChange');
    },
    // ended: the song finished by itself (Repeat One plays it again; Next pressed moves on regardless).
    skipToNextItem(ended) {
      const items = this.queue.items || [];
      if (!items.length) return;
      let next = this.queue.position + 1;
      if (ended && this.repeatMode === 1) next = this.queue.position;
      else if (next >= items.length) {
        if (this.repeatMode !== 2) return;
        next = 0;
        if (natShuffle) {                                     // a new round: a new shuffled order
          this.queue.items = shuffled(items);
          emitNat('queueItemsDidChange');
        }
      }
      natStart(next);
    },
    skipToPreviousItem() {
      if (this.currentPlaybackTime > 8) return this.seekToTime(0);
      if (this.queue.position > 0) natStart(this.queue.position - 1);
      else this.seekToTime(0);
    },
    // Play Next (later=false) or at the end of the queue (later=true).
    insert(list, later) {
      const q = this.queue, add = (list || []).filter(Boolean);
      if (!add.length) return;
      if (later) q.items = q.items.concat(add);
      else q.items = q.items.slice(0, q.position + 1).concat(add, q.items.slice(q.position + 1));
      if (natShuffle && natOrig.length) {
        if (later) natOrig = natOrig.concat(add);
        else { const at = natOrig.indexOf(q.items[q.position]); natOrig.splice(at + 1, 0, ...add); }
      }
      emitNat('queueItemsDidChange');
    },
  };
  T.p = () => (T.nat.active ? T.nat : T.mk());

  // A new queue (an album, a playlist, a list of songs) starting with items[index]. With shuffle on, that song
  // plays first and the rest follow in a shuffled order that stays put.
  T.playNativeQueue = function (items, index) {
    const list = (items || []).filter(Boolean);
    if (!list.length) return;
    const i = Math.max(0, Math.min(index || 0, list.length - 1));
    natOrig = list.slice();
    if (natShuffle) T.nat.queue = { items: [list[i]].concat(shuffled(list.filter((_, k) => k !== i))), position: 0 };
    else T.nat.queue = { items: list.slice(), position: i };
    natStart(T.nat.queue.position);
  };

  // Plays queue.items[i] (the queue itself stays as it is).
  function natStart(i) {
    const list = T.nat.queue.items;
    if (!list[i]) return;
    T.tl.first('nat-ask', 'canción (nativo): pedida');
    const x = list[i], mk = T.mk(), a = x.attributes || {};
    stopMusicKit();
    const catalogId = (a.playParams && a.playParams.catalogId) || (/^\d+$/.test(x.id) ? x.id : '');
    T.nat.active = true;
    T.nat.noAtmos = false;
    T.nativeItem = x;                                        // the statistics panel reads it
    T.nat.queue.position = i;
    T.nat.nowPlayingItem = Object.assign({}, x, {
      title: a.name || x.title || '',
      artistName: a.artistName || x.artistName || '',
      songId: catalogId,
    });
    T.nat.playbackState = 1;
    T.nat.currentPlaybackTime = 0;
    T.nat.currentPlaybackDuration = (a.durationInMillis || 0) / 1000;
    native.playAudio(JSON.stringify({
      id: x.id,
      catalogId: catalogId,
      type: x.type,
      storefront: T.sf(),
      devToken: mk.developerToken,
      userToken: mk.musicUserToken,
      dolbyAtmos: !!T.cfg.get('atmos'),
      audioQuality: T.cfg.get('audioQuality') || 'aac_256',
    }));
    emitNat('nowPlayingItemDidChange');
    emitNat('queueItemsDidChange');
    emitNat('playbackStateDidChange');
    T.onPlay && T.onPlay(x);
  }

  // Song → its music video → back (the Now Playing "Cover | Video" switch): what was playing is noted, the video
  // takes the player, and closing the video brings the same queue back at the same song and second.
  let natSeekAfter = null;
  T.snapshotPlayback = function () {
    const p = T.p();
    if (!p || !p.nowPlayingItem) return null;
    const q = p.queue || {};
    if (p === T.nat) return { native: true, items: (q.items || []).slice(), pos: q.position || 0, t: p.currentPlaybackTime || 0 };
    // Catalogue ids only (MusicKit can't queue library ids this way); the position follows the items kept.
    const items = q.items || [], at = q.position || 0, ids = [];
    let pos = 0;
    items.forEach((it, i) => {
      const a = it.attributes || {}, pp = a.playParams || it.playParams || {};
      const id = pp.catalogId || it.songId || (/^\d+$/.test(String(it.id)) ? it.id : '');
      if (!id) return;
      if (i <= at) pos = ids.length;
      ids.push(String(id));
    });
    return { native: false, ids, pos, t: p.currentPlaybackTime || 0 };
  };
  T.restorePlayback = async function (snap) {
    if (!snap) return;
    try {
      if (snap.native) {
        if (!snap.items[snap.pos]) return;
        T.nat.queue.items = snap.items;
        natSeekAfter = snap.t > 2 ? snap.t : null;
        natStart(snap.pos);
        return;
      }
      const mk = T.mk();
      if (!snap.ids.length) return;
      // The video's own teardown (stop, its element put back) must be over before the songs go in.
      await new Promise((r) => setTimeout(r, 700));
      try { mk.shuffleMode = 0; } catch (e) {}
      const q = { songs: snap.ids, startWith: snap.pos, startPlaying: true };
      try { await mk.setQueue(q); } catch (e) { await new Promise((r) => setTimeout(r, 900)); await mk.setQueue(q); }
      if (mk.playbackState !== 2) { try { await mk.play(); } catch (e) {} }
      // Back to the second it was left at, once it really plays.
      const until = Date.now() + 8000;
      const seek = () => {
        if (mk.playbackState === 2 && (mk.currentPlaybackDuration || 0) > 0) { if (snap.t > 2) { try { mk.seekToTime(snap.t); } catch (e) {} } return; }
        if (Date.now() < until) setTimeout(seek, 250);
        else { try { mk.play(); } catch (e) {} }
      };
      seek();
    } catch (e) { T.toast(T.t('Не получилось включить')); }
  };

  window.__amtvAudioEvent = (ev) => {
    if (!ev || !T.nat.active) return;
    if (ev.type === 'state') {
      T.nat.playbackState = ev.playing ? 2 : 3;
      if (ev.playing) T.tl.first('nat-play', 'canción (nativo): suena');
      if (ev.playing && natSeekAfter != null) { const t = natSeekAfter; natSeekAfter = null; setTimeout(() => T.nat.seekToTime(t), 150); }
      emitNat('playbackStateDidChange');
    } else if (ev.type === 'progress') {
      T.nat.currentPlaybackTime = (ev.pos || 0) / 1000;
      if (ev.dur > 0) T.nat.currentPlaybackDuration = ev.dur / 1000;
      emitNat('playbackTimeDidChange');
    } else if (ev.type === 'ended') {
      T.nat.skipToNextItem(true);
    } else if (ev.type === 'fallback') {
      // The Atmos stream stopped; the player went on in AAC from the same second. Say so, quietly.
      T.nat.noAtmos = true;
      if (typeof ev.pos === 'number') T.nat.currentPlaybackTime = ev.pos / 1000;
      emitNat('nowPlayingItemDidChange');
      const icon = h('span', null);
      if (T.atmosLogo) icon.append(h('span', 'from', T.atmosLogo()));
      icon.append(h('span', 'arr', '→'), h('span', 'chip', 'AAC'));
      icon.style.display = 'contents';
      T.notice(icon, T.t('Dolby Atmos недоступен для этой песни'), ev.reason === 'fairplay'
        ? T.t('Apple отдаёт Atmos этой песни только своим устройствам (FairPlay) — играем в AAC')
        : T.t('Продолжаем в AAC с того же места'));
    }
  };

  T.wantsNativeAudio = () => {
    if (!T.cfg || !native.playAudio) return false;
    const q = T.cfg.get('audioQuality') || 'aac_256';
    return !!T.cfg.get('atmos') || q === 'aac_64' || q === 'alac_lossless' || q === 'alac_hires' || q === 'highest';
  };

  // x: a resource to play; opts: {startWith, shuffle, from} — startWith is a track index in an album/playlist.
  T.play = async function (x, opts) {
    opts = opts || {};
    const mk = T.mk();
    if (/^(music-videos|library-music-videos)$/.test(x.type || '')) return T.open('video', { item: x });
    const key = QUEUE_KEY[x.type];
    if (!key) return T.toast(T.t('Не умею играть ') + x.type);
    const el = opts.el !== undefined ? opts.el : cur;
    T.busy(true, el);
    try {
      if (/^(songs|library-songs)$/.test(x.type) && T.wantsNativeAudio()) {
        T.playNativeQueue([x], 0);
        return;
      }
      T.stopNativeAudio();
      mk.shuffleMode = opts.shuffle ? 1 : 0;
      const q = { [key]: x.id, startPlaying: true };
      if (opts.startWith != null) q.startWith = opts.startWith;
      T.tl.first('mk-ask', 'canción (MusicKit): pedida');
      await mk.setQueue(q);
      if (mk.playbackState !== 2) await mk.play();
      T.tl.first('mk-play', 'canción (MusicKit): suena');
      T.onPlay && T.onPlay(x);
    } catch (e) {
      console.log('amtv play', e);
      diag({ ev: 'play-failed', code: String(e && (e.errorCode || e.message) || e).slice(0, 80) });
      T.toast(T.t('Не получилось включить: ') + T.plain(e && (e.errorCode || e.message) || e));
    } finally {
      T.busy(false, el);
    }
  };

  // The songs of anything playable (a song is itself; an album or playlist, all its tracks, videos left out).
  async function songsOf(x) {
    if (/^(songs|library-songs)$/.test(x.type)) return [x];
    const lib = /^library-/.test(x.type) || /^[lp]\./.test(x.id);
    const kind = /albums/.test(x.type) ? 'albums' : 'playlists';
    let next = (lib ? '/v1/me/library/' : '/v1/catalog/{sf}/') + kind + '/' + x.id + '/tracks', out = [], guard = 0;
    while (next && guard++ < 60) {
      const r = await T.api(next, next.includes('offset') ? {} : { limit: 100 });
      out = out.concat((r && r.data) || []);
      next = r && r.next;
    }
    return out.filter((t) => !/music-videos/.test(t.type || ''));
  }
  T.songsOf = songsOf;

  T.playNext = async (x, later) => {
    try {
      const mkq = T.mk() && T.mk().queue;
      const idle = !(mkq && mkq.items && mkq.items.length) || T.mk().playbackState === 0;
      if (T.nat.active) {
        // The built-in player is the one playing: its own queue (MusicKit's would never be heard).
        T.nat.insert(await songsOf(x), later);
      } else if (T.wantsNativeAudio() && idle) {
        T.playNativeQueue(await songsOf(x), 0);                 // nothing playing yet: this starts the queue
      } else {
        const key = QUEUE_KEY[x.type];
        const mk = T.mk();
        // MusicKit v3 wants the ids as a list for songs; an album/playlist goes by its id.
        const q = key === 'song' ? { songs: [x.id] } : { [key]: x.id };
        if (!mk.queue || !mk.queue.items || !mk.queue.items.length) await mk.setQueue(Object.assign({ startPlaying: true }, q));
        else await mk[later ? 'playLater' : 'playNext'](q);
      }
      T.toast(later ? T.t('Добавлено в конец очереди') : T.t('Сыграет следующим'));
    } catch (e) { T.toast(T.t('Не получилось: ') + T.plain(e && (e.errorCode || e.message))); }
  };

  // A held OK on anything playable.
  T.itemMenu = function (x) {
    const items = [{ label: T.t('Слушать'), run: () => T.play(x) }];
    if (/albums|playlists/.test(x.type)) items.push({ label: T.t('Перемешать'), run: () => T.play(x, { shuffle: true }) });
    if (QUEUE_KEY[x.type] && x.type !== 'stations') {
      items.push({ label: T.t('Сыграть следующим'), run: () => T.playNext(x) });
      items.push({ label: T.t('В конец очереди'), run: () => T.playNext(x, true) });
    }
    if (/^(songs|albums|playlists|music-videos)$/.test(x.type)) items.push({ label: T.t('Добавить в медиатеку'), run: () => T.addToLibrary(x) });
    if (/^songs$/.test(x.type)) items.push({ label: T.t('Станция по песне'), run: () => T.play({ type: 'stations', id: 'ra.' + x.id }) });
    T.menu(T.title(x), items);
  };

  // Writes, and reads that must be fresh, go straight to Apple's API with this page's own tokens,
  // the way the site does it: MusicKit's api.music() quietly turns every call into a cached GET
  // (our "add to favourites" was a GET that changed nothing, and re-reads came from its cache).
  T.send = async function (method, path, params) {
    const mk = T.mk();
    const url = new URL('https://amp-api.music.apple.com' + path.replace('{sf}', T.sf()));
    for (const k in params || {}) url.searchParams.set(k, params[k]);
    const r = await fetch(url, { method, cache: 'no-store',
      headers: { Authorization: 'Bearer ' + mk.developerToken, 'Music-User-Token': mk.musicUserToken } });
    if (!r.ok) throw { errorCode: r.status, message: r.statusText };
    return r.status === 202 || r.status === 204 ? null : r.json().catch(() => null);
  };

  // Favourites as Apple's site keeps them: personalRating 1. Adding also puts the song in the library.
  T.isFavorite = (id) => T.send('GET', '/v1/catalog/{sf}/songs', { ids: id, 'fields[songs]': 'personalRating' })
    .then((j) => !!(j && j.data && j.data[0] && j.data[0].attributes.personalRating === 1)).catch(() => false);
  T.setFavorite = (id, on) => T.send(on ? 'POST' : 'DELETE', '/v1/me/favorites', { 'ids[songs]': id });

  T.addToLibrary = async function (x) {
    const el = cur;
    T.busy(true, el);
    try {
      await T.send('POST', '/v1/me/library', { ['ids[' + x.type + ']']: x.id });
      T.forget('/v1/me/library');
      T.toast(T.t('Добавлено в медиатеку'));
    } catch (e) { T.toast(T.t('Не получилось добавить: ') + T.plain(e && (e.errorCode || e.message))); }
    finally { T.busy(false, el); }
  };

  // The bars on the Now Playing tab: grey and still unless music plays; then pink, and moving while
  // anyone may be looking: eight steps a second, only while the top bar is on screen and a key was
  // pressed in the last minute (music can play for hours with nobody at the TV). Each bar is a paused
  // animation whose clock is set (see mover in tv_player.js): no restyle of the page per step.
  const EQ_REST = [.55, 1, .73], EQ_HZ = [[1.31, .47], [.97, 1.61], [1.73, .59]];
  const eqBars = [...tabEls.now.querySelectorAll('.eq i')].map((el) => {
    const an = el.animate([{ transform: 'scaleY(.2)' }, { transform: 'scaleY(1)' }], { duration: 1000, fill: 'both' });
    an.pause();
    return (v) => { an.currentTime = (v - .2) / .8 * 1000; };          // v: .2…1 of the full height
  });
  eqBars.forEach((set, i) => set(EQ_REST[i]));
  let eqTimer = 0, eqLive = false, lastKey = Date.now();
  function eqStep() {
    clearTimeout(eqTimer);
    const mk = T.p();
    const live = !!mk && mk.playbackState === 2 && T.visible && !tabEls.now.hidden && document.visibilityState !== 'hidden'
      && (!nav.classList.contains('ghost') || nav.classList.contains('has-focus')) && Date.now() - lastKey < 60000;
    if (live) {
      const t = performance.now() / 1000;
      eqBars.forEach((set, i) => set(.6 + .2 * Math.sin(2 * Math.PI * EQ_HZ[i][0] * t + i * 2.1) + .2 * Math.sin(2 * Math.PI * EQ_HZ[i][1] * t + i)));
      eqTimer = setTimeout(eqStep, 125);
    } else if (eqLive) eqBars.forEach((set, i) => set(EQ_REST[i]));
    eqLive = live;
  }
  const onVisibility = () => eqStep();
  document.addEventListener('visibilitychange', onVisibility);
  listeners.push(() => { document.removeEventListener('visibilitychange', onVisibility); clearTimeout(eqTimer); });

  // Now-playing marker on the tab; the tab itself stays out of the bar until music first plays.
  let played = false, awake = null;
  function onState() {
    if (T.nat.active && T.mk() && (T.mk().playbackState === 1 || T.mk().playbackState === 2)) {
      stopMusicKit();
    }
    const mk = T.p();
    tabEls.now.classList.toggle('playing', !!mk && (mk.playbackState === 2 || mk.playbackState === 1));
    // While music plays (or is loading/buffering) the TV's screensaver stays away; paused, it may come.
    const on = !!mk && [1, 2, 6, 8].includes(mk.playbackState);
    if (on !== awake) { awake = on; try { native.playing && native.playing(on); } catch (e) {} }
    if (!played && mk && (mk.playbackState === 2 || (T.nat.active && mk.playbackState === 1))) played = true;
    tabEls.now.hidden = !played && tab !== 'now';
    eqStep();
  }
  T.on = function (ev, fn, s) {
    const mk = T.mk();
    mk.addEventListener(ev, fn);
    T.nat.addEventListener(ev, fn);
    const off = () => { mk.removeEventListener(ev, fn); T.nat.removeEventListener(ev, fn); };
    (s ? s.off : listeners).push(off);
  };

  // Started from outside (MainActivity got `--es play <id>`, e.g. from a voice command): MainActivity
  // leaves the id in window.__amtvPlay; it plays once we are booted and signed in.
  T.playId = function (id) {
    const type = /^ra\./.test(id) ? 'stations' : /^pl\./.test(id) ? 'playlists' : /^p\./.test(id) ? 'library-playlists'
      : /^l\./.test(id) ? 'library-albums' : /^i\./.test(id) ? 'library-songs' : 'albums';
    return T.play({ id, type });
  };
  T.flushPlay = async function () {
    const id = window.__amtvPlay, mk = T.mk();
    if (!id || !T.booted || !mk || !mk.isAuthorized) return;
    delete window.__amtvPlay;
    try { native.played && native.played(); } catch (e) {}
    if (T.launching) return;                                  // the same command, delivered again
    T.launching = true;
    // A launch keeps the splash up (Java shows it again if we were already running) until it plays.
    const said = (t) => T.status(t);
    const onItem = () => { const n = mk.nowPlayingItem, a = (n && n.attributes) || {}; if (a.name || (n && n.title)) said(T.t('Загружаю «%s»…', a.name || n.title)); };
    const onState = () => { if (mk.playbackState === 1 || mk.playbackState === 8) said(T.t('Буферизую звук…')); };
    mk.addEventListener('nowPlayingItemDidChange', onItem);
    mk.addEventListener('playbackStateDidChange', onState);
    try { await launch(id, mk, said); } finally {
      mk.removeEventListener('nowPlayingItemDidChange', onItem);
      mk.removeEventListener('playbackStateDidChange', onState);
      T.launching = false;
      splashUp = false;
      lift();
    }
  };
  async function launch(id, mk, said) {
    if (!T.visible) T.show();
    // Right after load the official player is still restoring its last session and swallows a new
    // queue: wait until it is configured, then make sure ours took (loading/playing/waiting), retry.
    const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
    const going = () => [1, 2, 6, 8].includes(mk.playbackState);          // loading, playing, seeking, waiting
    try { await mk._whenConfigured; } catch (e) {}
    for (let i = 0; i < 3; i++) {
      said(i ? T.t('Пробую ещё раз…') : T.t('Включаю станцию…'));
      if (i || performance.now() < 20000) await sleep(i ? 2500 : 800);   // only a fresh page is still restoring
      said(/^ra\./.test(id) ? T.t('Получаю треки станции…') : T.t('Получаю треки…'));
      await Promise.race([T.playId(id), sleep(5000)]);                     // its promise can lag the music
      for (let k = 0; k < 20 && !going(); k++) await sleep(500);         // a cold radio stream takes a while
      if (going()) { T.calmNext = true; T.tab('now', true); return; }
    }
    T.toast(T.t('Не получилось включить'));
  }

  // Remote commands (MainActivity got `--es cmd …`, e.g. from the voice remote): the player, wherever we are.
  T.command = function (c) {
    const mk = T.p();
    if (!mk) return;
    if (c === 'next') mk.skipToNextItem();
    else if (c === 'prev') { if (mk.currentPlaybackTime > 8) mk.seekToTime(0); else mk.skipToPreviousItem(); }
    else if (c === 'pause') mk.pause();
    else if (c === 'play') mk.play();
    else if (c === 'toggle') { if (mk.playbackState === 2) mk.pause(); else mk.play(); }
    else if (c === 'favorite' || c === 'unfavorite') {
      // «Мне нравится» adds; «мне не нравится» removes, and only if it was a favourite (else nothing).
      const np = mk.nowPlayingItem, a = (np && np.attributes) || {};
      const id = np && (np.songId || (a.playParams && a.playParams.catalogId) || (/^\d+$/.test(np.id) ? np.id : ''));
      if (!id) return c === 'favorite' && T.toast(T.t('Нечего добавить в избранное'));
      const fail = (e) => T.toast(T.t('Не получилось: ') + T.plain(e && (e.errorCode || e.message)));
      if (c === 'favorite') {
        T.setFavorite(id, true).then(() => { T.toast(T.t('Добавлено в избранное: ') + (a.name || '')); T.onFavorite && T.onFavorite(id, true); }).catch(fail);
      } else {
        T.isFavorite(id).then((on) => on && T.setFavorite(id, false).then(() => {
          T.toast(T.t('Убрано из избранного: ') + (a.name || ''));
          T.onFavorite && T.onFavorite(id, false);
        })).catch(fail);
      }
    }
  };

  // ---------------------------------------------------------------- show / hide / boot

  T.visible = false;
  T.show = function () {
    T.visible = true;
    tvMode(true);
    native.mode('tv');
    if (!tab) T.tab('home', true);
    else show(active(), !cur || !cur.isConnected);
  };
  T.hide = function () {
    T.visible = false;
    tvMode(false);
    native.mode('site');
    eqStep();
  };
  T.site = () => T.hide();                                  // the cursor + Apple's own page

  T.destroy = function () {
    for (const off of listeners) off();
    for (const k in stacks) for (const s of stacks[k]) drop(s);
    host.remove();
    hostCss.remove();
    modeCss.remove();
    tvMode(false);
    clearTimeout(toastTimer);
    delete window.__tv;
  };

  // The app's splash stays up until there is something real to look at (or a launched station plays).
  let splashUp = true;
  T.status = (text) => { try { native.status && native.status(text); } catch (e) {} };
  // Built is not painted: on this box the first frame of the interface takes a while. Lift the
  // splash only after two frames went out, or the site's own page shows through for a moment.
  const lift = () => requestAnimationFrame(() => requestAnimationFrame(() => setTimeout(() => native.ready && native.ready(), 50)));
  T.splashDone = function () {
    if (!splashUp || window.__amtvPlay || T.launching) return;
    splashUp = false;
    lift();
  };

  // MusicKit restores the sign-in from cookies only after it is configured ("auth reflection"):
  // deciding before that showed the sign-in screen for a moment and then rebuilt everything.
  async function settled(mk) {
    try { await mk._whenConfigured; } catch (e) {}
    if (mk.isAuthorized) return;
    await new Promise((resolve) => {
      let t = 0;
      const done = () => {
        clearTimeout(t);
        mk.removeEventListener('authReflectionDidComplete', done);
        mk.removeEventListener('authorizationStatusDidChange', done);
        resolve();
      };
      mk.addEventListener('authReflectionDidComplete', done);
      mk.addEventListener('authorizationStatusDidChange', done);
      t = setTimeout(done, 5000);
    });
  }

  // The first play after launch also loads Apple's hls.js, starts the Widevine module and opens fresh
  // TLS connections to the playback hosts (each costly through the tunnel): do all that up front.
  // Idle connections close after a minute or two, so this also runs when focus rests on a station.
  let warmedAt = 0;
  T.warmConnections = function () {
    if (Date.now() - warmedAt < 30e3) return;
    warmedAt = Date.now();
    document.head.querySelectorAll('link[data-amtv-warm]').forEach((l) => l.remove());
    for (const host of ['https://amp-api.music.apple.com', 'https://play.music.apple.com', 'https://play.itunes.apple.com',
      'https://aod-ssl.itunes.apple.com', 'https://universal-activity-service.itunes.apple.com']) {
      document.head.append(Object.assign(document.createElement('link'), { rel: 'preconnect', href: host, crossOrigin: 'anonymous' }));
      document.head.lastChild.setAttribute('data-amtv-warm', '');
    }
  };
  function warmUp() {
    T.warmConnections();
    fetch('/includes/js-cdn/hls.js/current/hls.js/hls.js', { credentials: 'same-origin' }).catch(() => {});
    if (navigator.requestMediaKeySystemAccess) {
      navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{ initDataTypes: ['cenc'],
        audioCapabilities: [{ contentType: 'audio/mp4; codecs="mp4a.40.2"', robustness: 'SW_SECURE_CRYPTO' }] }])
        .then((a) => a.createMediaKeys()).then(() => perf('widevine warm')).catch(() => {});
    }
  }

  // A small log of how long playback takes to start (read with tools/cdp.mjs: __tv.perf).
  T.perf = [];
  const perf = (m) => { T.perf.push(Math.round(performance.now()) + ' ' + m); if (T.perf.length > 120) T.perf.shift(); };
  function watchStarts(mk) {
    for (const ev of ['playbackStateDidChange', 'nowPlayingItemDidChange', 'mediaCanPlay']) {
      T.on(ev, () => perf(ev + (ev === 'playbackStateDidChange' ? ' ' + mk.playbackState : '')));
    }
    const sq = mk.setQueue.bind(mk);
    mk.setQueue = (q) => { perf('setQueue ' + JSON.stringify(q).slice(0, 60)); return sq(q).then((r) => { perf('setQueue done'); return r; }); };
  }

  // Sign-in events and Apple's sign-in service answers (page.js) go to a small log kept across reloads.
  const diag = (e) => { try { window.__amtv && __amtv.diag && __amtv.diag(e); } catch (x) {} };
  const mkState = (mk) => ({ signedIn: !!mk.isAuthorized, previewOnly: !!mk.previewOnly,
    site: mk.storefrontId, account: mk.storefrontCountryCode });

  // The site opens in a storefront picked from the browser's language (US on most TVs), but MusicKit
  // plays only in the account's own: an account from India gets CONTENT_EQUIVALENT for everything.
  // MusicKit switches storefronts in place, so the screens are just built again; the app remembers it
  // and opens that storefront from the next start on (reopening the site only if the switch fails).
  const SF_KEY = 'amtv.account.storefront';
  async function checkStorefront(mk) {
    if (!mk.isAuthorized) return;
    try {
      const r = await T.send('GET', '/v1/me/storefront');
      const sf = String((r && r.data && r.data[0] && r.data[0].id) || '').toLowerCase();
      if (!/^[a-z]{2}$/.test(sf)) return;
      try { localStorage.setItem(SF_KEY, sf); } catch (e) {}
      const was = String(mk.storefrontId || '').toLowerCase();
      if (sf !== was) {
        diag({ ev: 'storefront', from: was, to: sf });
        try { mk.storefrontId = sf; } catch (e) {}
        if (String(mk.storefrontId).toLowerCase() === sf) rebuildScreens();
      }
      if (native.storefront) native.storefront(sf, String(mk.storefrontId || '').toLowerCase());
    } catch (e) {
      console.log('amtv storefront', e);
    }
  }
  // Catalog ids and editorial are per storefront: every screen but Now Playing is built again.
  function rebuildScreens() {
    cache.clear();
    for (const k of Object.keys(stacks)) {
      if (k === 'now') continue;
      for (const s of stacks[k]) drop(s);
      delete stacks[k];
    }
    if (tab !== 'now') { tab = null; if (T.visible && !signinEl) T.show(); }
  }
  // Before playing a launch command, the storefront must be right; checked first unless already known.
  async function storefrontThenPlay(mk) {
    let known = null;
    try { known = localStorage.getItem(SF_KEY); } catch (e) {}
    if (mk.isAuthorized && known !== String(mk.storefrontId || '').toLowerCase()) await checkStorefront(mk);
    else checkStorefront(mk);
    T.flushPlay();
  }

  // Apple can end a session later (its sign-in service refused it): MusicKit then quietly plays
  // 90-second previews. Back to the sign-in screen instead, saying so; a moment's grace first.
  let signinEl = null, outTimer = 0, authorizing = false;
  // A session that drops right after signing in is usually the cookie hand-over (issue #2), not a real
  // sign-out: the app first tries to bring the fresh session over (once every two minutes at most).
  function recovered() {
    let last = 0;
    try { last = Number(sessionStorage.getItem('amtv.recover')) || 0; } catch (e) {}
    if (Date.now() - last < 120e3 || !native.recoverSession) return false;
    try { sessionStorage.setItem('amtv.recover', String(Date.now())); } catch (e) {}
    try { return !!native.recoverSession(); } catch (e) { return false; }
  }
  function signedOut(mk) {
    if (mk.isAuthorized || authorizing) return;
    if (recovered()) { diag({ ev: 'session-recovered' }); return; }
    if (signinEl) { if (!T.visible) showSignin(); return; }
    if (mk.playbackState === 2) mk.pause();
    T.signin();
    T.toast(T.t('Вход в Apple Music слетел — войдите снова'));
  }
  // Back to the sign-in screen (it was hidden while Apple's window was open).
  function showSignin() {
    if (!signinEl) return T.signin();
    T.visible = true;
    tvMode(true);
    native.mode('tv');
    for (const el of stage.children) el.hidden = el !== signinEl;
    signinEl.hidden = false;
    nav.hidden = true;
    T.focus(signinEl.querySelector('.f'));
  }
  // One Apple window at a time (a second OK used to open a second one, and the first had to be done
  // again). Closed without signing in: back to this screen, not left on Apple's site.
  async function authorize() {
    const mk = T.mk();
    if (!mk || authorizing) return;
    authorizing = true;
    diag({ ev: 'authorize' });
    T.hide();
    try { await mk.authorize(); } catch (e) { diag({ ev: 'authorize-failed', error: String(e && (e.errorCode || e.message) || e).slice(0, 80) }); }
    authorizing = false;
    if (mk.isAuthorized) return;
    // The token can arrive a moment after the window closes (or the app reopens the site with it).
    await new Promise((r) => setTimeout(r, 2500));
    if (!mk.isAuthorized && signinEl) { showSignin(); T.toast(T.t('Вход не завершён — попробуйте ещё раз')); }
  }
  T.boot = async function () {
    const mk = T.mk();
    if (!mk) return setTimeout(T.boot, 300);
    if (T.booting) return;
    T.booting = true;
    T.status(T.t('Проверяю вход в Apple ID…'));
    await settled(mk);
    diag(Object.assign({ ev: 'start', path: location.pathname }, mkState(mk)));
    T.status(mk.isAuthorized ? T.t('Собираю главную…') : T.t('Нужен вход в Apple ID'));
    T.on('playbackStateDidChange', onState);
    onState();
    T.on('authorizationStatusDidChange', () => {
      diag(Object.assign({ ev: mk.isAuthorized ? 'signed-in' : 'signed-out' }, mkState(mk)));
      clearTimeout(outTimer);
      if (!mk.isAuthorized) { outTimer = setTimeout(() => signedOut(mk), 3000); return; }
      cache.clear();
      if (signinEl) { signinEl.remove(); signinEl = null; nav.hidden = false; T.toast(T.t('Вы вошли в Apple Music')); }
      T.show();
      storefrontThenPlay(mk);
    });
    T.on('authReflectionDidComplete', () => diag(Object.assign({ ev: 'session-cookies-done' }, mkState(mk))));
    T.booted = true;
    try { T.nextUp.init(); } catch (e) {}
    // Warm-up while nothing is happening: hls.js parsed ahead of the first animated cover, the native player's
    // codecs and DRM opened ahead of the first song or video (their first use held everything for a long while).
    // Only while nothing plays (it must not compete with the first song or cover): tried every 10 s, a few times.
    let warmTries = 0;
    const warm = () => {
      const p = T.p && T.p();
      const busy = (T.art2 && T.art2.live) || (p && p.playbackState === 2) || (T.nat && T.nat.active);
      if (busy) { if (++warmTries < 12) setTimeout(warm, 10000); else T.tl('precalentamiento: omitido (siempre ocupado)'); return; }
      T.tl('precalentamiento: inicia');
      try { if (T.cfg && (T.cfg.get('anim') || T.cfg.get('motionUi')) && T.art2) T.art2.hls(); } catch (e) {}
      try { native.warmUp && native.warmUp(); } catch (e) {}
      setTimeout(() => { try { const r = native.warmInfo && native.warmInfo(); if (r) T.tl('precalentamiento: ' + r); } catch (e) {} }, 30000);
    };
    setTimeout(warm, 4000);
    try { performance.setResourceTimingBufferSize(4000); } catch (e) {}   // for diagnosing slow starts
    watchStarts(mk);
    setTimeout(warmUp, 2500);
    [0, 3000, 8000, 15000].forEach((ms) => setTimeout(T.paintIcons, ms));
    if (mk.isAuthorized) T.show();
    else T.signin();
    storefrontThenPlay(mk);
  };

  // For a bug report, from DevTools: copy(__tv.diag()). What the app knows about the sign-in and the
  // storefront, the log above and Apple requests that failed. No tokens, cookie values or personal data.
  T.diag = function () {
    const mk = T.mk() || {};
    const ua = navigator.userAgentData;
    const failed = performance.getEntriesByType('resource')
      .filter((e) => e.responseStatus >= 400 && /\.apple\.com\//.test(e.name))
      .slice(-20).map((e) => e.responseStatus + ' ' + e.name.replace(/\?.*/, ''));
    const log = (window.__amtv && __amtv.diagLog && __amtv.diagLog()) || [];
    return [
      'AMTV ' + (window.__amtvVersion || '?') + ' · ' + location.pathname + ' · up ' + Math.round(performance.now() / 1000) + ' s',
      'browser: ' + navigator.userAgent,
      'client hints: ' + (ua ? ua.platform + ', mobile=' + ua.mobile + ', ' + ua.brands.map((b) => b.brand + ' ' + b.version).join(' / ') : 'none'),
      'languages: ' + (navigator.languages || []).join(', '),
      'musickit: ' + JSON.stringify(Object.assign(mkState(mk), { hasUserToken: !!mk.musicUserToken, playbackState: mk.playbackState })),
      'cookies (names only): ' + document.cookie.split(';').map((c) => c.trim().split('=')[0]).filter(Boolean).join(', '),
      'log:',
      ...log.map((e) => '  ' + JSON.stringify(e)),
      'failed Apple requests (this page): ' + (failed.length ? '' : 'none'),
      ...failed.map((f) => '  ' + f),
    ].join('\n');
  };

  // Not signed in: one big button that hands over to Apple's own sign-in on the site (cursor mode).
  T.signin = function () {
    if (signinEl) return showSignin();
    T.visible = true;
    tvMode(true);
    native.mode('tv');
    const s = { name: 'signin', el: h('div', 'screen full'), page: h('div', 'page'), off: [] };
    s.el.append(s.page);
    for (const el of stage.children) el.hidden = true;
    stage.append(s.el);
    signinEl = s.el;
    nav.hidden = true;
    s.page.append(h('h1', { style: 'margin-top:150px;text-align:center' }, 'Apple Music'),
      h('div', { class: 'msg', style: 'text-align:center' }, T.t('Откроется вход Apple: ↑ ↓ — выбрать поле или кнопку, OK — ввести или нажать.')),
      h('div', { class: 'row', style: 'display:flex;justify-content:center' },
        h('div', { class: 'btn red f', onok: () => authorize() }, T.t('Войти'))));
    T.focus(s.page.querySelector('.f'));
    T.splashDone();
  };

  // Started by tv_player.js, the last file: by then every screen builder is registered.
})();
