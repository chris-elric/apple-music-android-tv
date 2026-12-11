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

  const AMB_W = 576, AMB_H = 324;                             // the soft cover the field is made of, stretched by the GPU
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
.np .amb .bloom { opacity: 0; }
.np .shade { position: absolute; inset: 0; z-index: 1; background:
  linear-gradient(180deg, rgba(0,0,0,.16), transparent 22%, transparent 78%, rgba(0,0,0,.2)); }
.np .pane { position: absolute; left: 0; top: 0; width: 62%; height: 100%; z-index: 2; opacity: 0; transition: opacity .9s ease; }
.np .pane.on { opacity: 1; }
.np .pane.top { z-index: 3; }
.np .vid { position: absolute; left: 0; top: 0; width: 62%; height: 100%; object-fit: cover; z-index: 3; opacity: 0; transition: opacity .9s ease; background: transparent; }
.np .vid.on { opacity: 1; }
/* waiting for the animated cover: dark grey and a ring, nothing computed */
.np .ld { position: absolute; left: 31%; top: 50%; width: calc(84 * var(--u)); height: calc(84 * var(--u)); margin: calc(-42 * var(--u)) 0 0 calc(-42 * var(--u)); z-index: 3;
  border-radius: 50%; border: calc(6 * var(--u)) solid rgba(255,255,255,.16); border-top-color: rgba(255,255,255,.85); box-sizing: border-box;
  opacity: 0; visibility: hidden; transition: opacity .5s ease, visibility 0s .5s; animation: ldspin 1s linear infinite; pointer-events: none; }
.np.waiting .ld { opacity: 1; visibility: visible; transition: opacity .4s ease; }
@keyframes ldspin { to { transform: rotate(360deg); } }
.np .vid { will-change: opacity; transform: translateZ(0); }
/* while the video plays (full): the stills under it and the heavy glass are not drawn at all */
.np.hasvid .pane, .np.hasvid .side { visibility: hidden; }
/* the shade is drawn over everything of the picture (field, cover, video, band), so the band's edge meets the field with the same darkening */
.np:not(.std) .shade { z-index: 4; }
.np:not(.std) .vid { clip-path: inset(0 3.5% 0 0); }
/* the glass stays, lighter while a video plays: a small radius is much cheaper to redo each frame */
.np.hasvid:not(.std) .foot { -webkit-backdrop-filter: blur(calc(14 * var(--u))) saturate(1.5); backdrop-filter: blur(calc(14 * var(--u))) saturate(1.5); }
.np .band { position: absolute; left: 0; top: 0; width: 62%; height: 100%; z-index: 3; pointer-events: none; }
.np .side { position: absolute; inset: 0; z-index: 4; background: linear-gradient(90deg, transparent 40%, rgba(var(--tint), .12)); }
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
.np .right { position: absolute; left: calc(58.5% - 70 * var(--u)); right: calc(3.9% - 40 * var(--u)); top: calc(228 * var(--u)); bottom: 0; overflow: hidden;
  -webkit-mask-image: linear-gradient(180deg, transparent, rgba(0,0,0,.5) 6%, #000 17%, #000 88%, transparent); mask-image: linear-gradient(180deg, transparent, rgba(0,0,0,.5) 6%, #000 17%, #000 88%, transparent); }
.np .lyr { position: absolute; left: 0; right: 0; top: 0; padding: 0 calc(40 * var(--u)) 0 calc(70 * var(--u)); box-sizing: border-box; transition: transform .45s cubic-bezier(.2, .72, .2, 1); will-change: transform; }
.np .ln { font-family: "SF Pro Display", "AMTV Brand", Roboto, "Noto Sans", "Noto Sans CJK JP", "Noto Sans CJK KR", "Noto Sans CJK SC", "Noto Sans JP", "Noto Sans KR", "Noto Sans SC", system-ui, sans-serif; font-size: calc(72 * var(--u)); line-height: 1.17; font-weight: 700; letter-spacing: -.012em; margin: 0 0 calc(76 * var(--u));
  color: rgba(var(--paper), .42); transform: scale(.934); transform-origin: 0 50%; transition: transform .3s, color .25s, filter .35s; }
.np .ln.act { transform: none; color: rgba(var(--paper), .5); }
.np .ln.act.lt { color: rgba(var(--paper), .98); }
.np .ln.duet { text-align: right; transform-origin: 100% 50%; }
.np .ln.plain { transform: scale(.92); color: rgba(var(--paper), .6); }
.np .ln .w { white-space: pre; }
.np .ln.act .w.sung { color: rgba(var(--paper), .98); }
.np .ln.act .w.cur { color: transparent; -webkit-background-clip: text; background-clip: text;
  background-image: linear-gradient(90deg, rgba(var(--paper), .98) 45%, rgba(var(--paper), .5) 55%); background-size: 220% 100%; background-position: 100% 0; }
.np .ln .xl.xr { font-weight: 700; font-style: normal; opacity: .85; margin-top: .2em; }
.np .ln .xl + .xl { margin-top: .12em; }
.np .ln .xl { display: block; font-size: .5em; line-height: 1.2; font-weight: 700; letter-spacing: 0; margin-top: .26em; color: rgba(var(--paper), .5); }
.np .ln.act .xl { color: rgba(var(--paper), .8); }
.np .ln .bgv { display: block; font-size: .6em; font-weight: 700; color: rgba(var(--paper), .35); margin-top: .12em; }
.np .ln.act .bgv { color: rgba(var(--paper), .42); }
.np .ln .bgv .w { white-space: pre; }
.np .ln.act .bgv .w.sung { color: rgba(var(--paper), .9); }
.np .ln .bgv .bgt { display: block; }
.np .ln .bgv .xl { font-size: .78em; margin-top: .18em; }
.np .ln.back { font-size: calc(54 * var(--u)); }
/* Instrumental pause: three dots that light up one by one over the pause, the group breathing, like Apple's */
.np .ln.gap { display: flex; gap: .24em; align-items: center; height: .5em; transform-origin: 0 50%; }
.np .ln.gap.duet { justify-content: flex-end; transform-origin: 100% 50%; }
.np .ln.gap i { display: block; width: .3em; height: .3em; border-radius: 50%; background: rgba(var(--paper), .98); opacity: .28; }
.np .ln.gap.act { animation: gapbreath 1.8s ease-in-out infinite alternate; }
.np .ln.gap.act i { animation: gapdot var(--gd, 1000ms) linear forwards; }
.np .ln.gap.past i { opacity: .28; }
.np .lyr.paused .ln.gap.act, .np .lyr.paused .ln.gap.act i { animation-play-state: paused; }
@keyframes gapdot { from { opacity: .28; transform: scale(.88); } to { opacity: 1; transform: scale(1); } }
@keyframes gapbreath { from { transform: scale(1); } to { transform: scale(1.12); } }
/* Credits after the last line, small and quiet, like Apple Music */
.np .lcred { font-size: calc(26 * var(--u)); line-height: 1.45; font-weight: 600; color: rgba(var(--paper), .5); margin: calc(30 * var(--u)) 0 calc(200 * var(--u)); }
.np .lcred div + div { margin-top: .35em; }
.np.std .lcred { color: rgba(var(--acc), .55); }
.np .ln:lang(ja), .np .ln:lang(ko), .np .ln:lang(zh), .np .ln [lang] { font-synthesis: none; }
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
/* the "Cover | Video" switch (when the song has a music video) */
.np .swrow { position: absolute; z-index: 6; left: 58.5%; top: calc(34 * var(--u)); display: flex; transition: opacity .45s ease; }
.np.idle .swrow { opacity: 0; visibility: hidden; transition: opacity .9s ease, visibility 0s linear .9s; }
.np.std .swrow { left: var(--cl); width: var(--cs); top: calc(var(--ct) - 96 * var(--u)); justify-content: center; }
.np .npsw { position: relative; display: inline-flex; padding: calc(6 * var(--u)); border-radius: 99px;
  background: linear-gradient(180deg, rgba(255,255,255,.16), rgba(255,255,255,.07)), rgba(var(--tint), .28);
  -webkit-backdrop-filter: blur(calc(30 * var(--u))) saturate(1.6); backdrop-filter: blur(calc(30 * var(--u))) saturate(1.6);
  border: 1px solid rgba(255,255,255,.18); box-shadow: 0 calc(14 * var(--u)) calc(40 * var(--u)) rgba(0,0,0,.28), inset 0 1px 0 rgba(255,255,255,.22);
  transition: transform .18s cubic-bezier(.2,.8,.2,1), box-shadow .18s; }
.np .npsw.focus { transform: scale(1.08); box-shadow: 0 calc(16 * var(--u)) calc(44 * var(--u)) rgba(0,0,0,.36), 0 0 0 calc(3 * var(--u)) rgba(255,255,255,.55); }
.np .npsw .swk { position: absolute; top: calc(6 * var(--u)); bottom: calc(6 * var(--u)); left: calc(6 * var(--u)); width: calc(50% - 6 * var(--u));
  border-radius: 99px; background: rgba(255,255,255,.95); box-shadow: 0 calc(4 * var(--u)) calc(14 * var(--u)) rgba(0,0,0,.25);
  transition: transform .32s cubic-bezier(.3,.9,.3,1.1); }
.np .npsw.vid .swk { transform: translateX(100%); }
.np .npsw .sws { position: relative; z-index: 1; flex: 1 1 0; min-width: calc(150 * var(--u)); display: flex; align-items: center; justify-content: center;
  gap: calc(10 * var(--u)); padding: calc(11 * var(--u)) calc(26 * var(--u)); font-size: calc(24 * var(--u)); font-weight: 650;
  color: rgba(var(--paper), .78); transition: color .25s; }
.np .npsw .sws .ic { font-size: calc(26 * var(--u)); display: inline-flex; }
.np .npsw .sws .ic svg { width: 1em; height: 1em; fill: currentColor; }
.np .npsw:not(.vid) .sws:nth-of-type(1), .np .npsw.vid .sws:nth-of-type(2) { color: #17131f; }
.np .empty { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; color: rgba(var(--paper), .5); font-size: calc(36 * var(--u)); }
.np .float { will-change: transform; }
/* ---- the classic layout (Apple TV's lyrics screen): rounded cover on the left, title and artist under it,
   lyrics on the right; controls at the bottom right while shown, gone a few seconds later ---- */
.np.std .shade { background: linear-gradient(180deg, rgba(0,0,0,.12), rgba(0,0,0,0) 30%, rgba(0,0,0,.05) 70%, rgba(0,0,0,.2)); }
.np.std .cvbox { position: absolute; left: var(--cl); top: var(--ct); width: var(--cs); height: var(--cs); z-index: 2; will-change: transform; }
.np.std .cvsh { position: absolute; inset: 0; border-radius: calc(16 * var(--u)); box-shadow: 0 calc(30 * var(--u)) calc(90 * var(--u)) rgba(0,0,0,.5), 0 0 0 1px rgba(255,255,255,.06); }
.np.std .pane { left: 0; top: 0; width: 100%; height: 100%; border-radius: calc(16 * var(--u)); }
.np.std .vid { left: 0; top: 0; width: 100%; height: 100%; border-radius: calc(16 * var(--u)); }
.np.std .scrimb { position: absolute; left: 0; right: 0; bottom: 0; height: 36%; z-index: 3; pointer-events: none;
  background: linear-gradient(180deg, rgba(0,0,0,0), rgba(0,0,0,.4)); transition: opacity .9s ease; }
.np.std.idle .scrimb { opacity: 0; }
.np.std .clock { display: none; }
.np.std .head { left: var(--cl); width: var(--cs); right: auto; top: calc(var(--ct) + var(--cs) + 30 * var(--u)); text-align: center; }
.np.std .ti, .np.std .ar { text-align: center; }
.np.std .marq { text-align: left; }
.np.std .ti { font-size: calc(36 * var(--u)); line-height: calc(44 * var(--u)); }
.np.std .ar { font-size: calc(30 * var(--u)); line-height: calc(38 * var(--u)); color: rgba(var(--paper), .66); }
.np.std .sub { justify-content: center; gap: calc(16 * var(--u)); }
.np.std .right { left: calc(43.7% - 70 * var(--u)); right: calc(4.5% - 40 * var(--u)); top: 30%; bottom: 3%; }
.np.std .right { -webkit-mask-image: linear-gradient(180deg, transparent, rgba(0,0,0,.4) 6%, #000 20%, #000 80%, transparent 96%); mask-image: linear-gradient(180deg, transparent, rgba(0,0,0,.4) 6%, #000 20%, #000 80%, transparent 96%); }
.np.std:not(.idle) .right { -webkit-mask-image: linear-gradient(180deg, transparent, rgba(0,0,0,.4) 6%, #000 20%, #000 48%, transparent 63%); mask-image: linear-gradient(180deg, transparent, rgba(0,0,0,.4) 6%, #000 20%, #000 48%, transparent 63%); }
.np.std .ln { font-size: calc(68 * var(--u)); margin-bottom: calc(60 * var(--u)); color: rgba(var(--acc), .5); }
.np.std .ln.act { color: rgba(var(--acc), .62); }
.np.std .ln.act.lt { color: rgba(var(--paper), .98); }
.np.std .ln.act .w.sung { color: rgba(var(--paper), .98); }
.np.std .ln.act .w.cur { background-image: linear-gradient(90deg, rgba(var(--paper), .98) 45%, rgba(var(--acc), .62) 55%); }
.np.std .ln .xl { color: rgba(var(--acc), .62); font-family: inherit; }
.np.std .ln .bgv { color: rgba(var(--acc), .42); }
.np.std .ln.act .xl { color: rgba(var(--paper), .85); }
.np.std .foot { left: var(--cl); right: 4.5%; bottom: calc(44 * var(--u)); padding: 0; border-radius: 0; background: none; border: 0; box-shadow: none;
  -webkit-backdrop-filter: none; backdrop-filter: none; z-index: 5; }
.np.std .tr { justify-content: flex-end; gap: calc(28 * var(--u)); }
.np.std .tr2 { display: flex; justify-content: flex-end; gap: calc(28 * var(--u)); margin-top: calc(10 * var(--u)); }
.np.std .tb { width: calc(68 * var(--u)); height: calc(68 * var(--u)); background: rgba(255,255,255,.16); box-shadow: none; }
.np.std .tb .ic { font-size: calc(34 * var(--u)); }
.np.std .tb.sm { width: calc(68 * var(--u)); height: calc(68 * var(--u)); }
.np.std .tb.big { width: calc(84 * var(--u)); height: calc(84 * var(--u)); background: rgba(255,255,255,.96); color: #17131f; }
.np.std .tb.big .ic { font-size: calc(44 * var(--u)); }
.np.std .tb.on { background: rgba(255,255,255,.34); }
.np.std .tb.focus { background: rgba(255,255,255,.98); color: #17131f; }
.np.std .pr { margin-top: calc(14 * var(--u)); }
.np.std .bar { height: calc(9 * var(--u)); background: rgba(255,255,255,.22); }
.np.std .pr.focus .bar { height: calc(14 * var(--u)); }
.np.std .fill { background: linear-gradient(90deg, rgba(var(--acc), .98), rgba(255,255,255,.96)); }
.np.std .tm { font-size: calc(26 * var(--u)); color: rgba(var(--paper), .66); }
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
      if (!isSpan(c) || isBg(c) || /x-(translation|roman)/.test(c.getAttribute('ttm:role') || c.getAttribute('role') || '')) return;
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

  const baseLang = (l) => String(l || '').toLowerCase().split('-')[0];
  const flat = (n) => n.textContent.replace(/\s+/g, ' ').trim();
  const clean = (t) => String(t || '').replace(/\s+/g, ' ').trim();
  const unparen = (t) => clean(t).replace(/^[(（\[]+\s*/, '').replace(/\s*[)）\]]+$/, '');
  // A translation/romanization text of Apple's holds the line and, in a nested x-bg span, its backing vocal
  // ("main (backing)"): told apart here so the backing part goes under the backing line, not under the main one.
  function splitBg(x) {
    let main = '', bg = '';
    const walk = (n) => n.childNodes.forEach((c) => {
      if (c.nodeType === 3) main += c.textContent;
      else if (c.nodeType === 1) { if (isBg(c)) bg += ' ' + c.textContent; else walk(c); }
    });
    walk(x);
    return { main: clean(main), bg: unparen(bg) };
  }
  // opts.lang: the translation language wanted; opts.locs: Apple's extra TTML documents (ttmlLocalizations).
  function parseTTML(xml, opts) {
    opts = opts || {};
    const doc = new DOMParser().parseFromString(xml, 'application/xml');
    const ps = [...doc.getElementsByTagName('p')];
    const lead = ps.length && ps[0].getAttribute('ttm:agent');
    const trs = {}, rms = {};
    const want = baseLang(opts.lang);
    const docs = [doc].concat((opts.locs || []).map((x) => new DOMParser().parseFromString(x, 'application/xml')));
    docs.forEach((d) => {
      // Translations: only the language asked for (when it is known), the first one for each line.
      [...d.getElementsByTagName('translation')].forEach((t) => {
        if (want && t.getAttribute('xml:lang') && baseLang(t.getAttribute('xml:lang')) !== want) return;
        [...t.getElementsByTagName('text')].forEach((x) => { const k = x.getAttribute('for'); if (k && !trs[k] && flat(x)) trs[k] = splitBg(x); });
      });
      // Romanizations (<transliteration>): Latin script ("ja-Latn") first.
      const tl = [...d.getElementsByTagName('transliteration')].sort((a, b) => /-latn/i.test(b.getAttribute('xml:lang') || '') - /-latn/i.test(a.getAttribute('xml:lang') || ''));
      tl.forEach((t) => {
        [...t.getElementsByTagName('text')].forEach((x) => { const k = x.getAttribute('for'); if (k && !rms[k] && flat(x)) rms[k] = splitBg(x); });
      });
    });
    // Credits: Apple's TTML names the songwriters in its head (<iTunesMetadata><songwriters><songwriter>).
    const writers = [...doc.getElementsByTagName('songwriter')].map((n) => n.textContent.replace(/\s+/g, ' ').trim()).filter(Boolean);
    const out = ps.map((p) => {
      const line = { s: ms(p.getAttribute('begin')), e: ms(p.getAttribute('end')), words: merge(leaves(p, [])), bg: null };
      if (isNaN(line.s)) line.s = -1;
      if (isNaN(line.e)) line.e = line.s >= 0 ? line.s + 5000 : -1;
      const key = p.getAttribute('itunes:key');
      const inl = (re) => { const n = [...p.getElementsByTagName('*')].find((x) => isSpan(x) && !isBg(x) && re.test(x.getAttribute('ttm:role') || x.getAttribute('role') || '')); return n ? flat(n) : ''; };
      const agent = p.getAttribute('ttm:agent');
      line.duet = !!(lead && agent && agent !== lead);
      const bgEl = [...p.getElementsByTagName('*')].find((n) => isSpan(n) && isBg(n));
      if (bgEl) {
        const bw = merge(leaves(bgEl, []));
        line.bg = { s: ms(bgEl.getAttribute('begin')) || (bw[0] && bw[0].s), e: ms(bgEl.getAttribute('end')) || (bw.length && bw[bw.length - 1].e),
          text: unparen(bw.length ? bw.map((w) => w.t).join(' ') : bgEl.textContent), tr: '', rm: '',
          words: bw.map((w) => Object.assign({}, w, { t: unparen(w.t) || w.t })) };
      }
      // Extras: the main part stays with the line, the backing part moves under the backing text.
      const pick = (src, inline) => {
        const v = src[key];
        if (!v) return { main: inline || '', bg: '' };
        let { main, bg } = v;
        if (line.bg && !bg) {                                   // flat "main (backing)": split at the trailing parenthesis
          const m = /^(.*?)\s*[(（]([^()（）]+)[)）]\s*$/.exec(main);
          if (m && m[1]) { main = clean(m[1]); bg = clean(m[2]); }
          else if (/^[(（].*[)）]$/.test(main)) { bg = unparen(main); main = ''; }
        }
        if (!line.bg) bg = '';
        return { main, bg };
      };
      const rm = pick(rms, inl(/x-roman/)), tr = pick(trs, inl(/x-translation/));
      line.rm = rm.main;
      line.tr = tr.main;
      if (line.bg) { line.bg.rm = rm.bg; line.bg.tr = tr.bg; }
      // A line that is only a backing vocal stands on its own (and keeps its own translation).
      if (!line.words.length && line.bg && line.bg.text) {
        const bw = merge(leaves(bgEl, []));
        if (bw.length) {
          line.words = bw.map((w) => Object.assign({}, w, { t: unparen(w.t) || w.t }));
          line.s = line.s >= 0 ? line.s : line.bg.s;
          line.tr = line.tr || line.bg.tr; line.rm = line.rm || line.bg.rm;
          line.bg = null;
          line.back = true;
        }
      }
      if (!line.words.length) line.text = p.textContent.replace(/\s+/g, ' ').trim();   // line-timed lyrics
      return line;
    }).filter((l) => l.words.length || l.text);
    out.writers = [...new Set(writers)];
    return out;
  }

  T.parseTTML = parseTTML;
  // ---------------------------------------------------------------- the screen

  const build = function (s, std) {
    s.el.classList.add('full', 'np');
    if (std) s.el.classList.add('std');
    s.ghostNav = true;
    const P = () => T.p();

    // Layers, bottom to top: the colour field, a soft shade, the cover (two canvases, for the cross-fade),
    // the tint and scrim on the lyrics side, then the page with everything that is read or pressed.
    const ambBase = h('canvas', { class: 'base', width: AMB_W, height: AMB_H });
    { const g0 = ambBase.getContext('2d'); g0.fillStyle = '#1b1c21'; g0.fillRect(0, 0, AMB_W, AMB_H); }    // dark grey until the cover's own field exists
    const ambBloom = h('canvas', { class: 'bloom', width: AMB_W, height: AMB_H });
    const paneA = h('canvas', 'pane'), paneB = h('canvas', 'pane');
    s.el.insertBefore(h('div', 'amb', ambBase, ambBloom), s.page);
    s.el.insertBefore(h('div', 'ld'), s.page);
    s.el.insertBefore(h('div', 'shade'), s.page);
    // The classic layout: a rounded cover (with its animated cover) on the left, lyrics on the right.
    const cvbox = h('div', 'cvbox', h('div', 'cvsh'), paneA, paneB);
    if (std) {
      s.el.insertBefore(cvbox, s.page);
      s.el.insertBefore(h('div', 'scrimb'), s.page);
    } else {
      s.el.insertBefore(paneA, s.page);
      s.el.insertBefore(paneB, s.page);
      s.el.insertBefore(h('div', 'side'), s.page);
    }

    const ti = h('div', 'ti'), live = h('div', 'live', 'LIVE');
    const ar = h('div', 'ar');                                 // just a caption: focus skips it
    const atm = h('div', 'atm');
    atm.append(T.atmosLogo());
    atm.hidden = true;
    const btn = (icon, cls, run) => h('div', { class: 'tb f ' + (cls || ''), onok: run }, T.icon(icon));
    const bShuffle = btn('shuffle', 'sm', () => { P().shuffleMode = P().shuffleMode ? 0 : 1; sync(); T.toast(P().shuffleMode ? T.t('Перемешивание включено') : T.t('Перемешивание выключено')); });
    const bPrev = btn('prev', '', () => (P().currentPlaybackTime > 8 ? P().seekToTime(0) : P().skipToPreviousItem()));
    const bPlay = btn('pause', 'big', () => (P().playbackState === 2 ? P().pause() : P().play()));
    const bNext = btn('next', '', () => P().skipToNextItem());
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
    const bRepeat = btn('repeat', 'sm', () => { P().repeatMode = (P().repeatMode + 1) % 3; sync(); T.toast([T.t('Повтор выключен'), T.t('Повтор песни'), T.t('Повтор всего')][P().repeatMode]); });
    let showLyr = true;
    try { showLyr = localStorage.getItem(LYRICS_PREF) !== '0'; } catch (e) {}
    const setLyr = (v) => {
      showLyr = v;
      try { localStorage.setItem(LYRICS_PREF, showLyr ? '1' : '0'); } catch (e) {}
      bLyr.classList.toggle('on', showLyr);
      if (bQueue) bQueue.classList.toggle('on', !showLyr);
      loadLyrics();
    };
    const bLyr = btn('lyrics', 'sm', () => setLyr(std ? true : !showLyr));
    const bQueue = std ? btn('queue', 'sm', () => setLyr(false)) : null;
    // "•••": go to the album / artist, a station from the song, its credits. The video has its own switch.
    const bMore = btn('more', 'sm', () => moreMenu());
    const sw = h('div', { class: 'npsw f', onok: () => toVideo() }, h('i', 'swk'),
      h('span', 'sws', T.icon('songs'), T.t('Обложка')), h('span', 'sws', T.icon('video'), T.t('Видео')));
    const swRow = h('div', 'swrow row', sw);
    swRow.hidden = true;
    bLyr.classList.toggle('on', showLyr);
    if (bQueue) bQueue.classList.toggle('on', !showLyr);
    const fill = h('div', 'fill'), tNow = h('span', null, '0:00'), tDur = h('span', null, '0:00');
    const pr = h('div', { class: 'pr f row', onok: () => bPlay._onok() }, h('div', 'bar', fill), h('div', 'tm', tNow, tDur));
    const foot = std
      ? h('div', 'foot', h('div', 'tr row', bFav, bShuffle, bPrev, bPlay, bNext, bRepeat), pr, h('div', 'tr2 row', bLyr, bQueue, bMore))
      : h('div', 'foot', h('div', 'tr row', bFav, bShuffle, bPrev, bPlay, bNext, bRepeat, bLyr, bMore), pr);
    const head = h('div', 'head', live, ti, h('div', 'sub', ar, atm));
    const lyr = h('div', 'lyr'), right = h('div', 'right', lyr);
    const empty = h('div', 'empty', T.t('Сейчас ничего не играет'));
    const clock = h('div', 'clock');
    s.page.append(swRow, head, right, foot, empty, clock);

    // The catalogue's view of the song playing: its album, artists and music video (for the switch and "•••").
    let songInfo = null;
    async function loadInfo(id, key) {
      songInfo = null;
      swRow.hidden = true;
      sw.classList.remove('vid');
      const np = P().nowPlayingItem, na = (np && np.attributes) || {};
      const [d, v] = await Promise.all([
        id ? T.api('/v1/catalog/{sf}/songs/' + id, { include: 'albums,artists' }, 30 * 60e3).then((r) => r && r.data && r.data[0]).catch(() => null) : null,
        id ? T.api('/v1/catalog/{sf}/songs/' + id + '/music-videos', null, 30 * 60e3).then((r) => (r && r.data) || []).catch(() => []) : [],
      ]);
      if (itemKey !== key) return;
      const rel = (k) => (d && d.relationships && d.relationships[k] && d.relationships[k].data) || [];
      const sa = (d && d.attributes) || na;
      let vids = v;
      // Apple links only some videos to their song (lyric videos and separate releases often aren't): when none is
      // linked, the catalogue's music videos are searched by title and artist, and only a real match is taken.
      if (!vids.some((x) => /music-videos/.test(x.type || ''))) vids = await searchVideos(sa.name || np.title, sa.artistName || np.artistName);
      if (itemKey !== key) return;
      songInfo = { id, song: d, album: rel('albums')[0] || null, artists: rel('artists'), video: pickVideo(vids, d || { attributes: sa }) };
      swRow.hidden = !songInfo.video;
    }
    const norm = (t) => String(t || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '')
      .replace(/\s*[([].*?[)\]]/g, ' ').replace(/\s+[-–—]\s+.*$/, '').replace(/\s+-$/, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    // The song's own title: without "(feat. …)", "[…]" or " - Remastered"-style tails.
    async function searchVideos(title, artist) {
      const t = norm(title), ar = norm(artist);
      if (!t || !ar) return [];
      // Every artist on the song ("A & B", "A, B y C", "A feat. B"): the video may be credited to any of them.
      const artists = ar.split(/ (?:feat|ft|featuring|with|con|and|y|e|x) | & |, /).map((x) => x.trim()).filter((x) => x.length > 1);
      const raw = String(artist || '').split(/\s+(?:feat\.?|ft\.?|featuring|with|con)\s+|\s*&\s*|\s*,\s*/i)[0] || artist;
      const titlesOf = (name) => {
        // "Title (Lyric Video)", "Title - Official Video", "Artist - Title (Lyric Video)"
        const parts = String(name || '').split(/\s+[-–—]\s+/);
        return [norm(name), ...parts.map((p2) => norm(p2 + ' -'))].filter(Boolean);
      };
      const sameArtist = (xr) => artists.some((a2) => xr.includes(a2)) || ar.includes(xr);
      const found = new Map();
      for (const term of [title + ' ' + raw, title]) {
        try {
          const r = await T.api('/v1/catalog/{sf}/search', { term: term.slice(0, 120), types: 'music-videos', limit: 25 }, 30 * 60e3);
          const list = (r && r.results && r.results['music-videos'] && r.results['music-videos'].data) || [];
          for (const x of list) {
            const xa = x.attributes || {};
            if (titlesOf(xa.name).includes(t) && sameArtist(norm(xa.artistName))) found.set(x.id, x);
          }
        } catch (e) { /* next term */ }
        if (found.size) break;
      }
      return [...found.values()];
    }
    // A song can have several videos: the official one first; a lyric video, visualizer, audio-only or live
    // version only when there is nothing else. Among equals, the one whose title is the song's own.
    function pickVideo(list, song) {
      const name = String((song && song.attributes && song.attributes.name) || '').toLowerCase().replace(/\s*[([].*$/, '').trim();
      const KIND = [
        [/lyric|letra|paroles|liedtext|歌詞|가사|歌词/i, 40],
        [/visuali[sz]er|visualizador|audio(?! ?visual)|sped up|slowed|8d/i, 30],
        [/\blive\b|en vivo|ao vivo|en directo|session|acoustic|acústic|performance|behind|making of|teaser|trailer/i, 20],
        [/vertical/i, 10],
      ];
      const score = (x) => {
        const t = String((x.attributes && x.attributes.name) || '');
        let sc = 0;
        for (const [re, w] of KIND) if (re.test(t)) sc += w;
        if (/official (music )?video|video oficial|videoclip oficial/i.test(t)) sc -= 5;
        if (name && t.toLowerCase().replace(/\s*[([].*$/, '').trim() !== name) sc += 3;
        return sc;
      };
      const vids = (list || []).filter((x) => /music-videos/.test(x.type || ''));
      return vids.map((x, i) => [score(x), i, x]).sort((a, b) => a[0] - b[0] || a[1] - b[1]).map((e) => e[2])[0] || null;
    }
    function toVideo() {
      const vid = songInfo && songInfo.video;
      if (!vid) return;
      const snap = T.snapshotPlayback();
      sw.classList.add('vid');
      setTimeout(() => {
        T.open('video', { item: vid, resume: snap });
        setTimeout(() => T.toast(T.t('«Назад» — вернуться к песне')), 900);
        setTimeout(() => sw.classList.remove('vid'), 600);
      }, 300);
    }
    function moreMenu() {
      const np = P().nowPlayingItem;
      if (!np) return;
      const a = np.attributes || {}, info = songInfo || {}, items = [];
      if (favId) items.push({ label: T.t('Создать станцию'), run: () => T.play({ type: 'stations', id: 'ra.' + favId }) });
      if (info.album) items.push({ label: T.t('Перейти к альбому'), run: () => T.open('album', { item: info.album }) });
      const arts = info.artists || [];
      if (arts.length) items.push({ label: T.t('Перейти к артисту'), run: () => {
        if (arts.length === 1) return T.open('artist', { item: arts[0] });
        T.menu(T.t('Артист'), arts.map((x) => ({ label: (x.attributes && x.attributes.name) || '', run: () => T.open('artist', { item: x }) })));
      } });
      items.push({ label: T.t('Показать авторов'), run: () => showCredits() });
      T.menu(a.name || np.title || '', items);
    }
    // Credits: Apple's own list (performers, writers, production) where the catalogue has it; otherwise what is
    // known — the lyrics' songwriters, the composer, the album, label and release.
    async function showCredits() {
      const np = P().nowPlayingItem;
      if (!np) return;
      const a = np.attributes || {}, info = songInfo || {};
      const sa = (info.song && info.song.attributes) || a, al = (info.album && info.album.attributes) || {};
      const body = h('div', 'cred');
      const sec = (name, rows) => {
        rows = rows.filter((r) => r && r[0]);
        if (!rows.length) return;
        body.append(h('div', 'crh', name), ...rows.map(([n, r]) => h('div', 'crr', h('b', null, n), r ? h('span', null, r) : null)));
      };
      let got = false;
      if (favId) {
        try {
          const j = await T.send('GET', '/v1/catalog/{sf}/songs/' + favId + '/credits', {});
          for (const c of (j && j.data) || []) {
            const ca = c.attributes || {}, people = [];
            for (const k in c.relationships || {}) for (const p of c.relationships[k].data || []) {
              const pa = p.attributes || {};
              people.push([pa.name || pa.title || '', [].concat(pa.roleNames || pa.roles || []).join(', ')]);
            }
            if (people.length) { got = true; sec(ca.title || ca.name || '', people); }
          }
        } catch (e) { T.art2 && T.art2.log && T.art2.log('credits ' + favId + ': ' + (e && (e.errorCode || e.message))); }
      }
      if (!got) {
        const writers = [...new Set(((srcLines && srcLines.writers) || [])
          .concat(String(sa.composerName || '').split(/\s*(?:,|&)\s*/)).map((x) => x.trim()).filter(Boolean))];
        sec(T.t('Исполнение'), [[sa.artistName || a.artistName || np.artistName, T.t('Исполнитель')]]);
        sec(T.t('Авторы песни'), writers.map((n) => [n, '']));
        const year = String(sa.releaseDate || al.releaseDate || '').slice(0, 4);
        sec(T.t('О записи'), [
          [sa.albumName || al.name, T.t('Альбом')],
          [al.recordLabel, T.t('Лейбл')],
          [year, T.t('Год')],
          [(sa.genreNames || []).filter((g) => g !== 'Music' && g !== 'Música').join(', '), T.t('Жанр')],
          [sa.isrc, 'ISRC'],
          [al.copyright, ''],
        ]);
      }
      if (!body.childNodes.length) { T.toast(T.t('Нет сведений об авторах')); return; }
      T.sheet(T.t('Авторы песни'), (a.name || np.title || '') + ' · ' + (a.artistName || np.artistName || ''), body, a.artwork || np.artwork);
    }

    // Everything is sized from the screen's height: --u is one pixel of a 1080p screen, whatever the TV reports.
    function applyScale() {
      const hh = window.innerHeight || 540;
      s.el.style.setProperty('--u', Math.max(0.45, Math.min(2.2, hh / 1080)).toFixed(4) + 'px');
      // The classic layout's cover: 27.5 % of the width, square, from 9.5 % across and 20.5 % down (as on Apple TV).
      const ww = window.innerWidth || 960;
      s.el.style.setProperty('--cs', Math.round(ww * 0.275) + 'px');
      s.el.style.setProperty('--cl', Math.round(ww * 0.095) + 'px');
      s.el.style.setProperty('--ct', Math.round(hh * 0.205) + 'px');
    }
    try { document.fonts.ready.then(() => { marquee(ti); marquee(ar); }); } catch (e) {}   // measured again once SF Pro is in
    applyScale();

    // Seek with left/right on the bar.
    // Scrubbing: every press moves a target by 5 s, shown at once; the one real seek follows 0.6 s
    // after the last press (a seek per press made the player stall and stutter through the tunnel).
    let scrubTo = null, scrubTimer = 0, seekingTo = null, seekUntil = 0;
    pr._onkey = (k) => {
      if (k !== 'left' && k !== 'right') return false;
      const dur = P().currentPlaybackDuration || 0;
      if (!dur) return true;
      const from = scrubTo != null ? scrubTo : seekingTo != null ? seekingTo : pos() / 1000;
      scrubTo = Math.max(0, Math.min(dur - 1, from + (k === 'right' ? 5 : -5)));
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
        P().seekToTime(t);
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
          if (k === 'right') P().skipToNextItem();
          else if (P().currentPlaybackTime > 8) P().seekToTime(0);
          else P().skipToPreviousItem();
          return true;
        }
        wake();
        return k === 'ok' || k === 'hold';                     // OK only shows them; Up/Down also move on
      }
      wake();
      return false;
    };
    s.marquee = marquee;                                       // (for tools/cdp.mjs experiments)
    // Leaving this screen (another tab): the video, its decoder and its network traffic are let go at once —
    // a hidden video cannot be fed, stalls, and its retries starve the music. It starts afresh on return.
    s.onhide = () => { dropVideo(); ensureStill(itemKey); };
    s.onshow = () => {
      applyScale();
      if (motionNp && !vidEl && motionNp.key === itemKey) setTimeout(() => { if (!s.el.hidden) startMotion(motionNp.np, motionNp.key); }, 300);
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
    const playing = () => P().playbackState === 2;
    const pos = () => anchorPos + (playing() ? performance.now() - anchorWall : 0);
    function exactTime() {
      try {
        const curP = P();
        if (curP === T.nat) return curP.currentPlaybackTime || 0;
        const mip = curP._mediaItemPlayback, p = mip && (mip._currentPlayer || (mip.getCurrentPlayer && mip.getCurrentPlayer()));
        const t = p && p._currentTime;
        if (typeof t === 'number' && isFinite(t) && Math.abs(t - (curP.currentPlaybackTime || 0)) <= 0.75) return t;
      } catch (e) {}
      return null;
    }
    const playerTime = () => { const t = exactTime(); return t != null ? t : P().currentPlaybackTime || 0; };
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
      const dur = (P().currentPlaybackDuration || 0) * 1000, at = shown();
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
      const dur = (P().currentPlaybackDuration || 0) * 1000;
      fill.style.transition = 'none';
      tDur.textContent = dur ? '-' + T.dur(dur) : '';
      lastFill = -1;
      paintProgress();
    }

    // ---- the cover and the colour field behind it
    // The cover is drawn once per song into a canvas as big as its pane, and its right edge is made
    // transparent in the same pass (destination-in): the dissolve into the colour field costs nothing
    // while it is on screen, where a CSS mask would redraw a full-height layer.
    // The classic layout's cover: the whole picture, square, as sharp as the screen allows.
    function drawSquare(cv, img) {
      const dpr = window.devicePixelRatio || 1;
      const S = Math.max(64, Math.min(1100, Math.round((window.innerWidth || 960) * 0.275 * dpr)));
      if (cv.width !== S) cv.width = S;
      if (cv.height !== S) cv.height = S;
      const x = cv.getContext('2d');
      x.clearRect(0, 0, S, S);
      x.imageSmoothingQuality = 'high';
      const m = Math.min(img.width, img.height);
      x.drawImage(img, (img.width - m) / 2, (img.height - m) / 2, m, m, 0, 0, S, S);
    }
    function drawPane(cv, img) {
      if (std) return drawSquare(cv, img);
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

    // The field is the cover itself, cropped to the screen's shape, shrunk to 192 px and blurred by a box blur
    // (radius 14, two rounds, edges held) — the way Airplay does it: shapes of the cover stay recognisable as soft
    // light, and the sharp cover on the left dissolves into the very same picture. Then a scrim, tinted by the
    // cover's own colour, makes the type readable: stronger the lighter the cover (white covers go slate, not glare).
    function boxBlur(d, w, hh, r, rounds) {
      const px = d.data, tmp = new Uint8ClampedArray(px.length);
      const pass = (src, dst, len, lines, stepIn, stepLine) => {
        const win = 2 * r + 1;
        for (let ln = 0; ln < lines; ln++) {
          const o = ln * stepLine;
          for (let c = 0; c < 3; c++) {
            let sum = 0;
            for (let k = -r; k <= r; k++) sum += src[o + Math.max(0, Math.min(len - 1, k)) * stepIn + c];
            for (let i = 0; i < len; i++) {
              dst[o + i * stepIn + c] = sum / win;
              sum += src[o + Math.min(len - 1, i + r + 1) * stepIn + c] - src[o + Math.max(0, i - r) * stepIn + c];
            }
          }
          for (let i = 0; i < len; i++) dst[o + i * stepIn + 3] = 255;
        }
      };
      for (let n = 0; n < rounds; n++) {
        pass(px, tmp, w, hh, 4, w * 4);
        pass(tmp, px, hh, w, w * 4, 4);
      }
    }
    function softOf(img) {
      // 1) the whole cover, 192 px wide and as tall as the cover is (Airplay's createSoftBlurBitmap), box-blurred
      const W = 192, H = Math.max(48, Math.min(384, Math.round(img.height * W / Math.max(1, img.width))));
      const sq = document.createElement('canvas');
      sq.width = W;
      sq.height = H;
      const q = sq.getContext('2d');
      q.imageSmoothingQuality = 'high';
      q.drawImage(img, 0, 0, W, H);
      let lum = bgLum, avg = [60, 60, 70], sat = std ? 1.4 : 1.12;
      try {
        const d = q.getImageData(0, 0, W, H);
        boxBlur(d, W, H, 14, 2);
        const p = d.data;
        let r = 0, g = 0, b = 0;
        for (let i = 0; i < p.length; i += 4) {
          const y = 0.2126 * p[i] + 0.7152 * p[i + 1] + 0.0722 * p[i + 2];
          r += p[i]; g += p[i + 1]; b += p[i + 2];
          p[i] = Math.max(0, Math.min(255, y + (p[i] - y) * sat));
          p[i + 1] = Math.max(0, Math.min(255, y + (p[i + 1] - y) * sat));
          p[i + 2] = Math.max(0, Math.min(255, y + (p[i + 2] - y) * sat));
        }
        const n = p.length / 4;
        avg = [r / n, g / n, b / n];
        lum = (0.2126 * avg[0] + 0.7152 * avg[1] + 0.0722 * avg[2]) / 255;
        q.putImageData(d, 0, 0);
      } catch (e) {
        // Pixels refused: the browser's own blur on a copy drawn with a margin, so the edges have something to fade into.
        try {
          const t = document.createElement('canvas');
          t.width = W; t.height = H;
          const tx = t.getContext('2d');
          tx.drawImage(sq, 0, 0);
          q.clearRect(0, 0, W, H);
          q.filter = 'blur(12px) saturate(' + sat + ')';
          q.drawImage(t, -24, -24, W + 48, H + 48);
          q.filter = 'none';
        } catch (e2) { /* old engine: the small copy alone is already soft */ }
      }
      // 2) cropped to the screen's shape (centre of the cover), like ContentScale.Crop
      const c = document.createElement('canvas');
      c.width = AMB_W;
      c.height = AMB_H;
      const x = c.getContext('2d');
      x.imageSmoothingQuality = 'high';
      const sc = Math.max(AMB_W / W, AMB_H / H), sw = AMB_W / sc, sh = AMB_H / sc;
      x.drawImage(sq, (W - sw) / 2, (H - sh) / 2, sw, sh, 0, 0, AMB_W, AMB_H);
      // Three times the resolution of the blurred cover: stretching 192 px over a TV shows its pixel steps. A second,
      // wider blur at the final size melts them, and a whisper of noise keeps the gradients from banding.
      try {
        const d2 = x.getImageData(0, 0, AMB_W, AMB_H);
        boxBlur(d2, AMB_W, AMB_H, 22, 2);
        const q2 = d2.data;
        for (let i = 0; i < q2.length; i += 4) {
          const nz = (Math.random() - 0.5) * 3;
          q2[i] += nz; q2[i + 1] += nz; q2[i + 2] += nz;
        }
        x.putImageData(d2, 0, 0);
      } catch (e3) {
        try { const t2 = document.createElement('canvas'); t2.width = AMB_W; t2.height = AMB_H; t2.getContext('2d').drawImage(c, 0, 0);
          x.filter = 'blur(14px)'; x.drawImage(t2, -20, -20, AMB_W + 40, AMB_H + 40); x.filter = 'none'; } catch (e4) { /* as is */ }
      }
      // 3) Airplay's scrims: a faint tint of the cover's own colour toward the lyrics, then an eased black ramp;
      //    light covers get a little more so white type keeps its contrast without a stripe.
      const f = std ? 0.55 : 1, extra = Math.max(0, lum - 0.55) * 0.4;
      const tint = x.createLinearGradient(0, 0, AMB_W, 0);
      tint.addColorStop(0.4, 'rgba(' + avg.map(Math.round).join(',') + ',0)');
      tint.addColorStop(1, 'rgba(' + avg.map((v) => Math.round(v * 0.5)).join(',') + ',0.16)');
      x.fillStyle = tint;
      x.fillRect(0, 0, AMB_W, AMB_H);
      const sh2 = x.createLinearGradient(0, 0, AMB_W, 0);
      [[0.44, 0], [0.5, 0.012], [0.56, 0.05], [0.64, 0.12], [0.74, 0.19], [0.88, 0.24], [1, 0.26]].forEach((e) => {
        sh2.addColorStop(e[0], 'rgba(0,0,0,' + Math.min(0.7, e[1] * f + extra * Math.min(1, e[0] + 0.25)).toFixed(3) + ')');
      });
      x.fillStyle = sh2;
      x.fillRect(0, 0, AMB_W, AMB_H);
      return c;
    }

    // The field cross-fades to the next song's colours (1.65 s), two copies of it: the second one is
    // mirrored, smaller in alpha and scaled and drifting differently, which gives the depth.
    let ambRaf = 0, lastSoft = null;
    function setAmbient(soft) {
      lastSoft = soft;
      const from = document.createElement('canvas');
      from.width = AMB_W;
      from.height = AMB_H;
      from.getContext('2d').drawImage(ambBase, 0, 0);
      const cb = ambBase.getContext('2d');
      const t0 = performance.now();
      cancelAnimationFrame(ambRaf);
      const step = (now) => {
        const k = Math.min(1, (now - t0) / 1650), a = 1 - Math.pow(1 - k, 3);
        cb.globalAlpha = 1;
        cb.drawImage(from, 0, 0);
        cb.globalAlpha = a;
        cb.drawImage(soft, 0, 0);
        cb.globalAlpha = 1;
        if (k < 1) ambRaf = requestAnimationFrame(step);
      };
      ambRaf = requestAnimationFrame(step);
    }

    // The accent and the tint of the lyrics side come from the cover's own colour (Apple sends it with it).
    let bgLum = 0.35;
    function setColors(art) {
      const raw = hexRgb(art && art.bgColor);
      bgLum = (0.2126 * raw[0] + 0.7152 * raw[1] + 0.0722 * raw[2]) / 255;
      const base = lift(raw);
      s.el.style.setProperty('--acc', mixRgb(base, [255, 255, 255], 0.6).join(','));
      s.el.style.setProperty('--tint', base.join(','));
    }

    let paneFront = paneA, artFor = '', curImg = null, paneTimer = 0;
    // Covers come from another site: asked for with CORS first (so the pixels may be measured), plainly if refused.
    function loadImg(url) {
      return new Promise((res) => {
        const go = (cors) => {
          const im = new Image();
          if (cors) im.crossOrigin = 'anonymous';
          im.onload = () => res(im);
          im.onerror = () => (cors ? go(false) : res(null));
          im.src = url;
        };
        go(true);
      });
    }
    let vidEl = null, bandEl = null;
    function dropVideo() {
      if (vidEl) { vidEl._stop && vidEl._stop(); vidEl.remove(); vidEl = null; }
      if (bandEl) { bandEl.remove(); bandEl = null; ambHeld = false; }
      s.el.classList.remove('hasvid');
    }
    // The band that carries the video's right edge into the colour field: the same field, opaque exactly
    // where the cover fades (static; the sharp video sits under it).
    function drawBand(fieldCv) {
      const b = h('canvas', 'band');
      const dpr = window.devicePixelRatio || 1;
      const W = Math.min(1280, Math.round((window.innerWidth || 960) * PANE * dpr)), H = Math.min(1080, Math.round((window.innerHeight || 540) * dpr));
      b.width = W; b.height = H;
      const x = b.getContext('2d');
      // The field as it is on screen (its CSS scale; the slow drift is small enough not to show at the seam).
      const FW = W / PANE;
      [[ambBase, 1.08, 1]].forEach(([cv, sc, al]) => {
        x.globalAlpha = al;
        x.save();
        x.translate(FW / 2, H / 2);
        x.scale(sc, sc);
        x.drawImage(fieldCv || cv, -FW / 2, -H / 2, FW, H);
        x.restore();
      });
      x.globalAlpha = 1;
      const g = x.createLinearGradient(0, 0, W / PANE, 0);
      g.addColorStop(0, 'rgba(0,0,0,0)');
      PANE_FADE.forEach((p) => g.addColorStop(p[0], 'rgba(0,0,0,' + (1 - p[1]).toFixed(3) + ')'));
      x.globalCompositeOperation = 'destination-in';
      x.fillStyle = g;
      x.fillRect(0, 0, W, H);
      return b;
    }
    // After the cover: the exact edition's sharpest still (catalogue, up to 2048 px), then its animated cover.
    let motionNp = null;
    let waiting = false, curArtUrl = '', waitTimer = 0;
    const setWaiting = (on) => { waiting = on; s.el.classList.toggle('waiting', on); if (!on) clearTimeout(waitTimer); };
    // No animated cover (or it failed): the ordinary way — the still, and the field made from it.
    // With an animated cover the still was never drawn (the video covered it). Once the video is let go (another
    // tab, an error) the still goes under it, or the cover was left empty — only the colour field — on return.
    function ensureStill(key) {
      if (itemKey !== key || !curArtUrl || paneA.classList.contains('on') || paneB.classList.contains('on')) return;
      const url = curArtUrl;
      loadImg(url).then((img) => {
        if (itemKey !== key || !img || paneA.classList.contains('on') || paneB.classList.contains('on')) return;
        showImg(img, url, !lastSoft);                          // keep the field made from the video, if any
        if (motionNp && motionNp.key === key) hqStill(motionNp.np, key);
      });
    }
    function fallbackStill(key) {
      if (itemKey !== key) return;
      if (!waiting) { ensureStill(key); return; }
      setWaiting(false);
      const url = curArtUrl;
      loadImg(url).then((img) => {
        if (itemKey !== key || !img || lastSoft) return;
        showImg(img, url, true);
        if (motionNp && motionNp.key === key) hqStill(motionNp.np, key);
      });
    }
    function startMotion(np, key) {
      if (!T.cfg.get('anim') || vidEl) { if (!vidEl) fallbackStill(key); return; }
      T.art2.motion(np).then((m) => {
        if (!m) return fallbackStill(key);
        if (itemKey !== key || vidEl || s.el.hidden) return;
        const v = T.art2.video(m.video, () => { dropVideo(); fallbackStill(key); }, 'player');
        v.className = 'vid';
        vidEl = v;
        if (std) cvbox.append(v); else s.el.insertBefore(v, s.page.previousSibling || s.page);
        v.addEventListener('playing', () => {
          if (vidEl !== v || itemKey !== key) return;
          if (!std) {
            cancelAnimationFrame(ambRaf);
            if (waiting) {
              // Nothing was computed while the cover was being found: the field is made once, now, from a frame of the video.
              let soft = null;
              try {
                const fr = document.createElement('canvas');
                fr.width = 384; fr.height = Math.max(2, Math.round(384 * (v.videoHeight || 1) / Math.max(1, v.videoWidth || 1)));
                fr.getContext('2d').drawImage(v, 0, 0, fr.width, fr.height);
                fr.getContext('2d').getImageData(0, 0, 2, 2);                    // throws if the frame is off-limits
                soft = softOf(fr);
              } catch (e) { soft = null; }
              if (!soft) { dropVideo(); fallbackStill(key); return; }
              lastSoft = soft;
              setWaiting(false);
            }
            if (lastSoft) { const cb = ambBase.getContext('2d'); cb.globalAlpha = 1; cb.drawImage(lastSoft, 0, 0); }
            ambHeld = false; ambA.x(0); ambA.y(0); ambA.r(0); ambA.s(1.08); ambHeld = true;
            bandEl = drawBand(ambBase);
            s.el.insertBefore(bandEl, s.page.previousSibling || s.page);
            setTimeout(() => { if (vidEl === v) s.el.classList.add('hasvid'); }, 1000);
          }
          requestAnimationFrame(() => { v.classList.add('on'); });
        }, { once: true });
      }).catch(() => { fallbackStill(key); });
    }
    function hqStill(np, key) {
      T.art2.still(np).then(async (urls) => {
        for (const u of urls) {
          if (itemKey !== key) return;
          const ok = await loadImg(u);
          if (!ok) continue;
          if (itemKey !== key || waiting) return;
          showImg(ok, 'hq:' + u, false);
          break;
        }
      }).catch(() => {});
    }
    function upgradeArt(np, key) {
      motionNp = { np, key };
      if (!waiting) hqStill(np, key);
      startMotion(np, key);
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
      curArtUrl = url;
      dropVideo();
      lastSoft = null;
      const gate = !std && np && T.cfg.get('anim');
      if (gate) {
        // Full screen with animated covers on: while the cover is looked for, only dark grey and a ring — no still, no blur.
        cancelAnimationFrame(ambRaf);
        const cb = ambBase.getContext('2d'); cb.globalAlpha = 1; cb.fillStyle = '#1b1c21'; cb.fillRect(0, 0, AMB_W, AMB_H);
        paneA.classList.remove('on'); paneB.classList.remove('on');
        setWaiting(true);
        clearTimeout(waitTimer);
        const k0 = itemKey;
        waitTimer = setTimeout(() => fallbackStill(k0), 25000);      // no answer in time: the still stands in
        setTimeout(() => upgradeArt(np, itemKey), 400);
        return;
      }
      setWaiting(false);
      if (np) setTimeout(() => upgradeArt(np, itemKey), 400);
      loadImg(url).then((img) => {
        if (artFor !== url) return;                            // a newer song already asked
        if (!img) { artFor = ''; return; }
        showImg(img, url, true);
      });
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
    const ambA = dials(ambBase, 1.4, 1.6, 0.1, 1.08, 0.02);
    let ambHeld = false;
    function ambStep(t) {
      if (bandEl) { if (!ambHeld) { ambHeld = true; ambA.x(0); ambA.y(0); ambA.r(0); ambA.s(1.08); } return; }   // the band under the video was cut from this field at exactly this pose
      const a = 2 * Math.PI * t / 40;
      ambA.x(1.3 * Math.cos(a * 0.87));
      ambA.y(1.5 * Math.sin(a * 0.69));
      ambA.r(0.08 * Math.sin(a * 0.57));
      ambA.s(1.08 + 0.018 * Math.sin(a * 0.71));
    }

    // ---- lyrics
    let lines = null, lineEls = [], active = -1, tickTimer = 0, lyricsId = '', loadSeq = 0, lyricsStamp = T.cfg.stamp;
    // Translation / romanization arrived after the lines: add them under each line without restarting anything.
    // Script → language tag, so every line of a song (the lyric, its romanization, its translation, the backing
    // vocal) is drawn from the same fonts and the CJK glyph variants are the right ones.
    const scriptLang = (t, cjk) => /[぀-ヿ]/.test(t) ? 'ja' : /[가-힯]/.test(t) ? 'ko' : /[㐀-鿿]/.test(t) ? (cjk || 'zh')
      : /[Ѐ-ӿ]/.test(t) ? 'ru' : /[؀-ۿ]/.test(t) ? 'ar' : /[฀-๿]/.test(t) ? 'th' : '';
    let songCjk = '';
    const tag = (el, txt, dflt) => { const l = scriptLang(txt, songCjk) || dflt; if (l) el.setAttribute('lang', l); return el; };
    function fillExtras(el, l) {
      [...el.children].forEach((c) => { if (c.classList.contains('xl') || c.classList.contains('bgv')) c.remove(); });
      const tl = T.cfg.get('trlang');
      if (l.rm) el.append(tag(h('span', 'xl xr', l.rm), l.rm, 'en'));
      if (l.tr) el.append(tag(h('span', 'xl', l.tr), l.tr, tl));
      if (l.bg && l.bg.text) {
        const bt = tag(h('span', 'bgt'), l.bg.text, '');
        if (l.bg.words && l.bg.words.length && l.bg.words.every((w) => w.s >= 0)) {
          l.bg.words.forEach((w, i) => { bt.append(w.el = h('span', 'w', w.t)); w.state = null; if (i < l.bg.words.length - 1) bt.append(' '); });
        } else bt.textContent = l.bg.text;
        const b = h('span', 'bgv', bt);
        if (l.bg.rm) b.append(tag(h('span', 'xl xr', l.bg.rm), l.bg.rm, 'en'));
        if (l.bg.tr) b.append(tag(h('span', 'xl', l.bg.tr), l.bg.tr, tl));
        el.append(b);
      }
    }
    function refresh(list) {
      if (srcLines !== list || !lines) return;
      lines.forEach((l, i) => { if (!l.gap && lineEls[i]) fillExtras(lineEls[i], l); });
      if (!lines.plainOnly) scrollTo(active >= 0 ? active : Math.max(0, lines.findIndex((l) => l.s > pos())), false);
    }
    // Pauses where nobody sings (the intro, an instrumental break) become lines of their own: three dots.
    const GAP_INTRO = 2500, GAP_MID = 4000, GAP_LEAD = 350;
    function withGaps(list) {
      const out = [];
      let prevEnd = 0, prevDuet = false;
      list.forEach((l, i) => {
        if (l.s >= 0) {
          const room = l.s - prevEnd;
          if (room >= (i === 0 ? GAP_INTRO : GAP_MID)) {
            out.push({ gap: true, s: prevEnd + (i === 0 ? 0 : 250), e: l.s - GAP_LEAD, words: [], duet: i === 0 ? !!l.duet : prevDuet });
          }
          prevEnd = Math.max(prevEnd, l.e >= 0 ? l.e : l.s, l.bg && l.bg.e ? l.bg.e : 0);
          prevDuet = !!l.duet;
        }
        out.push(l);
      });
      return out;
    }
    let srcLines = null;
    // Who wrote it: Apple's TTML songwriters, else the catalogue's composer; and where the lyrics came from.
    function credits(list, source) {
      const a = (P().nowPlayingItem && P().nowPlayingItem.attributes) || {};
      let writers = (list.writers && list.writers.length) ? list.writers
        : String(a.composerName || '').split(/\s*(?:,|&| y | and | e | et | und )\s*/).map((x) => x.trim()).filter(Boolean);
      writers = [...new Set(writers)];
      const rows = [];
      if (writers.length) rows.push(h('div', null, T.t('Авторы: ') + writers.join(', ')));
      if (source) rows.push(h('div', null, T.t('Текст: ') + source));
      return rows.length ? h('div', 'lcred', ...rows) : null;
    }
    function showLyrics(src, info) {
      srcLines = src;
      const plainOnly = src.every((l) => !(l.s >= 0));
      const list = plainOnly ? src.slice() : withGaps(src);
      lines = list;
      list.plainOnly = plainOnly;
      active = -1;
      // One CJK variant for the whole song: kana anywhere → Japanese, else hangul → Korean, else Chinese.
      const all = list.map((l) => l.words.length ? l.words.map((w) => w.t).join('') : l.text || '').join('');
      songCjk = /[぀-ヿ]/.test(all) ? 'ja' : /[가-힯]/.test(all) ? 'ko' : '';
      lineEls = list.map((l) => {
        if (l.gap) return h('div', 'ln gap' + (l.duet ? ' duet' : ''), h('i'), h('i'), h('i'));
        const el = h('div', 'ln' + (l.duet ? ' duet' : '') + (l.s >= 0 ? '' : ' plain') + (l.words.length ? '' : ' lt') + (l.back ? ' back' : ''));
        const body = l.words.length ? l.words.map((w) => w.t).join(' ') : l.text;
        const lg = scriptLang(body, songCjk);
        if (lg) el.setAttribute('lang', lg);
        if (l.words.length) l.words.forEach((w, i) => { el.append(w.el = h('span', 'w', w.t)); if (i < l.words.length - 1) el.append(' '); });
        else el.append(l.text);
        fillExtras(el, l);
        return el;
      });
      const cred = credits(src, info && info.source);
      lyr.replaceChildren(...lineEls, ...(cred ? [cred] : []));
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
      const items = (P().queue && P().queue.items) || [], at = (P().queue && P().queue.position) || 0;
      const next = items.slice(at + 1, at + 7);
      // Below the pane's soft top edge (the mask is opaque from 17 %), so the title reads whole.
      lyr.style.transition = 'none';
      lyr.style.transform = 'translateY(' + Math.round((right.clientHeight || window.innerHeight * 0.79) * 0.2) + 'px)';
      lyr.replaceChildren(next.length ? h('div', 'upn', h('h3', null, T.t('Далее')), next.map((it) =>
        h('div', 'qi', h('div', 'qa', it.title || (it.attributes && it.attributes.name) || ''),
          h('div', 'qb', it.artistName || (it.attributes && it.attributes.artistName) || '')))) : '');
    }

    function scrollTo(i, animate) {
      const el = lineEls[i];
      const y = el ? el.offsetTop - (s.el.clientHeight * (std ? 0.47 : 0.38) - right.offsetTop) : 0;
      lyr.style.transition = animate === false ? 'none' : '';
      lyr.style.transform = 'translateY(' + (-y) + 'px)';
    }

    // Lyrics without timing: they glide up slowly, one linear move that ends together with the song.
    function plainScroll() {
      if (!lines || !lines.plainOnly) return;
      const dur = (P().currentPlaybackDuration || 0) * 1000;
      const first = lineEls[0] ? lineEls[0].offsetTop : 0, anchorY = s.el.clientHeight * (std ? 0.47 : 0.38) - right.offsetTop;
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

    const wordsOf = (l) => l.bg && l.bg.words && l.bg.words.length && l.bg.words[0].el ? l.words.concat(l.bg.words) : l.words;

    // Light the line and words due now, then sleep until the next word or line changes anything.
    function tick() {
      clearTimeout(tickTimer);
      if (!lines || s.el.hidden) return;
      if (lines.plainOnly) return plainScroll();
      lyr.classList.toggle('paused', !playing());
      const t = pos() + LEAD_MS + T.lyr.delay();
      let passed = -1;
      for (let i = 0; i < lines.length; i++) { if (lines[i].s >= 0 && lines[i].s <= t) passed = i; else if (lines[i].s > t) break; }
      const L = lines[passed];
      const now = L && t <= Math.max(L.e, L.bg ? L.bg.e || 0 : 0) + 250 ? passed : -1;
      if (now !== active) {
        if (active >= 0) {
          lineEls[active].classList.remove('act');
          wordsOf(lines[active]).forEach((w) => { if (!w.el) return; w.state = null; w.el.className = 'w'; w.el.style.transition = ''; w.el.style.backgroundPosition = ''; });
        }
        active = now;
        lineEls.forEach((el, i) => el.classList.toggle('past', i < passed && i !== active));
        if (active >= 0) {
          const A = lines[active], el = lineEls[active];
          if (A.gap) {
            // Each dot lights over a third of the pause; joined midway (a seek), they start from there.
            const d = Math.max(300, A.e - A.s), done = Math.max(0, t - A.s);
            el.style.setProperty('--gd', Math.round(d / 3) + 'ms');
            [...el.children].forEach((dot, k) => { dot.style.animationDelay = Math.round(k * d / 3 - done) + 'ms'; });
            el.classList.remove('act');
            void el.offsetWidth;                                 // restart the animation
          }
          el.classList.add('act');
        }
        if (passed >= 0) { blurAround(active >= 0 ? active : passed); scrollTo(active >= 0 ? active : passed); }
      }
      let next = Infinity;
      if (active >= 0) {
        for (const w of wordsOf(lines[active])) {
          if (!w.el || !w.el.isConnected) continue;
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
      const np = P().nowPlayingItem;
      empty.hidden = !!np;
      head.hidden = right.hidden = foot.hidden = !np;
      if (!np) return;
      const a = np.attributes || {};
      const key = np.id + '|' + (a.name || np.title);
      const art = a.artwork || np.artwork;
      const traits = a.audioTraits || np.audioTraits || [];
      const lost = P() === T.nat && T.nat.noAtmos;          // the Atmos stream failed: playing in AAC now
      const atmNow = !lost && (traits.includes('atmos') || traits.includes('spatial'));
      if (atmNow) atm.hidden = false;
      swapText(ti, a.name || np.title || '');
      swapText(ar, a.artistName || np.artistName || a.curatorName || '');
      live.hidden = !(np.isLiveRadioStation || (np.type === 'stations' && a.isLive) || np.playbackType === 4);
      if (lost) atm.hidden = true;
      if (key === itemKey) return;
      itemKey = key;
      atm.hidden = !atmNow;
      if (!atmNow && !lost) T.lyr.atmos(np).then((v) => { if (itemKey === key && !(P() === T.nat && T.nat.noAtmos)) atm.hidden = !v; });
      paintArtwork(art, np);
      favId = np.songId || (a.playParams && a.playParams.catalogId) || (/^\d+$/.test(np.id) ? np.id : '');
      bFav.classList.remove('on');
      bFav.hidden = !favId;
      loadInfo(favId, key);
      if (favId) T.isFavorite(favId).then((on) => { if (favId === (np.songId || (a.playParams && a.playParams.catalogId) || np.id)) bFav.classList.toggle('on', on); });
      sync();
      return loadLyrics();
    }

    // Lyrics only when switched on: otherwise nothing is fetched and nothing ticks (Up next fills the space).
    async function loadLyrics() {
      clearTimeout(tickTimer);
      lines = null;
      srcLines = null;
      lyricsId = '';
      lyr.replaceChildren();
      const np = P().nowPlayingItem;
      if (!np) return;
      if (!showLyr) return upNext();
      const a = np.attributes || {};
      const id = np.songId || (a.playParams && a.playParams.catalogId) || (/^\d+$/.test(np.id) ? np.id : '');
      lyricsId = id;
      const mine = ++loadSeq;
      const res = await T.lyr.load(np, (r) => { if (mine === loadSeq && lines && r.lines === srcLines) refresh(r.lines); });
      if (mine !== loadSeq || !showLyr) return;
      lyricsStamp = T.cfg.stamp;
      if (res && res.lines.length) return showLyrics(res.lines, res);
      upNext();
    }

    function sync() {
      bPlay.replaceChildren(T.icon(playing() ? 'pause' : 'play'));
      bShuffle.classList.toggle('on', !!P().shuffleMode);
      bRepeat.classList.toggle('on', !!P().repeatMode);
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
        const r = P().currentPlaybackTime || 0, turned = r === lastSecond + 1;
        if (r === lastSecond) return;
        lastSecond = r;
        at = turned ? r - 0.375 : r;                          // timeupdate comes every 250 ms: mid-window
        near = turned ? 200 : 650;
      }
      const off = Math.abs(pos() - at * 1000);
      if (off > near || performance.now() - lastAnchor > 5000) {
        anchor(at * 1000);
        lastAnchor = performance.now();
        if (off > 1000) { shownPos = -1; progress(); if (lines) { active = -1; lines.forEach((l) => wordsOf(l).forEach((w) => { w.state = null; })); } tick(); }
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
    const floaters = (std ? [head, right, cvbox] : [head, right, clock]).map((el) => {
      el.classList.add('float');
      return { mx: mover(el, 'x', FLOAT_X), my: mover(el, 'y', FLOAT_Y) };
    });
    const floatFrom = performance.now() - Math.random() * 3600e3;
    let driftTimer = 0;
    let lastFloat = [0, 0];
    function driftStep() {
      clearTimeout(driftTimer);
      if (s.el.hidden || !s.el.isConnected) return;
      const t = (performance.now() - floatFrom) / 1000;
      const x = FLOAT_X * Math.sin(2 * Math.PI * t / FLOAT_PX), y = FLOAT_Y * Math.sin(2 * Math.PI * t / FLOAT_PY + 1.3);
      const still = vidEl && vidEl.classList.contains('on');   // the cover box (std) / everything (full) holds still while the video plays: no repaint of the masked lyrics per tick
      if (!still) lastFloat = [x, y];
      if (!still || std) floaters.forEach((f, i) => { if (std && still && i === 2) { f.mx(lastFloat[0]); f.my(lastFloat[1]); } else { f.mx(x); f.my(y); } });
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
  T.screens.now = function (s, params) { return build(s, !T.cfg.get('full')); };
  T.onPlay = () => { T.calmNext = true; T.tab('now', true); };

  // ---------------------------------------------------------------- music videos: two players, one subtitle style
  // Settings → Video player chooses: 'musickit', Apple's own web player (MusicKit plays the video in its <video>
  // element, which this screen borrows while it is open), or 'native', the Media3 player behind the page.

  // ---- subtitle style (shared by both players and Settings)
  // font: one of SUB_FONTS, or 'custom' (Settings → Custom subtitle font: any font installed on the TV).
  const SUB_DEF = { font: 'sf', size: 30, weight: 500, color: '#FFFFFF', bg: 'rgba(0,0,0,0.55)', edge: 'shadow', pos: 'bottom' };
  const SUB_FONTS = [
    ['sf', 'SF Pro Display', '"SF Pro Display", Roboto, sans-serif'],
    ['sans', 'Roboto', 'Roboto, "Noto Sans", sans-serif'],
    ['condensed', 'Узкий', '"sans-serif-condensed", "Roboto Condensed", Roboto, sans-serif'],
    ['serif', 'С засечками', '"Noto Serif", "Droid Serif", serif'],
    ['mono', 'Моноширинный', '"Roboto Mono", "Droid Sans Mono", monospace'],
    ['casual', 'Непринуждённый', 'casual, "Coming Soon", cursive'],
    ['cursive', 'Рукописный', '"Dancing Script", cursive'],
    ['custom', 'Свой шрифт', null],
  ];
  const OLD_FONTS = { 'SF Pro Display': 'sf', Roboto: 'sans', Serif: 'serif', Monospace: 'mono' };   // earlier saved names
  const SUB_SIZES = [22, 26, 30, 34, 40, 48];
  const SUB_COLORS = [['Белый', '#FFFFFF'], ['Жёлтый', '#FFE600'], ['Голубой', '#7FE7FF'], ['Мятный', '#8CF5C0'], ['Розовый', '#FF8FA3']];
  const SUB_BGS = [['Нет', 'transparent'], ['Лёгкий', 'rgba(0,0,0,0.35)'], ['Средний', 'rgba(0,0,0,0.55)'], ['Плотный', 'rgba(0,0,0,0.8)'],
    ['Стекло', 'glass']];
  const SUB_EDGES = [['Тень', 'shadow'], ['Контур', 'outline'], ['Приподнятый', 'raised'], ['Нет', 'none']];
  const subListeners = new Set();

  function subGet() {
    let st = {};
    try { st = JSON.parse(localStorage.getItem('amtv.substyle') || '{}') || {}; } catch (e) {}
    st = Object.assign({}, SUB_DEF, st);
    if (OLD_FONTS[st.font]) st.font = OLD_FONTS[st.font];
    if (!SUB_FONTS.some((f) => f[0] === st.font)) st.font = SUB_DEF.font;
    return st;
  }
  function subSet(patch) {
    const st = Object.assign(subGet(), patch);
    try { localStorage.setItem('amtv.substyle', JSON.stringify(st)); } catch (e) {}
    subListeners.forEach((fn) => { try { fn(st); } catch (e) {} });
    return st;
  }
  const subFontCss = (st) => {
    if (st.font === 'custom') {
      const name = String(T.cfg.get('subfont') || '').replace(/["\;{}]/g, '').trim();
      return name ? '"' + name + '", ' + SUB_FONTS[0][2] : SUB_FONTS[0][2];
    }
    return (SUB_FONTS.find((f) => f[0] === st.font) || SUB_FONTS[0])[2];
  };
  const subFontName = (st) => (st.font === 'custom'
    ? (T.cfg.get('subfont') || T.t('Свой шрифт'))
    : T.t((SUB_FONTS.find((f) => f[0] === st.font) || SUB_FONTS[0])[1]));

  // Styles a subtitle line (el) and, if given, its box (position on screen).
  function subApply(el, box, st) {
    st = st || subGet();
    el.style.fontFamily = subFontCss(st);
    el.style.fontSize = st.size + 'px';
    el.style.fontWeight = String(st.weight);
    el.style.color = st.color;
    const glass = st.bg === 'glass';
    el.style.background = glass ? 'rgba(40,40,46,.45)' : st.bg;
    el.style.webkitBackdropFilter = el.style.backdropFilter = glass ? 'blur(24px) saturate(1.5)' : '';
    el.style.textShadow = st.edge === 'outline' ? '-2px -2px 0 #000, 2px -2px 0 #000, -2px 2px 0 #000, 2px 2px 0 #000, 0 2px 0 #000'
      : st.edge === 'shadow' ? '0 2px 10px rgba(0,0,0,.9), 0 0 2px rgba(0,0,0,.8)'
      : st.edge === 'raised' ? '1px 1px 0 rgba(0,0,0,.9), 2px 2px 0 rgba(0,0,0,.6)' : 'none';
    if (box) box.classList.toggle('top', st.pos === 'top');
  }
  const subSummary = (st) => {
    st = st || subGet();
    const edge = (SUB_EDGES.find((e) => e[1] === st.edge) || SUB_EDGES[0])[0];
    return subFontName(st) + ' · ' + st.size + ' px · ' + T.t(edge) + ' · ' + (st.pos === 'top' ? T.t('Сверху') : T.t('Снизу'));
  };

  // The style menu: each choice applies at once (a preview line shows it) and comes back to this menu.
  function subMenu(focusLabel) {
    const st = subGet();
    const back = (label) => () => subMenu(label);
    const pick = (title, opts, key, label) => T.menu(title, opts.map(([lb, v]) => ({
      label: T.t(lb), on: st[key] === v, run: () => { subSet({ [key]: v }); subMenu(label); } })));
    const L = {
      font: T.t('Шрифт'), size: T.t('Размер'), weight: T.t('Начертание'), color: T.t('Цвет текста'),
      bg: T.t('Фон'), edge: T.t('Края'), pos: T.t('Положение'),
    };
    T.menu(T.t('Стиль субтитров'), [
      { label: L.font + ': ' + subFontName(st), run: () => T.menu(L.font, SUB_FONTS.map(([id, name]) => ({
        label: id === 'custom' ? T.t(name) + (T.cfg.get('subfont') ? ': ' + T.cfg.get('subfont') : ' — ' + T.t('задаётся в Настройках')) : T.t(name),
        on: st.font === id, run: () => { subSet({ font: id }); subMenu(L.font); } }))) },
      { label: L.size + ': ' + st.size + ' px', run: () => pick(L.size, SUB_SIZES.map((v) => [v + ' px', v]), 'size', L.size) },
      { label: L.weight + ': ' + (st.weight >= 700 ? T.t('Жирный') : st.weight >= 500 ? T.t('Средний') : T.t('Обычный')),
        run: () => pick(L.weight, [['Обычный', 400], ['Средний', 500], ['Жирный', 700]], 'weight', L.weight) },
      { label: L.color + ': ' + T.t((SUB_COLORS.find((c) => c[1] === st.color) || [st.color])[0]), run: () => pick(L.color, SUB_COLORS, 'color', L.color) },
      { label: L.bg + ': ' + T.t((SUB_BGS.find((c) => c[1] === st.bg) || ['Средний'])[0]), run: () => pick(L.bg, SUB_BGS, 'bg', L.bg) },
      { label: L.edge + ': ' + T.t((SUB_EDGES.find((c) => c[1] === st.edge) || SUB_EDGES[0])[0]), run: () => pick(L.edge, SUB_EDGES, 'edge', L.edge) },
      { label: L.pos + ': ' + (st.pos === 'top' ? T.t('Сверху') : T.t('Снизу')), run: () => pick(L.pos, [['Снизу', 'bottom'], ['Сверху', 'top']], 'pos', L.pos) },
      { label: T.t('Сбросить стиль'), run: () => { try { localStorage.removeItem('amtv.substyle'); } catch (e) {} subSet({}); subMenu(); } },
    ]);
    subPreview(true);
    if (focusLabel) {
      const el = [...T.root.querySelectorAll('.menu .mi')].find((m) => m.textContent.startsWith(focusLabel));
      if (el) T.focus(el);
    }
  }

  // A sample line over everything while the style menu is open.
  let prevEl = null, prevTimer = 0;
  function subPreview(on) {
    if (!prevEl) {
      prevEl = h('div', 'subprev', h('span', 'subtxt', T.t('Так будут выглядеть субтитры')));
      // Inside the app's own layer: there it gets its styles (hidden unless .on). On document.body it had
      // none, so the sample line stayed on screen over the video after the menu closed.
      T.root.append(prevEl);
      subListeners.add(() => subApply(prevEl.firstChild, prevEl));
    }
    subApply(prevEl.firstChild, prevEl);
    prevEl.classList.toggle('on', !!on);
    clearInterval(prevTimer);
    // hidden again once the menu has closed
    if (on) prevTimer = setInterval(() => { if (!T.root.querySelector('.menu')) { prevEl.classList.remove('on'); clearInterval(prevTimer); } }, 300);
  }

  T.subStyle = { get: subGet, set: subSet, apply: subApply, summary: subSummary, menu: () => subMenu(),
    listen(fn) { subListeners.add(fn); return () => subListeners.delete(fn); } };

  T.css(`
.vp-scr, .vp-scr .vwrap { background: transparent !important; }
.vp-scr.mkv, .vp-scr.mkv .vwrap { background: #000 !important; }
.vp-scr .vwrap { position: absolute; inset: 0; overflow: hidden; z-index: 0; }
/* What fills the screen around a picture that is not 16:9: a colour, or the video's cover, blurred.
   Built-in player: a layer over the surface with a hole where the picture is. MusicKit: under the <video>. */
.vp-scr .vbars { position: absolute; inset: 0; overflow: hidden; pointer-events: none; background: #000; }
.vp-scr .vbars.gray { background: #26262a; }
.vp-scr .vbars.white { background: #f2f2f4; }
.vp-scr .vbars .vbart { position: absolute; inset: -80px; background: center / cover no-repeat; display: none;
  filter: blur(48px) brightness(.58) saturate(1.25); }
.vp-scr .vbars.blur .vbart { display: block; }
/* the controls fill the screen above the picture: .page is its own layer (will-change), and MusicKit's
   borrowed <video> used to paint over all of it */
.vp-scr .page { position: absolute; inset: 0; padding: 0; z-index: 5; transition: none; will-change: auto; }
.vp-scr .vposter { position: absolute; inset: -40px; background-size: cover; background-position: center; filter: blur(40px) brightness(.55) saturate(1.3);
  transform: scale(1.08); transition: opacity .8s ease; }
.vp-scr .vposter.gone { opacity: 0; }
.vp-scr .vload { position: absolute; left: 50%; top: 50%; transform: translate(-50%,-50%); display: flex; flex-direction: column; align-items: center; gap: 18px;
  font-size: 16px; color: rgba(255,255,255,.8); transition: opacity .4s ease; z-index: 3; }
.vp-scr .vload.gone { opacity: 0; pointer-events: none; }
.vp-scr .vload > div:last-child { white-space: pre-line; text-align: center; max-width: 70vw; line-height: 1.5; }
.vp-scr .vload .ring { width: 44px; height: 44px; border-radius: 50%; border: 3px solid rgba(255,255,255,.18); border-top-color: #fff; animation: vpspin .9s linear infinite; }
@keyframes vpspin { to { transform: rotate(360deg); } }
.vp-scr .subbox, .subprev { position: absolute; left: 8%; right: 8%; bottom: 96px; text-align: center; pointer-events: none; z-index: 4; transition: bottom .3s ease, top .3s ease; }
.vp-scr .subbox.top, .subprev.top { bottom: auto; top: 64px; }
.vp-scr.idle .subbox:not(.top) { bottom: 56px; }
.vp-scr .subtxt, .subprev .subtxt { display: inline-block; padding: 6px 18px; border-radius: 10px; line-height: 1.32; white-space: pre-wrap; }
.vp-scr .subtxt:empty { display: none; }
.subprev { position: fixed; z-index: 40; opacity: 0; transform: translateY(8px); transition: opacity .25s ease, transform .25s ease; }
.subprev.on { opacity: 1; transform: none; }
.vp-scr .osd { position: absolute; inset: 0; z-index: 5; display: flex; flex-direction: column; justify-content: space-between;
  padding: 36px 56px 42px; background: linear-gradient(180deg, rgba(0,0,0,.72) 0%, transparent 28%, transparent 62%, rgba(0,0,0,.85) 100%);
  transition: opacity .35s ease; }
.vp-scr.idle .osd { opacity: 0; pointer-events: none; }
.vp-scr .vtop { display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; }
.vp-scr .vtitle { font-size: 28px; font-weight: 700; }
.vp-scr .vsub { font-size: 16px; color: rgba(255,255,255,.72); margin-top: 4px; }
.vp-scr .vengine { font-size: 11px; font-weight: 600; letter-spacing: .08em; text-transform: uppercase; color: rgba(255,255,255,.7);
  padding: 5px 11px; border-radius: 999px; background: rgba(255,255,255,.12); -webkit-backdrop-filter: blur(18px); backdrop-filter: blur(18px); white-space: nowrap; }
.vp-scr .vctrls { display: flex; align-items: center; gap: 14px; margin-bottom: 14px; }
.vp-scr .vbar { height: 6px; border-radius: 99px; background: rgba(255,255,255,.28); overflow: hidden; }
.vp-scr .f.focus .vbar, .vp-scr .f:focus .vbar { height: 8px; }
.vp-scr .vfill { height: 100%; background: #fff; transform-origin: 0 50%; transform: scaleX(0); }
.vp-scr .vtime { display: flex; justify-content: space-between; font-size: 13px; color: rgba(255,255,255,.75); margin-top: 8px; }
`);

  // ---- the parts both players share: on-screen controls, idle fade, subtitle line, menus
  function videoShell(s, item, engineLabel, ctl) {
    const a = item.attributes || {};
    s.el.classList.add('full', 'vp-scr');
    s.ghostNav = true;

    const subTxt = h('span', 'subtxt');
    const subBox = h('div', 'subbox', subTxt);
    const vWrap = h('div', 'vwrap');
    subApply(subTxt, subBox);
    const barsArt = h('div', 'vbart');
    if (a.artwork) barsArt.style.backgroundImage = 'url("' + T.art(a.artwork, 640) + '")';
    const bars = h('div', 'vbars ' + (T.cfg.get('videoBars') || 'black'), barsArt);
    vWrap.append(bars);
    // r: the picture's rectangle on screen (built-in player); none: fill everything (MusicKit, under its video).
    const setBars = (r) => {
      bars.className = 'vbars ' + (T.cfg.get('videoBars') || 'black');
      if (!r) { bars.style.clipPath = ''; bars.hidden = false; return; }
      const W = r.W || 1, H = r.H || 1;
      if (r.x <= 0 && r.y <= 0 && r.w >= W && r.h >= H) { bars.hidden = true; return; }   // nothing around it
      const L = Math.max(0, r.x / W * 100), T0 = Math.max(0, r.y / H * 100);
      const R = Math.min(100, (r.x + r.w) / W * 100), B = Math.min(100, (r.y + r.h) / H * 100);
      const p = (x, y) => x.toFixed(3) + '% ' + y.toFixed(3) + '%';
      bars.style.clipPath = 'polygon(evenodd, 0% 0%, 100% 0%, 100% 100%, 0% 100%, 0% 0%, '
        + [p(L, T0), p(R, T0), p(R, B), p(L, B), p(L, T0)].join(', ') + ')';
      bars.hidden = false;
    };
    s.off.push(T.subStyle.listen(() => subApply(subTxt, subBox)));

    const bPlay = h('div', { class: 'btn red f', onok: () => ctl.toggle() }, T.icon('pause'), T.t('Пауза'));
    const bQual = ctl.qualityMenu ? h('div', { class: 'btn f', onok: ctl.qualityMenu }, T.t('Качество')) : null;
    // Picture: the whole frame in its own proportions, zoomed to fill (cropped), or stretched. Remembered.
    const SCALES = [['fit', 'Оригинал'], ['zoom', 'Увеличить (обрезать)'], ['stretch', 'Растянуть']];
    const scaleName = (m) => T.t((SCALES.find((x) => x[0] === m) || SCALES[0])[1]);
    const bScale = ctl.setScale ? h('div', { class: 'btn f', onok: () => T.menu(T.t('Формат кадра'), SCALES.map(([m, lb]) => ({
      label: T.t(lb), on: (T.cfg.get('videoScale') || 'fit') === m,
      run: () => { T.cfg.set('videoScale', m); ctl.setScale(m); bScale.textContent = scaleName(m); T.toast(T.t('Формат кадра') + ': ' + scaleName(m)); },
    }))) }, scaleName(T.cfg.get('videoScale') || 'fit')) : null;
    if (ctl.setScale) ctl.setScale(T.cfg.get('videoScale') || 'fit');
    const bSub = h('div', { class: 'btn f', onok: () => {
      const tracks = ctl.subtitleTracks();
      const items = [{ label: T.t('Выключены'), on: ctl.subtitle() === -1, run: () => { ctl.setSubtitle(-1); subTxt.textContent = ''; } }]
        .concat(tracks.map((tr) => ({ label: tr.label, on: ctl.subtitle() === tr.index, run: () => ctl.setSubtitle(tr.index) })));
      if (!tracks.length) items.push({ label: T.t('У этого видео нет субтитров'), run: () => {} });
      items.push({ label: T.t('Стиль субтитров…'), run: () => subMenu() });
      T.menu(T.t('Субтитры'), items);
    } }, T.t('Субтитры'));
    const vFill = h('div', 'vfill'), tCur = h('span', null, '0:00'), tTot = h('span', null, a.durationInMillis ? T.dur(a.durationInMillis) : '0:00');
    const prog = h('div', { class: 'f row', onok: () => ctl.toggle() }, h('div', 'vbar', vFill), h('div', 'vtime', tCur, tTot));
    prog._onkey = (k) => {
      if (k !== 'left' && k !== 'right') return false;
      ctl.seekBy(k === 'right' ? 10 : -10);
      return true;
    };

    const osd = h('div', 'osd',
      h('div', 'vtop', h('div', null, h('div', 'vtitle', T.title(item)), h('div', 'vsub', a.artistName || '')), h('div', 'vengine', engineLabel)),
      h('div', null, h('div', 'vctrls row', bPlay, bQual, bScale, bSub), prog));

    s.el.insertBefore(vWrap, s.page);
    s.el.insertBefore(subBox, s.page);
    s.page.append(osd);

    let idleT = 0;
    const wake = () => {
      s.el.classList.remove('idle');
      clearTimeout(idleT);
      idleT = setTimeout(() => s.el.classList.add('idle'), 5000);
    };
    s.onkey = (k) => {
      if (k === 'back') return false;
      if (s.el.classList.contains('idle')) { wake(); return k === 'ok'; }
      wake();
      return false;
    };
    s.off.push(() => clearTimeout(idleT));

    return {
      vWrap, subTxt, wake, setBars, bars,
      progress(posMs, durMs) {
        const f = durMs > 0 ? Math.min(1, posMs / durMs) : 0;
        vFill.style.transform = 'scaleX(' + f.toFixed(4) + ')';
        tCur.textContent = T.dur(posMs);
        if (durMs > 0) tTot.textContent = T.dur(durMs);
      },
      playing(on) { bPlay.replaceChildren(T.icon(on ? 'pause' : 'play'), on ? T.t('Пауза') : T.t('Смотреть')); },
      cue(text) { subTxt.textContent = text || ''; },
    };
  }

  // ---- MusicKit: Apple's web player plays the video; this screen shows its <video> element and drives it.
  function musicKitVideo(s, item) {
    const mk = T.mk();
    const a = item.attributes || {};
    s.el.classList.add('mkv');
    if (T.stopNativeAudio) T.stopNativeAudio();
    // The app refuses the site's animated-artwork video (page.js, MainActivity) and music videos come from
    // the very same host and path: without this the video never got a single segment and kept loading.
    const segments = (on) => {
      window.__amtvVideo = on;
      try { T.native.videoSegments && T.native.videoSegments(on); } catch (e) {}
    };
    segments(true);

    let video = null, home = null, homeStyle = null, tracks = [], curSub = -1, dropped = false, fitMode = 'contain';
    const ui = videoShell(s, item, 'MusicKit', {
      toggle: () => { try { mk.playbackState === 2 ? mk.pause() : mk.play(); } catch (e) {} },
      seekBy: (d) => { try { mk.seekToTime(Math.max(0, (mk.currentPlaybackTime || 0) + d)); } catch (e) {} },
      subtitleTracks: () => tracks,
      subtitle: () => curSub,
      setSubtitle: (i) => setSub(i),
      qualityMenu: () => qualityMenu(),
      setScale: (m) => { fitMode = m === 'zoom' ? 'cover' : m === 'stretch' ? 'fill' : 'contain'; if (video) video.style.objectFit = fitMode; },
    });
    const engineEl = s.el.querySelector('.vengine');

    const poster = h('div', 'vposter');
    if (a.artwork) poster.style.backgroundImage = 'url("' + T.art(a.artwork, 1280) + '")';
    const loader = h('div', 'vload', h('div', 'ring'), h('div', null, T.t('Загрузка видео…')));
    ui.vWrap.append(poster, loader);

    // MusicKit's current player and its media element (its private fields differ between builds: several are tried).
    function mediaElement() {
      try {
        const mip = mk._mediaItemPlayback;
        const p = mip && (mip._currentPlayer || (mip.getCurrentPlayer && mip.getCurrentPlayer()));
        const cands = p ? [p._targetElement, p.targetElement, p.video, p._video, p.mediaElement, p._mediaElement] : [];
        const v = cands.find((c) => c && c.tagName === 'VIDEO');
        if (v) return v;
      } catch (e) {}
      const byId = document.getElementById('apple-music-video-player');
      return byId && byId.tagName === 'VIDEO' ? byId : null;
    }

    function adopt(v) {
      if (!v || v === video || dropped) return;
      video = v;
      home = { parent: v.parentNode, next: v.nextSibling };
      homeStyle = v.getAttribute('style');
      v.setAttribute('style', 'position:absolute;inset:0;width:100%;height:100%;object-fit:' + fitMode + ';background:transparent');
      v.removeAttribute('controls');
      ui.vWrap.insertBefore(v, loader);
      v.addEventListener('timeupdate', onTime);
      if (v.textTracks) {
        v.textTracks.addEventListener('addtrack', readTracks);
        v.textTracks.addEventListener('removetrack', readTracks);
      }
      v.addEventListener('playing', reveal);
      if (!v.paused) reveal();
      readTracks();
    }
    let shown = false;
    function reveal() { shown = true; poster.classList.add('gone'); loader.classList.add('gone'); }
    function fail(msg) {
      if (shown || dropped) return;
      loader.firstChild.hidden = true;
      loader.lastChild.textContent = msg;
      ui.wake();
    }

    // Subtitles: the element's text tracks, drawn by this screen (track mode 'hidden') so the style applies.
    function readTracks() {
      if (!video || !video.textTracks) return;
      tracks = [...video.textTracks].map((t, i) => ({ t, i }))
        .filter(({ t }) => t.kind === 'subtitles' || t.kind === 'captions')
        .map(({ t, i }) => ({ index: i, label: t.label || (t.language ? t.language.toUpperCase() : T.t('Дорожка') + ' ' + (i + 1)) }));
    }
    function onCue(e) {
      const t = e.target;
      const cues = t.activeCues ? [...t.activeCues] : [];
      ui.cue(cues.map((c) => String(c.text || '').replace(/<[^>]+>/g, '')).join('\n'));
    }
    function setSub(i) {
      if (!video || !video.textTracks) return;
      [...video.textTracks].forEach((t, j) => {
        t.removeEventListener('cuechange', onCue);
        t.mode = j === i ? 'hidden' : 'disabled';
      });
      curSub = i;
      ui.cue('');
      if (i >= 0 && video.textTracks[i]) video.textTracks[i].addEventListener('cuechange', onCue);
    }

    // Some builds fire no 'playing' on the borrowed element: moving pictures are proof enough.
    function onTime() { if (video && video.currentTime > 0.2 && !video.paused) reveal(); }

    // ---- Resolution. MusicKit plays the video with hls.js, which caps the level to the size of the element
    // (it was hidden, 0×0, when the stream started) and starts from a low bandwidth guess: the picture
    // stayed at the bottom rung. Its instance is found (hooked when hls.js is global, else looked for on
    // MusicKit's player), the cap is lifted and the best level up to 1080p is asked for at once.
    const MAX_AUTO = 1080;
    let hls = null, quality = 'auto';
    function hookHls() {
      const H = window.Hls;
      if (!H || !H.prototype || H.prototype.__amtvHooked) return;
      const attach = H.prototype.attachMedia;
      H.prototype.attachMedia = function (media) { window.__amtvHlsLast = this; return attach.apply(this, arguments); };
      H.prototype.__amtvHooked = true;
    }
    const isHls = (o) => !!o && typeof o === 'object' && Array.isArray(o.levels) && 'autoLevelCapping' in o && 'currentLevel' in o;
    function findHls() {
      if (isHls(window.__amtvHlsLast) && window.__amtvHlsLast.media === video) return window.__amtvHlsLast;
      try {
        const mip = mk._mediaItemPlayback;
        const p = mip && (mip._currentPlayer || (mip.getCurrentPlayer && mip.getCurrentPlayer()));
        const seen = new Set();
        const walk = (o, depth) => {
          if (!o || typeof o !== 'object' || seen.has(o) || depth > 3) return null;
          seen.add(o);
          if (isHls(o)) return o;
          for (const k of Object.keys(o)) {
            let v;
            try { v = o[k]; } catch (e) { continue; }
            if (v && typeof v === 'object' && !(v instanceof Node) && !ArrayBuffer.isView(v)) {
              const r = walk(v, depth + 1);
              if (r) return r;
            }
          }
          return null;
        };
        return walk(p, 0) || walk(mip, 1);
      } catch (e) { return null; }
    }
    const levelsOf = (x) => (x && x.levels || []).map((l, i) => ({ i, h: l.height || 0, br: l.bitrate || 0 }));
    function bestUnder(x, maxH) {
      let best = -1, bh = -1, bb = -1;
      for (const l of levelsOf(x)) {
        if (l.h > maxH) continue;
        if (l.h > bh || (l.h === bh && l.br > bb)) { best = l.i; bh = l.h; bb = l.br; }
      }
      return best;
    }
    function applyQuality() {
      if (!hls) return;
      try {
        if (hls.config) { hls.config.capLevelToPlayerSize = false; hls.config.ignoreDevicePixelRatio = true; }
        if (quality === 'auto') {
          const top = bestUnder(hls, MAX_AUTO);
          hls.autoLevelCapping = top;                       // ABR stays on, up to 1080p
          if (hls.currentLevel !== -1 && hls.manualLevel !== -1) hls.currentLevel = -1;
          if (top >= 0) hls.nextAutoLevel = top;           // and starts climbing from the top, not the bottom
        } else {
          const want = bestUnder(hls, Number(quality));
          hls.autoLevelCapping = -1;
          if (want >= 0) hls.currentLevel = want;          // manual: switch now
        }
      } catch (e) { console.log('amtv mk quality', e); }
    }
    function qualityMenu() {
      const hs = [...new Set(levelsOf(hls).map((l) => l.h).filter(Boolean))].sort((a, b) => b - a);
      if (!hls || !hs.length) return T.toast(T.t('Качество пока недоступно'));
      T.menu(T.t('Качество видео'), ['auto'].concat(hs).map((q) => ({
        label: q === 'auto' ? T.t('Авто') + ' (≤ ' + MAX_AUTO + 'p)' : q + 'p',
        on: String(quality) === String(q),
        run: () => { quality = q; applyQuality(); T.toast(T.t('Качество видео') + ': ' + (q === 'auto' ? T.t('Авто') : q + 'p')); },
      })));
    }
    // What is on screen, next to the engine's name.
    const resTimer = setInterval(() => {
      if (!hls) { hookHls(); const x = findHls(); if (x) { hls = x; applyQuality(); } }
      if (engineEl && video && video.videoHeight) engineEl.textContent = 'MusicKit · ' + video.videoHeight + 'p';
    }, 1000);
    hookHls();

    const look = setInterval(() => { const v = mediaElement(); if (v) adopt(v); }, 250);
    const giveUp = setTimeout(() => {
      clearInterval(look);
      if (!video) fail(T.t('MusicKit не показал видео. Попробуйте встроенный плеер в Настройках.'));
    }, 20000);
    // Found but never started (no segments, a DRM refusal): say so instead of spinning for ever.
    const stall = setTimeout(() => fail(T.t('Видео не запускается. Попробуйте встроенный плеер в Настройках.')), 35000);

    T.on('playbackStateDidChange', () => {
      const st = mk.playbackState;
      ui.playing(st === 2);
      if (st === 2) { const v = mediaElement(); if (v) adopt(v); reveal(); }
      if (st === 10 || st === 5) ui.wake();                    // completed / ended: controls back
    }, s);
    T.on('playbackTimeDidChange', () => {
      ui.progress((mk.currentPlaybackTime || 0) * 1000, (mk.currentPlaybackDuration || 0) * 1000);
    }, s);

    const pp = a.playParams || {};
    const id = /^\d+$/.test(item.id) ? item.id : (pp.catalogId || pp.id || item.id);
    T.nativeItem = null;
    (async () => {
      try {
        try { mk.shuffleMode = 0; } catch (e) {}
        await mk.setQueue({ musicVideo: id, startPlaying: true });
        if (mk.playbackState !== 2) await mk.play();
      } catch (e) {
        console.log('amtv mk video', e);
        fail(T.t('Не получилось включить') + ' · ' + T.plain(e && (e.errorCode || e.message) || e));
      }
    })();

    s.ondrop = () => {
      dropped = true;
      clearInterval(look);
      clearTimeout(giveUp);
      clearTimeout(stall);
      clearInterval(resTimer);
      if (video) {
        if (video.textTracks) [...video.textTracks].forEach((t) => t.removeEventListener('cuechange', onCue));
        video.removeEventListener('playing', reveal);
        video.removeEventListener('timeupdate', onTime);
      }
      try { mk.stop ? mk.stop() : mk.pause(); } catch (e) { try { mk.pause(); } catch (e2) {} }
      segments(false);
      // MusicKit keeps its element: back where it was, as it was.
      if (video && home) {
        if (homeStyle == null) video.removeAttribute('style'); else video.setAttribute('style', homeStyle);
        try { home.parent ? home.parent.insertBefore(video, home.next && home.next.parentNode === home.parent ? home.next : null) : video.remove(); } catch (e) {}
      }
    };
    ui.wake();
    T.ready(s);
  }

  // ---- Native: the Media3 player (MainActivity), drawn on a surface behind the page.
  function nativeVideo(s, item) {
    const mk = T.mk();
    try { if (mk && mk.playbackState === 2) mk.pause(); } catch (e) {}
    if (T.stopNativeAudio) T.stopNativeAudio();

    let curQuality = 'auto', curSub = -1, qualities = ['auto'], subTracks = [];
    const ui = videoShell(s, item, T.t('Встроенный'), {
      toggle: () => T.native.videoToggle && T.native.videoToggle(),
      seekBy: (d) => T.native.videoSeekDelta && T.native.videoSeekDelta(d),
      subtitleTracks: () => subTracks,
      subtitle: () => curSub,
      setSubtitle: (i) => { curSub = i; if (T.native.setSubtitleTrack) T.native.setSubtitleTrack(i); },
      setScale: (m) => { try { T.native.setVideoScale && T.native.setVideoScale(m); } catch (e) {} },
      qualityMenu: () => T.menu(T.t('Качество видео'), qualities.map((q) => ({
        // above 432p the TV's own Widevine level (L1) is used: Apple's L3 license allows only low resolutions
        label: q === 'auto' ? T.t('Авто') : q + 'p' + (Number(q) <= 432 ? ' · Widevine L3' : ''),
        on: String(curQuality) === String(q),
        run: () => {
          curQuality = q;
          if (T.native.setVideoQuality) T.native.setVideoQuality(q === 'auto' ? -1 : Number(q));
          T.toast(T.t('Качество видео') + ': ' + (q === 'auto' ? T.t('Авто') : q + 'p'));
        },
      }))),
    });

    // The picture is drawn on a surface behind the page: the poster and spinner cover the wait, and the
    // player's retries (other Widevine level, other stream) and a final error are said here, not in a toast.
    const a = item.attributes || {};
    const poster = h('div', 'vposter');
    if (a.artwork) poster.style.backgroundImage = 'url("' + T.art(a.artwork, 1280) + '")';
    const loader = h('div', 'vload', h('div', 'ring'), h('div', null, T.t('Загрузка видео…')));
    ui.vWrap.append(poster, loader);
    ui.bars.hidden = true;                                     // until the player says where the picture is
    let shown = false;
    const reveal = () => { shown = true; poster.classList.add('gone'); loader.classList.add('gone'); };
    const say = (text, spin) => {
      poster.classList.remove('gone'); loader.classList.remove('gone');
      loader.firstChild.hidden = !spin;
      loader.lastChild.textContent = text;
    };

    window.__amtvVideoEvent = (ev) => {
      if (!ev) return;
      if (ev.type === 'firstframe') reveal();
      else if (ev.type === 'vrect') ui.setBars(ev);
      else if (ev.type === 'retry') {
        shown = false;
        say(T.t('Пробую другой способ…') + ' (' + ev.step + '/' + ev.of + ')', true);
      } else if (ev.type === 'tracks') {
        qualities = ['auto'].concat(ev.heights || []);
        subTracks = ev.subtitles || [];
      } else if (ev.type === 'progress') {
        ui.progress(ev.pos, ev.dur);
      } else if (ev.type === 'state') {
        ui.playing(ev.playing);
        if (ev.playing && !shown) setTimeout(() => { if (!shown) reveal(); }, 1500);   // frames are on the surface
      } else if (ev.type === 'cue') {
        ui.cue(ev.text);
      } else if (ev.type === 'error') {
        // e.g. "ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED ← ...": the code alone on screen, the rest in Statistics
        // and in Settings → DRM diagnostics log.
        const code = String(ev.message || '').split(' ← ')[0].split(':')[0].replace(/^ERROR_CODE_/, '');
        say(T.t('Не получилось включить') + ' · ' + code + '\n' + T.t('Подробности: Настройки → Журнал диагностики DRM'), false);
        ui.wake();
      }
    };

    T.nativeItem = item;
    if (T.native.playVideo) {
      T.native.playVideo(JSON.stringify({
        id: item.id,
        storefront: T.sf(),
        devToken: mk.developerToken,
        userToken: mk.musicUserToken,
      }));
    } else {
      T.toast(T.t('Не получилось включить'));
    }

    s.ondrop = () => {
      delete window.__amtvVideoEvent;
      if (T.native.stopVideo) T.native.stopVideo();
    };
    ui.wake();
    T.ready(s);
  }

  T.screens.video = function (s, params) {
    const item = (params && params.item) || {};
    const native = T.cfg.get('videoEngine') === 'native' && !!T.native.playVideo;
    // Opened from the Now Playing switch: closing the video brings the song back where it was.
    if (params && params.resume) { const snap = params.resume; s.off.push(() => setTimeout(() => T.restorePlayback(snap), 450)); }
    return native ? nativeVideo(s, item) : musicKitVideo(s, item);
  };

  // ---------------------------------------------------------------- playback statistics (Settings → Playback statistics)
  // What is really playing: the native player (Media3) reports its formats once a second through __amtvStats;
  // otherwise MusicKit (the site's own web player, AAC over HLS) is asked directly.
  T.css(`
.stats { position: absolute; top: 24px; right: 24px; z-index: 30; min-width: 330px; max-width: 470px; pointer-events: none;
  padding: 14px 18px; border-radius: 14px; background: rgba(0,0,0,.74); border: 1px solid rgba(255,255,255,.14);
  font: 13px/1.45 ui-monospace, "SF Mono", "Roboto Mono", monospace; color: #fff; white-space: pre-wrap; }
.stats b { display: inline-block; min-width: 96px; color: rgba(255,255,255,.55); font-weight: 600; }
.stats .err { color: #ff8a8a; margin: 4px 0; word-break: break-word; }
.stats .hd { font-weight: 700; font-size: 14px; margin-bottom: 6px; color: #ff5a6e; }
`);
  const statsEl = h('div', 'stats');
  statsEl.hidden = true;
  T.root.append(statsEl);
  let nat = null, natAt = 0, statsTimer = 0;

  const kbps = (b) => b > 0 ? (b >= 1e6 ? (b / 1e6).toFixed(2) + ' Mbps' : Math.round(b / 1000) + ' kbps') : '';
  const AAC = { '40.2': 'AAC-LC', '40.5': 'HE-AAC', '40.29': 'HE-AAC v2', '40.42': 'xHE-AAC' };
  function audioCodec(f) {
    const m = f.mime || '', c = (f.codecs || '').toLowerCase();
    if (m === 'audio/alac' || c.startsWith('alac')) return 'ALAC (Lossless)';
    if (m === 'audio/eac3-joc' || /ec\+3|joc/.test(c)) return 'Dolby Atmos (E-AC-3 JOC)';
    if (m === 'audio/eac3' || c.startsWith('ec-3')) return 'Dolby Digital Plus (E-AC-3)';
    if (m === 'audio/ac3' || c.startsWith('ac-3')) return 'Dolby Digital (AC-3)';
    if (m === 'audio/ac4' || c.startsWith('ac-4')) return 'Dolby AC-4';
    if (m === 'audio/flac') return 'FLAC';
    if (/mp4a/.test(c) || /aac|mp4a/.test(m)) {
      const k = (c.match(/mp4a\.(40\.\d+)/) || [])[1];
      return AAC[k] || 'AAC';
    }
    return m || c || '?';
  }
  function videoCodec(f) {
    const m = f.mime || '', c = (f.codecs || '').toLowerCase();
    if (m === 'video/dolby-vision' || /^dv(h|a)/.test(c)) return 'Dolby Vision';
    if (m === 'video/hevc' || /^(hvc1|hev1)/.test(c)) return 'HEVC (H.265)';
    if (m === 'video/avc' || /^avc/.test(c)) return 'H.264 (AVC)';
    if (m === 'video/av01' || /^av01/.test(c)) return 'AV1';
    return m || c || '?';
  }
  const container = (f) => ({ 'audio/mp4': 'fMP4', 'video/mp4': 'fMP4', 'video/mp2t': 'MPEG-TS', 'audio/mpeg': 'MP3',
    'audio/aac': 'ADTS', 'application/x-mpegURL': 'HLS' })[f.container] || f.container || '';
  const chans = (n) => n === 1 ? 'mono' : n === 2 ? 'stereo' : n === 6 ? '5.1' : n === 8 ? '7.1' : n > 0 ? n + 'ch' : '';
  const traitsOf = (x) => ((x && x.attributes && x.attributes.audioTraits) || []).join(', ');

  // replaceChildren() would print a null as the text "null": empty rows are left out here.
  const setStats = (...kids) => statsEl.replaceChildren(...kids.filter((k) => k != null && k !== false));

  function row(label, ...parts) {
    const v = parts.filter((p) => p !== '' && p != null).join(' · ');
    return v ? h('div', null, h('b', null, label), v) : null;
  }

  function renderNative(e) {
    const a = e.audio || {}, v = e.video;
    const it = T.nativeItem;
    setStats(
      h('div', 'hd', T.t('Статистика воспроизведения')),
      row(T.t('Движок'), 'Media3 / ExoPlayer', e.engine === 'video' ? T.t('Видео') : T.t('Аудио'), e.playing ? '▶' : '❚❚', e.state),
      e.error ? h('div', 'err', e.error) : null,
      row(T.t('Источник'), e.source, 'HLS', a.drm || (v && v.drm) ? 'Widevine' : ''),
      it ? row('', T.title(it)) : null,
      row(T.t('Аудио'), a.pending ? '⏳' : '', a.mime ? audioCodec(a) : '', container(a), kbps(a.bitrate || a.avgBitrate || a.peakBitrate),
        a.sampleRate ? (a.sampleRate / 1000) + ' kHz' : '', chans(a.channels), a.lang || ''),
      a.codecs ? row('', 'codecs=' + a.codecs + (a.mime ? '  ' + a.mime : '')) : null,
      row(T.t('Декодер'), a.decoder),
      row(T.t('Вывод'), a.output),
      v ? row(T.t('Видео'), v.pending ? '⏳' : '', v.mime ? videoCodec(v) : (T.t('нет дорожки')), v.width ? v.width + '×' + v.height : '',
        v.fps > 0 ? (Math.round(v.fps * 100) / 100) + ' fps' : '', kbps(v.bitrate || v.avgBitrate || v.peakBitrate), v.mime ? (v.hdr || 'SDR') : '', container(v)) : null,
      v && v.codecs ? row('', 'codecs=' + v.codecs) : null,
      v ? row(T.t('Декодер'), v.decoder) : null,
      v ? row(T.t('Пропущено кадров'), String(v.dropped || 0)) : null,
      row(T.t('Сеть'), kbps(e.bandwidth), e.buffered != null ? T.t('Буфер') + ' ' + (e.buffered / 1000).toFixed(1) + ' s' : ''),
      row(T.t('Доступно'), traitsOf(it)));
  }

  function renderMusicKit() {
    const mk = T.mk(), np = mk && mk.nowPlayingItem;
    if (!np) { setStats(h('div', 'hd', T.t('Статистика воспроизведения')), h('div', null, T.t('Сейчас ничего не играет'))); return; }
    const br = Number(mk.bitrate) || 0;
    const states = ['none', 'loading', '▶', '❚❚', 'stopped', 'ended', 'seeking', '', 'waiting', 'stalled', 'completed'];
    setStats(
      h('div', 'hd', T.t('Статистика воспроизведения')),
      row(T.t('Движок'), 'MusicKit JS (web)', states[mk.playbackState] || String(mk.playbackState)),
      row(T.t('Источник'), 'HLS', 'fMP4', 'Widevine'),
      row('', T.title(np)),
      row(T.t('Аудио'), br && br <= 64 ? 'HE-AAC' : 'AAC-LC', br ? br + ' kbps' : '', 'stereo'),
      row(T.t('Доступно'), traitsOf(np)));
  }

  function tick() {
    if (!T.cfg.get('stats')) return;
    if (nat && Date.now() - natAt < 3000) renderNative(nat); else renderMusicKit();
  }
  window.__amtvStats = (e) => {
    if (!e || e.type !== 'stats') return;
    if (e.engine == null) { nat = null; } else { nat = e; natAt = Date.now(); }
    if (T.cfg.get('stats')) tick();
  };
  T.statsOn = (on) => {
    statsEl.hidden = !on;
    clearInterval(statsTimer);
    if (on) { tick(); statsTimer = setInterval(tick, 1000); }
  };
  T.statsOn(!!T.cfg.get('stats'));

})();
