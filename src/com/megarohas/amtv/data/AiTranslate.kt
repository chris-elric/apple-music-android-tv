package com.megarohas.amtv.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Song translation by an AI that sees the whole song: its title and artist, every line numbered, the background
 * voices with their lines, a second singer marked, and Apple's English translation as a guide when there is one.
 *
 * Free services that need no account, in order: Bilibili's Index-Translate (a model made for translation), then
 * OVHcloud's AI Endpoints, then Kilo's gateway. An answer is used only if it passes the checks: every numbered row
 * back and nothing else (greetings and notes are dropped), nothing censored or refused, not left untranslated, and
 * for Mexican Spanish no "vosotros". One request at a time; a service that says "too many" rests for a while.
 * What passes is kept on disk by song, language and instructions, and never asked for again.
 */
object AiTranslate {
    class Out(val main: List<String>, val bg: Map<Int, String>, val provider: String)

    /** [chunks]: asked in parts of a few lines (with the whole song as context) — its gateway gives up after 30 s. */
    private class P(val label: String, val url: String, val model: String, val chunks: Boolean = false)

    private const val BILI = "https://index-translate.bilibili.com/v1/chat/completions"
    private const val OVH = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
    private const val KILO = "https://ai-gateway.kilo.ai/api/v1/chat/completions"
    private val PROVIDERS = listOf(
        P("Bilibili Index-Translate", BILI, "Index-Translate-35B-A3B", chunks = true),
        P("Bilibili Index-Translate 9B", BILI, "Index-Translate-9B", chunks = true),
        P("OVHcloud", OVH, "gpt-oss-120b"),
        P("OVHcloud", OVH, "Qwen3.5-397B-A17B"),
        P("OVHcloud", OVH, "Meta-Llama-3_3-70B-Instruct"),
        P("Kilo", KILO, "kilo-auto/free"),
    )
    /** Bumped when the instructions change: older kept translations are asked for again. */
    private const val VERSION = 2

    /** What happened with each service the last time (shown with the credits when no translation came). */
    @Volatile var lastWhy = ""
    @Volatile private var lastCode = ""
    private val restUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val parts = java.util.concurrent.Executors.newFixedThreadPool(4, Async.lowFactory("ai", 10))

    private fun dir(): File? = try { File(com.megarohas.amtv.ui.Tv.act.filesDir, "aitr").apply { mkdirs() } } catch (e: Throwable) { null }

    private fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)

    /** The translation of [res]'s lines into [lang] (a code like "es" or "es-ES"), or null. [guide]: Apple's English. */
    fun translate(res: Lyrics.Result, r: Lyrics.Req, lang: String, guide: () -> Lyrics.Tr?): Out? {
        val lines = res.lines
        val style = Prefs.str("aiStyle").trim()
        val key = sha(listOf(VERSION, r.id, r.title, r.artist, lang, style, lines.joinToString("\n") { it.body + "|" + (it.bg?.text ?: "") }).joinToString("\u0000"))
        val file = dir()?.let { File(it, "$key.json") }
        load(file, lines.size)?.let { return it }
        // one request per song at a time (the same song asked twice waits for the first); different songs, such as
        // the one playing and the next being prepared, go side by side, so the playing one never waits behind it
        val mine = java.util.concurrent.FutureTask<Out?> { work(res, r, lang, style, file, guide) }
        val task = inflight.putIfAbsent(key, mine) ?: mine
        if (task === mine) try { mine.run() } finally { inflight.remove(key) }
        return try { task.get(5, java.util.concurrent.TimeUnit.MINUTES) } catch (e: Exception) { null }
    }

    private val inflight = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.FutureTask<Out?>>()

    private fun work(res: Lyrics.Result, r: Lyrics.Req, lang: String, style: String, file: File?, guide: () -> Lyrics.Tr?): Out? {
        val lines = res.lines
        run {
            val started = System.currentTimeMillis()
            val en = if (!lang.startsWith("en")) try { guide() } catch (e: Throwable) { null } else null
            val prompt = prompt(lines, r, lang, style, en)
            val notes = ArrayList<String>()
            for (p in PROVIDERS) {
                // at most three minutes in all: past that the services are not answering today
                if (System.currentTimeMillis() - started > 180_000) { notes.add("tardó demasiado"); lastWhy = notes.joinToString(" · "); break }
                val id = p.url + "#" + p.model
                val short = p.model.removePrefix("Index-Translate-").substringBefore("-Instruct")
                if ((restUntil[id] ?: 0L) > System.currentTimeMillis()) { notes.add("$short: en pausa"); continue }
                var answer = if (p.chunks) askInParts(p, id, lines, r, lang, style, en) else ask(p, prompt, id)
                if (answer == null) { notes.add("$short: $lastCode"); lastWhy = notes.joinToString(" · "); continue }
                var out = parse(answer, lines)
                var why = if (out == null) whyMissing(answer) else check(out, lines, lang)
                if (why == "dialect" && out != null && !p.chunks) {
                    // one correction by the same model, then the next service
                    val fix = ask(p, prompt + "\n\n【上一次输出】\n" + answer + "\n\n" +
                        "Rewrite the output above in Mexican / Latin American Spanish: \"tú\" and \"ustedes\", never \"vosotros\", \"vuestro\" or \"os\"; " +
                        "Mexican vocabulary. Same numbered rows, nothing else.", id)
                    if (fix != null) { answer = fix; out = parse(fix, lines); why = if (out == null) whyMissing(fix) else check(out!!, lines, lang) }
                }
                com.megarohas.amtv.ui.Timeline.add("traducción IA: ${p.label} ${p.model} → ${why ?: "ok"}")
                if (why != null || out == null) { notes.add("$short: " + whyEs(why)); lastWhy = notes.joinToString(" · "); continue }
                lastWhy = ""
                // the services that failed before this one, told with it ("9B (35B: too slow)")
                val done = Out(out.first, out.second, p.label + if (notes.isEmpty()) "" else " (" + notes.joinToString(" · ") + ")")
                save(file, done)
                return done
            }
            return null
        }
    }

    /**
     * The song in parts of six lines, three at a time, each with the whole song as context: the rows of every part
     * together, or null if one part fails (then the next service takes the whole song).
     */
    private fun askInParts(p: P, id: String, lines: List<Lyrics.Line>, r: Lyrics.Req, lang: String, style: String, en: Lyrics.Tr?): String? {
        val rows = lines.indices.filter { lines[it].body.isNotBlank() }
        if (rows.isEmpty()) return null
        val size = if (p.model.contains("35B")) 6 else 10
        val jobs = rows.chunked(size).map { part ->
            val only = part.toSet()
            parts.submit<String?> { ask(p, prompt(lines, r, lang, style, en, only), id) }
        }
        val sb = StringBuilder()
        for (j in jobs) {
            val got = try { j.get(120, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { null }
            if (got == null) { jobs.forEach { it.cancel(true) }; return null }
            sb.append(got).append('\n')
        }
        return sb.toString()
    }

    /** Rows missing: a refusal if the text around the rows says so, otherwise just missing rows. */
    private fun whyMissing(answer: String): String =
        if (answer.lines().filter { !ROW.containsMatchIn(it) }.any { REFUSAL.containsMatchIn(it) }) "refused" else "rows"

    private fun whyEs(w: String?) = when (w) {
        "rows" -> "faltan líneas"; "refused" -> "se negó"; "censored" -> "censuró"; "untranslated" -> "sin traducir"
        "odd" -> "respuesta rara"; "dialect" -> "español de España"; else -> w ?: "?"
    }

    // ---------------------------------------------------------------- the request

    private fun langName(lang: String): String {
        val code = lang.lowercase(Locale.US)
        return when {
            code == "es" || code == "es-mx" || code == "es-419" -> "Spanish (Mexico, Latin American Spanish)"
            code.startsWith("es-") -> "Spanish (" + Locale.forLanguageTag(lang).getDisplayCountry(Locale.ENGLISH).ifEmpty { lang } + ")"
            code == "pt" -> "Portuguese (Brazil)"
            code == "zh" -> "Simplified Chinese"
            else -> Locale.forLanguageTag(lang).getDisplayName(Locale.ENGLISH).ifEmpty { lang }
        }
    }

    private fun mexican(lang: String) = lang.lowercase(Locale.US).let { it == "es" || it == "es-mx" || it == "es-419" }

    private fun prompt(lines: List<Lyrics.Line>, r: Lyrics.Req, lang: String, style: String, en: Lyrics.Tr?, only: Set<Int>? = null): String {
        val sb = StringBuilder()
        val target = langName(lang)
        sb.append("Translate the lyrics of a song into ").append(target).append(".\n")
        sb.append("Song: \"").append(r.title).append("\" by ").append(r.artist)
        if (r.album.isNotEmpty()) sb.append(" (album: ").append(r.album).append(")")
        sb.append(".\n\n")
        fun rowsOf(sel: (Int) -> Boolean) {
            for ((i, l) in lines.withIndex()) {
                if (!sel(i)) continue
                val body = l.body.replace("\n", " ").trim()
                if (body.isNotEmpty()) sb.append(i + 1).append("| ").append(if (l.duet) "[voice 2] " else "").append(body).append('\n')
                val b = l.bg?.text?.trim().orEmpty()
                if (b.isNotEmpty()) sb.append(i + 1).append("b| ").append(b).append('\n')
            }
        }
        if (only != null) {
            sb.append("【上下文】 The whole song, for context only (do not translate it):\n")
            rowsOf { true }
            sb.append("\n【源文】 Translate only these rows. A row \"Nb\" is the background voice that answers line N; \"[voice 2]\" marks a second singer (context only):\n")
            rowsOf { it in only }
            if (en != null) {
                sb.append("\n【参考】 Apple's official English translation of these rows, for the meaning only:\n")
                for (i in only.sorted()) { en.main.getOrNull(i)?.takeIf { it.isNotEmpty() }?.let { sb.append(i + 1).append("| ").append(it).append('\n') }; en.bg[i]?.let { sb.append(i + 1).append("b| ").append(it).append('\n') } }
            }
            return rules(sb, lang, style)
        }
        sb.append("【源文】 Source lyrics, one numbered row per line. A row \"Nb\" is the background voice that answers line N. ")
        sb.append("\"[voice 2]\" marks a second singer: context only.\n")
        for ((i, l) in lines.withIndex()) {
            val body = l.body.replace("\n", " ").trim()
            if (body.isNotEmpty()) sb.append(i + 1).append("| ").append(if (l.duet) "[voice 2] " else "").append(body).append('\n')
            val b = l.bg?.text?.trim().orEmpty()
            if (b.isNotEmpty()) sb.append(i + 1).append("b| ").append(b).append('\n')
        }
        if (en != null) {
            sb.append("\n【参考】 Apple's official English translation, for the meaning only:\n")
            for ((i, t) in en.main.withIndex()) if (t.isNotEmpty()) sb.append(i + 1).append("| ").append(t).append('\n')
            for ((i, t) in en.bg) sb.append(i + 1).append("b| ").append(t).append('\n')
        }
        return rules(sb, lang, style)
    }

    private fun rules(sb: StringBuilder, lang: String, style: String): String {
        val target = langName(lang)
        sb.append("\n【硬性要求】\n")
        sb.append("1. Output only the translated rows with exactly the same numbers: one row per source row, as \"N| text\" or \"Nb| text\". ")
        sb.append("No title, greeting, explanation, notes or code blocks.\n")
        sb.append("2. Every source row gets its row, even short or repeated ones; repeated lines keep the same wording.\n")
        sb.append("3. Do not translate personal names, place names, brands or invented words; keep sounds like \"oh\", \"yeah\", \"la la\" as they are.\n")
        sb.append("4. Do not censor: keep profanity, sexual and violent language at the same intensity. No asterisks, no omissions, no softening.\n")
        sb.append("5. Do not write the \"[voice 2]\" mark.\n")
        if (mexican(lang)) sb.append("6. Mexican / Latin American Spanish: \"tú\" and \"ustedes\", never \"vosotros\", \"vuestro\" or \"os\"; Mexican vocabulary, not Spain's.\n")
        sb.append("\n【注意】\n")
        sb.append("- These are song lyrics: translate the meaning, not word by word. Replace idioms and slang with natural equivalents in ").append(target).append(".\n")
        sb.append("- Keep the tone, emotion and metaphors, and keep each row short like a lyric line.\n")
        if (style.isNotEmpty()) sb.append("- The listener asks: ").append(style).append('\n')
        return sb.toString()
    }

    private fun ask(p: P, prompt: String, id: String): String? {
        val body = JSONObject().put("model", p.model).put("temperature", 0.2).put("max_tokens", 6000)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        if (p.model.startsWith("gpt-oss")) body.put("reasoning_effort", "low")
        var c: HttpURLConnection? = null
        return try {
            c = URL(p.url).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = if (p.url == BILI) 45_000 else 60_000            // Bilibili's gateway gives up at 30 s anyway
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "encore-tv/1.0")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            lastCode = "HTTP $code"
            if (code == 429 || code >= 500) { restUntil[id] = System.currentTimeMillis() + 90_000; return null }
            if (code >= 400) { restUntil[id] = System.currentTimeMillis() + 30 * 60_000; return null }   // gone or refused
            lastCode = "vacía"
            val text = c.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            JSONObject(text).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            lastCode = if (e is java.net.SocketTimeoutException) "tardó demasiado" else "sin conexión (" + e.javaClass.simpleName + ")"
            restUntil[id] = System.currentTimeMillis() + 30_000
            null
        } finally { c?.disconnect() }
    }

    // ---------------------------------------------------------------- the answer

    // a row, also when the number is wrapped in markdown bold ("**12|**")
    private val ROW = Regex("^\\s*\\**\\s*(\\d+)(b?)\\s*\\**\\s*[|｜]\\s*\\**\\s*(.*)$")
    private val MARK = Regex("^\\s*\\[(?:voice|voz)\\s*2]\\s*", RegexOption.IGNORE_CASE)

    /**
     * The rows, by line: main and background. A few missing rows (at most one in ten) are left empty for the caller
     * to fill with the first translation; more, or a number that is not a line, and the answer is not used.
     */
    private fun parse(answer: String, lines: List<Lyrics.Line>): Pair<List<String>, Map<Int, String>>? {
        val main = HashMap<Int, String>(); val bg = HashMap<Int, String>()
        for (raw in answer.lines()) {
            val m = ROW.find(raw) ?: continue
            val n = m.groupValues[1].toIntOrNull()?.minus(1) ?: continue
            val t = m.groupValues[3].replace(MARK, "").trim().removeSuffix("**").trim()
            if (n !in lines.indices) return null
            val into = if (m.groupValues[2] == "b") bg else main
            if (n !in into && t.isNotEmpty()) into[n] = t
        }
        var want = 0; var missing = 0
        for ((i, l) in lines.withIndex()) if (l.body.isNotBlank()) { want++; if (main[i].isNullOrBlank()) missing++ }
        if (want == 0 || missing > maxOf(1, want / 10)) return null
        bg.keys.removeAll { lines[it].bg?.text.isNullOrBlank() }
        return Pair(lines.indices.map { if (lines[it].body.isBlank()) "" else main[it].orEmpty() }, bg)
    }

    private val REFUSAL = Regex("(?i)\\b(i can't|i cannot|i'm sorry|as an ai|lo siento|no puedo|no es posible)\\b|抱歉|无法|不能提供")
    private val CENSOR = Regex("\\w\\*+\\w|\\*{2,}|\\[(?:censored|censurado|\\.\\.\\.)]|█", RegexOption.IGNORE_CASE)
    private val SPAIN = Regex("(?iu)\\b(vosotros|vosotras|vuestro|vuestra|vuestros|vuestras|os|sois|\\p{L}+(?:áis|éis)|guay|mola|molan|ordenador|gilipollas)\\b")

    /** Why an answer is not used ("refused", "censored", "untranslated", "dialect"), or null when it is fine. */
    private fun check(out: Pair<List<String>, Map<Int, String>>, lines: List<Lyrics.Line>, lang: String): String? {
        val rows = out.first.filter { it.isNotEmpty() } + out.second.values
        // (a refusal is only looked for outside the rows: "no puedo", "lo siento" are everyday words in a song)
        if (rows.any { CENSOR.containsMatchIn(it) }) return "censored"
        var same = 0; var odd = 0; var n = 0
        for ((i, l) in lines.withIndex()) {
            val src = l.body.trim(); val t = out.first[i]
            if (src.isEmpty()) continue
            n++
            if (src.length > 12 && t.isNotEmpty() && fold(src) == fold(t)) same++
            val k = if (src.any { it.code >= 0x2E80 }) 10 else 4
            if (t.isNotEmpty() && (t.length > src.length * k + 20 || (src.length > 20 && t.length * 5 < src.length))) odd++
        }
        if (n > 0 && same * 10 > n * 4) return "untranslated"
        if (n > 0 && odd * 10 > n * 3) return "odd"
        if (mexican(lang) && rows.any { SPAIN.containsMatchIn(it) }) return "dialect"
        return null
    }

    private fun fold(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), "")

    // ---------------------------------------------------------------- kept on disk

    private fun load(file: File?, size: Int): Out? = try {
        if (file == null || !file.isFile) null else {
            val j = JSONObject(file.readText())
            val m = j.getJSONArray("main")
            if (m.length() != size) null else {
                val bg = HashMap<Int, String>()
                j.optJSONObject("bg")?.let { b -> for (k in b.keys()) k.toIntOrNull()?.let { bg[it] = b.optString(k) } }
                file.setLastModified(System.currentTimeMillis())
                Out((0 until m.length()).map { m.optString(it) }, bg, j.optString("provider"))
            }
        }
    } catch (e: Exception) { null }

    private fun save(file: File?, o: Out) {
        if (file == null) return
        try {
            val bg = JSONObject(); for ((k, v) in o.bg) bg.put(k.toString(), v)
            file.writeText(JSONObject().put("provider", o.provider).put("main", JSONArray(o.main)).put("bg", bg).toString())
            // at most 3000 songs: the ones not seen for longest go first
            val all = file.parentFile?.listFiles() ?: return
            if (all.size > 3000) all.sortedBy { it.lastModified() }.take(all.size - 2700).forEach { it.delete() }
        } catch (e: Exception) {}
    }
}
