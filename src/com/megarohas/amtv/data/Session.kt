package com.megarohas.amtv.data

import android.util.Base64
import org.json.JSONObject

/**
 * The Apple Music session the native interface works with: the developer token and the music user token that
 * MusicKit holds in the page after signing in, and the account's storefront. They are read from the page once
 * (Bridge.session) and kept, so a normal start needs no page at all; the page is opened again only to sign in or
 * when a token has run out (Apple answers 401/403, or the developer token's own expiry is near).
 */
object Session {
    var dev = ""
        private set
    var user = ""
        private set
    var storefront = "us"
        private set

    /** Asks the app to open the page and read the tokens again (MainActivity). */
    var refresher: (() -> Unit)? = null
    private val listeners = ArrayList<() -> Unit>()
    private var refreshing: Task<Unit>? = null

    val signedIn: Boolean get() = dev.isNotEmpty() && user.isNotEmpty()

    /** The developer token's expiry (seconds since 1970), from its JWT; 0 when unknown. */
    fun devExpiry(): Long = try {
        val parts = dev.split('.')
        val json = String(Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        JSONObject(json).optLong("exp", 0)
    } catch (e: Exception) {
        0
    }

    /** Signed in, and the developer token good for at least another hour. */
    val fresh: Boolean get() = signedIn && devExpiry().let { it == 0L || it - System.currentTimeMillis() / 1000 > 3600 }

    fun load() {
        val p = Prefs.raw()
        dev = p.getString("tok.dev", "") ?: ""
        user = p.getString("tok.user", "") ?: ""
        storefront = p.getString("storefront", "us") ?: "us"
    }

    /** What the page's MusicKit reported (Bridge.session). */
    fun fromPage(authorized: Boolean, devToken: String, userToken: String) {
        dev = if (authorized) devToken else ""
        user = if (authorized) userToken else ""
        Prefs.raw().edit().putString("tok.dev", dev).putString("tok.user", user).apply()
        val r = refreshing
        refreshing = null
        r?.resolve(Unit)
        for (l in listeners.toList()) l()
    }

    fun setStorefront(sf: String) {
        if (!sf.matches(Regex("[a-z]{2}")) || sf == storefront) return
        storefront = sf
        Prefs.raw().edit().putString("storefront", sf).apply()
    }

    fun signOut() {
        dev = ""; user = ""
        Prefs.raw().edit().remove("tok.dev").remove("tok.user").apply()
        for (l in listeners.toList()) l()
    }

    fun listen(fn: () -> Unit): () -> Unit { listeners.add(fn); return { listeners.remove(fn) } }

    /** Fresh tokens from the page (one at a time); resolves when the page has answered. */
    fun refresh(): Task<Unit> {
        refreshing?.let { return it }
        val t = Task.pending<Unit>()
        refreshing = t
        Async.main { refresher?.invoke() ?: run { refreshing = null; t.reject(ApiError(401, "no session")) } }
        // never wait for ever
        Async.later(45000) { if (refreshing === t) { refreshing = null; t.reject(ApiError(401, "session timeout")) } }
        return t
    }
}
