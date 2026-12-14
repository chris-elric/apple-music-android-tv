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

        fun sync() {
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

    fun settings(s: Screen) {
        val onoff = { v: Boolean -> if (v) t("Вкл") else t("Выкл") }
        val rows = ArrayList<View>()
        rows.add(Common.h1(t("Настройки")))
        val list = LinearLayout(Tv.act).apply { orientation = LinearLayout.VERTICAL }
        list.addView(SetRow(t("Язык"), { I18n.langs.joinToString(" · ") { it.second } }).apply {
            onOk = {
                Tv.menu(t("Язык"), I18n.langs.map { (id, name) -> Tv.MenuItem(name, id == I18n.lang) { if (id != I18n.lang) { I18n.setLang(id); restart?.invoke() } } })
            }
        })
        fun toggle(label: String, key: String, hint: String? = null, after: (() -> Unit)? = null) {
            val r = SetRow(label, { onoff(Prefs.bool(key)) + (hint?.let { " · $it" } ?: "") }, { Prefs.bool(key) })
            val flip: () -> Unit = { Prefs.toggle(key); r.sync(); after?.invoke() }
            r.onOk = flip
            r.onKey = { k -> if (k == "left" || k == "right") { flip(); true } else false }
            list.addView(r)
        }
        toggle(t("Показывать следующую песню"), "nextUp")
        toggle(t("Логотип артиста"), "artistLogo", t("Имя в фирменном начертании, если артист загрузил его в Apple Music"))
        toggle(t("Полноэкранная обложка"), "full") { Tv.rebuildTab("now") }
        val atmos = SetRow("Dolby Atmos", { onoff(Prefs.bool("atmos")) + " · " + t("Пространственное аудио (E-AC-3 JOC)") }, { Prefs.bool("atmos") })
        atmos.onOk = { Prefs.toggle("atmos"); atmos.sync() }
        atmos.onKey = { k -> if (k == "left" || k == "right") { Prefs.toggle("atmos"); atmos.sync(); true } else false }
        list.addView(atmos)
        val q = listOf("aac_64" to "HE-AAC 64 kbps", "aac_256" to t("AAC 256 кбит/с (Стандарт)"), "alac_lossless" to "Lossless (ALAC 24-bit / 48 kHz)",
            "alac_hires" to "Hi-Res Lossless (ALAC 24-bit / 192 kHz)", "highest" to t("Максимальное (Авто Hi-Res)"))
        val quality = SetRow(t("Качество звука"), { (q.firstOrNull { it.first == Prefs.str("audioQuality") } ?: q[1]).second })
        fun step(d: Int) {
            val i = maxOf(0, q.indexOfFirst { it.first == Prefs.str("audioQuality") })
            Prefs.set("audioQuality", q[(i + d + q.size) % q.size].first)
            quality.sync()
        }
        quality.onOk = { step(1) }
        quality.onKey = { k -> if (k == "left" || k == "right") { step(if (k == "right") 1 else -1); true } else false }
        list.addView(quality)
        list.addView(SetRow(t("Выйти из Apple ID"), { "" }).apply {
            onOk = { Tv.menu(t("Выйти из Apple ID?"), listOf(Tv.MenuItem(t("Отмена")) {}, Tv.MenuItem(t("Выйти")) { signOut?.invoke() })) }
        })
        rows.add(list)
        rows.add(Common.msg(t("Регион: ") + com.megarohas.amtv.data.Session.storefront.uppercase() + " · encore native").apply { setPadding(dp(48), dp(30), dp(48), dp(30)); textSize = 13f })
        s.setContent(rows)
        Tv.ready(s)
    }

    /** Restart the interface (a new language) / sign out — MainActivity. */
    var restart: (() -> Unit)? = null
    var signOut: (() -> Unit)? = null
    var authorize: (() -> Unit)? = null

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
        Tv.builders["video"] = { later(it, t("Клипы"), 4) }
        Tv.builders["settings"] = ::settings
        Tv.builders["signin"] = ::signin
    }
}
