package com.megarohas.amtv.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.player.NativePlayer
import com.megarohas.amtv.ui.screens.NowPlaying
import org.json.JSONObject
import java.io.File

/**
 * Developer builds only (CI, `--ez uilab true --ez videotest true`): a music video opened, played (a local clip),
 * left with Back and by switching tabs, with the window and the glass state recorded at each step; then animated
 * covers started and stopped one after another. Pictures and a log go to the app's external files (test/).
 */
object TestBench {
    private const val TAG = "amtv.test"
    private lateinit var dir: File
    private val main = Handler(Looper.getMainLooper())

    fun run(a: Activity, player: NativePlayer, surface: SurfaceView) {
        dir = File(a.getExternalFilesDir(null), "test").apply { deleteRecursively(); mkdirs() }
        val clip = File(a.cacheDir, "lab-clip.mp4").also { f -> if (!f.isFile) a.assets.open("lab/clip.mp4").use { i -> f.outputStream().use { o -> i.copyTo(o) } } }
        val video = Res(JSONObject().put("id", "test").put("type", "music-videos")
            .put("attributes", JSONObject().put("name", "Test video").put("artistName", "Bench")
                .put("artwork", JSONObject().put("url", "").put("bgColor", "3355aa"))))
        // a number for the glass: how much the colour changes from one pixel to the next inside the tab bar
        fun sharpness(b: Bitmap): String {
            val y = Theme.dp(24); var sum = 0L; var n = 0
            val x0 = b.width / 2 - Theme.dp(150); val x1 = b.width / 2 + Theme.dp(150)
            for (x in x0 until x1 - 1) { val c1 = b.getPixel(x, y); val c2 = b.getPixel(x + 1, y); sum += Math.abs(((c1 shr 16) and 255) - ((c2 shr 16) and 255)) + Math.abs((c1 and 255) - (c2 and 255)); n++ }
            return "nitidez bajo la barra = ${if (n > 0) sum / n else -1} (borrosa < 6, nítida > 20)"
        }
        fun state(tag: String) {
            val s = "$tag · fondo=${Tv.backdropShown} superficie=${if (surface.visibility == View.VISIBLE) "visible" else "oculta"} underlay=${Glass.underlay != null} " +
                "flotantes=${Gpu.liveCount} imagenHace=${Gpu.liveAge()} recuperadas=${Gpu.lostDrawings} sinImagen=${Gpu.missed} fallos=${Gpu.failed} ${Gpu.lastError} · portadas ${MotionView.census()} · tab=${Tv.currentTab()} pantalla=${Tv.shownName()}"
            val hosts = StringBuilder()
            Glass.floats.each { v -> val g = Gpu.glassOf(v); hosts.append(" [${v.javaClass.simpleName} a=${v.alpha} shown=${v.isShown} ${g?.lastWay}]") }
            val s2 = s + " · flotantes:" + hosts + " · ahora@" + (android.os.SystemClock.uptimeMillis() % 100000)
            Log.i(TAG, s2); File(dir, "log.txt").appendText(s2 + "\n")
        }
        fun snap(name: String) {
            state(name)
            val w = a.window.decorView
            val b = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(a.window, b, { r ->
                if (r == PixelCopy.SUCCESS) {
                    File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val m = "$name · " + sharpness(b); Log.i(TAG, m); File(dir, "log.txt").appendText(m + "\n")
                }
                else Log.w(TAG, "snap $name failed $r")
            }, main)
        }
        // sharp stripes under the tab bar, on the home page: the glass must blur them (a broken glass shows them sharp)
        fun stripes(): View = object : View(a) {
            val p = android.graphics.Paint()
            override fun onDraw(c: android.graphics.Canvas) {
                var x = 0; var k = 0
                while (x < width) { p.color = if (k % 2 == 0) 0xFFFF3366.toInt() else 0xFF33DDFF.toInt(); c.drawRect(x.toFloat(), 0f, (x + 12).toFloat(), height.toFloat(), p); x += 12; k++ }
            }
        }
        main.postDelayed({
            val root = Tv.root as android.widget.FrameLayout
            // under the screens (the backdrop's level): seen through the tab bar on every page
            root.addView(stripes(), root.indexOfChild(Tv.stage), android.widget.FrameLayout.LayoutParams(-1, Theme.dp(60)))
        }, 6000)
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        var t = 9000L
        fun at(dt: Long, f: () -> Unit) { t += dt; steps.add(t to f) }
        var speak: Triple<String, String, String>? = null
        var artistAt = 0L; var artistShown = 0L; var buildMs = 0L
        // the AirPlay receiver: the library loads, starts, announces itself, and answers an RTSP request
        at(500) { com.megarohas.amtv.airplay.AirPlay.quiet = true; com.megarohas.amtv.airplay.AirPlay.start(a) }
        at(5000) {
            Thread {
                val rtsp = try {
                    java.net.Socket("127.0.0.1", 7000).use { so ->
                        so.soTimeout = 3000
                        so.getOutputStream().write("OPTIONS * RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: AirPlay/381.13\r\n\r\n".toByteArray())
                        val b = ByteArray(600); val n = so.getInputStream().read(b)
                        String(b, 0, maxOf(0, n)).replace("\r", "").lines().filter { it.isNotBlank() }.joinToString(" | ").take(300)
                    }
                } catch (e: Throwable) { "sin respuesta: $e" }
                main.post {
                    state("airplay: ${com.megarohas.amtv.airplay.AirPlay.status()} · RTSP → $rtsp")
                    File(dir, "log.txt").appendText("— airplay —\n" + Timeline.list.filter { it.contains("airplay:") }.joinToString("\n") + "\n")
                }
            }.start()
        }
        // AirPlay 2's three engines: each starts, answers RTSP and advertises its features
        for (e in 2..3) {
            at(1000) {
                Prefs.set("airplayMode", 2); Prefs.set("airplayEngine", e)
                com.megarohas.amtv.airplay.AirPlay.restart(a)
            }
            at(4000) {
                Thread {
                    fun ask(req: String): String = try {
                        java.net.Socket("127.0.0.1", 7000).use { so ->
                            so.soTimeout = 3000
                            so.getOutputStream().write(req.toByteArray())
                            val b = ByteArray(800); val n = so.getInputStream().read(b)
                            String(b, 0, maxOf(0, n)).replace("\r", "").lines().filter { it.isNotBlank() }.take(4).joinToString(" | ").take(220)
                        }
                    } catch (x: Throwable) { "sin respuesta: $x" }
                    val opt = ask("OPTIONS * RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: AirPlay/381.13\r\n\r\n")
                    val inf = ask("GET /info RTSP/1.0\r\nCSeq: 2\r\nUser-Agent: AirPlay/381.13\r\n\r\n")
                    val ap = com.megarohas.amtv.airplay.AirPlay
                    val txt = ap.service?.optJSONObject("airplayTxt")
                    val feats = txt?.optString("features")?.ifBlank { null } ?: txt?.optString("ft") ?: "?"
                    val raop = ap.service?.optJSONObject("raopTxt")?.length() ?: -1
                    main.post { state("airplay-motor $e (${ap.engineName(e)}): ${ap.status()} · features=$feats · raop txt=$raop · OPTIONS → $opt · /info → $inf") }
                }.start()
            }
        }
        at(1000) { Prefs.set("airplayMode", 1); com.megarohas.amtv.airplay.AirPlay.restart(a) }
        at(2500) {}
        // AirPlay as a source: a sender's song (no sound) shows in Now Playing, found in the catalogue
        at(1500) {
            val ap = com.megarohas.amtv.airplay.AirPlay
            ap.track = com.megarohas.amtv.airplay.AirPlay.Track("Shake It Off", "Taylor Swift", "1989", 219200)
            ap.onChange?.invoke("meta")
        }
        at(6000) {
            snap("airplay-np")
            val x = Playback.item
            state("airplay-fuente: externa=${Playback.external != null} · ${x?.s("name")} — ${x?.s("artistName")} · id=${x?.id} · catálogo=${x?.catalogId} · " +
                com.megarohas.amtv.ui.screens.NowPlaying.debugState())
        }
        at(500) { com.megarohas.amtv.airplay.AirPlay.track = null; com.megarohas.amtv.airplay.AirPlay.onChange?.invoke("disconnected") }
        at(1000) { state("airplay-fin: externa=${Playback.external != null} activo=${Playback.active}"); Tv.tab("home", true) }
        // an artist with a big discography (Taylor Swift): opening and moving through it, all cards made at once
        // (as before) and then only those near the screen; time to show, cards made, frame times while moving
        fun artistRun(lazy: Boolean, tag: String) {
            at(1500) {
                Common.lazyShelves = lazy; Common.cardsMade = 0
                artistAt = android.os.SystemClock.uptimeMillis(); artistShown = 0L
                // (no account here: a page shaped like a big artist's — 40 albums, 160 singles, 120 videos — built by the same code)
                Tv.builders["benchArtist"] = { sc ->
                    val art = speak?.second ?: ""
                    fun items(n: Int, kind: String) = List(n) { k -> Res(JSONObject().put("id", "b$kind$k").put("type", kind).put("attributes", JSONObject()
                        .put("name", "$kind $k").put("artistName", "Taylor Swift").put("artwork", JSONObject().put("url", art).put("width", 3000).put("height", 3000).put("bgColor", "6a3f86")))) }
                    sc.setContent(listOfNotNull(Common.h1("Perfil de prueba"), Common.shelf("Videos", items(120, "music-videos"), 220, 124),
                        Common.shelf("Último", items(1, "albums"), 160), Common.shelf("Álbumes", items(40, "albums")), Common.shelf("Sencillos", items(160, "albums")),
                        Common.shelf("Compilaciones", items(30, "albums")), Common.shelf("Similares", items(20, "artists"), 110, round = true)))
                    Tv.ready(sc)
                    buildMs = android.os.SystemClock.uptimeMillis() - artistAt
                }
                Tv.open("benchArtist", emptyMap())
                fun poll() {
                    if (artistShown == 0L && Tv.shownName() == "artist" && FocusTree.firstItem(Tv.root) != null && Common.cardsMade > 0) artistShown = android.os.SystemClock.uptimeMillis()
                    if (artistShown == 0L && android.os.SystemClock.uptimeMillis() - artistAt < 20000) main.postDelayed({ poll() }, 50)
                }
                poll()
            }
            at(5000) {
                state("$tag: armado en $buildMs ms · a la vista en ${if (artistShown > 0) artistShown - artistAt else -1} ms · tarjetas hechas ${Common.cardsMade} · " + Timeline.list.lastOrNull { it.contains("discografía completa") }.orEmpty())
                fun key(k: Int) { a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, k)) }
                var i = 0
                val keys = List(30) { android.view.KeyEvent.KEYCODE_DPAD_RIGHT } + List(3) { android.view.KeyEvent.KEYCODE_DPAD_DOWN } + List(40) { android.view.KeyEvent.KEYCODE_DPAD_RIGHT }
                fun step() { if (i < keys.size) { key(keys[i++]); main.postDelayed({ step() }, 220) } }
                step()
            }
            at(17000) {
                snap("$tag-nav")
                state("$tag: al navegar · foco en ${(Tv.cur as? CardItem)?.t1?.text} · tarjetas hechas ${Common.cardsMade} · ${Perf.text.replace('\n', ' ').take(200)} · ${Perf.stages}")
                Tv.back()
            }
        }
        artistRun(true, "artista-cercanas")
        artistRun(false, "artista-todas")
        at(0) { snap("t1-home") }
        at(1000) { Tv.open("video", mapOf("item" to video)) }
        at(1500) { player.debugPlayVideo(clip.path) }
        at(5000) { snap("t2-video") }
        at(1000) { Tv.back() }
        at(6000) { snap("t3-after-back") }
        at(300) { Gpu.debugForce() }
        at(1500) { snap("t3b-forced") }
        at(300) { Gpu.debugRebuild() }
        at(1500) { snap("t3c-rebuilt") }
        at(1000) { Tv.open("video", mapOf("item" to video)) }
        at(1500) { player.debugPlayVideo(clip.path) }
        at(4000) { snap("t4-video-again") }
        at(1000) { Tv.tab("browse", true) }
        at(5000) { snap("t5-other-tab") }
        at(1000) { Tv.tab("home", true) }
        at(5000) { snap("t6-home-again") }
        // animated covers: one after another on the same spot (as thumbnails do when focus moves)
        at(1000) {
            var n = 0
            fun next() {
                if (n >= 6) { state("portadas-fin"); return }
                n++
                val host = Tv.root as android.widget.FrameLayout
                val mv = MotionView(a, Theme.dp(14f))
                host.addView(mv, android.widget.FrameLayout.LayoutParams(Theme.dp(320), Theme.dp(180)))
                var ok = false
                mv.onPlaying = { ok = true }
                mv.play(clip.path, "thumb")
                main.postDelayed({
                    state("portada $n: " + if (ok) "se movió" else "NO se movió")
                    mv.stop(); host.removeView(mv)
                    main.postDelayed({ next() }, 400)
                }, 3000)
            }
            next()
        }
        at(24000) { snap("t7-end") }
        // the box's case: every hardware decoder already taken (by another app, or not handed back) — covers must still move
        val hog = ArrayList<android.media.MediaCodec>()
        val hogOn = false                                       // (the emulator's codecs: releasing 31 of them could hang a later finalizer)
        at(1000) {
            if (hogOn) try {
                val ex = android.media.MediaExtractor(); ex.setDataSource(clip.path)
                var fmt: android.media.MediaFormat? = null
                for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true) fmt = f }
                ex.release()
                val f = fmt!!; val mime = f.getString(android.media.MediaFormat.KEY_MIME)!!
                val names = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
                    .filter { !it.isEncoder && it.supportedTypes.any { t -> t.equals(mime, true) } }.map { it.name }
                for (nm in names) {
                    if (nm.startsWith("c2.android") || nm.startsWith("OMX.google")) continue
                    for (k in 0 until 32) {
                        try { val c = android.media.MediaCodec.createByCodecName(nm); try { c.configure(f, null, null, 0); c.start(); hog.add(c) } catch (e: Throwable) { c.release(); break } }
                        catch (e: Throwable) { break }
                    }
                }
                state("decodificadores ocupados: ${hog.size} de " + names.joinToString(","))
            } catch (e: Throwable) { state("no se pudieron ocupar: $e") }
        }
        at(500) {
            var n = 0
            fun next() {
                if (n >= 3) { state("ocupados-fin"); hog.forEach { try { it.stop(); it.release() } catch (e: Throwable) {} }; hog.clear(); return }
                n++
                val host = Tv.root as android.widget.FrameLayout
                val mv = MotionView(a, Theme.dp(14f))
                host.addView(mv, android.widget.FrameLayout.LayoutParams(Theme.dp(320), Theme.dp(180)))
                var ok = false
                mv.onPlaying = { ok = true }
                mv.play(clip.path, "thumb")
                main.postDelayed({
                    state("ocupado $n: " + if (ok) "se movió" else "NO se movió")
                    mv.stop(); host.removeView(mv)
                    main.postDelayed({ next() }, 400)
                }, 3500)
            }
            next()
        }
        at(13000) {
            File(dir, "log.txt").appendText("— registro —\n" + synchronized(Timeline) { Timeline.list.filter { it.contains("portada") }.joinToString("\n") } + "\n")
            snap("t8-end")
        }
        // a screen hidden by another tab while its video plays (an artist page): its decoder is let go, and back on screen it goes on
        val box = android.widget.FrameLayout(a)
        var shownTimes = 0
        at(1000) {
            (Tv.root as android.widget.FrameLayout).addView(box, android.widget.FrameLayout.LayoutParams(Theme.dp(320), Theme.dp(180)))
            val mv = MotionView(a, 0f)
            box.addView(mv, android.widget.FrameLayout.LayoutParams(-1, -1))
            mv.onPlaying = { shownTimes++ }
            mv.play(clip.path, "artist")
        }
        at(3500) { state("oculta-antes: se movió $shownTimes vez") ; box.visibility = View.GONE; ArtLoader.release(box) }
        at(1500) { state("oculta: (debe decir con reproductor 0, en pausa 1)") }
        at(500) { box.visibility = View.VISIBLE; ArtLoader.wake(box) }
        at(3500) { state("de-vuelta: se movió $shownTimes veces (debe ser 2)"); (Tv.root as android.widget.FrameLayout).removeView(box) }
        // over the network: artist logos and motion portraits from the public pages, and a dark album's Now Playing
        at(500) {
            fun line(m: String) { Log.i(TAG, m); synchronized(this) { File(dir, "log.txt").appendText(m + "\n") } }
            com.megarohas.amtv.data.Task.run {
                val ed = try { JSONObject(com.megarohas.amtv.media.NativeCache.text("https://itunes.apple.com/search?term=ed+maverick&entity=musicArtist&limit=1&country=mx"))
                    .getJSONArray("results").getJSONObject(0).optLong("artistId").toString() } catch (e: Throwable) { line("itunes: $e"); "" }
                ed
            }.then { ed ->
                for ((nm, id) in listOf("Ed Maverick" to ed, "Taylor Swift" to "159260351", "Ed Sheeran" to "183313439")) {
                    if (id.isEmpty()) continue
                    com.megarohas.amtv.ui.screens.Artist.debugLogo(id, "mx") { r -> line("artista $nm ($id): $r") }
                }
            }
            com.megarohas.amtv.data.Task.run {
                val res = JSONObject(com.megarohas.amtv.media.NativeCache.text("https://itunes.apple.com/search?term=ed+maverick+la+nube+en+el+jardin&entity=album&limit=8&country=mx")).getJSONArray("results")
                val names = (0 until res.length()).map { res.getJSONObject(it).optString("collectionName") }
                line("álbumes: " + names.joinToString(" | "))
                val pick = (0 until res.length()).map { res.getJSONObject(it) }.firstOrNull { it.optString("collectionName").contains("Vivo", true) } ?: res.getJSONObject(0)
                val u = pick.optString("artworkUrl100").replace("100x100bb", "1200x1200bb")
                val bytes = com.megarohas.amtv.media.NativeCache.get(u, 8L shl 20)
                File(dir, "cover.jpg").writeBytes(bytes)
                val img = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                val out = com.megarohas.amtv.ui.screens.NowPlaying.debugCompose(img)
                File(dir, "np-dark.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                pick.optString("collectionName")
            }.then { n -> line("reproduciendo (oscuro) dibujado: $n") }.catch { e -> line("álbum oscuro: $e") }
        }
        // the real Now Playing screen with that nearly black album as the song (no sound): what the TV is sent
        at(6000) {
            com.megarohas.amtv.data.Task.run {
                val res = JSONObject(com.megarohas.amtv.media.NativeCache.text("https://itunes.apple.com/search?term=ed+maverick+la+nube+en+el+jardin+en+vivo&entity=album&limit=8&country=mx")).getJSONArray("results")
                (0 until res.length()).map { res.getJSONObject(it) }.firstOrNull { it.optString("collectionName").contains("Vivo", true) } ?: res.getJSONObject(0)
            }.then { al ->
                val tpl = al.optString("artworkUrl100").replace("100x100bb", "{w}x{h}bb")
                val song = Res(JSONObject().put("id", "bench.dark").put("type", "songs").put("attributes", JSONObject()
                    .put("name", "Prueba oscura").put("artistName", al.optString("artistName")).put("albumName", al.optString("collectionName"))
                    .put("artwork", JSONObject().put("url", tpl).put("width", 3000).put("height", 3000).put("bgColor", "000000"))))
                Playback.debugItem(song)
                state("reproduciendo real: abre con " + tpl.takeLast(40))
                Tv.tab("now", true)
            }.catch { e -> state("reproduciendo real: $e") }
        }
        // Now Playing with an album that has an animated cover (Speak Now, Taylor's Version): shown, another tab, back
        at(200) {
            com.megarohas.amtv.data.Task.run {
                val res = JSONObject(com.megarohas.amtv.media.NativeCache.text("https://itunes.apple.com/search?term=speak+now+taylors+version&entity=album&limit=5&country=mx")).getJSONArray("results")
                res.getJSONObject(0)
            }.then { al ->
                val id = al.optLong("collectionId").toString()
                com.megarohas.amtv.ui.screens.Artist.debugMotion(id, "mx", "album").then { u ->
                    state("álbum animado ($id): " + (u?.takeLast(40) ?: "sin portada animada"))
                    if (u != null) speak = Triple(u, al.optString("artworkUrl100").replace("100x100bb", "{w}x{h}bb"), al.optString("collectionName"))
                }
            }
        }
        at(14000) { snap("np-wait") }
        at(18000) { snap("np-real"); state("reproduciendo real · pantalla=" + Tv.shownName()) }
        at(500) { com.megarohas.amtv.ui.screens.NowPlaying.debugHide("side") }
        at(1500) { snap("np-noside"); com.megarohas.amtv.ui.screens.NowPlaying.debugHide("shade") }
        at(1500) { snap("np-noshade"); Tv.tab("home", true) }
        at(1000) {
            val sp = speak
            if (sp == null) { state("speak now: sin datos"); return@at }
            com.megarohas.amtv.ui.screens.NowPlaying.debugMotion = sp.first
            Playback.debugItem(Res(JSONObject().put("id", "bench.speak").put("type", "songs").put("attributes", JSONObject()
                .put("name", "Prueba animada").put("artistName", "Taylor Swift").put("albumName", sp.third)
                .put("artwork", JSONObject().put("url", sp.second).put("width", 3000).put("height", 3000).put("bgColor", "6a3f86")))))
            Tv.tab("now", true)
        }
        at(30000) { snap("sn-1"); state("speak-1 " + com.megarohas.amtv.ui.screens.NowPlaying.debugState() + " · video vivo en el cristal " + Gpu.liveVideo) }
        at(500) { Tv.tab("home", true) }
        at(2500) { state("speak-oculta " + com.megarohas.amtv.ui.screens.NowPlaying.debugState()); Tv.tab("now", true) }
        at(1500) { snap("sn-2a"); state("speak-2a " + com.megarohas.amtv.ui.screens.NowPlaying.debugState()) }
        at(5000) { snap("sn-2"); state("speak-2 " + com.megarohas.amtv.ui.screens.NowPlaying.debugState()) }
        at(500) {
            File(dir, "log.txt").appendText("— reproductor —\n" + Timeline.list.filter { it.contains("portada (player)") || it.contains("reproductor") }.takeLast(16).joinToString("\n") + "\n")
        }
        // the player's card with its video switch, the list of songs to come, the next song's notice, the refraction
        // (invented songs; the covers are colours)
        fun fake(k: Int) = Res(JSONObject().put("id", "bench.q$k").put("type", "songs").put("attributes", JSONObject()
            .put("name", listOf("Canción de prueba con un título bastante largo", "Segunda prueba", "Tercera", "Cuarta prueba", "Quinta", "Sexta prueba", "Séptima")[k % 7])
            .put("artistName", "Artista de prueba").put("albumName", "Disco de prueba")
            .put("artwork", JSONObject().put("url", speak?.second ?: "").put("width", 3000).put("height", 3000).put("bgColor", "6a3f86"))))
        fun press(k: Int) { a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, k)) }
        val up = android.view.KeyEvent.KEYCODE_DPAD_UP; val dn = android.view.KeyEvent.KEYCODE_DPAD_DOWN
        val rt = android.view.KeyEvent.KEYCODE_DPAD_RIGHT; val lt = android.view.KeyEvent.KEYCODE_DPAD_LEFT
        fun who() = "foco=${Tv.cur?.javaClass?.simpleName} ${Tv.cur?.contentDescription ?: ""}"
        at(300) { NowPlaying.debugVideo = true; Playback.debugQueue(List(7) { fake(it) }); Tv.tab("now", true) }
        at(4000) { press(dn) }
        at(600) { snap("p1-card"); state("p1 " + who()) }
        at(700) { press(up); state("p2 " + who()) }
        at(400) { snap("p2-bar"); press(up) }
        at(700) { snap("p3-top"); state("p3 " + who()); press(lt) }
        at(400) { state("p3b " + who()); press(lt); press(lt) }
        at(700) { snap("p4-switch"); state("p4 " + who()); NextUp.debugShow(fake(1)) }
        at(1500) { press(rt); snap("p5-notice"); state("p5 " + who()) }
        at(400) { Prefs.set("refract", true); Glass.eachHost { it.invalidate() }; press(dn) }
        at(1500) { snap("p6-refraction"); state("p6 refracción: ${Refraction.state} · " + who()) }
        at(5500) { state("p7 escondidos") ; snap("p7-hidden") }
        at(500) { press(up) }
        at(1500) { snap("p8-again"); state("p8 " + who()); NextUp.debugShow(null)
            Prefs.raw().edit().putString("lyricsPane", "0").apply(); Tv.rebuildTab("now") }
        at(6000) { snap("p8-list"); state("p8 lista"); Prefs.raw().edit().putString("lyricsPane", "1").apply(); Tv.tab("settings", true) }
        at(2500) { press(dn) }
        for (k in 0 until 18) at(150) { press(dn) }
        at(1000) { snap("p8-settings"); state("p8 ajustes " + who()); Tv.tab("browse", true) }
        at(3000) { NextUp.debugShow(fake(3)) }
        at(1500) { snap("p9-notice-home"); state("p9"); NextUp.debugShow(null); Prefs.set("refract", false) }
        for ((ms, f) in steps) main.postDelayed({ try { f() } catch (e: Throwable) { state("paso falló: $e") } }, ms)
    }
}
