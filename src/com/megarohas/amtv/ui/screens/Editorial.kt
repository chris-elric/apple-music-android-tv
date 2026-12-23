package com.megarohas.amtv.ui.screens

import android.view.View
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.t
import com.megarohas.amtv.ui.Common
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.Shelves
import com.megarohas.amtv.ui.Tv
import org.json.JSONObject

/**
 * Home, Browse, Radio and the "see all" rooms (tv_screens.js S.home / S.browse / S.radio / S.room). Data is fetched
 * in the background as plain descriptions of shelves; the views are made from them on the main thread.
 */
object Editorial {
    /** A shelf to build: songs, spotlights, videos, cards (with its width), editorial children or a grid. */
    sealed class Shelf {
        class Songs(val title: String, val items: List<Res>) : Shelf()
        class Cards(val title: String, val items: List<Res>, val w: Int, val h: Int? = null, val subs: List<String>? = null) : Shelf()
        class Children(val kids: List<Res>) : Shelf()
        class Grid(val items: List<Res>) : Shelf()
        class Title(val text: String) : Shelf()
    }

    /** Each source may fail on its own (no subscription, a region without the feature): what works is shown. */
    private fun soft(path: String, params: Map<String, Any?>, persist: Boolean = false): JSONObject? = try {
        Api.get(path, params, 0, persist).await()
    } catch (e: Throwable) {
        android.util.Log.i("amtv.ui", "soft $path: $e")
        null
    }

    private fun notVideo(x: Res) = !x.isUploadedVideo

    private fun chartShelves(): List<Shelf> {
        val r = soft("/v1/catalog/{sf}/charts", linkedMapOf("types" to "songs,albums,playlists", "limit" to 20), true)
        val res = r?.optJSONObject("results") ?: return emptyList()
        fun first(k: String) = Res.data(res.optJSONArray(k)?.optJSONObject(0))
        val out = ArrayList<Shelf>()
        first("songs").takeIf { it.isNotEmpty() }?.let { out.add(Shelf.Songs(t("Топ песен"), it)) }
        first("albums").takeIf { it.isNotEmpty() }?.let { out.add(Shelf.Cards(t("Топ альбомов"), it, 160)) }
        first("playlists").takeIf { it.isNotEmpty() }?.let { out.add(Shelf.Cards(t("Топ плейлистов"), it, 160)) }
        return out
    }

    /** The account's own shelves (history, library, stations): each is optional. */
    private fun personal(want: List<String>): List<Shelf> {
        val jobs = mapOf(
            "recent" to Triple("/v1/me/recent/played", linkedMapOf<String, Any?>("limit" to 10), t("Недавно прослушано")),
            "heavy" to Triple("/v1/me/history/heavy-rotation", linkedMapOf<String, Any?>("limit" to 10), t("Часто слушаете")),
            "lib" to Triple("/v1/me/library/playlists", linkedMapOf<String, Any?>("limit" to 25, "sort" to "-dateAdded"), t("Ваши плейлисты")),
            "added" to Triple("/v1/me/library/recently-added", linkedMapOf<String, Any?>("limit" to 20), t("Недавно добавлено")),
            "stations" to Triple("/v1/me/recent/radio-stations", linkedMapOf<String, Any?>("limit" to 20), t("Ваши станции")),
        )
        // all at once, as Promise.all
        val tasks = want.map { k -> Api.get(jobs[k]!!.first, jobs[k]!!.second) }
        return want.mapIndexedNotNull { i, k ->
            val r = try { tasks[i].await() } catch (e: Throwable) { null }
            val items = withCatalog(Res.data(r).filter { it.hasAttrs && notVideo(it) })
            if (items.isEmpty()) null else Shelf.Cards(jobs[k]!!.third, items, 140)
        }
    }

    /**
     * Albums and playlists that come as the copies in the user's library (l./p. ids) swapped for their catalogue
     * originals: a library copy has no background colour, no animated cover to look up and doesn't always play (DRM),
     * while the same album found anywhere else did all three. One request per kind; the user's own playlists (no
     * catalogue original) stay as they are.
     */
    private fun withCatalog(items: List<Res>): List<Res> {
        val map = HashMap<String, Res>()
        for ((type, path) in listOf("library-albums" to "/v1/me/library/albums", "library-playlists" to "/v1/me/library/playlists")) {
            val ids = items.filter { it.type == type }.map { it.id }.distinct()
            if (ids.isEmpty()) continue
            try {
                val r = Api.get(path, linkedMapOf("ids" to ids.joinToString(","), "include" to "catalog")).await()
                for (x in Res.data(r)) x.rel("catalog").firstOrNull()?.takeIf { it.hasAttrs }?.let { map[x.id] = it }
            } catch (e: Throwable) { com.megarohas.amtv.ui.Timeline.add("inicio: originales del catálogo no cargaron: ${e.message ?: e.javaClass.simpleName}".take(120)) }
        }
        if (map.isNotEmpty()) com.megarohas.amtv.ui.Timeline.add("inicio: ${map.size} de biblioteca cambiados por su original del catálogo")
        return items.map { map[it.id] ?: it }.distinctBy { it.id }
    }

    private fun editorialTab(g: JSONObject?): List<Res> {
        val tab = Res.data(g).firstOrNull()?.rel("tabs")?.firstOrNull() ?: return emptyList()
        return tab.rel("children")
    }

    fun home(s: Screen) = Common.load(s, {
        val r = soft("/v1/me/recommendations", linkedMapOf("limit" to 20, "include[personal-recommendation]" to "contents"), true)
        val rows = Res.data(r).map { x -> Triple(x.title, x.s("kind"), x.rel("contents").filter(::notVideo)) }.filter { it.third.isNotEmpty() }
        // "Top picks": the lead item of each recommendation row, captioned with that row's title.
        val seen = HashSet<String>()
        val picks = ArrayList<Pair<Res, String>>()
        for ((title, kind, items) in rows) {
            if (kind != "music-recommendations" || Regex("made for you", RegexOption.IGNORE_CASE).containsMatchIn(title)) continue
            val it = items.firstOrNull { it.id !in seen }
            if (it != null) { seen.add(it.id); picks.add(it to title) }
            if (picks.size >= 10) break
        }
        val out = ArrayList<Shelf>()
        if (picks.size >= 3) out.add(Shelf.Cards(t("Лучшее для вас"), picks.map { it.first }, 180, subs = picks.map { it.second }))
        out.addAll(personal(listOf("recent", "heavy", "lib", "added")))
        for ((title, _, items) in rows) out.add(when {
            items.all { it.type == "songs" } -> Shelf.Songs(title, items)
            items.all { it.isVideo } -> Shelf.Cards(title, items, 220, 124)
            else -> Shelf.Cards(title, items, if (Regex("made for you", RegexOption.IGNORE_CASE).containsMatchIn(title)) 160 else 130)
        })
        val mv = soft("/v1/catalog/{sf}/charts", linkedMapOf("types" to "music-videos", "limit" to 15), true)
        val mvList = Res.data(mv?.optJSONObject("results")?.optJSONArray("music-videos")?.optJSONObject(0))
        if (mvList.isNotEmpty()) out.add(Shelf.Cards(t("Клипы"), mvList, 220, 124))
        // No personal rows (no history yet, or recommendations unavailable): the catalogue's own.
        if (out.size < 2) out.addAll(chartShelves())
        if (out.size < 2) {
            val g = soft("/v1/editorial/{sf}/groupings", linkedMapOf("name" to "music", "platform" to "web", "include" to "tabs", "extend" to "editorialArtwork", "limit[contents]" to 12), true)
            out.add(Shelf.Children(editorialTab(g)))
        }
        out
    }, ::render)

    fun browse(s: Screen) = Common.load(s, {
        val g = soft("/v1/editorial/{sf}/groupings", linkedMapOf("name" to "music", "platform" to "web", "include" to "tabs",
            "extend" to "editorialArtwork", "art[url]" to "f", "limit[contents]" to 12), true)
        val rr = soft("/v1/me/recommendations", linkedMapOf("limit" to 12), true)
        val out = ArrayList<Shelf>()
        for (x in Res.data(rr)) {
            if (!Regex("made for you|mix|station|for you", RegexOption.IGNORE_CASE).containsMatchIn(x.title)) continue
            val it = x.rel("contents").filter(::notVideo)
            if (it.isNotEmpty()) out.add(Shelf.Cards(x.title, it, 160))
        }
        out.add(Shelf.Children(editorialTab(g)))
        if (out.size + editorialTab(g).size < 2) out.addAll(chartShelves())
        out
    }, ::render)

    fun radio(s: Screen) = Common.load(s, {
        val out = ArrayList<Shelf>(personal(listOf("stations")))
        val g = soft("/v1/editorial/{sf}/groupings/168577", linkedMapOf("platform" to "web", "include" to "tabs", "extend" to "editorialArtwork", "limit[contents]" to 12), true)
        val kids = editorialTab(g).filter { !Regex("watch interviews", RegexOption.IGNORE_CASE).containsMatchIn(it.s("name")) }
        if (kids.isNotEmpty()) out.add(Shelf.Children(kids))
        if (out.isEmpty()) {
            // The editorial page is not served: live stations straight from the catalogue.
            val live = soft("/v1/catalog/{sf}/stations", linkedMapOf("filter[featured]" to "apple-music-live-radio", "limit" to 12), true)
            val l = Res.data(live)
            if (l.isNotEmpty()) out.add(Shelf.Cards(t("Радио Apple Music"), l, 160))
            if (out.isEmpty()) throw IllegalStateException(t("Радио недоступно в вашем регионе"))
        }
        out
    }, ::render)

    /** "See all" pages: editorial rooms (a flat list) and groupings. */
    fun room(s: Screen) {
        val x = s.params["item"] as Res
        Common.load(s, {
            var title = x.title.ifEmpty { x.s("name") }
            var items = x.rel("contents").filter(::notVideo)
            try {
                val r = Res.data(Api.get("/v1/editorial/{sf}/rooms/" + x.id, linkedMapOf("include" to "contents", "extend" to "editorialArtwork",
                    "limit[contents]" to 100, "platform" to "web")).await()).firstOrNull()
                if (r != null) { title = r.title.ifEmpty { title }; items = r.rel("contents").filter(::notVideo) }
            } catch (e: Throwable) { android.util.Log.i("amtv.ui", "room $e") }
            listOf(Shelf.Title(title), if (items.all { it.type == "songs" }) Shelf.Songs("", items) else Shelf.Grid(items))
        }, ::render)
    }

    fun render(list: List<Shelf>): List<View?> = list.flatMap { sh ->
        when (sh) {
            is Shelf.Songs -> listOf(Shelves.songs(sh.title, sh.items))
            is Shelf.Cards -> listOf(Common.shelf(sh.title, sh.items, sh.w, sh.h, subs = sh.subs))
            is Shelf.Children -> Shelves.editorial(sh.kids)
            is Shelf.Grid -> Shelves.grid(sh.items, 5, 146)
            is Shelf.Title -> listOf(Common.h1(sh.text))
        }
    }

    fun register() {
        Tv.builders["home"] = ::home
        Tv.builders["browse"] = ::browse
        Tv.builders["radio"] = ::radio
        Tv.builders["room"] = ::room
    }
}
