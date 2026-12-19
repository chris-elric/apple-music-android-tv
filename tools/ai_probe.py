#!/usr/bin/env python3
"""Runs one song through the app's AI translation chain and its checks, the way AiTranslate.kt does, and prints
only what happened (rows asked and got, time, which check failed and on which word) — never the lyrics or the
translation themselves. Usage: ai_probe.py "Artist" "Title"   (lyrics from LRCLIB)."""
import json, re, sys, time, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor

artist, title = sys.argv[1], sys.argv[2]
q = urllib.parse.urlencode({"artist_name": artist, "track_name": title})
req = urllib.request.Request("https://lrclib.net/api/get?" + q, headers={"User-Agent": "encore-tv probe"})
d = json.load(urllib.request.urlopen(req, timeout=30))
text = d.get("plainLyrics") or re.sub(r"\[\d+:\d+\.\d+\]\s?", "", d.get("syncedLyrics") or "")
lines = [l.strip() for l in text.split("\n")]
print(f"song: {artist} — {title}: {sum(1 for l in lines if l)} lines")

BILI = "https://index-translate.bilibili.com/v1/chat/completions"
OVH = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
KILO = "https://ai-gateway.kilo.ai/api/v1/chat/completions"
PROVIDERS = [(BILI, "Index-Translate-35B-A3B", 6), (BILI, "Index-Translate-9B", 10), (OVH, "gpt-oss-120b", 0),
             (OVH, "Qwen3.5-397B-A17B", 0), (OVH, "Meta-Llama-3_3-70B-Instruct", 0), (KILO, "kilo-auto/free", 0)]

def rows(sel):
    return "".join(f"{i+1}| {l}\n" for i, l in enumerate(lines) if l and sel(i))

RULES = ("\n【硬性要求】\n1. Output only the translated rows with exactly the same numbers: one row per source row, as \"N| text\" or \"Nb| text\". "
         "No title, greeting, explanation, notes or code blocks.\n2. Every source row gets its row, even short or repeated ones; repeated lines keep the same wording.\n"
         "3. Do not translate personal names, place names, brands or invented words; keep sounds like \"oh\", \"yeah\", \"la la\" as they are.\n"
         "4. Do not censor: keep profanity, sexual and violent language at the same intensity. No asterisks, no omissions, no softening.\n"
         "5. Do not write the \"[voice 2]\" mark.\n6. Mexican / Latin American Spanish: \"tú\" and \"ustedes\", never \"vosotros\", \"vuestro\" or \"os\"; Mexican vocabulary, not Spain's.\n"
         "\n【注意】\n- These are song lyrics: translate the meaning, not word by word. Replace idioms and slang with natural equivalents in Spanish (Mexico, Latin American Spanish).\n"
         "- Keep the tone, emotion and metaphors, and keep each row short like a lyric line.\n")
HEAD = f"Translate the lyrics of a song into Spanish (Mexico, Latin American Spanish).\nSong: \"{title}\" by {artist}.\n\n"

def prompt(only=None):
    if only is None:
        return HEAD + "【源文】 Source lyrics, one numbered row per line. A row \"Nb\" is the background voice that answers line N. \"[voice 2]\" marks a second singer: context only.\n" + rows(lambda i: True) + RULES
    return HEAD + "【上下文】 The whole song, for context only (do not translate it):\n" + rows(lambda i: True) + \
        "\n【源文】 Translate only these rows. A row \"Nb\" is the background voice that answers line N; \"[voice 2]\" marks a second singer (context only):\n" + rows(lambda i: i in only) + RULES

def ask(url, model, p):
    body = {"model": model, "temperature": 0.2, "max_tokens": 6000, "messages": [{"role": "user", "content": p}]}
    if model.startswith("gpt-oss"): body["reasoning_effort"] = "low"
    r = urllib.request.Request(url, data=json.dumps(body).encode(), headers={"Content-Type": "application/json", "User-Agent": "encore-tv/1.0"})
    t = time.time()
    try:
        with urllib.request.urlopen(r, timeout=60) as resp:
            j = json.load(resp)
            return (j.get("choices") or [{}])[0].get("message", {}).get("content"), f"HTTP 200 {time.time()-t:.1f}s"
    except urllib.error.HTTPError as e:
        return None, f"HTTP {e.code} {time.time()-t:.1f}s"
    except Exception as e:
        return None, f"{type(e).__name__} {time.time()-t:.1f}s"

ROW = re.compile(r"^\s*\**\s*(\d+)(b?)\s*\**\s*[|｜]\s*\**\s*(.*)$")
REFUSAL = re.compile(r"(?i)\b(i can't|i cannot|i'm sorry|as an ai|lo siento|no puedo|no es posible)\b|抱歉|无法|不能提供")
CENSOR = re.compile(r"\w\*+\w|\*{2,}|\[(?:censored|censurado|\.\.\.)]|█", re.I)
SPAIN = re.compile(r"(?i)\b(vosotros|vosotras|vuestro|vuestra|vuestros|vuestras|os|sois|\w+(?:áis|éis)|guay|mola|molan|ordenador|gilipollas)\b")
fold = lambda s: re.sub(r"[\W_]+", "", s.lower())

for url, model, part in PROVIDERS:
    want = [i for i, l in enumerate(lines) if l]
    if part:
        with ThreadPoolExecutor(3) as ex:
            res = list(ex.map(lambda ch: ask(url, model, prompt(set(ch))), [want[k:k+part] for k in range(0, len(want), part)]))
        answer = None if any(a is None for a, _ in res) else "\n".join(a for a, _ in res)
        info = ", ".join(i for _, i in res)
    else:
        answer, info = ask(url, model, prompt())
    print(f"\n== {model}: {info}")
    if answer is None: continue
    got = {}
    for raw in answer.split("\n"):
        m = ROW.match(raw)
        if m and m.group(2) == "":
            got.setdefault(int(m.group(1)) - 1, re.sub(r"^\s*\[(?:voice|voz)\s*2]\s*", "", m.group(3), flags=re.I).strip().removesuffix("**").strip())
    missing = [i + 1 for i in want if not got.get(i)]
    outside = [l for l in answer.split("\n") if l.strip() and not ROW.match(l)]
    print(f"rows: {len(want)} asked, {len(want)-len(missing)} back, missing {missing[:12]}; lines outside rows: {len(outside)}"
          + (" (refusal words outside rows)" if any(REFUSAL.search(l) for l in outside) else ""))
    rr = [got[i] for i in want if got.get(i)]
    hits = sorted({m.group(0) for r in rr for m in REFUSAL.finditer(r)})
    print(f"old refusal check would have fired on: {hits}")
    print(f"censor marks: {sorted({m.group(0) for r in rr for m in CENSOR.finditer(r)})}")
    print(f"Spain words: {sorted({m.group(0) for r in rr for m in SPAIN.finditer(r)})}")
    same = sum(1 for i in want if len(lines[i]) > 12 and got.get(i) and fold(lines[i]) == fold(got[i]))
    print(f"left untranslated (>12 chars): {same}/{len(want)}")
    cens = any(CENSOR.search(r) for r in rr); spain = any(SPAIN.search(r) for r in rr)
    ok = len(missing) <= max(1, len(want) // 10) and not cens and same * 10 <= len(want) * 4
    print("→ the app would " + ("use this one" + (" (after asking for Mexican Spanish)" if spain else "") if ok else "go on to the next service"))
    if ok and not spain: break
