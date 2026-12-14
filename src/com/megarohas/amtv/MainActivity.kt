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
import android.view.inputmethod.InputMethodManager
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
import com.megarohas.amtv.media.Logos
import com.megarohas.amtv.media.MotionClips
import com.megarohas.amtv.player.NativePlayer
import com.megarohas.amtv.web.Intercept
import com.megarohas.amtv.web.Scripts
import com.megarohas.amtv.web.Scripts.Companion.js
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * music.apple.com full screen in a WebView, driven by the remote through [Cursor].
 * Android TV has no Chrome, so there is no PWA to install: this is the wrapper instead.
 */
class MainActivity : Activity() {

    private lateinit var pages: FrameLayout                  // the main page, popups on top
    private lateinit var web: WebView
    private val popups = ArrayList<WebView>()
    private lateinit var cursor: Cursor
    private lateinit var scripts: Scripts
    private lateinit var intercept: Intercept
    private lateinit var clips: MotionClips
    private lateinit var logos: Logos
    private lateinit var splash: Splash
    private lateinit var root: FrameLayout
    private lateinit var videoSurface: SurfaceView
    private var nativePlayer: NativePlayer? = null
    private var signinJs = ""                                // remote-friendly look for Apple's sign-in popup
    private var siOkDown = false
    private var tv = false                                   // our TV interface is up (else: the site + cursor)
    private var okDown = false
    private var okHeld = false
    private var pageReady = false
    private var injected = false                             // the interface is in the current document
    private var pageStartedAt = 0L
    private var started = false
    private var dreaming = false
    @Volatile private var screenReader = false               // TalkBack & co are on: they read the page itself
    private val a11yChanged = AccessibilityManager.AccessibilityStateChangeListener { checkScreenReader() }
    private val touchChanged = AccessibilityManager.TouchExplorationStateChangeListener { checkScreenReader() }
    private var storefrontReload: String? = null             // the storefront the site was reopened in
    private var pendingPlay: String? = null                  // `--es play ra.…`, kept until the page takes it

    // Leaving the app pauses the music; the TV's screensaver (a "dream") does not count as leaving.
    private val dreams = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            dreaming = Intent.ACTION_DREAMING_STARTED == i.action
        }
    }
    private val pauseIfLeft = Runnable {
        if (started || dreaming) return@Runnable
        Log.i(TAG, "left the app: pause")
        nativePlayer?.let { if (it.isPlaying()) it.pause() }
        web.evaluateJavascript("try{MusicKit.getInstance().pause()}catch(e){}", null)
    }

    private val prefs by lazy { getSharedPreferences("amtv", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WebView.setWebContentsDebuggingEnabled(true)          // reachable only through adb
        CookieManager.getInstance().setAcceptCookie(true)
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        am.addAccessibilityStateChangeListener(a11yChanged)
        am.addTouchExplorationStateChangeListener(touchChanged)
        checkScreenReader()

        scripts = Scripts(this, ::res)
        clips = MotionClips(this)
        logos = Logos(this)
        intercept = Intercept(assets, clips, logos)

        pages = FrameLayout(this)
        pages.setBackgroundColor(Color.BLACK)
        web = newPage()
        pages.addView(web, FILL())
        web.addJavascriptInterface(Bridge(), "AmtvNative")
        // Under the splash the site loads, the sign-in is restored from cookies and our interface builds its first
        // screen; it lifts when the page says ready (30 s at most, never stuck).
        root = FrameLayout(this)
        videoSurface = SurfaceView(this)
        // Secure (L1) decoders draw protected buffers: only a secure surface may show them (set before attach).
        videoSurface.setSecure(true)
        videoSurface.visibility = View.GONE
        root.addView(videoSurface, FILL())
        root.addView(pages, FILL())
        setContentView(root)
        splash = Splash(this, root, ::res) {
            if (!tv) { cursor.visibility = View.VISIBLE; cursor.show() }   // no TV interface: the site needs the pointer
            Log.i(TAG, "splash off")
        }
        nativePlayer = NativePlayer(this, videoSurface, object : NativePlayer.EventSink {
            override fun onEvent(jsObject: String) {
                if (jsObject.contains("\"type\":\"diag\"")) {
                    runOnUiThread { web.evaluateJavascript("window.__amtvDiagEvent&&window.__amtvDiagEvent($jsObject)", null) }
                    return
                }
                // Video events go to the video screen, audio events to the JS-side native queue (now playing).
                val fn = if (nativePlayer?.isVideoActive() == true) "__amtvVideoEvent" else "__amtvAudioEvent"
                runOnUiThread {
                    web.evaluateJavascript("(function(o){window.__amtvStats&&__amtvStats(o);window.$fn&&window.$fn(o)})($jsObject)", null)
                }
            }

            override fun onVideoMode(active: Boolean) {
                runOnUiThread {
                    videoSurface.visibility = if (active) View.VISIBLE else View.GONE
                    pages.setBackgroundColor(if (active) Color.TRANSPARENT else Color.BLACK)
                    web.setBackgroundColor(if (active) Color.TRANSPARENT else Color.BLACK)
                }
            }
        })
        splash.show(str("status_starting"))
        cursor = Cursor(this, { top() }) { web.evaluateJavascript("window.__amtv&&__amtv.wake(2500)", null) }
        cursor.visibility = View.INVISIBLE                    // until we know it's needed (site mode)
        pages.post { attachCursor() }
        signinJs = scripts.raw("signin")
        web.loadUrl(home())
        playFrom(intent)
        val f = IntentFilter(Intent.ACTION_DREAMING_STARTED).apply { addAction(Intent.ACTION_DREAMING_STOPPED) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(dreams, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(dreams, f)
        // The interface's script is put together off the main thread while the site loads.
        Thread({ scripts.page(versionName(), prefs.getString("lang", "") ?: "") }, "amtv-scripts").start()
    }

    override fun onStart() {
        super.onStart()
        started = true
        pages.removeCallbacks(pauseIfLeft)
        checkScreenReader()                                   // turned on in Settings meanwhile
    }

    // The dream broadcast can land just after onStop: decide a moment later.
    override fun onStop() {
        super.onStop()
        started = false
        pages.postDelayed(pauseIfLeft, 1200)
    }

    // Already running (singleTask): a voice command or adb asking for something to play.
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        intent = i
        playFrom(i)
    }

    /**
     * `--es play <id>`: a station (ra.…), playlist (pl./p.…), album (numeric / l.…) or library song (i.…).
     * `--es cmd next|prev|pause|play|toggle|favorite|unfavorite`: the player (the voice remote's commands).
     */
    private fun playFrom(i: Intent?) {
        val cmd = i?.getStringExtra("cmd")
        if (cmd != null && cmd.matches(Regex("next|prev|pause|play|toggle|favorite|unfavorite"))) {
            Log.i(TAG, "cmd $cmd")
            web.evaluateJavascript("window.__tv&&__tv.command('$cmd')", null)
        }
        val id = i?.getStringExtra("play")
        if (id == null || !id.matches(Regex("[A-Za-z0-9._-]{1,100}"))) return
        Log.i(TAG, "play $id")
        splash.show(str("status_play"))
        pendingPlay = id
        flushPlay()
    }

    // Re-sent on every load until the interface says it took it (Bridge.played): a page that reloads before our
    // interface is up must not lose the station.
    private fun flushPlay() {
        val id = pendingPlay ?: return
        if (!pageReady) return
        web.evaluateJavascript("window.__amtvPlay='$id';window.__tv&&__tv.flushPlay()", null)
    }

    /** A see-through panel window over the activity: redrawing it leaves the page's window alone. */
    private fun attachCursor() {
        val lp = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        )
        lp.token = pages.windowToken
        lp.title = "amtv cursor"
        windowManager.addView(cursor, lp)
    }

    // The splash speaks the interface's language: the one chosen in Settings if any, else the system's.
    private fun str(name: String, vararg args: Any): String = localized().getString(res(name, "string"), *args)

    private fun localized(): Resources {
        val l = prefs.getString("lang", "") ?: ""
        if (l.isEmpty()) return resources
        val c = Configuration(resources.configuration)
        c.setLocale(Locale.forLanguageTag(if (l == "zh") "zh-Hans" else l))   // values-b+zh+Hans
        return createConfigurationContext(c).resources
    }

    // Resources keep the source package's name even in a renamed build (make dev → ….amtv.dev).
    internal fun res(name: String, type: String): Int {
        val id = resources.getIdentifier(name, type, packageName)
        return if (id != 0) id else resources.getIdentifier(name, type, MainActivity::class.java.`package`!!.name)
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun top(): WebView = if (popups.isEmpty()) web else popups[popups.size - 1]

    // Without a storefront in the path Apple's site picks one from the browser's language (en-US here, whatever the
    // account), and MusicKit then refuses to play an account from another country (CONTENT_EQUIVALENT). The page
    // reports the account's storefront once signed in; it is kept here.
    private fun home(): String {
        val sf = prefs.getString("storefront", "") ?: ""
        return if (STOREFRONT.matches(sf)) "https://music.apple.com/$sf/search" else HOME
    }

    // Any accessibility service that may read windows (a button remapper) makes Chromium mirror the whole page as an
    // accessibility tree and update it as the page changes: about a tenth of the page's work while browsing. Only a
    // screen reader uses that tree, so only with one on does the page get asked for it.
    private fun checkScreenReader() {
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        screenReader = am.isTouchExplorationEnabled || am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE,
        ).isNotEmpty()
    }

    private fun newPage(): WebView {
        val v = object : WebView(this) {
            override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? =
                if (screenReader) super.getAccessibilityNodeProvider() else null
        }
        val s = v.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        // Apple's sign-in opens a popup and reports back to its opener
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.userAgentString = desktop(s.userAgentString)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        v.setBackgroundColor(Color.BLACK)
        v.webViewClient = client
        v.webChromeClient = chrome
        return v
    }

    /**
     * The interface goes into the page as soon as the new document has something to show (onPageCommitVisible),
     * no longer after every image and script of the site has loaded (onPageFinished, still the fallback). Its
     * scripts are parsed while Apple's own bundle downloads, and it waits for MusicKit by itself.
     */
    private fun inject(v: WebView, url: String?, how: String) {
        if (v != web || injected || url == null || !apple(Uri.parse(url))) return
        injected = true
        Log.i(TAG, "inject ($how, ${SystemClock.elapsedRealtime() - pageStartedAt} ms after start) $url")
        if (!pageReady) splash.status(str("status_interface"))
        v.evaluateJavascript(scripts.page(versionName(), prefs.getString("lang", "") ?: ""), null)
        v.evaluateJavascript("window.__tv&&__tv.tl&&__tv.tl('interfaz inyectada ($how) a los ${SystemClock.elapsedRealtime() - pageStartedAt} ms de abrir la página')", null)
        pageReady = true
        flushPlay()
    }

    private val client = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = intercept.answer(request)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (request.isForMainFrame) {
                Log.i(TAG, "navigate ${request.url} redirect=${request.isRedirect} gesture=${request.hasGesture()}")
                if (!pageReady) splash.status(str("status_opening"))
            }
            val scheme = request.url.scheme
            if (scheme == "https" || scheme == "http") return false
            Log.i(TAG, "not opening ${request.url}")           // itms:, music:, intent: — nothing here handles them
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (view == web) {
                injected = false
                pageStartedAt = SystemClock.elapsedRealtime()
            }
        }

        override fun onPageCommitVisible(view: WebView, url: String?) = inject(view, url, "visible")

        override fun onPageFinished(view: WebView, url: String?) {
            if (view != web) {
                // Apple's sign-in popup: arrows and OK instead of the pointer.
                if (signinPage(url) && signinJs.isNotEmpty()) {
                    // The hint speaks the language picked in Settings ("" = the system's).
                    view.evaluateJavascript("window.__amtvLang=" + js(prefs.getString("lang", "") ?: "") + ";\n" + signinJs, null)
                    cursor.visibility = View.INVISIBLE
                }
                return
            }
            if (url == null || !apple(Uri.parse(url))) return
            Log.i(TAG, "page finished $url")
            inject(view, url, "load")
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            Log.w(TAG, "load failed: ${error.description} ${request.url}")
            val url = request.url.toString()
            val html = "<html><body style='background:#000;color:#ddd;font:22px sans-serif;" +
                "display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;margin:0'" +
                " onclick=\"location.replace(" + TextUtils.htmlEncode(js(url)) + ")\">" +
                "<p>" + TextUtils.htmlEncode(str("error_open", request.url.host ?: "")) + "</p>" +
                "<p style='color:#888;font-size:16px'>" + TextUtils.htmlEncode(error.description.toString()) + "</p>" +
                "<p>" + TextUtils.htmlEncode(str("error_retry")) + "</p></body></html>"
            view.loadDataWithBaseURL(null, html, "text/html", "utf-8", url)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // The 2 GB box may kill the renderer under memory pressure: start over instead of crashing.
            Log.w(TAG, "renderer gone, crashed=${detail.didCrash()}")
            if (view == web) {
                pageReady = false
                for (p in popups) { pages.removeView(p); p.destroy() }
                popups.clear()
                pages.removeView(web)
                web.destroy()
                web = newPage()
                web.addJavascriptInterface(Bridge(), "AmtvNative")
                pages.addView(web, 0, FILL())
                web.loadUrl(home())
            } else {
                close(view)
            }
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            // Widevine for the music itself; nothing else, and only for Apple.
            for (r in request.resources) {
                if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID == r && apple(request.origin)) {
                    request.grant(arrayOf(r))
                    return
                }
            }
            Log.i(TAG, "denied ${TextUtils.join(",", request.resources)} for ${request.origin}")
            request.deny()
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val p = newPage()
            popups.add(p)
            pages.addView(p, FILL())
            (resultMsg.obj as WebView.WebViewTransport).webView = p
            resultMsg.sendToTarget()
            Log.i(TAG, "popup opened")
            return true
        }

        override fun onCloseWindow(window: WebView) = close(window)
    }

    /** What the injected TV interface may ask of the app. Nothing here touches data beyond what is described. */
    private inner class Bridge {
        /** Our animated cover streams with hls.js: its host must go through. */
        @JavascriptInterface fun motion(on: Boolean) { intercept.motionOn = on }

        /** A MusicKit music video is open: its segments (mvod.itunes.apple.com) must go through. */
        @JavascriptInterface fun videoSegments(on: Boolean) { intercept.videoOn = on }

        /**
         * An animated cover downloaded by the app into one MP4 on disk (see MotionClips). The answer comes back as
         * window.__amtvClip(id, {url, size, mb, ms, cached, sizes} | {error}).
         */
        @JavascriptInterface
        fun clip(id: Int, src: String?, need: Int, forced: Boolean, cap: Int) {
            if (src == null) return
            clips.request(src, need, forced, cap) { r -> answer("__amtvClip", id, r?.toString() ?: "null") }
        }

        /** An artist logo looked at by the app (see Logos): window.__amtvLogo(id, {src, note}). */
        @JavascriptInterface
        fun logo(id: Int, key: String?, tries: String?) {
            val list = try { JSONArray(tries ?: "[]") } catch (e: Exception) { JSONArray() }
            logos.request(key ?: "", list) { r -> answer("__amtvLogo", id, r.toString()) }
        }

        /** One language's interface table, for a language the page was not given at start. */
        @JavascriptInterface fun i18n(code: String?): String = scripts.table(code ?: "")

        /** Which native core this build runs ("" when it did not load). */
        @JavascriptInterface fun core(): String = if (Core.loaded) Core.version() ?: "" else ""

        /**
         * MusicKit just lost its session. If the sign-in host holds a session the site does not have (a fresh token,
         * or one the site has an older copy of), it is copied over and the site reopens: true. False when there is
         * nothing newer to bring over (a real sign-out).
         */
        @JavascriptInterface
        fun recoverSession(): Boolean {
            var done = false
            val latch = CountDownLatch(1)
            runOnUiThread { done = keepSession(); latch.countDown() }
            try { latch.await(2, TimeUnit.SECONDS) } catch (ignored: InterruptedException) {}
            return done
        }

        /** Codecs, secure decoders, FFmpeg, Widevine and the native core opened in the background ahead of time. */
        @JavascriptInterface fun warmUp() = NativePlayer.warmUp(applicationContext)

        @JavascriptInterface fun warmInfo(): String = NativePlayer.warmReport

        /** hls.js (assets/web/hls.min.js), run in the page the first time an animated cover needs it. */
        @JavascriptInterface
        fun loadHls() {
            try {
                val src = assets.open("web/hls.min.js").use { it.readBytes().toString(Charsets.UTF_8) }
                runOnUiThread { web.evaluateJavascript("if(!window.Hls){$src\n}", null) }
            } catch (e: Exception) {
                Log.w(TAG, "hls.js is not in this build")
            }
        }

        @JavascriptInterface fun mode(m: String?) = runOnUiThread { setTv(m == "tv") }

        /** The page focused a text field from a remote key (not a user gesture), so Chromium won't. */
        @JavascriptInterface
        fun keyboard() = runOnUiThread {
            web.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(web, 0)
        }

        /**
         * Lift the splash once the WebView will draw the page as it is now (our interface, not the site). A page being
         * replaced (a reopen in another storefront, a reload) can still say ready on its way out: that must not lift
         * the splash put up for its successor.
         */
        @JavascriptInterface
        fun ready() = runOnUiThread {
            if (!pageReady) return@runOnUiThread
            val gen = splash.gen
            web.postVisualStateCallback(0, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (gen == splash.gen) splash.hide()
                }
            })
        }

        /** A line under the splash dots: what the interface is doing right now. */
        @JavascriptInterface
        fun status(text: String?) {
            if (text == null) return
            val t = if (text.length > 80) text.substring(0, 80) + "…" else text
            runOnUiThread { splash.status(t) }
        }

        @JavascriptInterface fun played() = runOnUiThread { pendingPlay = null }

        /** Music is playing: keep the screen on so the TV's screensaver doesn't cover the player. */
        @JavascriptInterface
        fun playing(on: Boolean) = runOnUiThread {
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            Log.i(TAG, if (on) "keep screen on" else "screen may sleep")
        }

        /** The interface language picked in Settings ("" = follow the system), for the splash lines. */
        @JavascriptInterface
        fun lang(l: String?) {
            if (l != null && l.matches(Regex("|[a-z]{2}"))) prefs.edit().putString("lang", l).apply()
        }

        /**
         * The signed-in account's storefront and the one the site opened with. Remembered for the next start; when
         * they differ, the site reopens in the account's storefront (once per storefront).
         */
        @JavascriptInterface
        fun storefront(account: String?, page: String?) {
            if (account == null || !STOREFRONT.matches(account)) return
            prefs.edit().putString("storefront", account).apply()
            if (account == page) return
            runOnUiThread {
                if (account == storefrontReload) return@runOnUiThread     // reopened there already: don't loop
                storefrontReload = account
                Log.i(TAG, "storefront $page -> $account: reopening the site")
                splash.show(str("status_region"))
                pageReady = false
                web.loadUrl(home())
            }
        }

        /** Start the page over behind the splash (e.g. after switching the interface language). */
        @JavascriptInterface
        fun reload() = runOnUiThread {
            splash.show(str("status_interface"))
            pageReady = false
            web.reload()
        }

        @JavascriptInterface fun exit() = runOnUiThread { moveTaskToBack(true) }

        @JavascriptInterface fun playVideo(json: String) { nativePlayer?.playVideo(json) }
        @JavascriptInterface fun stopVideo() { nativePlayer?.stop() }
        @JavascriptInterface fun videoToggle() { nativePlayer?.toggle() }
        @JavascriptInterface fun videoSeekDelta(sec: Int) { nativePlayer?.seekDeltaSec(sec) }
        @JavascriptInterface fun setVideoQuality(maxHeight: Int) { nativePlayer?.setVideoQuality(maxHeight) }
        @JavascriptInterface fun setVideoScale(mode: String?) { nativePlayer?.setVideoScale(mode) }
        @JavascriptInterface fun setSubtitleTrack(idx: Int) { nativePlayer?.setSubtitleTrack(idx) }
        @JavascriptInterface fun playAudio(json: String) { nativePlayer?.playAudio(json) }
        @JavascriptInterface fun stopAudio() { nativePlayer?.stop() }
        @JavascriptInterface fun audioPlay() { nativePlayer?.play() }
        @JavascriptInterface fun audioPause() { nativePlayer?.pause() }
        @JavascriptInterface fun audioSeekTo(ms: Long) { nativePlayer?.seekToMs(ms) }
        @JavascriptInterface fun updateAudioSettings(atmos: Boolean, quality: String?) { nativePlayer?.updateAudioSettings(atmos, quality) }
        @JavascriptInterface fun setVerboseDiag(on: Boolean) { nativePlayer?.setVerboseDiag(on) }
        @JavascriptInterface fun getPlaybackDiag(): String = nativePlayer?.getDiagDump() ?: ""
    }

    /** A bridge answer back into the page, on the main thread. */
    private fun answer(fn: String, id: Int, json: String) {
        runOnUiThread { web.evaluateJavascript("window.$fn&&window.$fn($id,$json)", null) }
    }

    private fun setTv(on: Boolean) {
        tv = on
        cursor.visibility = if (on) View.INVISIBLE else View.VISIBLE
        if (!on) cursor.show()
        Log.i(TAG, if (on) "tv mode" else "site mode")
    }

    private fun tvKey(name: String) = web.evaluateJavascript("window.__tv&&__tv.key('$name')", null)

    private fun direction(k: Int): String? = when (k) {
        KeyEvent.KEYCODE_DPAD_UP -> "up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
        else -> null
    }

    /** Remote → the TV interface: arrows on press (and auto-repeat), OK on release, a held OK is "hold". */
    private fun tvDispatch(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        direction(k)?.let { if (down) tvKey(it); return true }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A) {
            if (down && e.repeatCount == 0) { okDown = true; okHeld = false }
            else if (down && e.repeatCount == 1 && okDown) { okHeld = true; tvKey("hold") }
            else if (!down && okDown) { okDown = false; if (!okHeld) tvKey("ok") }
            return true
        }
        if (k == KeyEvent.KEYCODE_MENU) {
            if (down && e.repeatCount == 0) tvKey("hold")
            return true
        }
        return false
    }

    private fun signinOnTop(): Boolean = popups.isNotEmpty() && signinJs.isNotEmpty() && signinPage(top().url)

    /** Arrows move the sign-in page's own focus ring; OK types into a field (keyboard) or presses. */
    private fun signinDispatch(e: KeyEvent): Boolean {
        val k = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val p = top()
        direction(k)?.let {
            if (down) p.evaluateJavascript("window.__amtvSignin&&__amtvSignin.key('$it')", null)
            return true
        }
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

    /** A finger tap at CSS-pixel coordinates of a page: to the browser, the person's own tap. */
    private fun tapAt(v: WebView, cssX: Float, cssY: Float) {
        val d = resources.displayMetrics.density
        val x = cssX * d
        val y = cssY * d
        val t = SystemClock.uptimeMillis()
        v.requestFocus()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        v.dispatchTouchEvent(down)
        down.recycle()
        v.postDelayed({
            val up = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            v.dispatchTouchEvent(up)
            up.recycle()
        }, 40)
    }

    private fun close(p: WebView) {
        if (!popups.remove(p)) return
        pages.removeView(p)
        p.destroy()
        if (!tv && popups.isEmpty()) cursor.visibility = View.VISIBLE
        Log.i(TAG, "popup closed")
        CookieManager.getInstance().flush()
        // A moment for MusicKit to take the token the popup handed over before deciding anything.
        if (popups.isEmpty()) web.postDelayed({ if (popups.isEmpty()) keepSession() }, 1200)
    }

    // Apple's sign-in can leave the new session (media-user-token and its companions) only on
    // authorize.music.apple.com. The site then sees no token (or the old one of an expired session), Apple's sign-in
    // service answers 403 and MusicKit signs out a second later (issue #2). So when the sign-in host has a token the
    // site lacks or holds an older copy of, those cookies are copied to apple.com and the site reopens. A site with
    // the same token is left alone.
    private fun keepSession(): Boolean {
        val cm = CookieManager.getInstance()
        cm.flush()
        val from = cm.getCookie(SIGNIN_HOST)
        val site = cm.getCookie(SITE)
        val fresh = cookie(from, SESSION[0])
        if (fresh == null || fresh == cookie(site, SESSION[0])) return false
        val copied = ArrayList<String>()
        for (name in SESSION) {
            val v = cookie(from, name)
            if (v == null || v == cookie(site, name)) continue
            cm.setCookie(SITE, "$name=$v; Domain=.apple.com; Path=/; Secure; Max-Age=15552000")
            copied.add(name)
        }
        cm.flush()
        Log.i(TAG, "session cookies copied to apple.com $copied: reopening the site")
        splash.show(str("status_interface"))
        pageReady = false
        // A line in the page's diagnostics log (names only), then the site again.
        web.evaluateJavascript("window.__amtv&&__amtv.diag({ev:'session-cookies-copied',names:" + js(TextUtils.join(",", copied)) + "})") {
            web.loadUrl(home())
        }
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        if (splash.isUp && k != KeyEvent.KEYCODE_BACK) return true     // nothing to press yet
        if (tv && tvDispatch(e)) return true
        if (signinOnTop() && signinDispatch(e)) return true
        if (!tv && Cursor.handles(k)) return cursor.onKey(e)
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) back()
            return true
        }
        val np = nativePlayer
        if (np != null && np.isActive() && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            when (k) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { np.toggle(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { np.play(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> { np.pause(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { np.seekDeltaSec(15); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { np.seekDeltaSec(-15); return true }
            }
        }
        val mediaJs = media(k)
        if (mediaJs != null) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                web.evaluateJavascript("(function(){try{var m=MusicKit.getInstance();$mediaJs}catch(e){console.log('amtv media: '+e)}})()", null)
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    private fun back() {
        if (tv) {
            // The interface walks its own screens back; at its root it says false and we go home.
            web.evaluateJavascript("window.__tv?__tv.key('back'):false") { r -> if (r != "true") moveTaskToBack(true) }
            return
        }
        cursor.show()
        if (popups.isNotEmpty()) {
            val p = top()
            if (p.canGoBack()) p.goBack() else close(p)
        } else {
            // Out of the site and back to the TV interface; without it, home like a music app.
            web.evaluateJavascript("window.__tv?(__tv.show(),true):false") { r ->
                if (r == "true") return@evaluateJavascript
                if (web.canGoBack()) web.goBack() else moveTaskToBack(true)   // music keeps playing
            }
        }
    }

    // No web.onPause()/pauseTimers(): the music has to keep going behind the launcher or screensaver.
    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        unregisterReceiver(dreams)
        val am = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        am.removeAccessibilityStateChangeListener(a11yChanged)
        am.removeTouchExplorationStateChangeListener(touchChanged)
        if (cursor.isAttachedToWindow) windowManager.removeViewImmediate(cursor)
        for (p in popups) p.destroy()
        nativePlayer?.release()
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val TAG = "amtv"
        // Search, not home: the hidden site's home plays animated artwork non-stop (see page.js).
        private const val HOME = "https://music.apple.com/search"
        private val STOREFRONT = Regex("[a-z]{2}")
        private val SESSION = arrayOf("media-user-token", "itre", "itspod", "itua", "pldfltcid", "pltvcid")
        private const val SIGNIN_HOST = "https://authorize.music.apple.com/"
        private const val SITE = "https://music.apple.com/"

        private fun FILL() = ViewGroup.LayoutParams(-1, -1)

        /** The desktop layout (and no "open in the app" detours): Chrome on Linux, same engine version. */
        private fun desktop(ua: String): String {
            val major = Regex("Chrome/(\\d+)").find(ua)?.groupValues?.get(1) ?: "140"
            return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"
        }

        private fun apple(u: Uri?): Boolean {
            val h = u?.host ?: return false
            return h == "apple.com" || h.endsWith(".apple.com")
        }

        // The Apple ID pages (address, password, codes), then "You are signed in. Continue" for Apple Music.
        private fun signinPage(url: String?): Boolean {
            val h = url?.let { Uri.parse(it).host }
            return h == "idmsa.apple.com" || h == "authorize.music.apple.com"
        }

        private fun media(k: Int): String? = when (k) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> "m.isPlaying?m.pause():m.play()"
            KeyEvent.KEYCODE_MEDIA_PLAY -> "m.play()"
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> "m.pause()"
            KeyEvent.KEYCODE_MEDIA_NEXT -> "m.skipToNextItem()"
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "m.skipToPreviousItem()"
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "m.seekToTime(m.currentPlaybackTime+15)"
            KeyEvent.KEYCODE_MEDIA_REWIND -> "m.seekToTime(Math.max(0,m.currentPlaybackTime-15))"
            else -> null
        }

        /** The value of cookie [name] in a Cookie header (CookieManager.getCookie), or null. */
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
