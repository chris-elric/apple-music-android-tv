package com.megarohas.amtv

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeProvider
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.megarohas.amtv.data.Api
import com.megarohas.amtv.data.Async
import com.megarohas.amtv.data.I18n
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.Res
import com.megarohas.amtv.data.Session
import com.megarohas.amtv.data.t
import com.megarohas.amtv.media.Logos
import com.megarohas.amtv.ui.Keyboard
import com.megarohas.amtv.ui.screens.Artist
import com.megarohas.amtv.ui.screens.Library
import com.megarohas.amtv.media.MotionClips
import com.megarohas.amtv.player.NativePlayer
import com.megarohas.amtv.ui.Playback
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.Timeline
import com.megarohas.amtv.ui.Tv
import com.megarohas.amtv.ui.screens.Basic
import com.megarohas.amtv.ui.screens.Detail
import com.megarohas.amtv.ui.screens.Editorial
import com.megarohas.amtv.ui.screens.NowPlaying
import com.megarohas.amtv.web.Intercept
import com.megarohas.amtv.web.Scripts
import com.megarohas.amtv.web.Scripts.Companion.js
import org.json.JSONObject
import java.util.Locale

/**
 * encore's native interface (native-ui branch): the screens are Android views (ui/), the music plays in the
 * built-in player, Apple's API is called directly with the session's tokens. music.apple.com is opened in a
 * WebView only to sign in and to renew a token, then let go.
 */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var pages: FrameLayout                  // the sign-in page and its popups
    private var web: WebView? = null
    private val popups = ArrayList<WebView>()
    private lateinit var cursor: Cursor
    private lateinit var scripts: Scripts
    private lateinit var intercept: Intercept
    private lateinit var splash: Splash
    private lateinit var videoSurface: SurfaceView
    private lateinit var player: NativePlayer
    private var signinJs = ""
    private var siteShown = false                             // the page is on screen (signing in)
    private var okDown = false
    private var okHeld = false
    private var siOkDown = false
    private var started = false
    private var dreaming = false
    private var pageFor = ""                                  // why the page is open: "signin" | "refresh" | ""
    @Volatile private var screenReader = false
    private val a11yChanged = AccessibilityManager.AccessibilityStateChangeListener { checkScreenReader() }

    private val dreams = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { dreaming = Intent.ACTION_DREAMING_STARTED == i.action }
    }
    private val pauseIfLeft = Runnable {
        if (started || dreaming) return@Runnable
        // Music goes on in the background (NowPlaying keeps the app alive and takes the remote's keys); a video
        // can't be seen from outside the app, so it pauses. AirPlay is the iPhone's to stop.
        if (Playback.external != null) return@Runnable
        if (try { player.isVideoActive() } catch (e: Throwable) { false }) {
            Log.i(TAG, "left the app: pause the video")
            Playback.pause()
        } else Timeline.add("app: en segundo plano, la música sigue · " + com.megarohas.amtv.ui.NowPlaying.describe())
    }
    private val prefs by lazy { getSharedPreferences("amtv", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Timeline.add("app: inicia")
        WebView.setWebContentsDebuggingEnabled(true)
        CookieManager.getInstance().setAcceptCookie(true)
        (getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager).addAccessibilityStateChangeListener(a11yChanged)
        checkScreenReader()
        Theme.init(this)
        Prefs.init(this)
        CrashLog.install(this)
        CrashLog.glassBackOnUpdate(this)
        val lastCrash = CrashLog.take(this)
        if (!Prefs.bool("gpuGlass")) Prefs.set("gpuGlass", true)
        if (Prefs.bool("airplay") && !intent.getBooleanExtra("uilab", false) && !intent.getBooleanExtra("glasslab", false)) com.megarohas.amtv.airplay.AirPlayService.start(this)        // turned off by an older version after a crash
        com.megarohas.amtv.ui.Gpu.enabled = true
        if (lastCrash != null) Timeline.add("cierre anterior: $lastCrash")
        I18n.init(this)
        Api.init(this)
        Images.init(this)
        Session.load()
        scripts = Scripts(this, ::res)
        val logos = Logos(this).also { Logos.shared = it }
        intercept = Intercept(assets, MotionClips(this).also { MotionClips.shared = it }, logos)

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        videoSurface = SurfaceView(this)
        videoSurface.setSecure(true)
        videoSurface.visibility = View.GONE
        root.addView(videoSurface, FILL())
        pages = FrameLayout(this)
        pages.visibility = View.GONE
        root.addView(pages, FILL())
        root.addView(Tv.init(this), FILL())
        setContentView(root)
        com.megarohas.amtv.ui.Perf.install(this)

        player = NativePlayer(this, videoSurface, object : NativePlayer.EventSink {
            override fun onEvent(jsObject: String) {
                val o = try { JSONObject(jsObject) } catch (e: Exception) { return }
                runOnUiThread {
                    val ty = o.optString("type")
                    if (ty == "stats" || ty == "diag") { com.megarohas.amtv.ui.Stats.onEvent(o); return@runOnUiThread }
                    val v = com.megarohas.amtv.ui.screens.Video.current
                    if (v != null) v(o) else if (!player.isVideoActive()) Playback.onEvent(o)
                }
            }
            override fun onVideoMode(active: Boolean) {
                runOnUiThread { videoSurface.visibility = if (active) View.VISIBLE else View.GONE }
            }
        })
        Playback.player = player
        com.megarohas.amtv.ui.NowPlaying.init(this)
        player.updateAudioSettings(Prefs.bool("atmos"), Prefs.str("audioQuality"))
        Prefs.listen { k -> if (k == "atmos" || k == "audioQuality") player.updateAudioSettings(Prefs.bool("atmos"), Prefs.str("audioQuality")) }
        wirePlayback()
        com.megarohas.amtv.ui.NextUp.init()
        com.megarohas.amtv.ui.Stats.init()
        Editorial.register(); Detail.register(); NowPlaying.register(); Basic.register(); Library.register(); Artist.register(); com.megarohas.amtv.ui.screens.Video.register()
        Basic.authorize = { authorize() }
        Basic.signOut = { signOut() }
        Basic.restart = { recreate() }
        Basic.site = { openSite() }

        splash = Splash(this, root, ::res) { Log.i(TAG, "splash off") }
        splash.show(str("status_starting"))
        Tv.onFirstScreen = { splash.hide() }
        cursor = Cursor(this, { top() }) {}
        cursor.visibility = View.INVISIBLE
        root.post { attachCursor() }
        signinJs = scripts.raw("signin")
        Session.refresher = { openPage("refresh") }

        if (intent?.getBooleanExtra("glasslab", false) == true) {
            // the glass test bench (developer builds): no session, no pages
            splash.hide()
            com.megarohas.amtv.ui.GlassLab.show(this)
            return
        }
        if (intent?.getBooleanExtra("uilab", false) == true) {
            // the real interface without a session (developer builds): screens show their errors, tabs work
            splash.hide()
            uiLab = true
            if (intent?.getBooleanExtra("tour", false) == true) com.megarohas.amtv.data.I18n.setLang("es")
            startUi()
            if (intent?.getBooleanExtra("tour", false) == true) com.megarohas.amtv.ui.Tour.run(this)
            if (intent?.getBooleanExtra("videotest", false) == true) com.megarohas.amtv.ui.TestBench.run(this, player, videoSurface)
            return
        }
        if (Session.fresh) {
            // A known session: straight to the interface, no page at all.
            Timeline.add("sesión guardada: sin página")
            startUi()
        } else {
            splash.status(str("status_interface"))
            openPage(if (Session.signedIn) "refresh" else "signin")
        }
        playFrom(intent)
        // what closed the app last time, on screen for a photo (no other way to see it on a TV)
        if (lastCrash != null) com.megarohas.amtv.data.Async.later(6000) {
            com.megarohas.amtv.ui.Notice.show(null, "La app se cerró la última vez", lastCrash.take(900), 30000)
        }
        val f = IntentFilter(Intent.ACTION_DREAMING_STARTED).apply { addAction(Intent.ACTION_DREAMING_STOPPED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(dreams, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(dreams, f)
        Async.later(4000) { if (!Playback.active) NativePlayer.warmUp(applicationContext) }
    }

    private var uiStarted = false
    private fun startUi() {
        if (uiStarted) { if (Tv.signingIn) Tv.signedIn(); return }
        uiStarted = true
        Tv.start()
        checkStorefront()
        flushPlay()
    }

    /** The account's storefront (catalogue ids and editorial are per storefront): screens rebuilt when it changes. */
    private fun checkStorefront() {
        Api.send("GET", "/v1/me/storefront").then { r ->
            val sf = r?.optJSONArray("data")?.optJSONObject(0)?.optString("id")?.lowercase().orEmpty()
            if (sf.matches(Regex("[a-z]{2}")) && sf != Session.storefront) {
                Session.setStorefront(sf)
                prefs.edit().putString("storefront", sf).apply()
                Api.clear()
                Tv.rebuildAll()
            }
        }
    }

    /** The Now tab, the keep-awake flag and "go to Now Playing when something starts". */
    private fun wirePlayback() {
        var played = false
        var awake: Boolean? = null
        Playback.on(Playback.Ev.STATE) {
            val st = Playback.state
            Tv.nowTabPlaying(st == 1 || st == 2)
            val on = st == 1 || st == 2
            if (on != awake) {
                awake = on
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            if (!played && (st == 2 || st == 1)) { played = true; Tv.nowTabShown(true); com.megarohas.amtv.ui.NowPlaying.askNotifications(this) }
            com.megarohas.amtv.ui.Eq.step()
        }
        com.megarohas.amtv.ui.Eq.isPlaying = { Playback.state == 2 }
        Playback.onPlay = { NowPlaying.calmNext = true; Tv.tab("now", true) }
    }

    // ---------------------------------------------------------------- the page (sign-in, tokens)

    /** music.apple.com for a fresh session ([why]: "signin" shows it, "refresh" keeps it behind the interface). */
    private var uiLab = false

    private fun openPage(why: String) {
        if (uiLab) return                                  // the bench: no sign-in page over the interface
        pageFor = why
        if (web == null) {
            val w = newPage()
            w.addJavascriptInterface(Bridge(), "AmtvNative")
            pages.addView(w, 0, FILL())
            web = w
        }
        pages.visibility = View.VISIBLE
        web!!.loadUrl(home())
        Timeline.add("página: abre ($why)")
    }

    /** Done with the page: hidden and emptied (it costs memory and CPU on a 2 GB box). */
    private fun closePage() {
        pageFor = ""
        showSite(false)
        // a page torn down while it still works crashes inside the WebView: stopped and blanked first, destroyed later
        val gone = popups.toList() + listOfNotNull(web)
        popups.clear()
        web = null
        for (w in gone) { try { w.stopLoading(); w.loadUrl("about:blank"); w.onPause() } catch (e: Exception) {} ; pages.removeView(w) }
        pages.postDelayed({ for (w in gone) try { w.destroy() } catch (e: Exception) {} }, 1500)
        pages.visibility = View.GONE
        CookieManager.getInstance().flush()
        Timeline.add("página: cerrada")
    }

    /** The page in front (signing in: Apple's own screens, the pointer) or behind the interface. */
    private fun showSite(on: Boolean) {
        siteShown = on
        if (on) { pages.bringToFront(); cursor.visibility = View.VISIBLE; cursor.show() }
        else { Tv.root.bringToFront(); cursor.visibility = View.INVISIBLE }
        Tv.setShown(!on)
    }

    private fun authorize() {
        if (web == null) openPage("signin")
        pageFor = "signin"
        showSite(true)
        web?.evaluateJavascript("window.__amtvSession&&__amtvSession.authorize()", null)
    }

    private fun signOut() {
        Playback.stop()
        Session.signOut()
        Api.clear()
        Api.forget("")
        openPage("signin")
        web?.postDelayed({ web?.evaluateJavascript("window.__amtvSession&&__amtvSession.signOut()", null) }, 4000)
        Tv.signin()
    }

    /** What the page's MusicKit said about the session (session.js). */
    private fun onSession(o: JSONObject) {
        val authorized = o.optBoolean("authorized")
        Prefs.importFromWeb(o.optJSONObject("settings")?.toString() ?: "{}")
        Log.i(TAG, "session: authorized=$authorized for=$pageFor")
        Timeline.add("página: sesión " + if (authorized) "activa" else "sin iniciar")
        if (authorized) {
            Session.fromPage(true, o.optString("dev"), o.optString("user"))
            o.optString("storefront").lowercase().takeIf { it.matches(Regex("[a-z]{2}")) }?.let { Session.setStorefront(it) }
            if (pageFor == "site") return                      // the site is being looked at: it stays
            closePage()
            startUi()
            if (Tv.signingIn || pageFor == "signin") Tv.toast(t("Вы вошли в Apple Music"))
        } else {
            Session.fromPage(false, "", "")
            if (pageFor == "refresh") pageFor = "signin"
            if (!siteShown) Tv.signin()
        }
    }

    // ---------------------------------------------------------------- the WebView

    private fun newPage(): WebView {
        val v = object : WebView(this) {
            override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? = if (screenReader) super.getAccessibilityNodeProvider() else null
        }
        val s = v.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.userAgentString = desktop(s.userAgentString)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        v.setBackgroundColor(Color.BLACK)
        v.webViewClient = client
        v.webChromeClient = chrome
        return v
    }

    private val client = object : WebViewClient() {
        private var injected = false
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = intercept.answer(request)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme
            return !(scheme == "https" || scheme == "http")
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { if (view == web) injected = false }
        override fun onPageCommitVisible(view: WebView, url: String?) = inject(view, url)

        override fun onPageFinished(view: WebView, url: String?) {
            if (view != web) {
                if (signinPage(url) && signinJs.isNotEmpty()) {
                    view.evaluateJavascript("window.__amtvLang=" + js(prefs.getString("lang", "") ?: "") + ";\n" + signinJs, null)
                    cursor.visibility = View.INVISIBLE
                }
                return
            }
            inject(view, url)
        }

        private fun inject(v: WebView, url: String?) {
            if (v != web || injected || url == null || !apple(Uri.parse(url))) return
            injected = true
            v.evaluateJavascript(scripts.raw("page") + ";\n" + scripts.raw("session"), null)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || view != web) return
            Log.w(TAG, "load failed: ${error.description} ${request.url}")
            // no page: with a stored session the interface still works; otherwise say why
            if (Session.signedIn) { closePage(); startUi() } else Tv.toast(str("error_open", request.url.host ?: ""))
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "renderer gone, crashed=${detail.didCrash()}")
            if (view == web) closePage() else closePopup(view)
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            for (r in request.resources) {
                if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID == r && apple(request.origin)) { request.grant(arrayOf(r)); return }
            }
            request.deny()
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val p = newPage()
            popups.add(p)
            pages.addView(p, FILL())
            (resultMsg.obj as WebView.WebViewTransport).webView = p
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) = closePopup(window)
    }

    private fun closePopup(p: WebView) {
        if (!popups.remove(p)) return
        pages.removeView(p)
        p.destroy()
        CookieManager.getInstance().flush()
        // the session the popup handed over: asked for again a moment later
        web?.postDelayed({ if (popups.isEmpty()) { keepSession(); web?.evaluateJavascript("window.__amtvSession&&__amtvSession.report()", null) } }, 1500)
    }

    /** What the page may ask of the app in native mode: only the session report. */
    private inner class Bridge {
        @JavascriptInterface
        fun session(json: String?) {
            val o = try { JSONObject(json ?: "{}") } catch (e: Exception) { return }
            runOnUiThread { onSession(o) }
        }
        @JavascriptInterface fun motion(on: Boolean) { intercept.motionOn = on }
        @JavascriptInterface fun keyboard() = runOnUiThread { web?.requestFocus() }
    }

    // Apple's sign-in can leave the new session only on authorize.music.apple.com: copied to apple.com (issue #2).
    private fun keepSession() {
        val cm = CookieManager.getInstance()
        cm.flush()
        val from = cm.getCookie(SIGNIN_HOST)
        val site = cm.getCookie(SITE)
        val fresh = cookie(from, SESSION[0])
        if (fresh == null || fresh == cookie(site, SESSION[0])) return
        for (name in SESSION) {
            val v = cookie(from, name)
            if (v == null || v == cookie(site, name)) continue
            cm.setCookie(SITE, "$name=$v; Domain=.apple.com; Path=/; Secure; Max-Age=15552000")
        }
        cm.flush()
        web?.loadUrl(home())
    }

    // ---------------------------------------------------------------- keys

    private fun direction(k: Int): String? = when (k) {
        KeyEvent.KEYCODE_DPAD_UP -> "up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
        else -> null
    }

    private fun isOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A

    private var repeatWaiting = false

    /** Remote → the native interface: arrows on press (and repeat), OK on release, a held OK is "hold". */
    private fun uiDispatch(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        direction(k)?.let {
            if (!down) return true
            // A held arrow repeats faster than a slow frame can be drawn: one repeat per drawn frame, the rest let go,
            // so focus keeps pace with the picture and stops where it is seen when the key is released.
            if (e.repeatCount > 0 && repeatWaiting) return true
            Tv.key(it)
            if (!repeatWaiting) { repeatWaiting = true; android.view.Choreographer.getInstance().postFrameCallback { repeatWaiting = false } }
            return true
        }
        if (isOk(k)) {
            if (down && e.repeatCount == 0) { okDown = true; okHeld = false }
            else if (down && e.repeatCount == 1 && okDown) { okHeld = true; Tv.key("hold") }
            else if (!down && okDown) { okDown = false; if (!okHeld) Tv.key("ok") }
            return true
        }
        if (k == KeyEvent.KEYCODE_MENU) { if (down && e.repeatCount == 0) Tv.key("hold"); return true }
        return false
    }

    private fun top(): WebView? = popups.lastOrNull() ?: web

    private fun signinDispatch(e: KeyEvent): Boolean {
        val p = top() ?: return false
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        direction(k)?.let { if (down) p.evaluateJavascript("window.__amtvSignin&&__amtvSignin.key('$it')", null); return true }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (down && e.repeatCount == 0) siOkDown = true
            else if (!down && siOkDown) {
                siOkDown = false
                p.evaluateJavascript("window.__amtvSignin?__amtvSignin.key('ok'):''") { r ->
                    val m = Regex("tap:(\\d+),(\\d+)").find(r ?: "")
                    if (m != null) tapAt(p, m.groupValues[1].toFloat(), m.groupValues[2].toFloat())
                }
            }
            return true
        }
        return false
    }

    private fun tapAt(v: WebView, cssX: Float, cssY: Float) {
        val d = resources.displayMetrics.density
        val t = SystemClock.uptimeMillis()
        v.requestFocus()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cssX * d, cssY * d, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        v.dispatchTouchEvent(down); down.recycle()
        v.postDelayed({
            val up = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, cssX * d, cssY * d, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            v.dispatchTouchEvent(up); up.recycle()
        }, 40)
    }

    /** Back on Inicio, nothing left to go back to: close the app completely, or stay. */
    private fun askClose() {
        Tv.menu("¿Cerrar encore por completo?", listOf(
            Tv.MenuItem("Cerrar encore") { closeCompletely() },
            Tv.MenuItem("Seguir en encore") {},
        ))
    }

    /** Music, AirPlay and their services stop, the task leaves the recent apps and the process ends. */
    private fun closeCompletely() {
        Timeline.add("app: cerrada desde el menú")
        try { Playback.pause() } catch (e: Throwable) {}
        try { player.stop() } catch (e: Throwable) {}
        try { com.megarohas.amtv.airplay.AirPlayService.stop(this) } catch (e: Throwable) {}
        try { stopService(android.content.Intent(this, com.megarohas.amtv.ui.PlaybackService::class.java)) } catch (e: Throwable) {}
        finishAndRemoveTask()
        root.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 400)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        if (splash.isUp && k != KeyEvent.KEYCODE_BACK) return true
        if (siteShown) {
            if (popups.isNotEmpty() && signinJs.isNotEmpty() && signinPage(top()?.url) && signinDispatch(e)) return true
            if (Cursor.handles(k)) return cursor.onKey(e)
            if (k == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) {
                    val p = popups.lastOrNull()
                    if (p != null) { if (p.canGoBack()) p.goBack() else closePopup(p) }
                    else if (pageFor == "site") { closePage(); Tv.setShown(true) }
                    else { showSite(false); Tv.signin() }
                }
                return true
            }
            return super.dispatchKeyEvent(e)
        }
        // Typing in a field: ↑ ↓ and Back still belong to the interface (they leave the field); the rest is the field's.
        if (Keyboard.field != null) {
            val down = e.action == KeyEvent.ACTION_DOWN
            when (k) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) Tv.key(if (k == KeyEvent.KEYCODE_DPAD_UP) "up" else "down"); return true }
                KeyEvent.KEYCODE_BACK -> { if (!down && !e.isCanceled) Tv.key("back"); return true }
            }
            return super.dispatchKeyEvent(e)
        }
        if (uiDispatch(e)) return true
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled && !Tv.key("back")) askClose()
            return true
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            when (k) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { Playback.toggle(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { Playback.play(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { Playback.pause(); return true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { Playback.next(); return true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { Playback.prev(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { Playback.seekTo(Playback.time + 15); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { Playback.seekTo(maxOf(0.0, Playback.time - 15)); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    // ---------------------------------------------------------------- intents, lifecycle

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i; playFrom(i) }

    /**
     * `--es play <id>`: a station (ra.…), playlist (pl./p.…), album (numeric / l.…) or library song (i.…).
     * `--es cmd next|prev|pause|play|toggle|favorite|unfavorite`: the player (the voice remote's commands).
     */
    private fun playFrom(i: Intent?) {
        when (val cmd = i?.getStringExtra("cmd")) {
            "next" -> Playback.next()
            "prev" -> Playback.prev()
            "pause" -> Playback.pause()
            "play" -> Playback.play()
            "toggle" -> Playback.toggle()
            "favorite", "unfavorite" -> favorite(cmd == "favorite")
        }
        val id = i?.getStringExtra("play")
        if (id == null || !id.matches(Regex("[A-Za-z0-9._-]{1,100}"))) return
        i?.removeExtra("play")
        Log.i(TAG, "play $id")
        pendingPlay = id
        if (!splash.isUp) splash.show(str("status_play")) else splash.status(str("status_play"))
        flushPlay()
    }

    private var pendingPlay: String? = null

    /** The launch command, once the interface is up and signed in; the splash lifts when it plays (or after 20 s). */
    private fun flushPlay() {
        val id = pendingPlay ?: return
        if (!uiStarted || Tv.signingIn) return
        pendingPlay = null
        val type = when {
            id.startsWith("ra.") -> "stations"; id.startsWith("pl.") -> "playlists"; id.startsWith("p.") -> "library-playlists"
            id.startsWith("l.") -> "library-albums"; id.startsWith("i.") -> "library-songs"; else -> "albums"
        }
        var off: (() -> Unit)? = null
        val lift = Runnable { off?.invoke(); if (splash.isUp) splash.hide() }
        off = Playback.on(Playback.Ev.STATE) { if (Playback.state == 2) { root.removeCallbacks(lift); lift.run() } }
        root.postDelayed(lift, 20000)
        com.megarohas.amtv.ui.Actions.play(Res(JSONObject().put("id", id).put("type", type)), el = null)
    }

    /** «Мне нравится» adds the song playing; «мне не нравится» removes it, only if it was a favourite. */
    private fun favorite(on: Boolean) {
        val np = Playback.item
        val id = np?.catalogId.orEmpty()
        if (id.isEmpty()) { if (on) Tv.toast(t("Нечего добавить в избранное")); return }
        val fail = { e: Throwable -> Tv.toast(t("Не получилось: ") + Res.plain(e.toString())) }
        if (on) com.megarohas.amtv.ui.Actions.setFavorite(id, true).then { Tv.toast(t("Добавлено в избранное: ") + np!!.title) }.catch(fail)
        else com.megarohas.amtv.ui.Actions.isFavorite(id).then { was ->
            if (was) com.megarohas.amtv.ui.Actions.setFavorite(id, false).then { Tv.toast(t("Убрано из избранного: ") + np!!.title) }.catch(fail)
        }.catch(fail)
    }

    /** Settings → Site mode: Apple's site with the pointer; Back comes back to the interface. */
    private fun openSite() {
        openPage("site")
        showSite(true)
    }

    private fun attachCursor() {
        val lp = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        )
        lp.token = root.windowToken
        lp.title = "amtv cursor"
        windowManager.addView(cursor, lp)
    }

    override fun onStart() { super.onStart(); started = true; CrashLog.foreground(this, true); root.removeCallbacks(pauseIfLeft); checkScreenReader() }
    override fun onStop() { super.onStop(); started = false; CrashLog.foreground(this, false); root.postDelayed(pauseIfLeft, 1200) }
    override fun onPause() { super.onPause(); CookieManager.getInstance().flush() }

    /** The system is short of memory, or the app went out of sight: what can be made again is let go, so the
     *  system has less reason to close the app (and the next start is not a slow cold one). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        try { com.megarohas.amtv.data.Images.trim(level) } catch (e: Exception) {}
    }

    override fun onDestroy() {
        try { unregisterReceiver(dreams) } catch (ignored: IllegalArgumentException) {}   // never registered (an early return)
        (getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager).removeAccessibilityStateChangeListener(a11yChanged)
        if (cursor.isAttachedToWindow) windowManager.removeViewImmediate(cursor)
        for (p in popups) p.destroy()
        player.release()
        web?.destroy()
        super.onDestroy()
    }

    private fun checkScreenReader() {
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        screenReader = am.isTouchExplorationEnabled || am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE,
        ).isNotEmpty()
        com.megarohas.amtv.ui.Tv.reader = screenReader
    }

    private fun str(name: String, vararg args: Any): String = localized().getString(res(name, "string"), *args)

    private fun localized(): Resources {
        val l = prefs.getString("lang", "") ?: ""
        if (l.isEmpty()) return resources
        val c = Configuration(resources.configuration)
        c.setLocale(Locale.forLanguageTag(if (l == "zh") "zh-Hans" else l))
        return createConfigurationContext(c).resources
    }

    internal fun res(name: String, type: String): Int {
        val id = resources.getIdentifier(name, type, packageName)
        return if (id != 0) id else resources.getIdentifier(name, type, MainActivity::class.java.`package`!!.name)
    }

    private fun home(): String {
        val sf = Session.storefront
        return if (sf.matches(Regex("[a-z]{2}"))) "https://music.apple.com/$sf/search" else "https://music.apple.com/search"
    }

    companion object {
        const val TAG = "amtv"
        private val SESSION = arrayOf("media-user-token", "itre", "itspod", "itua", "pldfltcid", "pltvcid")
        private const val SIGNIN_HOST = "https://authorize.music.apple.com/"
        private const val SITE = "https://music.apple.com/"

        private fun FILL() = ViewGroup.LayoutParams(-1, -1)

        private fun desktop(ua: String): String {
            val major = Regex("Chrome/(\\d+)").find(ua)?.groupValues?.get(1) ?: "140"
            return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        }

        private fun apple(u: Uri?): Boolean {
            val h = u?.host ?: return false
            return h == "apple.com" || h.endsWith(".apple.com")
        }

        private fun signinPage(url: String?): Boolean {
            val h = url?.let { Uri.parse(it).host }
            return h == "idmsa.apple.com" || h == "authorize.music.apple.com"
        }

        private fun cookie(header: String?, name: String): String? {
            if (header == null) return null
            for (part in header.split(";")) {
                val eq = part.indexOf('=')
                if (eq > 0 && part.substring(0, eq).trim() == name) return part.substring(eq + 1).trim().ifEmpty { null }
            }
            return null
        }
    }
}
