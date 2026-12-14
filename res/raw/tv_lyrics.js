// Lyrics, translations, covers and settings shared by both Now Playing layouts.
//  - T.cfg   : the Now Playing settings (localStorage, "amtv.*").
//  - T.net   : GET through the app's allowlisted proxy (MainActivity /amtv/net), no CORS problems.
//  - T.lyr   : lyrics. Apple Music first (through the session this app already has: no token is asked for),
//              then QQ Music, NetEase, LRCLIB, BetterLyrics, Kugou and lyrics.ovh; one failing source never
//              blocks the next. Candidate search, ranking, translation (Apple -> Musixmatch -> Google), romanization.
//  - T.art2  : the sharpest cover of the exact edition, and its animated cover when that edition has one.
// Ported from the Airplay Speaker app (Kotlin), same scoring and thresholds.
(function () {
  'use strict';
  const T = window.__tv;
  if (!T) return;

  // ---------------------------------------------------------------- settings
  const DEF = { mxm: '', extra: 'none', trlang: 'es', delay: 0, explicit: true, anim: true, full: true, atmos: false, audioQuality: 'aac_256', stats: false,
    videoEngine: 'musickit', subfont: '', verboseDiag: false, videoScale: 'fit', devMenu: false, videoBars: 'black', motionUi: false, artistLogo: false, nextUp: false,
    motionQThumb: 'auto', motionQAlbum: 'auto', motionQPlayer: 'auto', motionQArtist: 'auto' };
  const cfgVals = {};
  T.cfg = {
    stamp: 0,
    get(k) {
      if (k in cfgVals) return cfgVals[k];
      let v = DEF[k];
      try {
        const r = localStorage.getItem('amtv.' + k);
        if (r != null) v = typeof DEF[k] === 'boolean' ? r === '1' : typeof DEF[k] === 'number' ? (Number(r) || 0) : r;
      } catch (e) { /* storage can be unavailable */ }
      return (cfgVals[k] = v);
    },
    set(k, v) {
      if (k === 'delay') v = Math.max(-3000, Math.min(3000, Math.round(v / 50) * 50));
      if (k === 'trlang') v = String(v || '').trim().toLowerCase().slice(0, 12) || DEF.trlang;
      cfgVals[k] = v;
      try { localStorage.setItem('amtv.' + k, typeof v === 'boolean' ? (v ? '1' : '0') : String(v)); } catch (e) { /* ignore */ }
      if (k === 'explicit' || k === 'trlang' || k === 'extra' || k === 'mxm') { T.lyr.forget(); this.stamp = Date.now(); }
      if (k === 'explicit') T.art2.forget();
      if (k === 'full' && T.rebuildTab) T.rebuildTab('now');
      if (k === 'stats' && T.statsOn) T.statsOn(v);
      if (k === 'subfont' && T.subStyle) T.subStyle.set({});    // subtitles and their summary follow the new font
      if (k === 'atmos' || k === 'audioQuality') {
        try { T.native.updateAudioSettings && T.native.updateAudioSettings(!!this.get('atmos'), this.get('audioQuality')); } catch (e) {}
      }
      if (k === 'devMenu' && !v) {                           // hiding them turns their overlays off too
        this.set('stats', false);
        this.set('verboseDiag', false);
      }
      if (k === 'verboseDiag') {
        try { T.native.setVerboseDiag && T.native.setVerboseDiag(!!v); } catch (e) {}
        try { T.setDiagOverlay && T.setDiagOverlay(!!v); } catch (e) {}
      }
      return v;
    },
  };
  if (!T.cfg.get('devMenu')) {
    if (T.cfg.get('stats')) T.cfg.set('stats', false);
    if (T.cfg.get('verboseDiag')) T.cfg.set('verboseDiag', false);
  }
  try {
    if (T.native.updateAudioSettings) T.native.updateAudioSettings(!!T.cfg.get('atmos'), T.cfg.get('audioQuality'));
    if (T.native.setVerboseDiag) T.native.setVerboseDiag(!!T.cfg.get('verboseDiag'));
    if (T.setDiagOverlay) T.setDiagOverlay(!!T.cfg.get('verboseDiag'));
  } catch (e) {}
  const lowMem = () => (navigator.deviceMemory || 4) <= 2;

  // ---------------------------------------------------------------- network
  const NET = '/amtv/net?u=';
  async function net(url, ms) {
    const ctl = typeof AbortController === 'function' ? new AbortController() : null;
    const timer = setTimeout(() => ctl && ctl.abort(), ms || 8000);
    try {
      const r = await fetch(NET + encodeURIComponent(url), ctl ? { signal: ctl.signal } : undefined);
      if (!r.ok) return null;
      const t = await r.text();
      return t.length > 4e6 ? null : t;
    } catch (e) { return null; } finally { clearTimeout(timer); }
  }
  const netJson = async (url, ms) => { const t = await net(url, ms); try { return t ? JSON.parse(t) : null; } catch (e) { return null; } };
  T.net = net;
  const q = (o) => Object.keys(o).filter((k) => o[k] !== '' && o[k] != null).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(o[k])).join('&');

  // ---------------------------------------------------------------- text helpers
  const fold = (s) => String(s || '').normalize('NFKD').toLowerCase().replace(/\p{M}+/gu, '');
  const alnum = (s) => fold(s).replace(/[^\p{L}\p{N}]+/gu, '');
  const VNOISE = /[[(][^\])]*(?:feat|ft\.?|remaster|version|edit|mix|live|acoustic|instrumental|karaoke)[^\])]*[\])]/gi;
  const VTRAIL = /\s*[-–—:]\s*(?:\d{4}\s+)?(?:remaster(?:ed)?|version|edit|mix|live|acoustic|instrumental|karaoke|radio).*?$/i;
  const FEAT_TAIL = /\s+(?:feat(?:uring)?\.?|ft\.?)\s+.+$/i;
  const versionTag = (title) => alnum(((String(title).match(VNOISE) || []).concat(String(title).match(VTRAIL) || [])).join(' '));
  const cleanTitle = (v) => String(v || '').replace(VNOISE, ' ').replace(VTRAIL, ' ').replace(/\s+/g, ' ').trim();
  const primaryArtist = (v) => String(v || '').replace(FEAT_TAIL, '').trim();
  const norm = (v) => alnum(cleanTitle(v));
  const closeMatch = (a, b) => a === b || (a && b && (a.includes(b) || b.includes(a)));
  function matchScore(c, w) {
    if (!w) return 1;
    if (c === w) return 180;
    if (!c) return 0;
    const sh = Math.min(c.length, w.length), lo = Math.max(c.length, w.length);
    return (c.includes(w) || w.includes(c)) && sh >= 3 && sh / lo >= 0.45 ? 95 : 0;
  }

  // What the player is playing, as the request the engines work with.
  function request(np) {
    const a = (np && np.attributes) || {};
    const id = String((np && (np.songId || (a.playParams && a.playParams.catalogId))) || (np && /^\d+$/.test(np.id) ? np.id : '') || '');
    return {
      id, title: a.name || (np && np.title) || '', artist: a.artistName || (np && np.artistName) || '',
      album: a.albumName || (np && np.albumName) || '', durationMs: a.durationInMillis || (np && np.playbackDuration ? np.playbackDuration * 1000 : 0) || 0,
      rating: a.contentRating || (np && np.contentRating) || '', traits: a.audioTraits || (np && np.audioTraits) || [],
    };
  }
  T.lyrReq = request;

  // ---------------------------------------------------------------- Apple candidates (catalogue + iTunes)
  const candCache = new Map();
  const termsFor = (r) => {
    const title = r.title.trim(), artist = r.artist.trim(), ct = cleanTitle(title), pa = primaryArtist(artist);
    return [...new Set([(artist + ' ' + title).trim(), (pa + ' ' + ct).trim(), (ct + ' ' + pa).trim(), ct])].filter(Boolean);
  };

  function rank(items, r, preferExplicit) {
    const wt = norm(r.title), wa = norm(r.artist), wpa = norm(primaryArtist(r.artist)), wal = norm(r.album), wtag = versionTag(r.title);
    const out = [];
    for (const it of items) {
      const title = norm(it.trackName), artist = norm(it.artistName), pa = norm(primaryArtist(it.artistName)), album = norm(it.collectionName);
      const base = norm(String(it.trackName).split('(')[0].split(' - ')[0].split('[')[0]);
      const ts = Math.max(matchScore(title, wt), wt && base === wt ? 140 : 0);
      const as = Math.max(matchScore(artist, wa), matchScore(pa, wpa));
      if (ts <= 0 || (wa && as <= 0)) continue;
      const cd = it.trackTimeMillis || 0, hasD = r.durationMs > 0 && cd > 0, diff = hasD ? Math.abs(r.durationMs - cd) : 0;
      const exactId = ts === 180 && as === 180, exactAlbum = wal && album === wal;
      if (hasD && diff > 90000 && !exactId && !exactAlbum) continue;
      let score = ts + as;
      if (wal) score += album === wal ? 110 : closeMatch(album, wal) ? 45 : 0;
      if (hasD) score += diff <= 2000 ? 65 : diff <= 6000 ? 35 : diff <= 15000 ? 15 : diff <= 35000 ? 4 : -Math.min(120, Math.floor(diff / 1000));
      const ctag = versionTag(it.trackName);
      score += wtag === ctag ? (wtag ? 120 : 0) : wtag && ctag ? 10 : wtag ? -80 : -40;
      const ex = it.trackExplicitness === 'explicit';
      // The player says which edit it plays when it knows; otherwise the preference breaks the tie.
      const known = r.rating === 'explicit' ? 'explicit' : r.rating === 'clean' ? 'cleaned' : '';
      if (known) score += (it.trackExplicitness === known ? 60 : it.trackExplicitness === 'notExplicit' ? 0 : -60);
      else score += it.trackExplicitness === 'explicit' ? (preferExplicit ? 60 : -60) : it.trackExplicitness === 'cleaned' ? (preferExplicit ? -60 : 60) : 0;
      const id = Number(it.trackId);
      if (id > 0) out.push({ id: String(id), score, explicit: ex, atmos: !!it.atmos });
    }
    return out.sort((a, b) => b.score - a.score || Number(a.id) - Number(b.id));
  }

  async function catalogSearch(term, sf) {
    try {
      const res = await T.mk().api.music('/v1/catalog/' + sf + '/search', { term, types: 'songs', limit: 25 });
      const data = res && res.data && res.data.results && res.data.results.songs && res.data.results.songs.data || [];
      return data.map((d) => {
        const a = d.attributes || {};
        return {
          trackId: d.id, trackName: a.name, artistName: a.artistName, collectionName: a.albumName, trackTimeMillis: a.durationInMillis,
          trackExplicitness: a.contentRating === 'explicit' ? 'explicit' : 'notExplicit',
          atmos: (a.audioTraits || []).some((t) => t === 'atmos' || t === 'spatial'), artwork: a.artwork, url: a.url,
        };
      });
    } catch (e) { return []; }
  }
  async function itunesSearch(term, country) {
    const j = await netJson('https://itunes.apple.com/search?' + q({ term, media: 'music', entity: 'song', country, limit: 25 }), 6000);
    return ((j && j.results) || []).map((it) => ({
      trackId: it.trackId, trackName: it.trackName, artistName: it.artistName, collectionName: it.collectionName, trackTimeMillis: it.trackTimeMillis,
      trackExplicitness: it.trackExplicitness, atmos: false,
    }));
  }

  async function candidates(r) {
    const pref = T.cfg.get('explicit');
    const key = [r.title, r.artist, r.album, r.durationMs, pref, r.rating].map((x) => String(x).trim().toLowerCase()).join('\u0000');
    if (candCache.has(key)) { const v = candCache.get(key); candCache.delete(key); candCache.set(key, v); return v; }
    const sf = T.sf(), terms = termsFor(r);
    const jobs = [];
    terms.slice(0, 2).forEach((t) => jobs.push(catalogSearch(t, sf)));
    [...new Set([sf, 'us'])].forEach((c) => terms.slice(0, 2).forEach((t) => jobs.push(itunesSearch(t, c.toUpperCase()))));
    const lists = await Promise.all(jobs);
    const merged = new Map();
    lists.forEach((l) => rank(l, r, pref).forEach((c) => {
      const o = merged.get(c.id);
      merged.set(c.id, o ? { id: c.id, score: Math.max(o.score, c.score), explicit: o.explicit || c.explicit, atmos: o.atmos || c.atmos } : c);
    }));
    const out = [...merged.values()].sort((a, b) => b.score - a.score || Number(a.id) - Number(b.id));
    if (out.length) { candCache.set(key, out); if (candCache.size > 8) candCache.delete(candCache.keys().next().value); }
    return out;
  }

  // ---------------------------------------------------------------- lyric parsing helpers
  const TS = /\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
  const tsMs = (m, s, f) => (Number(m) * 60 + Number(s)) * 1000 + (f ? Math.round(Number('0.' + f) * 1000) : 0);
  // LRC text -> lines (line-timed, with the translation lines that share a time folded in by the caller).
  function parseLRC(text) {
    const rows = [];
    String(text || '').split(/\r?\n/).forEach((raw) => {
      const stamps = [...raw.matchAll(TS)];
      if (!stamps.length) return;
      let body = raw.replace(TS, '').trim();
      // Enhanced LRC <mm:ss.xx> word tags: keep the words, drop the tags.
      body = body.replace(/<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>/g, '').replace(/\s+/g, ' ').trim();
      stamps.forEach((m) => rows.push({ s: tsMs(m[1], m[2], m[3]), text: body }));
    });
    rows.sort((a, b) => a.s - b.s);
    return rows;
  }
  function fromRows(rows, durationMs) {
    const lines = [];
    rows.forEach((r, i) => {
      if (!r.text && !(lines.length && lines[lines.length - 1].text)) return;     // keep one blank as a gap marker
      const next = rows[i + 1];
      lines.push({ s: r.s, e: next ? next.s : (durationMs && durationMs > r.s ? durationMs : r.s + 6000), words: [], bg: null, duet: false, tr: '', rm: '', text: r.text });
    });
    while (lines.length && !lines[lines.length - 1].text) lines.pop();
    return lines.filter((l) => l.text);
  }
  function fromPlain(text) {
    const out = String(text || '').split(/\r?\n/).map((x) => x.trim()).filter(Boolean);
    return out.map((t) => ({ s: -1, e: -1, words: [], bg: null, duet: false, tr: '', rm: '', text: t }));
  }
  const looksSynced = (text) => (String(text || '').match(TS) || []).length >= 3;
  const result = (lines, source, synced) => (lines && lines.length ? { lines, source, synced } : null);

  // ---------------------------------------------------------------- the sources
  // Apple wants a region with the language ("es" -> "es-MX"); the same table as the Airplay Speaker app.
  const APPLE_TAG = { es: 'es-MX', en: 'en-US', pt: 'pt-BR', fr: 'fr-FR', de: 'de-DE', it: 'it-IT', ja: 'ja-JP', ko: 'ko-KR', zh: 'zh-Hans-CN', ru: 'ru-RU' };
  const appleTag = (l) => { const c = String(l || '').trim(); return !c || c.includes('-') ? c : (APPLE_TAG[c.toLowerCase()] || c); };
  // Every TTML document Apple attaches as `ttmlLocalizations` (a string, a list or a map): translations and romanizations.
  function localizationDocs(attrs) {
    const out = [];
    const walk = (v) => {
      if (typeof v === 'string') { if (v.includes('<')) out.push(v); }
      else if (Array.isArray(v)) v.forEach(walk);
      else if (v && typeof v === 'object') Object.keys(v).forEach((k) => walk(v[k]));
    };
    walk(attrs && attrs.ttmlLocalizations);
    return out;
  }
  // Apple first, for everything: the words, and (when the mode asks) its own translation and romanization,
  // requested with l[lyrics] / l[script] and extend=ttmlLocalizations, like music.apple.com does.
  async function fromApple(r, wantTr, wantRm) {
    const ids = [];
    const cands = await candidates(r);
    cands.slice(0, 4).forEach((c) => ids.push(c.id));
    if (r.id && !ids.includes(r.id)) { if (r.rating) ids.unshift(r.id); else ids.push(r.id); }
    const lang = T.cfg.get('trlang');
    const ask = {};
    if (wantTr) ask['l[lyrics]'] = appleTag(lang);
    if (wantRm) ask['l[script]'] = 'en-Latn';
    const extended = Object.keys(ask).length ? Object.assign({ extend: 'ttmlLocalizations' }, ask) : null;
    let first = null;
    const missing = (res) => (wantTr && !res.lines.some((l) => l.tr)) || (wantRm && !res.lines.some((l) => l.rm));
    for (const id of ids.slice(0, 5)) {
      for (const kind of ['syllable-lyrics', 'lyrics']) {
        const path = '/v1/catalog/' + T.sf() + '/songs/' + id + '/' + kind;
        let res = null;
        for (const params of (extended ? [extended, {}] : [{}])) {
          try { res = await T.mk().api.music(path, params); break; } catch (e) { res = null; /* refused or none: plain next */ }
        }
        const attrs = res && res.data && res.data.data && res.data.data[0] && res.data.data[0].attributes;
        if (!attrs) continue;
        const locs = localizationDocs(attrs);
        const ttml = attrs.ttml || (typeof attrs.ttmlLocalizations === 'string' ? attrs.ttmlLocalizations : '');
        if (!ttml) continue;
        const lines = T.parseTTML(ttml, { lang, locs });
        if (!lines.length) continue;
        const got = result(lines, 'Apple Music', lines.some((l) => l.s >= 0));
        if (!first) first = got;
        if (!missing(got)) return got;
        break;                                                  // this edit has none of the extra lines: try its twin
      }
    }
    return first;
  }

  async function fromQq(r) {
    const term = (cleanTitle(r.title) + ' ' + primaryArtist(r.artist)).trim();
    const s = await netJson('https://c.y.qq.com/soso/fcgi-bin/client_search_cp?' + q({ w: term, format: 'json', inCharset: 'utf-8', outCharset: 'utf-8', platform: 'yqq.json', needNewCode: 0, n: 10, p: 1, t: 0 }));
    const list = (s && s.data && s.data.song && s.data.song.list) || [];
    const ranked = rankBy(list.map((x) => ({ x, title: x.songname, artist: (x.singer || []).map((a) => a.name).join(' '), dur: (x.interval || 0) * 1000 })), r);
    for (const c of ranked.slice(0, 3)) {
      const j = await netJson('https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?' + q({ songmid: c.x.songmid, format: 'json', nobase64: 1, g_tk: 5381, inCharset: 'utf8', outCharset: 'utf-8' }));
      const t = j && j.lyric;
      if (t && looksSynced(t)) return result(fromRows(parseLRC(htmlDecode(t)), r.durationMs), 'QQ Music', true);
    }
    return null;
  }
  const htmlDecode = (t) => String(t).replace(/&apos;/g, "'").replace(/&quot;/g, '"').replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>');

  async function fromNetease(r) {
    const term = (cleanTitle(r.title) + ' ' + primaryArtist(r.artist)).trim();
    const s = await netJson('https://music.163.com/api/search/get/?' + q({ s: term, type: 1, offset: 0, limit: 10 }));
    const list = (s && s.result && s.result.songs) || [];
    const ranked = rankBy(list.map((x) => ({ x, title: x.name, artist: (x.artists || []).map((a) => a.name).join(' '), dur: x.duration || 0 })), r);
    for (const c of ranked.slice(0, 3)) {
      const j = await netJson('https://music.163.com/api/song/lyric?' + q({ id: c.x.id, lv: 1, kv: 1, tv: -1 }));
      const t = j && j.lrc && j.lrc.lyric;
      if (t && looksSynced(t)) {
        const rows = parseLRC(t), lines = fromRows(rows, r.durationMs);
        const tl = j.tlyric && j.tlyric.lyric ? parseLRC(j.tlyric.lyric) : [];
        if (tl.length) { const m = new Map(tl.map((x) => [x.s, x.text])); lines.forEach((l) => { l.tr = m.get(l.s) || ''; }); }
        return result(lines, 'NetEase', true);
      }
    }
    return null;
  }
  // Title/artist/duration ranking shared by the Chinese catalogues and Kugou.
  function rankBy(list, r) {
    const wt = norm(r.title), wa = norm(primaryArtist(r.artist)), out = [];
    list.forEach((c) => {
      const t = norm(c.title), a = norm(c.artist);
      const ts = matchScore(t, wt), as = wa ? (a.includes(wa) || wa.includes(a) ? 100 : 0) : 1;
      if (ts <= 0 || as <= 0) return;
      let score = ts + as;
      if (r.durationMs && c.dur) { const d = Math.abs(r.durationMs - c.dur); score += d <= 2000 ? 60 : d <= 6000 ? 30 : d > 30000 ? -80 : 0; }
      out.push(Object.assign({ score }, c));
    });
    return out.sort((a, b) => b.score - a.score);
  }

  async function fromLrclib(r) {
    const title = cleanTitle(r.title) || r.title, artist = primaryArtist(r.artist) || r.artist;
    if (!title || !artist) return null;
    const secs = r.durationMs > 0 ? Math.round(r.durationMs / 1000) : '';
    const pick = (j) => {
      if (!j || j.instrumental) return null;
      if (j.syncedLyrics) return result(fromRows(parseLRC(j.syncedLyrics), r.durationMs), 'LRCLIB', true);
      if (j.plainLyrics) return result(fromPlain(j.plainLyrics), 'LRCLIB', false);
      return null;
    };
    let got = pick(await netJson('https://lrclib.net/api/get?' + q({ track_name: title, artist_name: artist, album_name: r.album, duration: secs })));
    if (got && got.synced) return got;
    const list = await netJson('https://lrclib.net/api/search?' + q({ track_name: title, artist_name: artist }));
    if (Array.isArray(list)) {
      const ranked = rankBy(list.map((x) => ({ x, title: x.trackName, artist: x.artistName, dur: (x.duration || 0) * 1000 })), r);
      for (const c of ranked.slice(0, 4)) { const p = pick(c.x); if (p && (p.synced || !got)) { got = p; if (p.synced) break; } }
    }
    return got;
  }

  // BetterLyrics (boidu.dev): answers with the Apple-style TTML. Written from its public description: unverified here.
  async function fromBetter(r) {
    const j = await netJson('https://lyrics-api.boidu.dev/getLyrics?' + q({ s: cleanTitle(r.title) || r.title, a: primaryArtist(r.artist) || r.artist, d: r.durationMs ? Math.round(r.durationMs / 1000) : '' }), 9000);
    const ttml = j && (j.ttml || (j.data && j.data.ttml));
    if (!ttml) return null;
    const lines = T.parseTTML(ttml);
    return result(lines, 'BetterLyrics', lines.some((l) => l.s >= 0));
  }

  // Kugou: keyword search -> hash -> lyric candidates -> base64 LRC. Written from the public web endpoints: unverified here.
  async function fromKugou(r) {
    const kw = (primaryArtist(r.artist) + ' - ' + (cleanTitle(r.title) || r.title)).trim();
    const s = await netJson('https://mobileservice.kugou.com/api/v3/search/song?' + q({ format: 'json', keyword: kw, page: 1, pagesize: 8, showtype: 1 }));
    const list = (s && s.data && s.data.info) || [];
    const ranked = rankBy(list.map((x) => ({ x, title: x.songname, artist: x.singername, dur: (x.duration || 0) * 1000 })), r);
    for (const c of ranked.slice(0, 3)) {
      const a = await netJson('https://lyrics.kugou.com/search?' + q({ ver: 1, man: 'yes', client: 'pc', keyword: kw, duration: c.x.duration ? c.x.duration * 1000 : '', hash: c.x.hash }));
      const cand = a && a.candidates && a.candidates[0];
      if (!cand) continue;
      const d = await netJson('https://lyrics.kugou.com/download?' + q({ ver: 1, client: 'pc', id: cand.id, accesskey: cand.accesskey, fmt: 'lrc', charset: 'utf8' }));
      if (!d || !d.content) continue;
      let text = '';
      try { text = new TextDecoder('utf-8').decode(Uint8Array.from(atob(d.content), (ch) => ch.charCodeAt(0))); } catch (e) { continue; }
      text = text.replace(/^﻿/, '');
      if (looksSynced(text)) return result(fromRows(parseLRC(text), r.durationMs), 'Kugou', true);
    }
    return null;
  }

  // lyrics.ovh: plain text only.
  async function fromOvh(r) {
    const j = await netJson('https://api.lyrics.ovh/v1/' + encodeURIComponent(primaryArtist(r.artist)) + '/' + encodeURIComponent(cleanTitle(r.title) || r.title), 9000);
    return j && j.lyrics ? result(fromPlain(j.lyrics.replace(/^Paroles de la chanson[^\n]*\n/i, '')), 'lyrics.ovh', false) : null;
  }

  const SOURCES = [['Apple', null], ['QQ', fromQq], ['NetEase', fromNetease], ['LRCLIB', fromLrclib], ['BetterLyrics', fromBetter], ['Kugou', fromKugou], ['lyrics.ovh', fromOvh]];
  const withTimeout = (p, ms) => Promise.race([p, new Promise((res) => setTimeout(() => res(null), ms))]);

  // ---------------------------------------------------------------- translation and romanization
  let mxmAnon = '';
  const MXM = 'https://apic-desktop.musixmatch.com/ws/1.1/';
  async function musixmatch(lines, r, target) {
    let token = String(T.cfg.get('mxm') || '').trim();
    if (!token) {
      if (!mxmAnon) {
        const j = await netJson(MXM + 'token.get?' + q({ format: 'json', app_id: 'web-desktop-app-v1.0', user_language: 'en', t: Date.now() }));
        const t = j && j.message && j.message.body && j.message.body.user_token;
        if (t && t !== 'UpgradeOnlyUpgradeOnlyUpgradeOnlyUpgradeOnly') mxmAnon = t;
      }
      token = mxmAnon;
    }
    if (!token) return null;
    const m = await netJson(MXM + 'matcher.track.get?' + q({ format: 'json', app_id: 'web-desktop-app-v1.0', usertoken: token, q_track: r.title, q_artist: r.artist, q_album: r.album }));
    const id = m && m.message && m.message.body && m.message.body.track && m.message.body.track.track_id;
    if (!id) return null;
    const j = await netJson(MXM + 'crowd.track.translations.get?' + q({ format: 'json', app_id: 'web-desktop-app-v1.0', usertoken: token, track_id: id, selected_language: target }));
    const list = (j && j.message && j.message.body && j.message.body.translations_list) || [];
    const map = new Map();
    list.forEach((x) => { const t = x.translation; if (t && t.matched_line && t.description && !map.has(alnum(t.matched_line))) map.set(alnum(t.matched_line), t.description.trim()); });
    if (!map.size) return null;
    const out = lines.map((l) => map.get(alnum(lineText(l))) || '');
    return out.filter(Boolean).length * 2 >= lines.length ? out : null;
  }
  const lineText = (l) => (l.words && l.words.length ? l.words.map((w) => w.t).join(' ') : l.text || '');
  async function google(lines, target) {
    const out = lines.map(() => '');
    let any = false;
    const ask = async (text) => {
      const j = await netJson('https://translate.googleapis.com/translate_a/single?' + q({ client: 'gtx', sl: 'auto', tl: target, dt: 't', q: text }), 7000);
      if (!Array.isArray(j) || !Array.isArray(j[0])) return null;
      return j[0].map((s) => (s && s[0]) || '').join('').replace(/\n+$/, '').split('\n').map((x) => x.trim());
    };
    const CH = 15;
    for (let i = 0; i < lines.length; i += CH) {
      const src = lines.slice(i, i + CH).map((l) => lineText(l).replace(/\n/g, ' ').trim());
      const got = await ask(src.join('\n'));
      if (got && got.length === src.length) { got.forEach((t, k) => { if (src[k]) out[i + k] = t; }); any = true; }
      else {
        for (let k = 0; k < src.length; k++) {
          if (!src[k]) continue;
          const one = await ask(src[k]);
          if (one && one.join(' ').trim()) { out[i + k] = one.join(' '); any = true; }
        }
      }
    }
    if (!any) return null;
    return out.map((t, i) => (alnum(t) === alnum(lineText(lines[i])) ? '' : t));
  }

  // --- on-device romanization: kana, hangul and cyrillic (no ICU in a WebView; Chinese characters stay as they are)
  const KANA = {
    a: 'a', i: 'i', u: 'u', e: 'e', o: 'o', ka: 'ka', ki: 'ki', ku: 'ku', ke: 'ke', ko: 'ko', sa: 'sa', si: 'shi', su: 'su', se: 'se', so: 'so',
    ta: 'ta', ti: 'chi', tu: 'tsu', te: 'te', to: 'to', na: 'na', ni: 'ni', nu: 'nu', ne: 'ne', no: 'no', ha: 'ha', hi: 'hi', hu: 'fu', he: 'he', ho: 'ho',
    ma: 'ma', mi: 'mi', mu: 'mu', me: 'me', mo: 'mo', ya: 'ya', yu: 'yu', yo: 'yo', ra: 'ra', ri: 'ri', ru: 'ru', re: 're', ro: 'ro', wa: 'wa', wo: 'o',
    ga: 'ga', gi: 'gi', gu: 'gu', ge: 'ge', go: 'go', za: 'za', zi: 'ji', zu: 'zu', ze: 'ze', zo: 'zo', da: 'da', di: 'ji', du: 'zu', de: 'de', do: 'do',
    ba: 'ba', bi: 'bi', bu: 'bu', be: 'be', bo: 'bo', pa: 'pa', pi: 'pi', pu: 'pu', pe: 'pe', po: 'po',
  };
  const H = 'あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをがぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽ';
  const HK = 'a i u e o ka ki ku ke ko sa si su se so ta ti tu te to na ni nu ne no ha hi hu he ho ma mi mu me mo ya yu yo ra ri ru re ro wa wo ga gi gu ge go za zi zu ze zo da di du de do ba bi bu be bo pa pi pu pe po'.split(' ');
  const KMAP = {}; [...H].forEach((c, i) => { KMAP[c] = KANA[HK[i]]; });
  const SMALL = { ゃ: 'ya', ゅ: 'yu', ょ: 'yo' };
  function romajiKana(text) {
    const t = [...text].map((c) => { const k = c.codePointAt(0); return k >= 0x30a1 && k <= 0x30f6 ? String.fromCodePoint(k - 0x60) : c; });
    let out = '', dbl = false;
    for (let i = 0; i < t.length; i++) {
      const c = t[i];
      if (c === 'っ') { dbl = true; continue; }
      if (c === 'ん') { out += 'n'; continue; }
      if (c === 'ー') { continue; }
      let syl = KMAP[c];
      if (syl === undefined) { out += c; dbl = false; continue; }
      if (t[i + 1] && SMALL[t[i + 1]]) {
        const y = SMALL[t[i + 1]], base = syl.replace(/i$/, '');
        syl = /^(sh|ch|j)/.test(syl) ? syl.replace(/i$/, '') + y.slice(1) : base + y; i++;
      }
      if (dbl) { out += syl[0] === 'c' ? 't' : syl[0]; dbl = false; }
      out += syl;
    }
    return out;
  }
  const HI = ['g', 'kk', 'n', 'd', 'tt', 'r', 'm', 'b', 'pp', 's', 'ss', '', 'j', 'jj', 'ch', 'k', 't', 'p', 'h'];
  const HM = ['a', 'ae', 'ya', 'yae', 'eo', 'e', 'yeo', 'ye', 'o', 'wa', 'wae', 'oe', 'yo', 'u', 'wo', 'we', 'wi', 'yu', 'eu', 'ui', 'i'];
  const HF = ['', 'k', 'k', 'k', 'n', 'n', 'n', 't', 'l', 'k', 'm', 'l', 'l', 'l', 'p', 'l', 'm', 'p', 'p', 't', 't', 'ng', 't', 't', 'k', 't', 'p', 't'];
  const romajiHangul = (text) => text.replace(/[가-힣]/g, (c) => { const n = c.charCodeAt(0) - 0xac00; return HI[Math.floor(n / 588)] + HM[Math.floor((n % 588) / 28)] + HF[n % 28]; });
  const CYR = { а: 'a', б: 'b', в: 'v', г: 'g', д: 'd', е: 'e', ё: 'yo', ж: 'zh', з: 'z', и: 'i', й: 'y', к: 'k', л: 'l', м: 'm', н: 'n', о: 'o', п: 'p', р: 'r', с: 's', т: 't', у: 'u', ф: 'f', х: 'kh', ц: 'ts', ч: 'ch', ш: 'sh', щ: 'shch', ъ: '', ы: 'y', ь: '', э: 'e', ю: 'yu', я: 'ya', і: 'i', ї: 'yi', є: 'ye', ґ: 'g' };
  const romajiCyr = (text) => text.replace(/[Ѐ-ӿ]/g, (c) => { const l = CYR[c.toLowerCase()]; return l === undefined ? c : (c === c.toLowerCase() ? l : l.charAt(0).toUpperCase() + l.slice(1)); });
  const needsRoman = (text) => /[぀-ヿ가-힣Ѐ-ӿ]/.test(text);
  function romanizeText(text) {
    if (!needsRoman(text)) return '';
    const r = romajiCyr(romajiHangul(romajiKana(text))).replace(/\s+/g, ' ').trim();
    return r && r !== text.trim() ? r : '';
  }

  // Fill the "extra" rows (translation / romanization) the mode asks for. Apple's own come with the lyrics.
  async function extras(res, r) {
    const mode = T.cfg.get('extra');
    const lines = res.lines;
    const wantTr = mode === 'translation' || mode === 'both', wantRm = mode === 'romanization' || mode === 'both';
    lines.forEach((l) => { if (!wantTr) l.tr = ''; if (!wantRm) l.rm = ''; });
    let changed = false;
    if (wantRm && !lines.some((l) => l.rm)) {
      lines.forEach((l) => { const x = romanizeText(lineText(l)); if (x) { l.rm = x; changed = true; } });
    }
    if (wantTr && !lines.some((l) => l.tr)) {
      const target = T.cfg.get('trlang').split('-')[0];
      let got = null;
      try { got = await musixmatch(lines, r, target); } catch (e) { got = null; }
      if (!got) { try { got = await google(lines, target); } catch (e) { got = null; } }
      if (got) { lines.forEach((l, i) => { if (got[i]) l.tr = got[i]; }); changed = true; }
    }
    return changed;
  }

  // ---------------------------------------------------------------- the public lyrics API
  const lyrCache = new Map();
  T.lyr = {
    delay: () => T.cfg.get('delay'),
    forget() { lyrCache.clear(); },
    // Resolves to { lines, source, synced, atmos } or null. Every source is isolated: errors and slow
    // answers just move on to the next. Unsynced text is only the last resort (a synced source later wins).
    load(np, onExtras) {
      const r = request(np);
      if (!r.title) return Promise.resolve(null);
      const key = [r.id, r.title, r.artist, r.album, T.cfg.get('explicit'), T.cfg.get('extra'), T.cfg.get('trlang')].join('\u0000');
      let p = lyrCache.get(key);
      if (!p) {
        p = (async () => {
          const wantTr = ['translation', 'both'].includes(T.cfg.get('extra')), wantRm = ['romanization', 'both'].includes(T.cfg.get('extra'));
          let plain = null;
          for (const [name, fn] of SOURCES) {
            let got = null;
            try { got = await withTimeout(name === 'Apple' ? fromApple(r, wantTr, wantRm) : fn(r), name === 'Apple' ? 18000 : 9000); } catch (e) { got = null; }
            if (!got || !got.lines.length) continue;
            if (got.synced) { plain = null; return got; }
            if (!plain) plain = got;
          }
          return plain;
        })();
        lyrCache.set(key, p);
        if (lyrCache.size > 12) lyrCache.delete(lyrCache.keys().next().value);
      }
      return p.then((res) => {
        if (res && !res.extrasDone) {
          res.extrasDone = true;
          extras(res, r).then((changed) => { if (changed && onExtras) onExtras(res); }).catch(() => {});
        } else if (res && res.extrasDone && onExtras) onExtras(res);
        return res;
      });
    },
    // Dolby Atmos, from the same search (the best-ranked edit), or from what the player already says.
    async atmos(np) {
      const r = request(np);
      if (r.traits.some((t) => t === 'atmos' || t === 'spatial')) return true;
      if (!r.title) return false;
      try { const c = await candidates(r); return !!(c[0] && c[0].atmos); } catch (e) { return false; }
    },
    parseLRC, romanizeText,
  };

  // ---------------------------------------------------------------- covers
  const EDITION = /deluxe|expanded|edition|version|remaster|anniversary|bonus|special|collector|explicit|clean|complete|extended|platinum|super/;
  const albumKey = (v) => {
    const f = fold(v).replace(/[(\[][^)\]]*[)\]]/g, (m) => (EDITION.test(m) ? '' : m)).replace(/-\s*(single|ep)\s*$/, '');
    return alnum(f);
  };
  const isSingle = (v) => /-\s*(single|ep)\s*$/.test(fold(v).trim());
  const baseTitle = (v) => alnum(String(v).replace(/[(\[]\s*(?:feat\.?|ft\.?|featuring|with)\b[^)\]]*[)\]]/gi, ''));
  const credits = (artist, title) => {
    const feat = [...String(title).matchAll(/[(\[]\s*(?:feat\.?|ft\.?|featuring|with)\s+([^)\]]*)[)\]]/gi)].map((m) => m[1]).join(',');
    return new Set((artist + ',' + feat).split(/\s*(?:,|&|\band\b|\bx\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\/)\s*/i).map(alnum).filter(Boolean));
  };
  const BAD = -1e9;
  function scoreSong(song, r) {
    const wt = baseTitle(r.title), ct = baseTitle(song.name);
    let score;
    if (!wt || !ct) return BAD;
    if (ct === wt) score = 100; else if (ct.includes(wt) || wt.includes(ct)) score = 40; else return BAD;
    const wtag = versionTag(r.title), ctag = versionTag(song.name);
    score += wtag === ctag ? (wtag ? 60 : 0) : wtag && ctag ? 0 : wtag ? -60 : -40;
    const wc = credits(r.artist, r.title), cc = credits(song.artist, song.name);
    if (!wc.size || ![...wc].some((x) => cc.has(x))) return BAD;
    const eq = wc.size === cc.size && [...wc].every((x) => cc.has(x));
    score += eq ? 70 : ([...wc].every((x) => cc.has(x)) || [...cc].every((x) => wc.has(x))) ? 25 : 5;
    if (r.durationMs > 0 && song.durationMs > 0) {
      const d = Math.abs(r.durationMs - song.durationMs);
      score += d <= 1000 ? 90 : d <= 2500 ? 55 : d <= 6000 ? 15 : d > 15000 ? -60 : 0;
    }
    if (r.album) {
      const wk = albumKey(r.album), ck = albumKey(song.album);
      score += alnum(song.album) === alnum(r.album) ? 170 : ck === wk && wk ? 140 : wk && (ck.includes(wk) || wk.includes(ck)) ? 40 : -25;
      if (isSingle(r.album) !== isSingle(song.album)) score -= 30;
    }
    return score;
  }
  const MIN_SCORE = 200;
  function bestSong(songs, r) {
    const sc = songs.map((s) => [s, scoreSong(s, r)]).filter((x) => x[1] !== BAD && x[1] >= MIN_SCORE);
    if (!sc.length) return null;
    const top = Math.max(...sc.map((x) => x[1]));
    return sc.filter((x) => x[1] >= top - 5).sort((a, b) => (b[0].width || 0) - (a[0].width || 0))[0][0];
  }
  function albumIds(songs, r) {
    const best = bestSong(songs, r);
    if (!best) return [];
    const key = albumKey(best.album), single = isSingle(best.album), bs = scoreSong(best, r);
    return [...new Set(songs.filter((s) => s.albumId && albumKey(s.album) === key && isSingle(s.album) === single && scoreSong(s, r) >= bs - 70)
      .sort((a, b) => scoreSong(b, r) - scoreSong(a, r)).map((s) => s.albumId))];
  }
  const STORES = ['us', 'mx', 'gb', 'jp'];
  const songsCache = new Map();
  function storeSongs(r) {
    const k = r.artist + '\u0000' + r.title;
    if (!songsCache.has(k)) {
      songsCache.set(k, storeSongsRaw(r));
      if (songsCache.size > 8) songsCache.delete(songsCache.keys().next().value);
    }
    return songsCache.get(k);
  }
  async function storeSongsRaw(r) {
    const term = (r.artist + ' ' + r.title).trim();
    const lists = await Promise.all(STORES.map(async (sf) => {
      try {
        const res = await T.mk().api.music('/v1/catalog/' + sf + '/search', { term, types: 'songs', limit: 25 });
        return ((res.data && res.data.results && res.data.results.songs && res.data.results.songs.data) || []).map((d) => {
          const a = d.attributes || {};
          return {
            name: a.name || '', artist: a.artistName || '', album: a.albumName || '', durationMs: a.durationInMillis || 0,
            template: a.artwork && a.artwork.url || '', width: a.artwork && a.artwork.width || 0, height: a.artwork && a.artwork.height || 0,
            albumId: (String(a.url || '').match(/\/album\/[^/?]+\/(\d+)/) || [])[1] || '',
          };
        }).filter((s) => s.template);
      } catch (e) { return []; }
    }));
    return lists.flat();
  }
  const edgeMax = () => (lowMem() ? 1536 : (navigator.deviceMemory || 4) >= 4 ? 3000 : 2048);   // covers are asked for at the master's size, within what is safe to decode
  const artCache = new Map();
  const motionCache = new Map();
  const reqKey = (r) => [r.title, r.artist, r.album, r.durationMs, T.cfg.get('explicit')].join('\u0000').toLowerCase();

  // ---- animated covers from an album page: the flavors' balanced objects hold the HLS url.
  const trustedMotion = (raw) => {
    const u = String(raw).replace(/\\u0026/g, '&').replace(/\\\//g, '/').replace(/&amp;/g, '&');
    try { const x = new URL(u); return x.protocol === 'https:' && /(^|\.)(itunes\.apple\.com|mzstatic\.com|apple\.com)$/i.test(x.hostname) ? u : null; } catch (e) { return null; }
  };
  function flavorObjects(html, flavor) {
    const out = [], needle = '"' + flavor + '"';
    let at = 0;
    while (at < html.length) {
      const i = html.indexOf(needle, at);
      if (i < 0) break;
      at = i + needle.length;
      const colon = html.indexOf(':', at);
      if (colon < 0 || colon > at + 96) continue;
      let st = colon + 1;
      while (st < html.length && /\s/.test(html[st])) st++;
      if (html[st] !== '{') continue;
      let depth = 0, str = false, esc = false, end = -1;
      for (let j = st; j < html.length && j < st + 60000; j++) {
        const ch = html[j];
        if (str) { if (esc) esc = false; else if (ch === '\\') esc = true; else if (ch === '"') str = false; continue; }
        if (ch === '"') str = true;
        else if (ch === '{') depth++;
        else if (ch === '}' && --depth === 0) { end = j; break; }
      }
      if (end > 0) out.push(html.slice(st, end + 1));
    }
    return out;
  }
  const MOTION_FLAVORS = ['motionDetailSquare', 'motionSquareVideo1x1', 'motionDetailTall', 'motionTallVideo3x4', 'motionWideVideo21x9',
    'motionMediumVideo16x9', 'motionArtistWide16x9', 'motionArtistSingular16x9'];
  function motionFromHtml(html) {
    if (!/"motion/.test(html) && /&quot;motion/.test(html)) html = html.replace(/&quot;/g, '"');
    const re = /"video"\s*:\s*(?:"([^"]+?\.m3u8[^"]*)"|\{[\s\S]{0,5000}?"url"\s*:\s*"([^"]+?\.m3u8[^"]*)")|"assetUrl"\s*:\s*"([^"]+?\.m3u8[^"]*)"/i;
    for (const f of MOTION_FLAVORS) {
      for (const o of flavorObjects(html, f)) {
        const m = re.exec(o);
        const u = m && trustedMotion(m[1] || m[2] || m[3] || '');
        if (u) return { video: u, flavor: f };
      }
    }
    const a = /data-testid="video-artwork"[\s\S]{0,3000}?<amp-ambient-video[^>]+src="([^"]+?\.m3u8[^"]*)"/i.exec(html);
    const u = a && trustedMotion(a[1]);
    return u ? { video: u, flavor: 'ambient' } : null;
  }

  T.art2 = {
    diag: [],
    motionFromHtml: (html) => motionFromHtml(html),
    forget() { artCache.clear(); motionCache.clear(); },
    edge: edgeMax,
    // Promise<string[]>: candidate URLs of the catalogue cover of the exact edition, sharpest first
    // (never above the master's size, never above what is decoded: 2048 px, 1536 px on small-memory TVs).
    still(np) {
      const r = request(np), k = reqKey(r);
      if (!artCache.has(k)) {
        artCache.set(k, (async () => {
          const best = r.title ? bestSong(await storeSongs(r), r) : null;
          if (!best) return [];
          const master = Math.min(best.width || 4000, best.height || best.width || 4000, 4000);
          const top = Math.min(master, edgeMax());
          return [...new Set([top, 2048, 1400, 1000].filter((x) => x <= Math.max(top, 600)))].map((n) => best.template.replace('{w}', n).replace('{h}', n).replace('{f}', 'jpg'));
        })().catch(() => []));
        if (artCache.size > 8) artCache.delete(artCache.keys().next().value);
      }
      return artCache.get(k);
    },
    // Promise<{video, still}|null>: only from the exact edition's albums (clean and explicit twins), never from another one.
    motion(np) {
      if (!T.cfg.get('anim')) return Promise.resolve(null);
      const r = request(np), k = reqKey(r);
      if (!motionCache.has(k)) {
        motionCache.set(k, (async () => {
          const log = (m) => T.art2.log(m);
          if (!r.title) return null;
          const ids = albumIds(await storeSongs(r), r);
          log('albums ' + (ids.join(',') || 'none') + ' for ' + r.title);
          const FL = ['motionSquareVideo1x1', 'motionDetailSquare', 'motionTallVideo3x4', 'motionDetailTall', 'motionWideVideo21x9', 'motionMediumVideo16x9'];
          for (const id of ids.slice(0, 2)) {
            // 1) the catalogue API's editorialVideo
            let answered = false;
            for (const sf of [...new Set([T.sf(), 'us'])]) {
              try {
                const res = await T.mk().api.music('/v1/catalog/' + sf + '/albums/' + id, { extend: 'editorialVideo' });
                const ev = res.data && res.data.data && res.data.data[0] && res.data.data[0].attributes && res.data.data[0].attributes.editorialVideo;
                answered = true;
                if (!ev) { log('api ' + sf + '/' + id + ': no editorialVideo'); continue; }
                for (const f of FL) {
                  const v = ev[f] && (ev[f].video || (ev[f].url));
                  if (v && /\.m3u8/.test(v)) { log('api ' + f); return { video: v, flavor: f, id }; }
                }
                log('api ' + sf + '/' + id + ': flavors ' + Object.keys(ev).join(','));
              } catch (e) { log('api ' + sf + '/' + id + ' ' + String(e && (e.errorCode || e.message || e)).slice(0, 40)); }
            }
            // 2) the album's web page, which carries the same flavors in its serialized data — only when the API
            // could not answer at all (a page is megabytes; fetched one after another they held everything up)
            if (answered) continue;
            const pages = await Promise.all([...new Set([T.sf(), 'us'])].map((sf) => net('https://music.apple.com/' + sf + '/album/' + id, 8000)));
            for (const html of pages) {
              if (!html) continue;
              const m = motionFromHtml(html);
              log('page ' + id + ': ' + html.length + ' B, ' + (m ? m.flavor : 'no motion'));
              if (m) return { video: m.video, flavor: m.flavor, id };
            }
          }
          return null;
        })().catch((e) => { T.art2.log('motion failed ' + (e && e.message)); return null; }));
        if (motionCache.size > 8) motionCache.delete(motionCache.keys().next().value);
      }
      return motionCache.get(k);
    },
    log(m) { this.diag.push(new Date().toISOString().slice(11, 19) + ' ' + m); if (this.diag.length > 40) this.diag.shift(); },
    // hls.js comes with the app (assets/web/hls.min.js); the Java side evaluates it on first use. The WebView
    // often cannot play HLS by itself, and Apple's animated covers are HLS.
    hls() {
      if (window.Hls && window.Hls.isSupported && window.Hls.isSupported()) return Promise.resolve(window.Hls);
      if (this._hls) return this._hls;
      const t0 = performance.now();
      T.tl && T.tl('hls.js: carga');
      this._hls = new Promise((res) => {
        try { window.AmtvNative && window.AmtvNative.loadHls && window.AmtvNative.loadHls(); } catch (e) { /* none */ }
        let n = 0;
        const t = setInterval(() => {
          if (window.Hls && window.Hls.isSupported && window.Hls.isSupported()) { clearInterval(t); T.tl && T.tl('hls.js: lista en ' + Math.round(performance.now() - t0) + ' ms'); res(window.Hls); }
          else if (++n > 40) { clearInterval(t); T.tl && T.tl('hls.js: no cargó'); res(null); }
        }, 100);
      });
      return this._hls;
    },
    // The whole clip, downloaded once into one file in memory and looped from there by the browser: no streaming
    // engine running, nothing cut halfway, nothing fetched again. Apple's animated covers are fMP4 HLS (an init part
    // plus fragments, often byte ranges of one file); put back together they are an ordinary MP4. The picture size
    // is the smallest that covers the box it is shown in ([need] device pixels), H.264 only. Null when the clip
    // can't be taken this way (TS segments, HEVC only, encrypted, too big): then the streaming path plays it.
    // Settings → Animation quality: per place, Automatic (the defaults below) or a forced height in p.
    // Automatic: that height if Apple has it, else the nearest below it (never heavier), else the smallest there is.
    // Forced: that height, else the nearest one there is; never stepped down.
    QUALITY: { thumb: ['motionQThumb', 720], album: ['motionQAlbum', 960], player: ['motionQPlayer', 1080], artist: ['motionQArtist', 1080] },
    quality(place) {
      const q = this.QUALITY[place] || this.QUALITY.player;
      const v = T.cfg ? T.cfg.get(q[0]) : 'auto';
      return v && v !== 'auto' ? { p: +v, forced: true, place } : { p: q[1], forced: false, place };
    },
    clip(src, want, maxSize) {
      want = want && want.p ? want : this.quality('player');
      const need = want.p;
      const cap = maxSize || Infinity;                      // lowered for one clip only, when it proved too heavy
      const key = src + '#' + need + (want.forced ? 'f' : 'a') + '#' + cap;
      this._clips = this._clips || new Map();
      this._sizeOf = this._sizeOf || new Map();
      const sizeOf = this._sizeOf;
      let chosen = 0;
      const t0 = performance.now();
      const cache = this._clips;
      if (cache.has(key)) { const e = cache.get(key); cache.delete(key); cache.set(key, e); return e.p; }
      const log = (m) => this.log('clip ' + m);
      // The app downloads the clip into a file on disk (native, see MotionClips) and the page just plays it from
      // there: tens of megabytes no longer pass through the page, and a cover seen before starts without the network.
      // Without the app's side (an older build, or its core did not load) the page does it itself, as before.
      const nat = window.AmtvNative;
      const viaApp = () => new Promise((done) => {
        const wait = this._nwait = this._nwait || new Map();
        const id = this._nid = (this._nid || 0) + 1;
        wait.set(id, done);
        if (!window.__amtvClip) window.__amtvClip = (i, r) => { const w = wait.get(i); if (w) { wait.delete(i); w(r); } };
        try { nat.clip(id, src, need, !!want.forced, isFinite(cap) ? Math.floor(cap) : 0); } catch (e) { wait.delete(id); done(null); }
      }).then((r) => {
        if (!r) { log('app: no answer → page'); return viaPage(); }
        if (!r.url) { log('app: ' + r.error); return null; }
        chosen = r.size || 0;
        if (r.sizes) T.tl && T.tl.first('q-' + src + need + cap, 'portada (' + want.place + '): ' + (want.forced ? 'forzada ' : 'automática ') + need + 'p → usa ' + chosen + 'p (hay ' + String(r.sizes).split(',').join(', ') + ')');
        log((chosen || '?') + 'p ' + (+r.mb).toFixed(1) + ' MB ' + (r.cached ? 'from disk' : 'in ' + r.parts + ' parts'));
        T.tl && T.tl('portada: ' + (chosen || '?') + 'p, ' + (+r.mb).toFixed(1) + ' MB ' + (r.cached ? 'desde el disco en ' + r.ms + ' ms' : 'descargados por la app en ' + ((performance.now() - t0) / 1000).toFixed(1) + ' s'));
        sizeOf.set(r.url, chosen);
        return r.url;
      });
      const viaPage = async () => {
        const text = async (u) => { const r = await fetch(u); if (!r.ok) throw new Error('http ' + r.status); return r.text(); };
        const abs = (u, base) => new URL(u, base).href;
        let url = src, pl = await text(src);
        if (/#EXT-X-STREAM-INF/.test(pl)) {
          const lines = pl.split(/\r?\n/), vars = [];
          for (let i = 0; i < lines.length; i++) {
            if (!lines[i].startsWith('#EXT-X-STREAM-INF')) continue;
            const a = lines[i], res = /RESOLUTION=(\d+)x(\d+)/.exec(a), codecs = (/CODECS="([^"]+)"/.exec(a) || [])[1] || '';
            const bw = +((/(?:^|[:,])BANDWIDTH=(\d+)/.exec(a) || [])[1] || 0);
            let j = i + 1;
            while (j < lines.length && (!lines[j].trim() || lines[j].startsWith('#'))) j++;
            if (j < lines.length) vars.push({ w: +(res ? res[1] : 0), h: +(res ? res[2] : 0), codecs, bw, uri: abs(lines[j].trim(), src) });
          }
          const avc = vars.filter((v) => !v.codecs || /avc1|avc3/i.test(v.codecs));
          if (!avc.length) { log('no H.264 rung'); return null; }
          // The height in p: the shorter side (1080 for 1080×1080 and for 1920×1080).
          const size = (v) => (v.w && v.h ? Math.min(v.w, v.h) : v.h || v.w);
          avc.sort((a, b) => size(a) - size(b) || b.bw - a.bw);
          const fits = avc.filter((x) => size(x) <= cap);
          const pool = fits.length ? fits : [avc[0]];
          let v = pool.find((x) => size(x) === need);
          if (!v && want.forced) v = pool.slice().sort((a, b) => Math.abs(size(a) - need) - Math.abs(size(b) - need) || size(a) - size(b))[0];
          if (!v) v = pool.filter((x) => size(x) < need).pop() || pool[0];
          chosen = size(v);
          T.tl && T.tl.first('q-' + src + need + cap, 'portada (' + want.place + '): ' + (want.forced ? 'forzada ' : 'automática ') + need + 'p → usa ' + chosen + 'p (hay ' + [...new Set(avc.map(size))].join(', ') + ')');
          url = v.uri;
          log(v.w + 'x' + v.h + ' for ' + need + ' px');
          pl = await text(url);
        }
        if (/#EXT-X-KEY:(?![^\n]*METHOD=NONE)/.test(pl)) { log('encrypted'); return null; }
        const map = /#EXT-X-MAP:([^\n]+)/.exec(pl);
        if (!map) { log('no init part (TS)'); return null; }
        const attr = (s, k) => (new RegExp(k + '="([^"]+)"').exec(s) || [])[1];
        const parts = [];
        const range = (br, last) => {
          if (!br) return null;
          const [len, off] = br.split('@');
          const start = off != null ? +off : last;
          return [start, start + +len - 1];
        };
        parts.push({ u: abs(attr(map[1], 'URI'), url), r: range(attr(map[1], 'BYTERANGE'), 0) });
        const lastEnd = {};
        let br = null;
        for (const line of pl.split(/\r?\n/)) {
          if (line.startsWith('#EXT-X-BYTERANGE:')) { br = line.slice(17).trim(); continue; }
          if (!line.trim() || line.startsWith('#')) continue;
          const u = abs(line.trim(), url);
          const r = range(br, lastEnd[u] || 0);
          if (r) lastEnd[u] = r[1] + 1;
          parts.push({ u, r });
          br = null;
        }
        // Byte ranges of one file that run on without a gap are fetched as one request.
        const reqs = [];
        for (const q of parts) {
          const prev = reqs[reqs.length - 1];
          if (prev && prev.u === q.u && prev.r && q.r && q.r[0] === prev.r[1] + 1) prev.r = [prev.r[0], q.r[1]];
          else reqs.push({ u: q.u, r: q.r ? q.r.slice() : null });
        }
        const bufs = [];
        let total = 0;
        for (const q of reqs) {
          const r = await fetch(q.u, q.r ? { headers: { Range: 'bytes=' + q.r[0] + '-' + q.r[1] } } : undefined);
          if (!r.ok) throw new Error('http ' + r.status);
          const b = await r.arrayBuffer();
          total += b.byteLength;
          if (total > 90e6) { log('too big'); return null; }
          bufs.push(b);
        }
        log((total / 1e6).toFixed(1) + ' MB in ' + reqs.length + ' parts');
        T.tl && T.tl('portada: ' + (chosen || '?') + 'p, ' + (total / 1e6).toFixed(1) + ' MB descargados en ' + ((performance.now() - t0) / 1000).toFixed(1) + ' s');
        const u = URL.createObjectURL(new Blob(bufs, { type: 'video/mp4' }));
        sizeOf.set(u, chosen);
        return u;
      };
      const p = (nat && nat.clip ? viaApp() : viaPage()).catch((e) => { log('failed ' + (e && e.message)); cache.delete(key); return null; });
      cache.set(key, { p });
      // A few clips are kept; the oldest is let go a minute later (a page may still be showing it).
      while (cache.size > 6) {
        const [k, e] = cache.entries().next().value;
        cache.delete(k);
        e.p.then((u) => { if (u && u.startsWith('blob:')) setTimeout(() => URL.revokeObjectURL(u), 60000); });
      }
      return p;
    },
    // A looping, muted video element for [src]. Played with hls.js (MediaSource) when the WebView cannot play HLS
    // itself; if it cannot play at all, or drops frames (the guard), [fail] is called once and the still stays.
    // page.js lets the motion host through while this runs.
    video(src, fail, place) {
      const want = T.art2.quality(place || 'player'), need = want;
      const v = document.createElement('video');
      v.muted = true; v.loop = true; v.playsInline = true; v.autoplay = false; v.preload = 'auto'; v.disablePictureInPicture = true;
      v.setAttribute('muted', ''); v.setAttribute('playsinline', '');
      const log = (m) => { T.art2.diag.push(new Date().toISOString().slice(11, 19) + ' ' + m); if (T.art2.diag.length > 30) T.art2.diag.shift(); };
      const native = (on) => { try { window.AmtvNative && window.AmtvNative.motion && window.AmtvNative.motion(on); } catch (e) { /* ignore */ } };
      let dead = false, engine = null, guard = 0, triedHls = false, blobUrl = null, lowering = false, lowered = false, playingAt = 0;
      // This TV can't keep up with the picture: one rung down at once (not minutes of stalls), kept for the session.
      const lower = (dd, tt) => {
        lowering = true;
        lowered = true;
        const curSize = (T.art2._sizeOf && T.art2._sizeOf.get(blobUrl)) || 0;
        const floor = want.place === 'thumb' ? want.p : 720;
        if (want.forced || !curSize || curSize <= floor) { T.tl && T.tl('portada: pierde cuadros a ' + curSize + 'p, se queda así'); return; }
        T.tl && T.tl('portada: pierde ' + dd + '/' + tt + ' cuadros sostenidos a ' + curSize + ' px → un escalón menos (solo este clip)');
        T.art2.clip(src, need, curSize - 1).then((u) => {
          if (dead) return;
          const newSize = u && T.art2._sizeOf.get(u);
          if (!u || u === blobUrl || (newSize && newSize < floor)) { T.tl && T.tl('portada: sin escalón ≥ ' + floor + 'p, se queda en ' + curSize + 'p'); return; }
          const at = v.currentTime || 0;
          blobUrl = u;
          v.src = u;
          try { v.currentTime = at; } catch (e) { /* ignore */ }
          const pr = v.play(); if (pr && pr.catch) pr.catch(() => {});
          lowering = false;
        });
      };
      let counted = true;
      const stop = () => {
        clearInterval(guard); try { engine && engine.destroy(); } catch (e) { /* ignore */ } engine = null;
        try { v.style.visibility = 'hidden'; v.style.opacity = '0'; } catch (e) { /* ignore */ }
        try { v.pause(); if (!blobUrl) { v.removeAttribute('src'); v.load(); } } catch (e) { /* ignore */ }
        if (counted) { counted = false; T.art2.live = Math.max(0, (T.art2.live || 1) - 1); }
        if (!T.art2.live) { window.__amtvMotion = false; native(false); }
      };
      const kill = (why) => { if (dead) return; dead = true; log('stop: ' + why); stop(); fail && fail(why); };
      v._stop = () => { if (!dead) { dead = true; stop(); } };
      T.art2.live = (T.art2.live || 0) + 1;
      window.__amtvMotion = true;
      native(true);
      const useHls = () => {
        if (triedHls || dead) return kill('no HLS playback');
        triedHls = true;
        T.art2.hls().then((Hls) => {
          if (dead) return;
          if (!Hls) return kill('hls.js unavailable');
          log('hls.js');
          // Download once, loop from memory: the whole clip is buffered (and never trimmed), one quality is chosen and
          // kept (no switching, so nothing is fetched twice), and playback only starts when enough is in hand that the
          // line cannot run dry — after that the loop never touches the network again.
          engine = new Hls({ maxBufferLength: 120, maxMaxBufferLength: 180, maxBufferSize: 220 * 1000 * 1000, backBufferLength: Infinity,
            capLevelToPlayerSize: false, startFragPrefetch: true, enableWorker: true, startLevel: -1,
            nudgeMaxRetry: 8, nudgeOffset: 0.2, maxBufferHole: 0.6, highBufferWatchdogPeriod: 2, manifestLoadingMaxRetry: 3,
            levelLoadingMaxRetry: 3, fragLoadingMaxRetry: 6, fragLoadingRetryDelay: 600 });
          let started = false;
          const bufEnd = () => { try { const b = v.buffered; return b.length ? b.end(b.length - 1) : 0; } catch (e) { return 0; } };
          const go = (why) => {
            if (started || dead) return;
            started = true;
            log('start (' + why + ') buffered ' + bufEnd().toFixed(1) + 's of ' + (isFinite(v.duration) ? v.duration.toFixed(1) : '?') + 's');
            const p = v.play(); if (p && p.catch) p.catch(() => {});
          };
          const check = () => {
            const d = isFinite(v.duration) ? v.duration : 0, be = bufEnd();
            if (d && be >= d - 0.35) go('whole clip');
            else if (be >= 24) go('24 s');
          };
          engine.on(Hls.Events.FRAG_BUFFERED, check);
          setTimeout(() => { if (!started && !dead) { if (bufEnd() >= 3) go('timeout'); else setTimeout(() => go('late'), 15000); } }, 20000);
          let recovered = 0, stalls = 0, stallAt = [];
          engine.on(Hls.Events.ERROR, (ev, d) => {
            log('hls ' + (d && d.details));
            if (!d) return;
            if (d.details === 'bufferStalledError' && !d.fatal) {                 // let it refill, then carry on from where it is
              const now = performance.now();
              stallAt = stallAt.filter((t) => now - t < 25000);
              stallAt.push(now);
              if (stallAt.length >= 4 && engine._order && engine._ceil > 0) {          // a burst: one rung down
                engine._ceil--; T.art2.ceil = engine._ceil; stallAt = [];
                engine.currentLevel = engine._order[engine._ceil];
                log('stalls: cap ' + (engine._lv[engine._order[engine._ceil]].height || '?') + 'p');
                T.tl && T.tl('portada (streaming): se traba → ' + (engine._lv[engine._order[engine._ceil]].height || '?') + 'p');
              }
              if (++stalls % 2 === 0) { try { v.currentTime = v.currentTime + 0.05; } catch (e) { /* ignore */ } }
              if (started) { const p = v.play(); if (p && p.catch) p.catch(() => {}); }
              return;
            }
            if (d.fatal) {
              if (d.type === Hls.ErrorTypes.MEDIA_ERROR && recovered++ < 2) { try { engine.recoverMediaError(); return; } catch (e) { /* fall through */ } }
              if (d.type === Hls.ErrorTypes.NETWORK_ERROR && d.details !== 'manifestLoadError' && recovered++ < 2) { try { engine.startLoad(); return; } catch (e) { /* fall through */ } }
              kill('hls ' + d.details);
            }
          });
          // Full quality first. Only if the decoder or the line cannot keep up (a burst of stalls) is the ceiling
          // lowered one rung at a time — and it is remembered for this session so the next cover starts there.
          engine.on(Hls.Events.MANIFEST_PARSED, (e2, data) => {
            try {
              const lv = (data && data.levels) || engine.levels || [];
              // Candidates, smallest picture first. Nothing is gained from a picture bigger than the pane it is shown in
              // (a 2160 px clip on a 1080 px screen only makes the decoder drop frames), so the start is the smallest rung
              // that still covers the pane in real device pixels; at that size the H.264 rung is preferred (hardware
              // decoders everywhere), the richest one of them.
              const dpr = window.devicePixelRatio || 1;
              const need = Math.round(Math.max((window.innerWidth || 1280) * 0.62, window.innerHeight || 720) * dpr);
              const codecOf = (l) => (/avc1|avc3/i.test(l.videoCodec || l.codecSet || '') ? 0 : 1);
              const order = lv.map((l, i) => i).sort((p, q) => (lv[p].height || 0) - (lv[q].height || 0) || codecOf(lv[q]) - codecOf(lv[p]) || (lv[p].bitrate || 0) - (lv[q].bitrate || 0));
              // one rung per height: AVC first, then the highest bitrate
              const seen = {}, pick = [];
              order.slice().sort((p, q) => (lv[p].height || 0) - (lv[q].height || 0) || codecOf(lv[p]) - codecOf(lv[q]) || (lv[q].bitrate || 0) - (lv[p].bitrate || 0))
                .forEach((i) => { const hh = lv[i].height || 0; if (!seen[hh]) { seen[hh] = 1; pick.push(i); } });
              order.length = 0; pick.forEach((i) => order.push(i));
              let fit = order.findIndex((i) => (lv[i].height || 0) >= need);
              if (fit < 0) fit = order.length - 1;
              const ceil = Math.min(T.art2.ceil == null ? fit : Math.min(T.art2.ceil, fit), order.length - 1);
              engine.currentLevel = order[ceil];                      // one fixed quality for the whole loop
              log('level ' + (lv[order[ceil]].width || '?') + 'x' + (lv[order[ceil]].height || '?') + ' ' + (lv[order[ceil]].videoCodec || '') + ' (pane needs ' + need + ' px)');
              engine._order = order; engine._ceil = ceil; engine._lv = lv;
            } catch (e) { /* adaptive keeps its own choice */ }
          });
          engine.loadSource(src);
          engine.attachMedia(v);
        });
      };
      v.addEventListener('error', () => { log('error ' + (v.error && v.error.code)); if (!engine && !blobUrl) { try { v.removeAttribute('src'); v.load(); } catch (e) { /* ignore */ } useHls(); } });
      v.addEventListener('stalled', () => log('stalled'));
      const born = performance.now();
      v.addEventListener('playing', () => {
        if (!playingAt) playingAt = performance.now();
        log('playing ' + v.videoWidth + 'x' + v.videoHeight);
        T.tl && T.tl.first('mot-' + src, 'portada: primer cuadro ' + v.videoWidth + 'x' + v.videoHeight + ' tras ' + ((performance.now() - born) / 1000).toFixed(1) + ' s' + (blobUrl ? '' : ' (streaming)'));
      });
      let lastDropped = 0, lastTotal = 0, bad = 0;
      guard = setInterval(() => {
        if (dead || !v.getVideoPlaybackQuality) return;
        const qy = v.getVideoPlaybackQuality(), dd = qy.droppedVideoFrames - lastDropped, tt = qy.totalVideoFrames - lastTotal;
        lastDropped = qy.droppedVideoFrames; lastTotal = qy.totalVideoFrames;
        if (blobUrl) {
          if (!playingAt || performance.now() - playingAt < 8000) { bad = 0; return; }     // starting up: drops are normal
          if (tt > 20 && dd / tt > 0.4) { bad++; log('dropped ' + dd + '/' + tt); } else bad = 0;
          if (bad >= 3 && !lowering && !lowered) lower(dd, tt);
          return;
        }
        if (tt > 20 && dd / tt > 0.3) { bad++; log('dropped ' + dd + '/' + tt); } else bad = 0;
        if (bad >= 2) kill('too many dropped frames');
      }, 3000);
      // hls.js (MediaSource) whenever it loads: the WebView's own HLS goes through a platform player that loops
      // badly and can paint the whole screen black at the end of the clip.
      T.art2.clip(src, need).then((u) => {
        if (dead) return;
        if (u) {
          blobUrl = u;
          log('whole clip in memory');
          v.addEventListener('error', () => { if (!dead) kill('clip error ' + (v.error && v.error.code)); }, { once: true });
          v.src = u;
          const pr = v.play(); if (pr && pr.catch) pr.catch(() => {});
          return;
        }
        return T.art2.hls();
      }).then((Hls) => {
        if (dead || blobUrl) return;
        if (Hls) return useHls();
        if (v.canPlayType('application/vnd.apple.mpegurl') || v.canPlayType('application/x-mpegURL')) {
          v.src = src;
          const pr = v.play(); if (pr && pr.catch) pr.catch(() => {});
        } else kill('no HLS playback');
      });
      return v;
    },
  };

  // ---- Animated thumbnails in the interface (Settings → Animated thumbnails): an album's or playlist's motion
  // cover on a focused tile and on its page, an artist's motion portrait in the artist header.
  const SQUARE = ['motionSquareVideo1x1', 'motionDetailSquare', 'motionTallVideo3x4', 'motionDetailTall'];
  const WIDE = ['motionArtistWide16x9', 'motionArtistFullscreen16x9', 'motionArtistSingular16x9', 'motionWideVideo21x9', 'motionMediumVideo16x9', 'motionArtistSquare1x1'];
  const pickMotion = (ev, list) => {
    if (!ev) return null;
    for (const f of list) { const v = ev[f] && (ev[f].video || ev[f].url); if (v && /\.m3u8/.test(v)) return v; }
    for (const f of Object.keys(ev)) { const v = ev[f] && (ev[f].video || ev[f].url); if (v && /\.m3u8/.test(v)) return v; }
    return null;
  };
  T.motionUi = {
    on: () => !!(T.cfg && T.cfg.get('motionUi')),
    // Promise<url|null> for a resource; 'wide' for artist headers, else square.
    async find(x, shape) {
      if (!this.on() || !x || !x.id) return null;
      const t = String(x.type || ''), a = x.attributes || {};
      const list = shape === 'wide' ? WIDE : SQUARE;
      const have = pickMotion(a.editorialVideo, list);
      if (have) return have;
      if (a.editorialVideo) T.art2.log(t + ' ' + x.id + ' motion keys: ' + Object.keys(a.editorialVideo).join(','));
      const kind = /artists/.test(t) ? 'artists' : /albums/.test(t) ? 'albums' : /playlists/.test(t) ? 'playlists' : '';
      if (!kind || /^(l|p|r|i)\./.test(x.id) && kind !== 'playlists') return null;   // library items: no motion
      if (kind === 'playlists' && !/^pl\./.test(x.id)) return null;
      try {
        const r = await T.api('/v1/catalog/{sf}/' + kind + '/' + x.id, { extend: 'editorialVideo' }, 30 * 60e3);
        const ev = r && r.data && r.data[0] && r.data[0].attributes && r.data[0].attributes.editorialVideo;
        T.art2.log(kind + ' ' + x.id + ' motion: ' + (ev ? Object.keys(ev).join(',') : 'none'));
        return pickMotion(ev, list);
      } catch (e) { return null; }
    },
    // Plays [url] muted and looping over [box] (which keeps its still underneath), fading in once it moves.
    // Returns stop().
    play(box, url, place) {
      if (!box || !url) return () => {};
      let v = null, stopped = false, tries = 0, again = 0;
      const drop = (el) => { el.style.transition = 'none'; el.classList.remove('on'); el.remove(); };
      let waited = 0;
      const start = () => {
        if (stopped) return;
        if (!box.isConnected) {                              // the page is still being put on screen
          if (waited++ < 100) again = setTimeout(start, 100);
          return;
        }
        const el = T.art2.video(url, () => { drop(el); if (!stopped && tries++ < 2) again = setTimeout(start, 1500); }, place);
        v = el;
        el.className = 'mot';
        el.loop = true;
        el.addEventListener('playing', () => el.classList.add('on'));
        el.addEventListener('ended', () => { try { el.currentTime = 0; const p = el.play(); if (p && p.catch) p.catch(() => {}); } catch (e) { /* ignore */ } });
        box.append(el);
      };
      start();
      return () => { stopped = true; clearTimeout(again); if (v) { try { v._stop && v._stop(); } catch (e) { /* ignore */ } drop(v); } };
    },
  };

  // The Dolby Atmos wordmark (viewBox 265x36), tinted by the text colour of the element it sits in.
  T.atmosLogo = () => {
    const d = document.createElement('span');
    d.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 265 36" preserveAspectRatio="xMinYMid meet"><g transform="scale(1.42381)" fill="currentColor"><path d="m 118.1755,1.7341228 4.75125,11.5243862 h -9.58892 z m -5.43459,13.0036232 h 10.78477 l 2.27513,5.4366 h 1.79277 l -8.5639,-20.14657196 h -1.62193 L 108.671,20.174346 h 1.79277 z"/><path d="M 135.22492,6.2220812 H 131.4404 V 0.01169537 h -1.56566 V 6.2220812 h -2.7595 v 1.3084017 h 2.78764 v 9.2271461 c 0,2.590675 1.62194,3.416717 3.24387,3.416717 0.79791,0 1.48125,-0.142698 2.10631,-0.371819 l -0.0844,-1.33654 c -0.48437,0.227112 -1.0813,0.36981 -1.62194,0.36981 -1.25213,0 -2.10631,-0.540645 -2.10631,-2.447977 V 7.5304829 h 3.78452 z"/><path d="m 138.08692,20.194444 h 1.56566 v -7.114811 c 0,-3.6980934 2.07616,-5.5772878 4.18247,-5.5772878 2.73136,0 3.38657,2.0781679 3.38657,4.5241358 v 8.167963 h 1.56365 v -7.285646 c 0,-2.9303378 1.36668,-5.4064528 4.12619,-5.4064528 2.67508,0 3.61368,2.1907186 3.61368,4.8095318 v 7.882567 h 1.53752 v -8.45135 c 0,-3.1313207 -1.50738,-5.5210128 -4.92208,-5.5210128 -2.19072,0 -3.89908,1.1375658 -4.75326,3.1594584 h -0.0563 c -0.73962,-2.2208661 -2.247,-3.1594584 -4.24075,-3.1594584 -1.87719,0 -3.6981,1.1677133 -4.46585,2.9886226 h -0.0583 c 0,-0.7114811 -0.0563,-2.2490038 -0.11255,-2.9886226 h -1.48125 c 0.0864,0.8823169 0.11456,2.6469508 0.11456,3.3865696 z"/><path d="m 172.84298,13.194194 c 0,3.157449 -2.07616,5.605426 -5.40646,5.605426 -3.30014,0 -5.37831,-2.447977 -5.37831,-5.605426 0,-3.159458 2.07817,-5.6355735 5.37831,-5.6355735 3.3303,0 5.40646,2.4761155 5.40646,5.6355735 m 1.59379,0 c 0,-4.0417754 -2.87406,-6.9721128 -7.00025,-6.9721128 -4.09805,0 -6.9701,2.9303374 -6.9701,6.9721128 0,4.011628 2.87205,7.00025 6.9701,7.00025 4.12619,0 7.00025,-2.988622 7.00025,-7.00025"/><path d="M 185.57125,8.4851538 C 184.71707,7.034054 183.03886,6.23615 181.10339,6.23615 c -2.30528,0 -4.52413,1.1395757 -4.52413,3.7001037 0,4.9220823 7.70972,2.7313643 7.70972,6.3450443 0,1.849047 -1.62194,2.588666 -3.27201,2.588666 -1.62194,0 -3.0449,-0.852169 -3.81266,-2.04802 l -1.22398,0.882317 c 1.13957,1.678211 3.04489,2.476115 5.03664,2.476115 2.41984,0 4.80953,-1.195851 4.80953,-4.013638 0,-2.162581 -1.62193,-3.185586 -4.43972,-3.812654 -2.19072,-0.482361 -3.32829,-0.994868 -3.32829,-2.5323908 0,-1.6500734 1.5938,-2.3052792 2.98863,-2.3052792 1.47923,0 2.67308,0.7114811 3.32828,1.8229191 z"/><path d="M -0.00120318,20.198464 H 2.9753604 c 5.5571899,0 10.0873546,-4.530165 10.0873546,-10.087355 0,-5.5571897 -4.5301647,-10.08936446 -10.0873546,-10.08936446 h -2.97656358 z"/><path d="m 28.697211,0.02174454 h -2.976564 c -5.55719,0 -10.087355,4.53217476 -10.087355,10.08936446 0,5.55719 4.530165,10.087355 10.087355,10.087355 h 2.976564 z"/><path d="m 49.12315,10.111109 c 0,-3.8729491 -3.157449,-7.0303977 -7.030398,-7.0303977 h -4.22668 V 17.139497 h 4.22668 c 3.872949,0 7.030398,-3.157448 7.030398,-7.028388 m 3.058966,0 c 0,5.56121 -4.526145,10.087355 -10.087354,10.087355 H 34.807105 V 0.02174454 h 7.287657 c 5.561209,0 10.087354,4.52614526 10.087354,10.08936446"/><path d="m 64.93853,13.200223 c 0,-2.311308 -1.901302,-4.2146206 -4.214621,-4.2146206 -2.313318,0 -4.214621,1.8771846 -4.214621,4.2146206 0,2.313319 1.875175,4.216631 4.214621,4.216631 2.313319,0 4.214621,-1.877184 4.214621,-4.216631 m 2.795679,0.006 c 0,3.854861 -3.135341,6.990201 -6.990201,6.990201 -3.854861,0 -6.990202,-3.13534 -6.990202,-6.990201 0,-3.8548609 3.135341,-6.9902013 6.990202,-6.9902013 3.85486,0 6.990201,3.1353404 6.990201,6.9902013"/><path d="m 69.693797,20.196454 h 3.058966 V 0 h -3.058966 z"/><path d="m 86.598507,13.202233 c 0,-2.313318 -1.901303,-4.2146208 -4.214621,-4.2146208 -1.853067,0 -3.436816,1.2038908 -3.997559,2.8841108 -0.138679,0.418046 -0.217062,0.864229 -0.217062,1.33051 0,0.464272 0.07838,0.908445 0.217062,1.32649 0.556724,1.670172 2.128414,2.888131 3.997559,2.888131 2.313318,0 4.214621,-1.877184 4.214621,-4.214621 m 2.77558,0 c 0,3.854861 -3.13534,6.990202 -6.990201,6.990202 -1.485267,0 -2.864013,-0.466282 -3.997559,-1.260166 v 1.264185 H 75.321331 V 0 h 3.064996 V 7.4721977 c 1.133546,-0.7938843 2.512292,-1.2601657 3.997559,-1.2601657 3.854861,0 6.990201,3.1353404 6.990201,6.990201"/><path d="m 100.57288,6.2341402 -3.98349,8.9578288 -3.9855,-8.9578288 h -3.340344 l 5.653662,12.7101878 c 0,0 -1.382765,3.115242 -1.384775,3.121271 -0.3678,0.822022 -1.33453,1.193842 -2.154542,0.828052 l -0.438143,-0.194954 -1.234038,2.769551 v 0 0 l 0.004,0.004 1.059183,0.472311 c 1.989735,0.886337 4.335211,-0.01608 5.223557,-2.009833 0.008,-0.01608 7.24143,-16.1811706 7.92075,-17.7006048 z"/></g></svg>';
    return d.firstChild;
  };
})();
