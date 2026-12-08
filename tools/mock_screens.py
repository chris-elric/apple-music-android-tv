"""Mock screenshots for the README and the release page (placeholders until real captures replace them).

Run: python3 tools/mock_screens.py <repo>       (needs Playwright with Chrome; Inter font installed)
Every screen is plain HTML/CSS in the app's look (dark tinted field, glass pill, SF-like type) with invented
artists, titles and artwork (gradients), rendered at 1920x1080 and saved as JPEG in docs/screenshots/.
"""
import base64, os, sys
from playwright.sync_api import sync_playwright

REPO = sys.argv[1]
OUT = os.path.join(REPO, "docs", "screenshots")
os.makedirs(OUT, exist_ok=True)
ICON = base64.b64encode(open(os.path.join(REPO, "res/drawable-nodpi/splash_tile.png"), "rb").read()).decode()

BASE = """
* { box-sizing: border-box; margin: 0; padding: 0; }
html, body { width: 1920px; height: 1080px; overflow: hidden; background: #0b0b10; color: #f2f2f5;
  font-family: "Inter Display", Inter, system-ui, sans-serif; -webkit-font-smoothing: antialiased; letter-spacing: -.01em; }
.tint { position: absolute; inset: 0; background: radial-gradient(1200px 800px at 20% 10%, var(--t1, #3b2a6b) 0%, transparent 70%),
  radial-gradient(1000px 700px at 90% 90%, var(--t2, #1d2a5c) 0%, transparent 70%), #0b0b10; }
.nav { position: absolute; top: 34px; left: 50%; transform: translateX(-50%); display: flex; gap: 6px; padding: 8px;
  border-radius: 999px; background: rgba(255,255,255,.12); backdrop-filter: blur(30px); border: 1px solid rgba(255,255,255,.14); }
.nav span { padding: 12px 26px; border-radius: 999px; font-size: 24px; font-weight: 600; color: rgba(255,255,255,.78); }
.nav span.on { background: rgba(255,255,255,.92); color: #111; }
.art { border-radius: 14px; box-shadow: 0 18px 40px rgba(0,0,0,.45); }
.btn { display: inline-flex; align-items: center; gap: 12px; height: 64px; padding: 0 30px; border-radius: 999px; font-size: 25px; font-weight: 600;
  background: rgba(255,255,255,.16); backdrop-filter: blur(20px); color: #fff; }
.btn.red { background: #fa2d5a; }
.btn.focus { background: rgba(255,250,242,.96); color: #111; transform: scale(1.06); box-shadow: 0 12px 34px rgba(0,0,0,.4); }
.ic { width: 26px; height: 26px; fill: currentColor; }
.mono { font-family: "Roboto Mono", ui-monospace, monospace; }
.panel { position: absolute; border-radius: 22px; background: rgba(0,0,0,.74); border: 1px solid rgba(255,255,255,.14); padding: 26px 32px; }
.panel b { display: inline-block; min-width: 190px; color: rgba(255,255,255,.55); font-weight: 600; }
.panel .hd { font-weight: 700; color: #ff5a6e; margin-bottom: 10px; font-size: 26px; }
"""

PLAY = '<svg class="ic" viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>'
PAUSE = '<svg class="ic" viewBox="0 0 24 24"><path d="M6 5h4v14H6zm8 0h4v14h-4z"/></svg>'
SHUF = '<svg class="ic" viewBox="0 0 24 24"><path d="M10.6 9.2 5.4 4 4 5.4l5.2 5.2zM14.5 4l2 2L4 18.6 5.4 20 18 7.5l2 2V4zm.3 9.4-1.4 1.4 3.1 3.1L14.5 20H20v-5.5l-2 2z"/></svg>'
FIND = '<svg class="ic" viewBox="0 0 24 24"><path d="M15.5 14h-.8l-.3-.3A6.5 6.5 0 1 0 9.5 16a6.5 6.5 0 0 0 4.2-1.6l.3.3v.8l5 5 1.5-1.5zm-6 0a4.5 4.5 0 1 1 0-9 4.5 4.5 0 0 1 0 9z"/></svg>'
PERSON = '<svg class="ic" viewBox="0 0 24 24"><path d="M12 12a4 4 0 1 0-4-4 4 4 0 0 0 4 4zm0 2c-2.7 0-8 1.3-8 4v2h16v-2c0-2.7-5.3-4-8-4z"/></svg>'
MORE = '<svg class="ic" viewBox="0 0 24 24"><path d="M6 10a2 2 0 1 0 2 2 2 2 0 0 0-2-2zm6 0a2 2 0 1 0 2 2 2 2 0 0 0-2-2zm6 0a2 2 0 1 0 2 2 2 2 0 0 0-2-2z"/></svg>'


def art(a, b, c="#000", shape="circle"):
    """Placeholder artwork: a gradient with a soft shape (no real covers)."""
    deco = {"circle": f'radial-gradient(circle at 65% 40%, {c} 0 18%, transparent 19%)',
            "bars": f'repeating-linear-gradient(90deg, {c}55 0 14px, transparent 14px 40px)',
            "sun": f'radial-gradient(circle at 50% 120%, {c} 0 45%, transparent 46%)'}[shape]
    return f"background: {deco}, linear-gradient(135deg, {a}, {b});"


def page(body, extra_css="", t1="#3b2a6b", t2="#1d2a5c"):
    return f"<!doctype html><html><head><meta charset='utf-8'><style>{BASE}{extra_css}</style></head><body style='--t1:{t1};--t2:{t2}'>{body}</body></html>"


def nav(on):
    tabs = ["Home", "New", "Radio", "Library", "Search"]
    return '<div class="nav">' + "".join(f'<span class="{"on" if t == on else ""}">{t}</span>' for t in tabs) + '</div>'


# ---------------------------------------------------------------- screens
SPLASH = page(f"""
<div style="position:absolute;inset:0;background:#000"></div>
<div style="position:absolute;inset:0;filter:blur(90px);opacity:.75">
  <div style="position:absolute;left:470px;top:190px;width:620px;height:620px;border-radius:50%;background:#FF9A6B99"></div>
  <div style="position:absolute;left:1000px;top:420px;width:720px;height:720px;border-radius:50%;background:#3D7BFF99"></div>
  <div style="position:absolute;left:1060px;top:80px;width:520px;height:520px;border-radius:50%;background:#FF5CC888"></div>
  <div style="position:absolute;left:520px;top:520px;width:660px;height:660px;border-radius:50%;background:#C42BD977"></div>
</div>
<div style="position:absolute;left:50%;top:50%;transform:translate(-50%,-58%);display:flex;flex-direction:column;align-items:center">
  <img src="data:image/png;base64,{ICON}" style="width:256px;height:256px;border-radius:60px;box-shadow:0 30px 80px rgba(0,0,0,.55)">
  <div style="margin-top:44px;font-size:76px;font-weight:700;letter-spacing:-1.5px">encore</div>
  <div style="margin-top:48px;display:flex;gap:22px"><i style="width:18px;height:18px;border-radius:50%;background:#FF5CC8;opacity:.4"></i>
    <i style="width:18px;height:18px;border-radius:50%;background:#C42BD9"></i><i style="width:18px;height:18px;border-radius:50%;background:#FF5CC8;opacity:.4"></i></div>
  <div style="margin-top:34px;font-size:28px;color:#8a8a8e">Opening Apple Music…</div>
</div>""")

VIDEO_FRAME = """
<div style="position:absolute;inset:0;background:#000"></div>
<div style="position:absolute;top:0;bottom:0;left:240px;right:240px;overflow:hidden;
  background: radial-gradient(600px 400px at 30% 20%, #ffd38a 0%, transparent 60%), radial-gradient(700px 500px at 80% 30%, #ff4f8b 0%, transparent 60%),
  radial-gradient(900px 600px at 50% 110%, #2b1a5a 0%, transparent 70%), linear-gradient(180deg, #2a1440, #0d0820);">
  <div style="position:absolute;left:0;right:0;bottom:0;height:300px;background:linear-gradient(180deg,transparent,#000c)"></div>
  <div style="position:absolute;left:520px;bottom:120px;width:220px;height:560px;border-radius:110px 110px 20px 20px;background:#0a0612;opacity:.9"></div>
  <div style="position:absolute;left:575px;bottom:620px;width:110px;height:130px;border-radius:50%;background:#0a0612;opacity:.9"></div>
</div>"""

OSD = f"""
<div style="position:absolute;inset:0;background:linear-gradient(180deg,rgba(0,0,0,.72) 0%,transparent 28%,transparent 62%,rgba(0,0,0,.85) 100%)"></div>
<div style="position:absolute;left:112px;top:72px;right:112px;display:flex;justify-content:space-between;align-items:flex-start">
  <div><div style="font-size:56px;font-weight:700">Luz de Neón (Live Session)</div><div style="font-size:32px;color:rgba(255,255,255,.72);margin-top:8px">Ríos Altos</div></div>
  <div style="font-size:22px;font-weight:600;letter-spacing:.16em;text-transform:uppercase;color:rgba(255,255,255,.75);padding:10px 22px;border-radius:999px;background:rgba(255,255,255,.12)">Built-in · 1080p</div>
</div>
<div style="position:absolute;left:112px;right:112px;bottom:84px">
  <div style="display:flex;gap:28px;margin-bottom:28px">
    <span class="btn red">{PAUSE} Pause</span><span class="btn">Quality</span><span class="btn focus">Picture: Original</span><span class="btn">Subtitles</span></div>
  <div style="height:12px;border-radius:99px;background:rgba(255,255,255,.28);overflow:hidden"><div style="width:38%;height:100%;background:#fff"></div></div>
  <div style="display:flex;justify-content:space-between;font-size:26px;color:rgba(255,255,255,.75);margin-top:16px"><span>1:58</span><span>5:12</span></div>
</div>"""

VIDEO = page(VIDEO_FRAME + OSD + """
<div style="position:absolute;left:16%;right:16%;bottom:250px;text-align:center"><span style="display:inline-block;padding:12px 36px;border-radius:20px;
  background:rgba(0,0,0,.55);font-size:46px;font-weight:500;text-shadow:0 2px 10px rgba(0,0,0,.9)">y la ciudad se apaga despacio</span></div>""")

MENU_CSS = """.layer{position:absolute;inset:0;background:rgba(0,0,0,.6);display:flex;align-items:center;justify-content:center}
.menu{min-width:720px;border-radius:30px;padding:22px;background:rgba(40,40,46,.86);backdrop-filter:blur(30px);border:1px solid rgba(255,255,255,.12)}
.menu .hd{font-size:28px;color:rgba(255,255,255,.6);padding:12px 22px 18px;font-weight:600}
.menu .mi{font-size:32px;padding:20px 26px;border-radius:18px;display:flex;justify-content:space-between}
.menu .mi.on::after{content:'✓';color:#fa2d5a}
.menu .mi.focus{background:rgba(255,250,242,.96);color:#111}"""
PICTURE = page(VIDEO_FRAME + OSD + """
<div class="layer"><div class="menu"><div class="hd">Picture</div>
  <div class="mi on">Original</div><div class="mi focus">Zoom (crop)</div><div class="mi">Stretch</div></div></div>""", MENU_CSS)

NOWPLAY = page(f"""
<div style="position:absolute;inset:-80px;filter:blur(70px);background:radial-gradient(800px 600px at 25% 30%,#ff7a59,transparent 70%),
  radial-gradient(900px 700px at 80% 70%,#5a3cff,transparent 70%),radial-gradient(700px 600px at 70% 15%,#ff4fa3,transparent 70%),#1b1030"></div>
<div style="position:absolute;inset:0;background:rgba(0,0,0,.25)"></div>
<div class="art" style="position:absolute;left:150px;top:230px;width:620px;height:620px;border-radius:26px;{art('#ff8a5b','#7a3cff','#ffe1a8','sun')}"></div>
<div style="position:absolute;left:840px;top:560px;width:860px">
  <div style="font-size:86px;font-weight:700;line-height:1.05">Marea Lenta</div>
  <div style="font-size:42px;color:rgba(255,255,255,.75);margin-top:14px">Ríos Altos</div>
  <div style="margin-top:28px;display:inline-flex;align-items:center;gap:12px;padding:10px 20px;border-radius:12px;background:rgba(255,255,255,.14);font-size:24px;font-weight:700;letter-spacing:.04em">DOLBY ATMOS</div>
</div>
<div class="panel mono" style="right:60px;top:60px;width:900px;font-size:24px;line-height:1.55">
  <div class="hd">Playback statistics</div>
  <div><b>Engine</b>Media3 / ExoPlayer · Audio · ▶ · READY</div>
  <div><b>Source</b>enhancedHls (Atmos ec-3, KID patch) · HLS · Widevine</div>
  <div><b>Audio</b>Dolby Atmos (E-AC-3 JOC) · 768 kbps · 48 kHz · 5.1</div>
  <div><b>Output</b>Passthrough E-AC-3 · 48000 Hz</div>
  <div><b>Network</b>102.06 Mbps · Buffer 62.0 s</div>
  <div><b>Available</b>atmos, lossless, lossy-stereo, spatial</div>
</div>""", "", "#4a1f5c", "#1d2a7c")

DIAG = page(VIDEO_FRAME.replace("#ffd38a", "#9ad7ff") + f"""
<div class="panel mono" style="left:24px;bottom:24px;width:1240px;font-size:21px;line-height:1.5;background:rgba(10,10,14,.86)">
  <div style="color:#ff9f0a;font-weight:700;margin-bottom:8px;font-size:23px">Detailed playback diagnostics</div>
  <div>15:05:30.396 [VIDEO_TRY] 1/4 native level &lt;=1080p</div>
  <div>15:05:30.512 [DRM_LEVEL] video securityLevel=L1</div>
  <div>15:05:30.811 [INIT_KID] 1 init -&gt; kid=000000005c60</div>
  <div style="color:#30d158">15:05:30.920 [TENC_FIX] 1x 000…0 -&gt; 000000005c60</div>
  <div>15:05:31.108 [DRM_REQ] adam=1234567890 lib=false match=webPlayback</div>
  <div style="color:#30d158">15:05:31.290 [DRM_OK] match=webPlayback lic=839B</div>
  <div style="color:#30d158">15:05:31.517 [DRM_INJECT] OK kid=000000005c60 (224B)</div>
  <div style="color:#30d158">15:05:31.703 [VIDEO_OK] first frame (step 1/4)</div>
  <div>15:05:31.705 [VIDEO_SCALE] fit 1440x1080 -&gt; 1440x1080</div>
</div>""")

ARTIST = page(f"""
<div style="position:absolute;left:0;right:0;top:0;height:680px;overflow:hidden;
  background: radial-gradient(700px 500px at 60% 35%, #f2c6a0 0%, transparent 60%), radial-gradient(900px 600px at 20% 80%, #5c3b8a 0%, transparent 70%), linear-gradient(135deg,#3a2a52,#14101f)">
  <div style="position:absolute;left:58%;top:80px;width:360px;height:520px;border-radius:180px 180px 40px 40px;background:#1a1222;opacity:.75"></div>
  <div style="position:absolute;inset:0;background:linear-gradient(180deg,rgba(0,0,0,.45) 0%,rgba(0,0,0,0) 26%),linear-gradient(180deg,rgba(12,12,14,0) 40%,rgba(12,12,14,.55) 70%,rgba(12,12,14,.96) 100%)"></div>
  <div style="position:absolute;left:112px;bottom:44px"><div style="font-size:108px;font-weight:800;letter-spacing:-2px">Ríos Altos</div>
    <div style="font-size:28px;color:rgba(255,255,255,.82);margin-top:16px">Guadalajara, México · 2016 · Alternativa</div></div>
</div>
<div style="position:absolute;left:112px;top:730px;width:1500px;font-size:25px;line-height:1.5;color:rgba(255,255,255,.7)">Una banda de guitarras luminosas y letras sobre ciudades que no duermen; sus sesiones en vivo se volvieron un clásico de la radio independiente.</div>
<div style="position:absolute;left:112px;top:850px;display:flex;gap:24px"><span class="btn red focus">{PLAY} Top Songs</span><span class="btn">{SHUF} Shuffle</span></div>
""", "", "#2b2140", "#1a1a2e")

ALBUM_ROWS = [("1", "Marea Lenta", "3:41"), ("2", "Luz de Neón", "4:05"), ("3", "Tren Nocturno", "3:12"), ("4", "Azotea", "2:58"),
              ("5", "Mar de Fondo", "4:44"), ("6", "Ciudad Dormida", "3:37")]
ALBUM = page(f"""<div class="tint"></div>
<div style="position:absolute;left:112px;top:150px;width:520px">
  <div class="art" style="width:520px;height:520px;{art('#ff8a5b','#7a3cff','#ffe1a8','sun')}"></div>
  <div style="font-size:46px;font-weight:700;margin-top:34px">Marea Lenta</div>
  <div style="font-size:30px;color:#ff6b8a;margin-top:8px">Ríos Altos</div>
  <div style="font-size:24px;color:rgba(255,255,255,.55);margin-top:10px">2025 · Alternativa · 11 songs</div>
</div>
<div style="position:absolute;left:720px;top:150px;right:112px">
  <div style="display:flex;gap:20px;margin-bottom:30px"><span class="btn red">{PLAY} Play</span><span class="btn">{SHUF} Shuffle</span>
    <span class="btn">{PERSON} Ríos Altos</span><span class="btn focus">{FIND} <span style="opacity:.8">mar</span><span style="border-left:3px solid #111;height:30px;margin-left:-6px"></span></span><span class="btn">{MORE}</span></div>
  {''.join(f'<div style="display:flex;align-items:center;gap:30px;height:84px;padding:0 26px;border-radius:16px;font-size:30px;{"background:rgba(255,255,255,.1);" if i==0 else ""}"><span style="width:40px;color:rgba(255,255,255,.5)">{n}</span><span style="flex:1">{t}</span><span style="color:rgba(255,255,255,.5)">{d}</span></div>' for i,(n,t,d) in enumerate(ALBUM_ROWS) if 'mar' in t.lower())}
  <div style="margin:22px 26px;font-size:24px;color:rgba(255,255,255,.45)">Find in this list: “mar” — 2 of 11 songs</div>
</div>""")

SCREENS = {"splash": SPLASH, "video": VIDEO, "video_picture": PICTURE, "atmos": NOWPLAY, "diagnostics": DIAG,
           "artist": ARTIST, "album": ALBUM}

with sync_playwright() as p:
    b = p.chromium.launch(executable_path="/usr/bin/google-chrome", args=["--no-sandbox", "--disable-gpu"])
    pg = b.new_page(viewport={"width": 1920, "height": 1080})
    for name, html in SCREENS.items():
        pg.set_content(html, wait_until="load")
        pg.wait_for_timeout(150)
        pg.screenshot(path=os.path.join(OUT, name + ".jpg"), type="jpeg", quality=86)
        print("wrote", name)
    b.close()
