package com.megarohas.amtv.ui.screens

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.megarohas.amtv.data.I18n
import com.megarohas.amtv.data.Prefs
import com.megarohas.amtv.data.t
import com.megarohas.amtv.ui.Btn
import com.megarohas.amtv.ui.Common
import com.megarohas.amtv.ui.FRow
import com.megarohas.amtv.ui.RowLayout
import com.megarohas.amtv.ui.Screen
import com.megarohas.amtv.ui.Theme
import com.megarohas.amtv.ui.TickView
import com.megarohas.amtv.ui.Tv
import com.megarohas.amtv.ui.label

/**
 * Screens that come in later stages of the native interface stand here meanwhile, plus a first Settings (language,
 * Dolby Atmos, sound quality, sign out) so playback can be tried, and the sign-in screen.
 */
object Basic {
    private fun dp(v: Int) = Theme.dp(v)

    private fun later(s: Screen, title: String, stage: Int) {
        s.setContent(listOf(Common.h1(title), Common.msg("La versión nativa de esta pantalla llega en la etapa $stage.")))
        Tv.ready(s)
    }

    /** A settings row (`.set .item`): label, value line, optional check; OK changes it, ←/→ adjust cycles. */
    class SetRow(label: String, private val value: () -> String, private val check: (() -> Boolean)? = null) : FRow(Tv.act) {
        private val a = label(label, 18f, 500, Theme.TEXT)
        private val b = label("", 13f, 400, Theme.white(.6f))
        private val ck = TickView(Tv.act)

        init {
            val row = LinearLayout(Tv.act).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(56), dp(16), dp(56), dp(16)) }
            val tx = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
            tx.addView(a); tx.addView(b, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
            if (check != null) row.addView(ck, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(18) })
            addView(row, FrameLayout.LayoutParams(-1, -2))
            sync()
        }

        private var editV: View? = null
        /** A field in place of the value line while typing (null: back to the value). */
        fun editLine(e: View?) {
            editV?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
            editV = e
            val tx = a.parent as LinearLayout
            if (e != null) { b.visibility = View.GONE; tx.addView(e, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }) }
            else b.visibility = View.VISIBLE
        }

        fun sync() {
            if (editV != null) return
            b.text = value()
            b.visibility = if (b.text.isEmpty()) View.GONE else View.VISIBLE
            ck.visibility = if (check?.invoke() == true) View.VISIBLE else View.INVISIBLE
        }

        override fun focusChanged(on: Boolean) {
            setBackgroundColor(if (on) Color.WHITE else 0)
            a.setTextColor(if (on) Color.BLACK else Theme.TEXT)
            b.setTextColor(if (on) Theme.black(.6f) else Theme.white(.6f))
            ck.color = if (on) Color.BLACK else Color.WHITE
        }
    }

    /** A settings section head (`.sethd`): 13 px bold uppercase, white 50%. */
    private fun head(text: String) = label(text, 13f, 700, Theme.white(.5f)).apply {
        isAllCaps = true; letterSpacing = .08f; setPadding(dp(56), dp(26), dp(56), dp(8))
    }

    /** Settings (tv_screens.js S.settings), in the same order; developer options after OK seven times on the tab. */
    fun settings(s: Screen) {
        val onoff = { v: Boolean -> if (v) t("Вкл") else t("Выкл") }
        val rows = ArrayList<View>()
        rows.add(Common.h1(t("Настройки")))
        val list = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
        fun item(label: String, sub: String?, run: () -> Unit) = list.addView(SetRow(label, { sub ?: "" }).apply { onOk = run })
        fun toggle(label: String, key: String, hint: String? = null, after: (() -> Unit)? = null) {
            val r = SetRow(label, { onoff(Prefs.bool(key)) + (hint?.let { " · $it" } ?: "") }, { Prefs.bool(key) })
            val flip: () -> Unit = { Prefs.toggle(key); r.sync(); after?.invoke() }
            r.onOk = flip
            r.onKey = { k -> if (k == "left" || k == "right") { flip(); true } else false }
            list.addView(r)
        }
        fun cycle(label: String, key: String, opts: List<Pair<String, String>>, after: (() -> Unit)? = null) {
            val r = SetRow(label, { (opts.firstOrNull { it.first == Prefs.str(key) } ?: opts[0]).second })
            fun step(d: Int) {
                val i = maxOf(0, opts.indexOfFirst { it.first == Prefs.str(key) })
                Prefs.set(key, opts[(i + d + opts.size) % opts.size].first); r.sync(); after?.invoke()
            }
            r.onOk = { step(1) }
            r.onKey = { k -> if (k == "left" || k == "right") { step(if (k == "right") 1 else -1); true } else false }
            list.addView(r)
        }
        // text values (token, language code, font name) typed in place with the TV keyboard; Enter keeps, Back drops
        fun typed(label: String, key: String, secret: Boolean, shown: () -> String) {
            val r = SetRow(label, shown)
            val edit = com.megarohas.amtv.ui.Keyboard.field(Tv.act, "", 13f, Color.BLACK)
            if (secret) edit.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            var editing = false
            fun done(save: Boolean) {
                if (!editing) return
                editing = false
                com.megarohas.amtv.ui.Keyboard.close(edit)
                if (save) {
                    Prefs.set(key, edit.text.toString().trim()); com.megarohas.amtv.data.Lyrics.forget()
                    if (key == "airplayName" && Prefs.bool("airplay")) com.megarohas.amtv.airplay.AirPlay.restart(Tv.act)
                }
                r.editLine(null)
                r.sync()
            }
            com.megarohas.amtv.ui.Keyboard.watch(edit, 100000, {}) { done(true) }
            r.onOk = {
                if (!editing) {
                    editing = true
                    edit.setText(if (secret) "" else Prefs.str(key))
                    r.editLine(edit)
                }
                com.megarohas.amtv.ui.Keyboard.open(edit)
            }
            r.onKey = { k ->
                when {
                    k == "back" && editing -> { done(false); true }
                    (k == "up" || k == "down") && editing -> { done(true); false }
                    else -> false
                }
            }
            list.addView(r)
        }

        item(t("Режим сайта"), t("Сайт Apple Music с курсором. «Назад» вернёт сюда.")) { site?.invoke() }
        item(t("Язык"), I18n.langs.joinToString(" · ") { it.second }) {
            Tv.menu(t("Язык"), I18n.langs.map { (id, name) -> Tv.MenuItem(name, id == I18n.lang) { if (id != I18n.lang) { I18n.setLang(id); restart?.invoke() } } })
        }
        typed(t("Токен Musixmatch"), "mxm", true) { if (Prefs.str("mxm").isNotEmpty()) t("Задан") else t("Не задан — для перевода, если его нет у Apple") }
        cycle(t("Дополнительная строка"), "extra", listOf("none" to t("Нет"), "translation" to t("Перевод"), "romanization" to t("Романизация"),
            "both" to t("Романизация и перевод"))) { com.megarohas.amtv.data.Lyrics.forget() }
        typed(t("Язык перевода"), "trlang", false) { Prefs.str("trlang") }
        toggle(t("Перевод с помощью ИИ"), "aiTr", t("Если у Apple нет перевода, ИИ переводит песню целиком с учётом контекста. Отправляются текст, название и исполнитель — ничего личного.")) { com.megarohas.amtv.data.Lyrics.forget() }
        typed(t("Как переводить"), "aiStyle", false) { Prefs.str("aiStyle").ifEmpty { t("Не задано — например, «поэтичнее», «с рифмой»") } }
        val delay = SetRow(t("Задержка текста"), { (if (Prefs.int("delay") > 0) "+" else "") + Prefs.int("delay") + " " + t("мс") + "  ‹ ›" })
        delay.onKey = { k -> if (k == "left" || k == "right") { Prefs.set("delay", Prefs.int("delay") + (if (k == "right") 50 else -50)); delay.sync(); true } else false }
        list.addView(delay)
        toggle(t("Предпочитать версии Explicit"), "explicit") { com.megarohas.amtv.data.Lyrics.forget() }
        toggle(t("Анимированные обложки"), "anim")
        toggle(t("Показывать следующую песню"), "nextUp")
        toggle(t("Анимированные миниатюры"), "motionUi", t("Обложки и портреты оживают в карточках, альбомах и у артистов (больше трафика)"))
        toggle(t("Логотип артиста"), "artistLogo", t("Имя в фирменном начертании, если артист загрузил его в Apple Music"))
        list.addView(head(t("Качество анимаций")))
        for ((key, label, def) in listOf(Triple("motionQThumb", "Миниатюры (главная и списки)", 360), Triple("motionQAlbum", "Обложка на странице альбома", 480),
                Triple("motionQPlayer", "Плеер", 1080), Triple("motionQArtist", "Видео в профиле артиста", 720))) {
            cycle(t(label), key, listOf("auto" to t("Автоматически") + " (${def}p)") +
                listOf("360", "480", "720", "960", "1080", "1440", "2160").map { it to it + "p · " + t("принудительно") })
        }
        toggle(t("Полноэкранная обложка"), "full") { Tv.rebuildTab("now") }
        toggle(t("Защита экрана OLED"), "driftGuard", t("Название и текст песни медленно смещаются, чтобы не выгорал экран"))
        val refr = com.megarohas.amtv.ui.Refraction
        if (refr.supported) toggle(t("Преломление стекла"), "refract", t("Край стекла преломляет то, что за ним. Если интерфейс подтормаживает, выключите")) { com.megarohas.amtv.ui.Glass.eachHost { it.invalidate() } }
        else item(t("Преломление стекла"), t("Нужен Android 13 или новее (здесь %s)", android.os.Build.VERSION.RELEASE)) {}
        toggle("Dolby Atmos", "atmos", t("Пространственное аудио (E-AC-3 JOC)"))
        cycle(t("Качество звука"), "audioQuality", listOf("aac_64" to "HE-AAC 64 kbps", "aac_256" to t("AAC 256 кбит/с (Стандарт)"),
            "alac_lossless" to "Lossless (ALAC 24-bit / 48 kHz)", "alac_hires" to "Hi-Res Lossless (ALAC 24-bit / 192 kHz)", "highest" to t("Максимальное (Авто Hi-Res)")))
        list.addView(head("Receptor AirPlay"))
        val ap = com.megarohas.amtv.airplay.AirPlay
        val apSvc = com.megarohas.amtv.airplay.AirPlayService
        toggle("Receptor AirPlay", "airplay", "El iPhone, iPad o Mac envían su música a la TV con la misma pantalla del reproductor") {
            if (Prefs.bool("airplay")) apSvc.start(Tv.act) else apSvc.stop(Tv.act)
        }
        val mode = SetRow("Modo", { (if (Prefs.int("airplayMode") == 2) "AirPlay 2" else "AirPlay 1 (sin pérdida, ALAC 16 bits)") + "  ‹ ›" })
        // AirPlay 2's three engines, to compare on the TV (shown only with AirPlay 2 chosen)
        val engine = SetRow("Motor de AirPlay 2", { ap.engineName() + "  ‹ ›" })
        val flipEngine: (Int) -> Unit = { d ->
            val cur = Prefs.int("airplayEngine").let { if (it in 2..3) it else 2 }
            Prefs.set("airplayEngine", (cur - 2 + d + 2) % 2 + 2); engine.sync()
            if (Prefs.bool("airplay")) ap.restart(Tv.act)
        }
        engine.onOk = { flipEngine(1) }
        engine.onKey = { k -> if (k == "left" || k == "right") { flipEngine(if (k == "right") 1 else -1); true } else false }
        engine.visibility = if (Prefs.int("airplayMode") == 2) View.VISIBLE else View.GONE
        val flipMode: () -> Unit = {
            Prefs.set("airplayMode", if (Prefs.int("airplayMode") == 2) 1 else 2); mode.sync()
            engine.visibility = if (Prefs.int("airplayMode") == 2) View.VISIBLE else View.GONE
            if (Prefs.bool("airplay")) ap.restart(Tv.act)
        }
        mode.onOk = flipMode
        mode.onKey = { k -> if (k == "left" || k == "right") { flipMode(); true } else false }
        list.addView(mode)
        list.addView(engine)
        typed("Nombre del receptor", "airplayName", false) { ap.name() }
        val apDelay = SetRow("Retraso del audio", { (if (Prefs.int("airplayDelay") > 0) "+" else "") + Prefs.int("airplayDelay") + " ms · mueve la letra para que coincida con la bocina  ‹ ›" })
        apDelay.onKey = { k -> if (k == "left" || k == "right") { Prefs.set("airplayDelay", Prefs.int("airplayDelay") + (if (k == "right") 50 else -50)); apDelay.sync(); true } else false }
        list.addView(apDelay)
        toggle("Arrancar al encender la TV", "airplayBoot", "El receptor queda listo sin abrir la app")
        list.addView(SetRow("Estado", { ap.status() }).apply {
            // the receiver changes on its own (engine restarted, a sender connecting): the line follows it
            val again = object : Runnable { override fun run() { if (isAttachedToWindow) { sync(); postDelayed(this, 1000) } } }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { removeCallbacks(again); post(again) }
                override fun onViewDetachedFromWindow(v: View) { removeCallbacks(again) }
            })
            onOk = {
                val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
                val lines = listOf(ap.status()) + ap.logs()
                for (x in lines) body.addView(label(x, 13f, 400, Theme.white(.85f), 6).apply { setPadding(0, dp(4), 0, dp(4)) })
                Tv.sheet(com.megarohas.amtv.ui.SheetView("Diagnóstico de AirPlay", "lo más nuevo arriba · hasta 600 líneas", null, body))
            }
        })
        list.addView(head(t("Клипы")))
        item(t("Видеоплеер"), t("Встроенный — Media3 (экспериментальный)")) {}
        cycle(t("Поля вокруг видео"), "videoBars", listOf("black" to t("Чёрные"), "gray" to t("Серые"), "white" to t("Белые"), "blur" to t("Размытая обложка видео")))
        val subRow = SetRow(t("Стиль субтитров"), { Video.SubStyle.summary() }).apply { onOk = { Video.SubStyle.menu() } }
        s.off.add(Video.SubStyle.listen { subRow.sync() })
        list.addView(subRow)
        typed(t("Свой шрифт субтитров"), "subfont", false) { Prefs.str("subfont").ifEmpty { t("Не задан — имя шрифта, установленного на ТВ") } }

        if (Prefs.bool("devMenu")) {
            list.addView(head(t("Для разработчиков")))
            toggle(t("Статистика воспроизведения"), "stats", t("Формат, кодек и битрейт поверх экрана"))
            toggle(t("Подробная диагностика воспроизведения"), "verboseDiag", t("Показывать шаги DRM, ключи и ошибки поверх плеера"))
            fun empty() = listOf(t("Пока пусто — включите песню"))
            item(t("Диагностика обложек"), t("Что нашлось для анимированной обложки")) {
                // whole lines (a menu cut them at one line, and the reason a logo was not shown is at the end)
                val l = com.megarohas.amtv.ui.Timeline.list.filter { it.contains("portada") || it.contains("artista") }.takeLast(24)
                val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
                for (x in l.ifEmpty { empty() }) body.addView(label(x, 13f, 400, Theme.white(.85f), 6).apply { setPadding(0, dp(4), 0, dp(4)) })
                Tv.sheet(com.megarohas.amtv.ui.SheetView(t("Диагностика обложек"), "encore", null, body))
            }
            item("Diagnóstico de AirPlay", "Estado del receptor y sus últimos pasos") {
                val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
                val lines = listOf(com.megarohas.amtv.airplay.AirPlay.status()) + com.megarohas.amtv.airplay.AirPlay.logs()
                for (x in lines) body.addView(label(x, 13f, 400, Theme.white(.85f), 6).apply { setPadding(0, dp(4), 0, dp(4)) })
                Tv.sheet(com.megarohas.amtv.ui.SheetView("Diagnóstico de AirPlay", "lo más nuevo arriba · hasta 600 líneas", null, body))
            }
            item("Último cierre de la app", "El informe completo del último cierre inesperado") {
                val txt = com.megarohas.amtv.CrashLog.full(Tv.act) ?: "Sin cierres registrados"
                val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
                for (l in txt.lines()) body.addView(label(l, 13f, 400, Theme.white(.85f), 3).apply { setPadding(0, dp(3), 0, dp(3)) })
                Tv.sheet(com.megarohas.amtv.ui.SheetView("Último cierre de la app", "encore", null, body))
            }
            item(t("Хронология запуска"), t("Шаги первого запуска и подвисания интерфейса")) {
                val lines = com.megarohas.amtv.ui.Timeline.list.toList().ifEmpty { empty() }
                val body = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
                for (l in lines) body.addView(label(l, 13f, 400, Theme.white(.85f), 3).apply { setPadding(0, dp(4), 0, dp(4)) })
                Tv.sheet(com.megarohas.amtv.ui.SheetView(t("Хронология запуска"), "encore", null, body))
            }
            item(t("Журнал диагностики DRM"), t("Последние события Media3 / Widevine / Atmos")) {
                val raw = try { com.megarohas.amtv.ui.Playback.player.getDiagDump() } catch (e: Exception) { "" }
                val lines = if (raw.isNotEmpty()) raw.split("\n").takeLast(18) else empty()
                Tv.menu(t("Журнал диагностики DRM"), lines.map { Tv.MenuItem(it) {} })
            }
            item(t("Скрыть параметры разработчика"), t("Снова: семь раз OK на вкладке настроек")) {
                Prefs.set("devMenu", false)
                Tv.toast(t("Параметры разработчика скрыты"))
                Tv.rebuildTab("settings")
            }
        }
        item(t("Обновить данные"), t("Сбросить кэш подборок и медиатеки")) {
            com.megarohas.amtv.data.Api.clear(); com.megarohas.amtv.data.Api.forget(""); com.megarohas.amtv.data.Lyrics.forget()
            Tv.toast(t("Кэш сброшен"))
        }
        list.addView(SetRow(t("Выйти из Apple ID"), { "" }).apply {
            onOk = { Tv.menu(t("Выйти из Apple ID?"), listOf(Tv.MenuItem(t("Отмена")) {}, Tv.MenuItem(t("Выйти")) { signOut?.invoke() })) }
        })
        rows.add(list)
        rows.add(Common.msg(t("Регион: ") + com.megarohas.amtv.data.Session.storefront.uppercase() + " · encore native").apply { setPadding(dp(48), dp(30), dp(48), dp(30)); setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Theme.dp(13f)) })
        s.setContent(rows)
        Tv.ready(s)
    }

    /** Restart the interface (a new language) / sign out — MainActivity. */
    var restart: (() -> Unit)? = null
    var signOut: (() -> Unit)? = null
    var authorize: (() -> Unit)? = null
    /** Settings → Site mode: Apple's own site with the pointer; Back comes back here. */
    var site: (() -> Unit)? = null

    /** Not signed in: one big button that hands over to Apple's own sign-in in the page. */
    fun signin(s: Screen) {
        s.full = true
        val col = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(label("Apple Music", 26f, 700, Theme.TEXT).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(150) })
        col.addView(Common.msg(t("Откроется вход Apple: ↑ ↓ — выбрать поле или кнопку, OK — ввести или нажать.")).apply { gravity = Gravity.CENTER; setPadding(dp(48), dp(24), dp(48), dp(24)) })
        val row = RowLayout(Tv.act).apply { gravity = Gravity.CENTER }
        row.addView(Btn(Tv.act, null, t("Войти"), true).apply { onOk = { authorize?.invoke() } })
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
        s.setContent(listOf(col))
        Tv.ready(s)
    }

    fun register() {
        Tv.builders["settings"] = ::settings
        Tv.builders["signin"] = ::signin
    }
}
