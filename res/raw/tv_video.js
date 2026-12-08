// Music videos: a full-screen video player with quality, subtitles and subtitle style; the audio quality setting.
// Playback stays with Apple's official player (MusicKit JS, Widevine), exactly as for songs. This file only:
//  - lets the video host (mvod.itunes.apple.com) through while a video plays (page.js and MainActivity block it
//    otherwise, to keep animated artwork off the line),
//  - shows MusicKit's own <video> element in our screen,
//  - talks to the hls.js instance that MusicKit plays it with: its levels (quality) and subtitle tracks.
// No stream is fetched, decrypted or saved here.
(function () {
  'use strict';
  const T = window.__tv;
  if (!T) return;
  const h = T.h;

  // ---------------------------------------------------------------- strings (es, en; other languages fall back to en)
  const STR = {
    es: {
      videos: 'Videos musicales', topVideos: 'Videos musicales populares', watch: 'Ver', playNext: 'Reproducir a continuación',
      playLater: 'Añadir al final de la cola', addLib: 'Añadir a la biblioteca', quality: 'Calidad', auto: 'Automático',
      autoNow: 'Automático · %s', subs: 'Subtítulos', off: 'Desactivados', none: 'Este video no tiene subtítulos',
      style: 'Estilo de subtítulos', size: 'Tamaño', font: 'Fuente', color: 'Color del texto', bg: 'Fondo', edge: 'Borde',
      bold: 'Negritas', on: 'Sí', no: 'No', pause: 'Pausa', play: 'Reproducir', prev: 'Anterior', next: 'Siguiente',
      byApple: 'La calidad la elige el reproductor de Apple', loading: 'Cargando video…', noVideo: 'No se pudo mostrar la imagen del video',
      failed: 'No se pudo reproducir: ', sVideo: 'Video', sAudio: 'Audio', vq: 'Calidad de video predeterminada', vsub: 'Subtítulos predeterminados',
      aq: 'Calidad de audio', aqHigh: 'Alta · AAC 256 kbps', aqStd: 'Estándar · AAC 64 kbps (ahorra datos)',
      hifi: 'Lossless y Dolby Atmos', hifiSub: 'No disponibles en el reproductor web de Apple',
      hifiInfo: ['Apple solo entrega AAC al reproductor web (MusicKit JS),', 'que es el que usa esta app.', 'Lossless (ALAC) y Dolby Atmos solo están', 'en las apps oficiales de Apple Music.'],
      sm: 'Pequeño', md: 'Normal', lg: 'Grande', xl: 'Muy grande', white: 'Blanco', yellow: 'Amarillo', cyan: 'Cian', green: 'Verde', magenta: 'Magenta',
      black75: 'Negro 75 %', black: 'Negro sólido', black40: 'Negro 40 %', clear: 'Sin fondo', shadow: 'Sombra', outline: 'Contorno', raised: 'Relieve',
      stats: 'Estadísticas', statsSub: 'Códec, bitrate, resolución y búfer de lo que suena ahora', nothing: 'No suena nada',
      sSource: 'Fuente', sAcodec: 'Códec de audio', sVcodec: 'Códec de video', sRes: 'Resolución', sBr: 'Bitrate del stream',
      sAsked: 'Calidad pedida a MusicKit', sBw: 'Ancho de banda estimado', sBuf: 'Búfer', sDrop: 'Fotogramas perdidos', sLevel: 'Nivel HLS',
      sEac3: 'El WebView acepta E-AC-3', sAtmos: 'Dolby Atmos', sAtmosNo: 'No: el reproductor web de Apple solo entrega AAC', yes: 'Sí',
      sEngine: 'Motor', sEngineNo: 'hls.js de MusicKit no localizado: solo datos del elemento', sState: 'Estado',
      noEdge: 'Ninguno', sans: 'Sans serif', serif: 'Serif', mono: 'Monoespaciada', casual: 'Informal', cursive: 'Cursiva', sample: 'Así se verán los subtítulos',
    },
    en: {
      videos: 'Music Videos', topVideos: 'Top Music Videos', watch: 'Watch', playNext: 'Play Next', playLater: 'Play Last',
      addLib: 'Add to Library', quality: 'Quality', auto: 'Automatic', autoNow: 'Automatic · %s', subs: 'Subtitles', off: 'Off',
      none: 'This video has no subtitles', style: 'Subtitle style', size: 'Size', font: 'Font', color: 'Text color', bg: 'Background',
      edge: 'Edge', bold: 'Bold', on: 'On', no: 'Off', pause: 'Pause', play: 'Play', prev: 'Previous', next: 'Next',
      byApple: "Quality is chosen by Apple's player", loading: 'Loading video…', noVideo: "Couldn't show the video picture",
      failed: "Couldn't play: ", sVideo: 'Video', sAudio: 'Audio', vq: 'Default video quality', vsub: 'Default subtitles',
      aq: 'Audio quality', aqHigh: 'High · AAC 256 kbps', aqStd: 'Standard · AAC 64 kbps (saves data)',
      hifi: 'Lossless and Dolby Atmos', hifiSub: "Not available in Apple's web player",
      hifiInfo: ['Apple only streams AAC to its web player (MusicKit JS),', 'which is what this app runs.', 'Lossless (ALAC) and Dolby Atmos are only', 'in the official Apple Music apps.'],
      sm: 'Small', md: 'Normal', lg: 'Large', xl: 'Extra large', white: 'White', yellow: 'Yellow', cyan: 'Cyan', green: 'Green', magenta: 'Magenta',
      black75: 'Black 75%', black: 'Solid black', black40: 'Black 40%', clear: 'None', shadow: 'Shadow', outline: 'Outline', raised: 'Raised',
      stats: 'Statistics', statsSub: 'Codec, bitrate, resolution and buffer of what plays now', nothing: 'Nothing is playing',
      sSource: 'Source', sAcodec: 'Audio codec', sVcodec: 'Video codec', sRes: 'Resolution', sBr: 'Stream bitrate',
      sAsked: 'Quality asked of MusicKit', sBw: 'Estimated bandwidth', sBuf: 'Buffer', sDrop: 'Dropped frames', sLevel: 'HLS level',
      sEac3: 'WebView accepts E-AC-3', sAtmos: 'Dolby Atmos', sAtmosNo: "No: Apple's web player only streams AAC", yes: 'Yes',
      sEngine: 'Engine', sEngineNo: "MusicKit's hls.js not found: element data only", sState: 'State',
      noEdge: 'None', sans: 'Sans serif', serif: 'Serif', mono: 'Monospace', casual: 'Casual', cursive: 'Cursive', sample: 'This is how subtitles will look',
    },
  };
  const L = (k, ...args) => {
    const tb = STR[String(T.lang || '').slice(0, 2)] || STR.en;
    let s = tb[k] != null ? tb[k] : (STR.en[k] != null ? STR.en[k] : k);
    for (const a of args) s = String(s).replace('%s', a);
    return s;
  };

  // ---------------------------------------------------------------- settings (localStorage "amtv.v.*")
  const DEF = { vq: 'auto', vsub: '', size: 'md', font: 'sf', color: 'white', bg: 'black75', edge: 'shadow', bold: false, aq: 'high' };
  const vals = {};
  const cfg = {
    get(k) {
      if (k in vals) return vals[k];
      let v = DEF[k];
      try {
        const r = localStorage.getItem('amtv.v.' + k);
        if (r != null) v = typeof DEF[k] === 'boolean' ? r === '1' : r;
      } catch (e) { /* storage can be unavailable */ }
      return (vals[k] = v);
    },
    set(k, v) {
      vals[k] = v;
      try { localStorage.setItem('amtv.v.' + k, typeof v === 'boolean' ? (v ? '1' : '0') : String(v)); } catch (e) { /* ignore */ }
      if (/^(size|font|color|bg|edge|bold)$/.test(k)) cueStyle();
      if (k === 'aq') audioQuality();
      return v;
    },
  };

  const OPT = {
    size: [['sm', 0.8], ['md', 1], ['lg', 1.3], ['xl', 1.65]],
    font: [['sf', '"SF Pro Display", Roboto, sans-serif', 'SF Pro'], ['sans', 'Roboto, "Noto Sans", sans-serif'], ['serif', '"Noto Serif", Georgia, serif'],
      ['mono', '"Roboto Mono", "Droid Sans Mono", monospace'], ['casual', '"Coming Soon", "Comic Sans MS", casual, cursive'], ['cursive', '"Dancing Script", cursive']],
    color: [['white', '#fff'], ['yellow', '#ffe14d'], ['cyan', '#5cf2ff'], ['green', '#6dff7a'], ['magenta', '#ff6bf3']],
    bg: [['black75', 'rgba(0,0,0,.75)'], ['black', '#000'], ['black40', 'rgba(0,0,0,.4)'], ['clear', 'transparent']],
    edge: [['none', 'none'], ['shadow', '0 2px 6px rgba(0,0,0,.95)'], ['outline', '-2px -2px 0 #000, 2px -2px 0 #000, -2px 2px 0 #000, 2px 2px 0 #000'], ['raised', '1px 1px 0 #555, 2px 2px 0 #000']],
  };
  const optOf = (k) => OPT[k].find((o) => o[0] === cfg.get(k)) || OPT[k][0];
  const optLabel = (k, o) => o[2] || L(o[0] === 'none' ? 'noEdge' : o[0]);

  // Subtitles as the video draws them (WebVTT cues, ::cue). The style goes both into our shadow root (where the video
  // is shown) and into the page (where MusicKit may keep it for a moment), so it applies wherever the element sits.
  const cueCss = document.createElement('style'), cueCssPage = document.createElement('style');
  cueCss.id = 'amtv-cue-css'; cueCssPage.id = 'amtv-cue-css-page';
  T.root.append(cueCss);
  document.head.append(cueCssPage);
  function cueRule() {
    const px = Math.round(4.6 * optOf('size')[1] * 10) / 10;
    return 'video::cue{font-family:' + optOf('font')[1] + ';font-size:' + px + 'vh;line-height:1.25;color:' + optOf('color')[1]
      + ';background:' + optOf('bg')[1] + ';text-shadow:' + optOf('edge')[1] + ';font-weight:' + (cfg.get('bold') ? 700 : 500) + '}';
  }
  function cueStyle() {
    const r = cueRule();
    cueCss.textContent = r;
    cueCssPage.textContent = r;
    if (V.sample) paintSample(V.sample);
  }
  function paintSample(el) {
    el.style.cssText = 'font-family:' + optOf('font')[1] + ';font-size:' + (22 * optOf('size')[1]).toFixed(0) + 'px;color:' + optOf('color')[1]
      + ';background:' + optOf('bg')[1] + ';text-shadow:' + optOf('edge')[1] + ';font-weight:' + (cfg.get('bold') ? 700 : 500);
  }

  // Audio: MusicKit offers two AAC bitrates (256 and 64 kbps). There is no lossless or Atmos stream for the web player.
  function audioQuality() {
    const mk = T.mk();
    if (!mk || !('bitrate' in mk)) return;
    const B = (window.MusicKit && MusicKit.PlaybackBitrate) || { HIGH: 256, STANDARD: 64 };
    try { mk.bitrate = cfg.get('aq') === 'standard' ? B.STANDARD : B.HIGH; } catch (e) { /* read-only in some builds */ }
  }

  // ---------------------------------------------------------------- MusicKit's video element and its hls.js
  const V = { el: null, screen: null, sample: null };
  T.vid = V;
  const engines = new Set();
  let lastVideo = null;

  // hls.js instances are noted as they attach to a media element. Whoever sets window.Hls (MusicKit's copy from Apple's CDN,
  // or the app's own for animated covers) gets its prototype wrapped; nothing else about it changes.
  function patch(Cls) {
    try {
      const p = Cls && Cls.prototype;
      if (!p || p.__amtvSeen) return Cls;
      Object.defineProperty(p, '__amtvSeen', { value: true });
      const am = p.attachMedia, ds = p.destroy;
      if (typeof am === 'function') p.attachMedia = function (m) { engines.add(this); const r = am.apply(this, arguments); setTimeout(onEngine, 0, this); return r; };
      if (typeof ds === 'function') p.destroy = function () { engines.delete(this); return ds.apply(this, arguments); };
    } catch (e) { /* frozen class: quality and subtitle menus fall back to what the element itself offers */ }
    return Cls;
  }
  try {
    let HlsNow = window.Hls;
    if (HlsNow) patch(HlsNow);
    const d = Object.getOwnPropertyDescriptor(window, 'Hls');
    if (!d || d.configurable) {
      Object.defineProperty(window, 'Hls', { configurable: true, enumerable: true, get() { return HlsNow; }, set(v) { HlsNow = patch(v); } });
    }
  } catch (e) { /* ignore */ }
  // A video element that starts playing (MusicKit may keep it out of the document altogether). Animated covers loop: not those.
  try {
    const play0 = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () {
      if (this.tagName === 'VIDEO' && !this.loop && !this.muted) lastVideo = this;
      return play0.apply(this, arguments);
    };
  } catch (e) { /* ignore */ }

  const isVideo = (it) => {
    if (!it) return false;
    const a = it.attributes || {}, pp = a.playParams || it.playParams || {};
    return !!(it.isVideo || /video/i.test(String(it.type || '')) || /video/i.test(String(pp.kind || '')));
  };
  // The newest candidate that has media in it: MusicKit's engines first, then the last video that started playing.
  function findVideo() {
    const c = [...engines].reverse().map((e) => e.media).filter((m) => m && m.tagName === 'VIDEO' && !m.loop);
    if (lastVideo && !lastVideo.loop && !c.includes(lastVideo)) c.push(lastVideo);
    [...document.querySelectorAll('video')].forEach((v) => { if (!v.loop && (v.currentSrc || v.src) && !c.includes(v)) c.push(v); });
    return c.find((v) => !v.paused || v.readyState > 0) || c[0] || null;
  }
  const engineOf = (v) => { for (const e of engines) if (e.media === v) return e; return null; };

  // Video segments come from the same host as animated artwork, which the app refuses unless told otherwise.
  function videoMode(on) {
    window.__amtvVideo = on;
    try { window.AmtvNative && window.AmtvNative.video && window.AmtvNative.video(on); } catch (e) { /* older app */ }
  }

  // ---------------------------------------------------------------- quality
  // One entry per picture height (the richest stream of it), tallest first.
  function rungs(e) {
    const lv = (e && e.levels) || [], best = {};
    lv.forEach((l, i) => {
      const hh = l.height || 0;
      if (!hh) return;
      if (best[hh] == null || (l.bitrate || 0) > (lv[best[hh]].bitrate || 0)) best[hh] = i;
    });
    return Object.keys(best).map(Number).sort((a, b) => b - a).map((hh) => ({ h: hh, i: best[hh], br: lv[best[hh]].bitrate || 0 }));
  }
  const hLabel = (hh) => (hh >= 2100 ? '4K · ' : '') + hh + 'p';
  function applyQuality(e) {
    if (!e || !e.levels || !e.levels.length) return;
    const pref = cfg.get('vq');
    try {
      if (pref === 'auto') { e.autoLevelCapping = -1; e.currentLevel = -1; return; }
      const want = Number(pref), list = rungs(e);
      const pick = list.find((r) => r.h <= want) || list[list.length - 1];
      if (pick && e.currentLevel !== pick.i) e.currentLevel = pick.i;
    } catch (x) { /* ignore */ }
  }
  function qualityNow() {
    const e = engineOf(V.el);
    if (!e || !e.levels || !e.levels.length) return V.el && V.el.videoHeight ? hLabel(V.el.videoHeight) : L('auto');
    const lvl = e.levels[e.currentLevel >= 0 ? e.currentLevel : e.loadLevel] || {};
    const shown = (V.el && V.el.videoHeight) || lvl.height;
    return cfg.get('vq') === 'auto' ? L('autoNow', shown ? hLabel(shown) : '…') : hLabel(shown || Number(cfg.get('vq')));
  }
  function qualityMenu(done) {
    const e = engineOf(V.el), list = rungs(e);
    if (!list.length) return T.menu(L('quality'), [{ label: L('byApple'), run: () => {} }]);
    T.menu(L('quality'), [{ label: L('auto'), on: cfg.get('vq') === 'auto', run: () => { cfg.set('vq', 'auto'); applyQuality(e); done && done(); } }]
      .concat(list.map((r) => ({ label: hLabel(r.h) + '  ·  ' + (r.br / 1e6).toFixed(1) + ' Mbps', on: cfg.get('vq') === String(r.h),
        run: () => { cfg.set('vq', String(r.h)); applyQuality(e); done && done(); } }))));
  }

  // ---------------------------------------------------------------- subtitles
  function subTracks() {
    const e = engineOf(V.el), out = [];
    if (e && e.subtitleTracks && e.subtitleTracks.length) {
      e.subtitleTracks.forEach((t, i) => out.push({ label: t.name || t.lang || ('#' + (i + 1)), lang: String(t.lang || ''),
        on: e.subtitleTrack === i && e.subtitleDisplay !== false, set: () => { e.subtitleDisplay = true; e.subtitleTrack = i; } }));
      return { out, off: () => { e.subtitleTrack = -1; } };
    }
    const v = V.el, tt = v ? [...v.textTracks].filter((t) => /subtitles|captions/.test(t.kind)) : [];
    tt.forEach((t) => out.push({ label: t.label || t.language || 'CC', lang: String(t.language || ''), on: t.mode === 'showing',
      set: () => { for (const o of tt) o.mode = o === t ? 'showing' : 'disabled'; } }));
    return { out, off: () => { for (const o of tt) o.mode = 'disabled'; } };
  }
  function subNow() {
    const { out } = subTracks();
    const on = out.find((t) => t.on);
    return on ? on.label : L('off');
  }
  // The remembered language, applied to each video as its tracks appear.
  function applySubs() {
    const pref = cfg.get('vsub'), { out, off } = subTracks();
    if (!out.length) return;
    if (!pref) { if (out.some((t) => t.on)) off(); return; }
    const t = out.find((x) => x.lang.toLowerCase() === pref) || out.find((x) => x.lang.toLowerCase().split('-')[0] === pref.split('-')[0]);
    if (t && !t.on) t.set();
  }
  function subsMenu(done) {
    const { out, off } = subTracks();
    if (!out.length) return T.menu(L('subs'), [{ label: L('none'), run: () => {} }]);
    T.menu(L('subs'), [{ label: L('off'), on: !out.some((t) => t.on), run: () => { off(); cfg.set('vsub', ''); done && done(); } }]
      .concat(out.map((t) => ({ label: t.label + (t.lang ? '  (' + t.lang + ')' : ''), on: t.on,
        run: () => { t.set(); cfg.set('vsub', t.lang.toLowerCase()); done && done(); } }))));
  }

  // Subtitle style: each property is its own small list; the sample line follows every change.
  function styleMenu(done) {
    const cyc = (k) => ({ label: L(k) + ':  ' + optLabel(k, optOf(k)),
      run: () => T.menu(L(k), OPT[k].map((o) => ({ label: optLabel(k, o), on: o[0] === cfg.get(k), run: () => { cfg.set(k, o[0]); styleMenu(done); } }))) });
    T.menu(L('style'), ['size', 'font', 'color', 'bg', 'edge'].map(cyc).concat([
      { label: L('bold') + ':  ' + (cfg.get('bold') ? L('on') : L('no')), run: () => { cfg.set('bold', !cfg.get('bold')); styleMenu(done); } }]));
  }

  // ---------------------------------------------------------------- playback statistics
  // What is really playing, read from MusicKit's hls.js (levels, codecs, bandwidth) and from the media element itself.
  const kbps = (b) => (b >= 1e6 ? (b / 1e6).toFixed(2) + ' Mbps' : Math.round(b / 1000) + ' kbps');
  const STATES = { 0: 'none', 1: 'loading', 2: 'playing', 3: 'paused', 4: 'stopped', 5: 'ended', 6: 'seeking', 8: 'waiting', 9: 'stalled', 10: 'completed' };
  function currentMedia() {
    if (V.el && V.el.isConnected) return V.el;
    const c = [...engines].reverse().map((e) => e.media).filter((m) => m && !m.loop && !m.muted);
    return c.find((m) => !m.paused) || c[0] || [...document.querySelectorAll('audio')].find((a) => !a.paused) || null;
  }
  V.stats = function () {
    const mk = T.mk(), m = currentMedia(), e = m ? engineOf(m) : null, out = [];
    const np = mk && mk.nowPlayingItem;
    if (!np && !m) return [[L('nothing'), '']];
    const a = (np && np.attributes) || {};
    out.push([L('sSource'), (a.name || '') + (a.artistName ? ' — ' + a.artistName : '')]);
    out.push([L('sState'), mk ? (STATES[mk.playbackState] || String(mk.playbackState)) : '?']);
    out.push([L('sEngine'), e ? 'hls.js ' + ((e.constructor && e.constructor.version) || '') + ' · MusicKit JS · Widevine' : L('sEngineNo')]);
    if (e && e.levels && e.levels.length) {
      const i = e.currentLevel >= 0 ? e.currentLevel : e.loadLevel, l = e.levels[i] || {};
      const at = e.audioTracks && e.audioTracks[e.audioTrack];
      out.push([L('sAcodec'), (l.audioCodec || (at && at.audioCodec) || '?') + (at && at.channels ? ' · ' + at.channels + ' ch' : '')]);
      if (l.videoCodec) out.push([L('sVcodec'), l.videoCodec]);
      out.push([L('sBr'), l.bitrate ? kbps(l.bitrate) : '?']);
      out.push([L('sLevel'), (i + 1) + ' / ' + e.levels.length + (e.autoLevelEnabled ? ' (auto)' : '')]);
      if (e.bandwidthEstimate) out.push([L('sBw'), kbps(e.bandwidthEstimate)]);
    }
    if (m && m.tagName === 'VIDEO' && m.videoWidth) out.push([L('sRes'), m.videoWidth + '×' + m.videoHeight]);
    if (m && m.tagName === 'VIDEO' && m.getVideoPlaybackQuality) {
      const q = m.getVideoPlaybackQuality();
      out.push([L('sDrop'), q.droppedVideoFrames + ' / ' + q.totalVideoFrames]);
    }
    if (m) {
      try { const b = m.buffered; out.push([L('sBuf'), (b.length ? Math.max(0, b.end(b.length - 1) - m.currentTime) : 0).toFixed(1) + ' s']); } catch (x) { /* ignore */ }
    }
    if (mk && 'bitrate' in mk) out.push([L('sAsked'), 'AAC ' + mk.bitrate + ' kbps']);
    let eac3 = false;
    try { eac3 = !!(window.MediaSource && MediaSource.isTypeSupported('audio/mp4; codecs="ec-3"')); } catch (x) { /* ignore */ }
    out.push([L('sEac3'), eac3 ? L('yes') : L('no')]);
    out.push([L('sAtmos'), L('sAtmosNo')]);
    return out;
  };
  // A small panel over everything that refreshes once a second while open.
  T.css(`
.amtv-stats { position: absolute; left: 36px; top: 36px; z-index: 30; min-width: 420px; max-width: 640px; padding: 16px 20px; border-radius: 16px;
  background: rgba(10,10,12,.82); -webkit-backdrop-filter: blur(20px); backdrop-filter: blur(20px); font-size: 14px; line-height: 1.55; pointer-events: none; }
.amtv-stats .hd { font-size: 12px; font-weight: 700; letter-spacing: 1px; text-transform: uppercase; color: rgba(255,255,255,.6); margin-bottom: 6px; }
.amtv-stats .r { display: flex; gap: 16px; }
.amtv-stats .k { width: 190px; flex: none; color: rgba(255,255,255,.6); }
.amtv-stats .v { flex: 1; font-variant-numeric: tabular-nums; word-break: break-word; }
`);
  let statsEl = null, statsT = 0;
  V.toggleStats = function (on) {
    on = on == null ? !statsEl : on;
    clearInterval(statsT);
    if (statsEl) { statsEl.remove(); statsEl = null; }
    if (!on) return false;
    statsEl = h('div', 'amtv-stats');
    T.root.append(statsEl);
    const paint = () => statsEl && statsEl.replaceChildren(h('div', 'hd', L('stats')),
      ...V.stats().map(([k, v]) => h('div', 'r', h('span', 'k', k), h('span', 'v', v))));
    paint();
    statsT = setInterval(paint, 1000);
    return true;
  };

  // ---------------------------------------------------------------- engines as they appear
  function onEngine(e) {
    if (!e || !e.media || e.media.loop) return;                       // an animated cover: not ours
    const on = (ev, fn) => { try { e.on(ev, fn); } catch (x) { /* ignore */ } };
    on('hlsManifestParsed', () => applyQuality(e));
    on('hlsSubtitleTracksUpdated', () => setTimeout(applySubs, 0));
    on('hlsLevelSwitched', () => V.screen && V.screen.refresh && V.screen.refresh());
    applyQuality(e);
    if (V.screen && V.screen.attach) V.screen.attach();
  }

  // ---------------------------------------------------------------- the player screen
  T.css(`
.screen.vplayer { inset: 0; z-index: 6; background: #000; }
.screen.vplayer.enter { z-index: 6; }
.vplayer .vbox { position: absolute; inset: 0; background: #000; display: flex; align-items: center; justify-content: center; }
.vplayer .vbox video { width: 100%; height: 100%; object-fit: contain; background: #000; }
.vplayer .vmsg { position: absolute; left: 0; right: 0; top: 46%; text-align: center; font-size: 18px; color: rgba(255,255,255,.7); }
.vplayer .vui { position: absolute; left: 0; right: 0; bottom: 0; padding: 120px 56px 34px; background: linear-gradient(transparent, rgba(0,0,0,.85));
  transition: opacity .25s, transform .25s; }
.vplayer .vtop { position: absolute; left: 0; right: 0; top: 0; padding: 30px 56px 80px; background: linear-gradient(rgba(0,0,0,.75), transparent); transition: opacity .25s; }
.vplayer.calm .vui { opacity: 0; transform: translateY(16px); }
.vplayer.calm .vtop { opacity: 0; }
.vplayer .vt { font-size: 26px; font-weight: 700; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.vplayer .va { font-size: 16px; color: rgba(255,255,255,.72); margin-top: 4px; }
.vplayer .vbar { position: relative; height: 6px; border-radius: 3px; background: rgba(255,255,255,.25); margin: 0 0 8px; overflow: hidden; }
.vplayer .vbar i { position: absolute; left: 0; top: 0; bottom: 0; background: #fff; border-radius: 3px; width: 0; }
.vplayer .vtime { display: flex; justify-content: space-between; font-size: 13px; color: rgba(255,255,255,.7); margin-bottom: 18px; font-variant-numeric: tabular-nums; }
.vplayer .vbtns { display: flex; gap: 12px; align-items: center; }
.vplayer .vb { padding: 10px 18px; border-radius: 999px; background: rgba(255,255,255,.16); font-size: 15px; white-space: nowrap; transition: transform .15s, background-color .15s, color .15s; }
.vplayer .vb .k { color: rgba(255,255,255,.6); margin-left: 6px; font-size: 13px; }
.vplayer .vb.focus { background: #fff; color: #000; transform: scale(1.06); }
.vplayer .vb.focus .k { color: rgba(0,0,0,.55); }
.vplayer .vsp { flex: 1; }
.vsample { display: inline-block; padding: 2px 8px; margin-top: 10px; }
`);

  const fmt = (s) => { s = Math.max(0, Math.floor(s || 0)); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); };

  T.screens.video = function (s, p) {
    const mk = T.mk();
    s.el.classList.add('vplayer');
    s.ghostNav = true;
    const box = h('div', 'vbox'), msg = h('div', 'vmsg', L('loading'));
    const tt = h('div', 'vt'), ta = h('div', 'va');
    const bar = h('i'), tCur = h('span', null, '0:00'), tDur = h('span', null, '0:00');
    const playB = h('div', { class: 'vb f', onok: () => { if (mk.playbackState === 2) mk.pause(); else mk.play(); refresh(); } }, L('pause'));
    const qK = h('span', 'k'), sK = h('span', 'k');
    const btns = h('div', 'vbtns row',
      h('div', { class: 'vb f', onok: () => { if (mk.currentPlaybackTime > 8) mk.seekToTime(0); else mk.skipToPreviousItem(); } }, '⏮'),
      playB,
      h('div', { class: 'vb f', onok: () => mk.skipToNextItem() }, '⏭'),
      h('div', 'vsp'),
      h('div', { class: 'vb f', onok: () => qualityMenu(refresh) }, L('quality'), qK),
      h('div', { class: 'vb f', onok: () => subsMenu(refresh) }, L('subs'), sK),
      h('div', { class: 'vb f', onok: () => styleMenu(refresh) }, L('style')),
      h('div', { class: 'vb f', onok: () => V.toggleStats() }, L('stats')));
    s.page.style.cssText = 'padding:0;margin:0';
    s.page.append(box, msg, h('div', 'vtop', tt, ta), h('div', 'vui', h('div', 'vbar', bar), h('div', 'vtime', tCur, tDur), btns));

    function meta() {
      const np = mk.nowPlayingItem || p.item || {}, a = np.attributes || {};
      tt.textContent = a.name || np.title || T.title(p.item || {}) || '';
      ta.textContent = a.artistName || np.artistName || '';
    }
    function refresh() {
      if (!s.el.isConnected) return;
      playB.textContent = mk.playbackState === 2 ? L('pause') : L('play');
      qK.textContent = qualityNow();
      sK.textContent = subNow();
      const d = mk.currentPlaybackDuration || (V.el && V.el.duration) || 0, c = mk.currentPlaybackTime || 0;
      bar.style.width = d ? Math.min(100, c / d * 100).toFixed(2) + '%' : '0';
      tCur.textContent = fmt(c);
      tDur.textContent = fmt(d);
    }
    s.refresh = refresh;

    // MusicKit's element is moved into this screen (moved within one task, so it keeps playing). It makes a new one
    // for every item, so this runs again as items change and while the screen waits for the first frame.
    function attach() {
      const v = findVideo();
      if (!v) return false;
      if (v.parentNode !== box) { box.replaceChildren(v); }
      v.removeAttribute('controls');
      v.disablePictureInPicture = true;
      V.el = v;
      msg.hidden = true;
      const e = engineOf(v);
      if (e) { applyQuality(e); applySubs(); }
      else if (v.textTracks && !v._amtvTT) { v._amtvTT = true; v.textTracks.addEventListener('addtrack', () => setTimeout(applySubs, 0)); applySubs(); }
      refresh();
      return true;
    }
    s.attach = attach;
    V.screen = s;
    videoMode(true);
    try { if ('videoContainerElement' in mk) mk.videoContainerElement = box; } catch (e) { /* not in this MusicKit */ }

    let tries = 0;
    const poll = setInterval(() => {
      if (!s.el.isConnected) return;
      if (!V.el || V.el.parentNode !== box || !V.el.isConnected) { if (attach()) tries = 0; else if (++tries === 40) { msg.textContent = L('noVideo'); msg.hidden = false; } }
      if (!s.el.classList.contains('calm')) refresh();
    }, 500);

    // Controls fade after a while of playing; any key brings them back.
    let calmT = 0;
    const wake = () => {
      s.el.classList.remove('calm');
      clearTimeout(calmT);
      calmT = setTimeout(() => { if (mk.playbackState === 2 && !layerOpen()) s.el.classList.add('calm'); }, 5000);
      refresh();
    };
    const layerOpen = () => !!T.root.querySelector('.layer.on');
    s.onkey = (k) => {
      if (layerOpen()) { wake(); return false; }
      const calm = s.el.classList.contains('calm');
      if (s.closing) return false;
      if (calm) {
        if (k === 'back') return false;                              // the screen closes, the video stops
        if (k === 'left' || k === 'right') { mk.seekToTime(Math.max(0, (mk.currentPlaybackTime || 0) + (k === 'right' ? 10 : -10))); }
        wake();
        return true;
      }
      wake();
      if (k === 'back') { s.el.classList.add('calm'); return true; }
      if (k === 'up') return true;                                   // the tab bar stays away
      return false;
    };

    const onItem = () => {
      meta();
      const np = mk.nowPlayingItem;
      if (np && !isVideo(np)) { close(); return; }               // the queue went on to a song: Now Playing takes it
      V.el = null;
      setTimeout(attach, 0);
    };
    T.on('nowPlayingItemDidChange', onItem, s);
    T.on('playbackStateDidChange', () => { refresh(); if (mk.playbackState !== 2) s.el.classList.remove('calm'); else wake(); }, s);
    T.on('mediaPlaybackError', (e) => T.toast(L('failed') + T.plain((e && (e.errorCode || e.message)) || '')), s);

    function close() {
      if (s.closing || !s.el.isConnected) return;
      s.closing = true;
      if (layerOpen()) T.closeMenu();
      const np = mk.nowPlayingItem;
      if (np && !isVideo(np)) { T.calmNext = true; T.tab('now', true); }
      else T.key('back');
    }
    // Leaving the screen (Back, another tab) stops the video; its element goes back to MusicKit's care.
    s.ondrop = () => {
      if (s.dropped) return;
      s.dropped = true;
      clearInterval(poll);
      clearTimeout(calmT);
      if (V.screen === s) V.screen = null;
      const np = mk.nowPlayingItem;
      if (np && isVideo(np)) { try { mk.stop(); } catch (e) { /* ignore */ } }
      if (V.el && V.el.parentNode === box) V.el.remove();
      V.el = null;
      videoMode(false);
    };
    s.onhide = () => { s.closing = true; s.ondrop(); };
    // Shown again after it stopped (the user came back to this tab): it has nothing to show, so it goes.
    s.onshow = () => { if (s.dropped) setTimeout(() => { if (T.active() === s) T.key('back'); }, 0); };

    meta();
    attach();
    wake();
    T.ready(s);
  };

  // ---------------------------------------------------------------- starting a video, menus
  T.playVideo = async function (x) {
    const mk = T.mk(), el = T.cur();
    T.busy(true, el);
    videoMode(true);
    try {
      if (!V.screen) T.open('video', { item: x });
      mk.shuffleMode = 0;
      await mk.setQueue({ musicVideo: x.id, startPlaying: true });
      if (mk.playbackState !== 2) await mk.play();
    } catch (e) {
      console.log('amtv video', e);
      T.toast(L('failed') + T.plain(e && (e.errorCode || e.message) || e));
      if (V.screen && V.screen === T.active()) T.key('back');
    } finally {
      T.busy(false, el);
    }
  };

  const itemMenu0 = T.itemMenu;
  T.itemMenu = function (x) {
    if (!/music-videos/.test(x.type || '')) return itemMenu0(x);
    T.menu(T.title(x), [
      { label: L('watch'), run: () => T.playVideo(x) },
      { label: L('playNext'), run: () => T.playNext(x) },
      { label: L('playLater'), run: () => T.playNext(x, true) },
      { label: L('addLib'), run: () => T.addToLibrary(x) }]);
  };

  // A video that starts from anywhere else (the queue, Apple's own page, a voice command) gets the video screen too.
  function watchQueue() {
    const mk = T.mk();
    if (!mk || !T.booted) return setTimeout(watchQueue, 1000);
    audioQuality();
    mk.addEventListener('nowPlayingItemDidChange', () => {
      const np = mk.nowPlayingItem;
      if (isVideo(np)) {
        videoMode(true);
        if (!V.screen && T.visible) T.open('video', { item: np });
      }
    });
    mk.addEventListener('authorizationStatusDidChange', audioQuality);
  }
  setTimeout(watchQueue, 0);

  // ---------------------------------------------------------------- shelves and settings for tv_screens.js
  V.L = L;
  V.cfg = cfg;
  V.isVideo = (x) => /music-videos/.test((x && x.type) || '');
  V.shelf = (title, items) => T.shelf(title, (items || []).filter(V.isVideo), { w: 240, h: 135, sub: undefined });

  // Rows for the Settings screen: the helpers are the screen's own (a card per value, OK cycles, ‹ › steps).
  V.settingsRows = function ({ cycleWith, toggleWith, item }) {
    const sample = h('span', 'vsample', L('sample'));
    V.sample = sample;
    paintSample(sample);
    return [
      h('h2', { style: 'margin:22px 56px 6px' }, L('sAudio')),
      cycleWith(cfg, L('aq'), 'aq', [['high', L('aqHigh')], ['standard', L('aqStd')]]),
      item(L('hifi'), L('hifiSub'), () => T.menu(L('hifi'), L('hifiInfo').map((l) => ({ label: l, run: () => {} })))),
      item(L('stats'), L('statsSub'), () => T.toast(L('stats') + (V.toggleStats() ? ' ✓' : ' ✕'))),
      h('h2', { style: 'margin:22px 56px 6px' }, L('sVideo')),
      cycleWith(cfg, L('vq'), 'vq', [['auto', L('auto')], ['2160', '4K · 2160p'], ['1440', '1440p'], ['1080', '1080p'], ['720', '720p'], ['480', '480p'], ['360', '360p']]),
      cycleWith(cfg, L('vsub'), 'vsub', [['', L('off')], ['es', 'Español'], ['en', 'English'], ['pt', 'Português'], ['fr', 'Français'], ['de', 'Deutsch'], ['ja', '日本語'], ['ko', '한국어'], ['zh', '中文']]),
      cycleWith(cfg, L('style') + ' · ' + L('size'), 'size', OPT.size.map((o) => [o[0], optLabel('size', o)])),
      cycleWith(cfg, L('style') + ' · ' + L('font'), 'font', OPT.font.map((o) => [o[0], optLabel('font', o)])),
      cycleWith(cfg, L('style') + ' · ' + L('color'), 'color', OPT.color.map((o) => [o[0], optLabel('color', o)])),
      cycleWith(cfg, L('style') + ' · ' + L('bg'), 'bg', OPT.bg.map((o) => [o[0], optLabel('bg', o)])),
      cycleWith(cfg, L('style') + ' · ' + L('edge'), 'edge', OPT.edge.map((o) => [o[0], optLabel('edge', o)])),
      toggleWith(cfg, L('style') + ' · ' + L('bold'), 'bold'),
      h('div', { style: 'margin:4px 56px 0' }, sample),
    ];
  };

  cueStyle();
})();
