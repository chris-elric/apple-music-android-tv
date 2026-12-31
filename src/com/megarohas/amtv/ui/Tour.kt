package com.megarohas.amtv.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.PixelCopy
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.media.NativeCache
import com.megarohas.amtv.ui.screens.NowPlaying
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Developer builds only (CI, `--ez uilab true --ez tour true`): every page of the interface with an invented
 * catalogue answered in place of Apple's (no account there), gone through with the remote's keys, a picture and the
 * focus of each step kept (test/): what changed is looked at before it reaches a TV.
 */
object Tour {
    private const val TAG = "amtv.test"
    private val main = Handler(Looper.getMainLooper())
    private var arts = listOf("")
    private val WORDS = listOf("Jardín nocturno", "Mirador del lago", "Café de las cinco", "Campo profundo", "Siesta de abril", "Cuenta regresiva y otras historias muy largas", "Segunda flor", "Raíz", "Tierra húmeda", "Lluvia fina", "Bajo la hoja", "Polen")
    private val WHO = listOf("Los Bigotes", "Artista de ejemplo", "Otro artista", "Cuarteto del Parque")

    private fun attrs(i: Int, kind: String) = JSONObject().put("name", WORDS[i % WORDS.size]).put("artistName", WHO[i % WHO.size]).put("albumName", WORDS[(i + 3) % WORDS.size])
        .put("curatorName", "Curaduría").put("durationInMillis", 150000 + i * 7301).put("trackNumber", i + 1).put("releaseDate", "${2026 - i % 9}-04-0${1 + i % 9}")
        .put("genreNames", JSONArray(listOf("Alternativa", "Música"))).put("popularity", if (i % 5 == 1) .9 else .3)
        .put("contentRating", if (i % 4 == 3) "explicit" else "")
        .put("artwork", JSONObject().put("url", arts[i % arts.size]).put("width", 3000).put("height", if (kind == "music-videos") 1688 else 3000).put("bgColor", listOf("6a3f2c", "1f4a47", "3a3f66", "5a2f3f")[i % 4]))
        .also { if (kind == "artists") it.put("origin", "León, México").put("bornOrFormed", "2019").put("artistBio", "Banda formada en una azotea que mezcla guitarras suaves con grabaciones de la calle. Su primer disco, grabado en una sola siesta, los llevó a tocar por todo el país y abrió la puerta a un segundo álbum que terminaron en un invernadero abandonado, con plantas y todo.") }
        .also { if (kind == "albums") it.put("editorialNotes", JSONObject().put("standard", "Doce canciones escritas de noche, entre macetas y ventanas abiertas. El disco más íntimo de su carrera, hecho con lo que había a la mano.")) }
        .also { if (kind == "albums") it.put("name", WORDS[i % WORDS.size] + if (i % 3 == 2) " - EP" else "") }

    private fun item(i: Int, kind: String) = JSONObject().put("id", "${900000 + kind.length * 1000 + i}").put("type", kind).put("attributes", attrs(i, kind))
    private fun list(n: Int, kind: String, from: Int = 0) = JSONArray().also { a -> for (i in 0 until n) a.put(item(from + i, kind)) }
    private fun data(a: JSONArray) = JSONObject().put("data", a)
    private fun one(o: JSONObject) = data(JSONArray().put(o))

    private fun node(id: String, attrs: JSONObject, rel: String, kids: JSONArray) = JSONObject().put("id", id).put("type", "editorial-elements").put("attributes", attrs)
        .put("relationships", JSONObject().put(rel, data(kids)))

    private fun groupings(): JSONObject {
        val spots = JSONArray()
        for (i in 0 until 5) spots.put(node("e$i", JSONObject().put("designBadge", "Nuevo álbum")
            .put("designTag", if (i == 0) "Un disco para escuchar con la ventana abierta y sin prisa, de principio a fin." else ""), "contents", list(1, "albums", i)))
        val kids = JSONArray().put(node("s", JSONObject().put("name", ""), "children", spots))
            .put(node("n", JSONObject().put("name", "Canciones nuevas"), "contents", list(12, "songs")))
            .put(node("p", JSONObject().put("name", "Playlists del momento"), "contents", list(12, "playlists", 2)))
        return one(node("g", JSONObject(), "tabs", JSONArray().put(node("t", JSONObject(), "children", kids))))
    }

    /** Apple's answer for [path], invented. */
    private fun answer(path: String): JSONObject? = when {
        path.contains("/recommendations") -> data(JSONArray().also { a ->
            for ((k, t) in listOf("Hecho para ti", "Novedades para ti", "Estaciones para ti", "Más de lo que te gusta").withIndex())
                a.put(JSONObject().put("id", "r$k").put("type", "personal-recommendation").put("attributes", JSONObject().put("title", JSONObject().put("stringForDisplay", t)).put("kind", "music-recommendations"))
                    .put("relationships", JSONObject().put("contents", data(list(9, if (k == 2) "stations" else if (k == 3) "songs" else "albums", k * 2)))))
        })
        path.contains("/groupings") -> groupings()
        path.endsWith("/genres") -> data(JSONArray().also { a -> for ((i, g) in listOf("Alternativa", "Pop", "Rock", "Música mexicana", "Hip-Hop y rap", "Electrónica", "Jazz", "R&B y soul", "Clásica", "Metal", "Salsa y tropical", "Country").withIndex()) a.put(JSONObject().put("id", "${i + 2}").put("type", "genres").put("attributes", JSONObject().put("name", g))) })
        path.contains("/charts") -> JSONObject().put("results", JSONObject().put("music-videos", JSONArray().put(data(list(8, "music-videos")))).put("songs", JSONArray().put(data(list(9, "songs")))))
        path.contains("/search") -> JSONObject().put("results", JSONObject().also { r -> for (k in listOf("artists", "songs", "music-videos", "albums", "playlists", "stations")) r.put(k, data(list(8, k))) })
        path.contains("/tracks") -> data(list(14, "songs"))
        path.contains("/credits") -> data(JSONArray())
        Regex("/artists/[^/]+$").containsMatchIn(path) -> one(item(0, "artists").put("views", JSONObject().put("top-songs", data(list(12, "songs"))).put("top-music-videos", data(list(6, "music-videos")))
            .put("latest-release", data(list(1, "albums", 4))).put("full-albums", data(list(8, "albums"))).put("singles", data(list(7, "albums", 2))).put("similar-artists", data(list(8, "artists", 1))).put("featured-playlists", data(list(4, "playlists")))))
        Regex("/albums/[^/]+$").containsMatchIn(path) -> one(item(0, "albums").put("relationships", JSONObject().put("artists", data(list(1, "artists")))).put("views", JSONObject().put("more-by-artist", data(list(8, "albums", 1))).put("related-videos", data(list(3, "music-videos")))))
        Regex("/playlists/[^/]+$").containsMatchIn(path) -> one(item(2, "playlists"))
        Regex("/(albums|music-videos)$").containsMatchIn(path) && path.contains("/artists/") -> data(list(9, if (path.endsWith("albums")) "albums" else "music-videos"))
        path.contains("/songs/") && path.endsWith("/music-videos") -> data(list(1, "music-videos"))
        Regex("/songs/[^/]+$").containsMatchIn(path) -> one(item(0, "songs").put("relationships", JSONObject().put("albums", data(list(1, "albums"))).put("artists", data(list(2, "artists")))))
        path.contains("/me/library/artists") -> data(list(18, "artists"))
        path.contains("/me/library/songs") -> data(list(18, "songs"))
        path.contains("/me/library/playlists") -> data(list(9, "playlists"))
        path.contains("/me/") -> data(list(14, "albums"))
        else -> data(JSONArray())
    }

    fun run(a: Activity) {
        val dir = File(a.getExternalFilesDir(null), "tour").apply { deleteRecursively(); mkdirs() }
        fun log(m: String) { Log.i(TAG, m); File(dir, "log.txt").appendText(m + "\n") }
        Api.debug = { p -> answer(p) }
        fun focus() = Tv.cur?.let { c -> "${c.javaClass.simpleName} \"${c.contentDescription ?: textOf(c).trim().take(40)}\"" } ?: "nada"
        fun snap(name: String) {
            val w = a.window.decorView
            val b = Bitmap.createBitmap(w.width, w.height, Bitmap.Config.ARGB_8888)
            log("$name · foco ${focus()} · pantalla ${Tv.shownName()} · cristal fallos=${Gpu.failed} ${Gpu.lastError} sinImagen=${Gpu.missed} · ${Perf.text}")
            PixelCopy.request(a.window, b, { r -> if (r == PixelCopy.SUCCESS) Thread { File(dir, "$name.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }; b.recycle() }.start() else log("$name: sin captura $r") }, main)
        }
        fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)) }
        val U = KeyEvent.KEYCODE_DPAD_UP; val D = KeyEvent.KEYCODE_DPAD_DOWN; val L = KeyEvent.KEYCODE_DPAD_LEFT; val R = KeyEvent.KEYCODE_DPAD_RIGHT; val OK = KeyEvent.KEYCODE_DPAD_CENTER
        val steps = ArrayList<Pair<Long, () -> Unit>>()
        var t = 0L
        fun at(dt: Long, f: () -> Unit) { t += dt; steps.add(t to f) }
        fun keys(vararg ks: Int) { for (k in ks) at(350) { key(k) } }
        fun shot(n: String, wait: Long = 1200) = at(wait) { snap(n) }
        Lift.always = true
        at(500) { Tv.rebuildTab("home") }
        shot("01-inicio", 7000); keys(D); shot("01b-inicio-foco", 2500); at(700) { key(R) }; shot("02-inicio-inclina", 90); shot("02b-inicio-inclina", 160); shot("02c-inicio-inclina", 300); keys(D, D); shot("03-inicio-abajo"); keys(D, D); shot("04-inicio-canciones")
        at(400) { Tv.toast("Agregado a favoritos") }; shot("05-aviso", 500)
        at(300) { Actions.itemMenu(Res(item(1, "songs"))) }; shot("06-menu", 900); keys(D); at(200) { Tv.back() }; keys(R, D, D); shot("06b-inicio-columnas"); at(300) { Tv.back() }
        at(300) { Tv.tab("browse", true) }; shot("07-explorar", 4000); keys(D); keys(R); shot("08-explorar-foco"); keys(D, D); shot("09-explorar-abajo")
        at(300) { Tv.tab("radio", true) }; shot("10-radio", 3000)
        at(300) { Tv.tab("library", true) }; shot("11-biblioteca", 3000); keys(D, R); shot("12-biblioteca-foco"); keys(U); at(300) { key(R); key(R); key(R) }; at(300) { key(OK) }; shot("13-biblioteca-canciones", 2500); keys(D, D); shot("14-biblioteca-fila")
        at(300) { Tv.tab("search", true) }; shot("15-buscar", 3000)
        at(200) { com.megarohas.amtv.ui.screens.Library.debugSearch("jardín") }; shot("16-buscar-resultados", 3000); keys(D, D); shot("17-buscar-foco"); keys(R); shot("17b-buscar-cancion", 600); keys(D, D, D, D); shot("18-buscar-abajo"); at(200) { Tv.open("genre", mapOf("id" to "2", "name" to "Alternativa")) }; shot("18b-genero", 2500); at(200) { Tv.back() }
        at(300) { Tv.open("artist", mapOf("item" to Res(item(0, "artists")))) }; shot("19-artista", 5000); shot("19b-artista-foco", 200); keys(D, R, R); shot("20-artista-canciones"); keys(D, D); shot("21-artista-abajo"); keys(D, D, D, D, D, D); shot("22-artista-final"); at(300) { Tv.back() }
        at(1200) { Tv.open("album", mapOf("item" to Res(item(0, "albums")))) }; shot("23-album", 4500); keys(D, D, D); shot("24-album-fila"); keys(L); shot("24b-album-izquierda", 600); keys(R); shot("24c-album-derecha", 600); keys(D, D, D, D, D, D, D, D, D, D, D, D, D); shot("25-album-abajo"); at(300) { Tv.back() }
        at(1200) { Tv.open("playlist", mapOf("item" to Res(item(2, "playlists")))) }; shot("26-playlist", 4000); keys(D, D); at(200) { Playback.debugItem(Res(item(3, "songs"))) }; shot("26b-playlist-sonando"); at(300) { Tv.back() }
        at(1200) { SheetView.open("Los Bigotes", "León, México · 2019", attrs(0, "artists").optString("artistBio").repeat(5), attrs(0, "artists").optJSONObject("artwork")) }; shot("27-hoja"); at(300) { Tv.back() }
        at(400) { Notice.show(null, "Dolby Atmos no está disponible", "Seguimos en AAC desde el mismo punto", 3000) }; shot("28-noticia", 900)
        at(300) { Tv.tab("settings", true) }; shot("29-ajustes", 2000); keys(D, D, D, D, D, D, D, D, D, D); shot("30-ajustes-abajo")
        at(300) { Tv.open("video", mapOf("item" to Res(item(1, "music-videos")))) }; shot("31-video", 2500); keys(R, R); shot("32-video-foco", 600); at(300) { Tv.back() }
        fun player(full: Boolean, n: Int, tag: String) {
            at(1500) { Prefs.set("full", full); Prefs.raw().edit().putString("lyricsPane", "0").apply(); Tv.rebuildTab("now"); NowPlaying.debugVideo = true
                Playback.debugQueue(List(9) { Res(item(it, "songs")) }); Tv.tab("now", true) }
            shot("$n-$tag", 5000); keys(U, U); shot("${n + 1}-$tag-arriba", 700); keys(L, L); shot("${n + 2}-$tag-interruptor", 700); at(200) { NextUp.debugShow(Res(item(5, "songs"))) }; shot("${n + 3}-$tag-aviso", 1500); at(200) { NextUp.debugShow(null) }
            keys(D); shot("${n + 4}-$tag-barra", 700); at(200) { Tv.tab("home", true) }
        }
        player(false, 40, "clasico"); player(true, 50, "completo")
        at(1500) { Tv.debugSignin() }; shot("60-entrar", 2000)
        at(1500) { log("fin") }
        com.megarohas.amtv.data.Task.run {
            try {
                val r = JSONObject(NativeCache.text("https://itunes.apple.com/search?term=garden&entity=album&limit=12&country=mx")).getJSONArray("results")
                (0 until r.length()).map { r.getJSONObject(it).optString("artworkUrl100").replace("100x100bb", "{w}x{h}bb") }.filter { it.isNotEmpty() }
            } catch (e: Throwable) { emptyList() }
        }.then { u -> if (u.isNotEmpty()) arts = u; for ((ms, f) in steps) main.postDelayed({ try { f() } catch (e: Throwable) { log("paso falló: $e ${e.stackTrace.take(3)}") } }, ms) }
    }
}
