package com.megarohas.amtv.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.SystemClock
import com.megarohas.amtv.data.Images
import com.megarohas.amtv.data.Res

/**
 * Music in the background: the system's media session (the remote's play/pause/next/previous and Android TV's
 * "Now playing" card reach the app while another app is in front) and a foreground service that keeps the app
 * alive while music plays. Videos are paused when the app leaves (MainActivity), so this is about music only.
 */
object NowPlaying {
    private var session: MediaSession? = null
    private var ctx: Context? = null
    private var artFor = ""
    private var art: Bitmap? = null
    private var lastTimePush = 0L
    private var serviceOn = false
    private val stopIdle = Runnable { stopService() }

    fun init(c: Context) {
        if (session != null) return
        ctx = c.applicationContext
        val s = MediaSession(c.applicationContext, "encore")
        // Android TV shows its "Now playing" card only for a session with these flags (deprecated since API 26 but
        // still checked by TV launchers), and opens this activity from the card.
        @Suppress("DEPRECATION")
        s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        c.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
            s.setSessionActivity(PendingIntent.getActivity(c, 3, it, PendingIntent.FLAG_IMMUTABLE))
        }
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { Timeline.add("sesión multimedia: play desde fuera"); Playback.play() }
            override fun onPause() { Timeline.add("sesión multimedia: pausa desde fuera"); Playback.pause() }
            override fun onSkipToNext() { Timeline.add("sesión multimedia: siguiente desde fuera"); Playback.next() }
            override fun onSkipToPrevious() { Timeline.add("sesión multimedia: anterior desde fuera"); Playback.prev() }
            override fun onStop() = Playback.pause()
            override fun onSeekTo(pos: Long) { if (Playback.external == null) Playback.seekTo(pos / 1000.0) }
        })
        session = s
        Timeline.add("sesión multimedia: creada")
        Playback.on(Playback.Ev.ITEM) { meta() }
        Playback.on(Playback.Ev.STATE) { state(); service() }
        Playback.on(Playback.Ev.TIME) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastTimePush > 5000) { lastTimePush = now; state() }
        }
    }

    fun token(): MediaSession.Token? = session?.sessionToken

    /** For the timeline when the app leaves: what the system is told. */
    fun describe(): String {
        val s = session ?: return "sin sesión"
        val st = s.controller.playbackState?.state ?: -1
        val n = (ctx?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.areNotificationsEnabled()
        return "sesión activa=${s.isActive} · estado=$st · título=\"${s.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()}\" · servicio=$serviceOn · notificaciones=${n}"
    }

    /** Android 13+: notifications must be allowed, or the media notification (and with it the launcher's card) is
     *  hidden. Asked once, from the app in front, the first time music plays. */
    fun askNotifications(a: android.app.Activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val p = a.getSharedPreferences("amtv", Context.MODE_PRIVATE)
        if (p.getBoolean("askedNotif", false)) return
        p.edit().putBoolean("askedNotif", true).apply()
        try { a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41) } catch (e: Throwable) {}
    }

    private fun meta() {
        val s = session ?: return
        val x = Playback.item ?: return
        val a = x.a
        val url = Res.art(a.optJSONObject("artwork"), 512)
        val b = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, a.optString("name"))
            .putString(MediaMetadata.METADATA_KEY_ARTIST, a.optString("artistName"))
            .putString(MediaMetadata.METADATA_KEY_ALBUM, a.optString("albumName"))
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, a.optString("name"))
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, a.optString("artistName"))
            .putLong(MediaMetadata.METADATA_KEY_DURATION, (Playback.duration * 1000).toLong().takeIf { it > 0 } ?: a.optLong("durationInMillis", 0))
        if (url == artFor && art != null) { b.putBitmap(MediaMetadata.METADATA_KEY_ART, art); b.putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, art) }
        s.setMetadata(b.build())
        if (url.isNotEmpty() && url != artFor) {
            artFor = url
            art = null
            Images.load(url).then { bmp -> if (artFor == url) { art = bmp; meta() } }
        }
    }

    private fun state() {
        val s = session ?: return
        val st = when (Playback.state) { 2 -> PlaybackState.STATE_PLAYING; 1 -> PlaybackState.STATE_BUFFERING; 3 -> PlaybackState.STATE_PAUSED; else -> PlaybackState.STATE_STOPPED }
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP or
            (if (Playback.external == null) PlaybackState.ACTION_SEEK_TO else 0L)
        s.setPlaybackState(PlaybackState.Builder()
            .setActions(actions)
            .setState(st, (Playback.time * 1000).toLong(), if (st == PlaybackState.STATE_PLAYING) 1f else 0f, SystemClock.elapsedRealtime())
            .build())
        s.isActive = Playback.active
    }

    /** The foreground service runs while music plays (started from the app, while it is in front), and stops when
     *  nothing plays or after 15 minutes of pause. AirPlay has its own service; videos don't play in the background. */
    private fun service() {
        val c = ctx ?: return
        val music = Playback.active && Playback.external == null && !(try { Playback.player.isVideoActive() } catch (e: Throwable) { false })
        val st = Playback.state
        mainH.removeCallbacks(stopIdle)
        when {
            music && (st == 1 || st == 2) -> if (!serviceOn) {
                try { c.startForegroundService(Intent(c, PlaybackService::class.java)); serviceOn = true; Timeline.add("segundo plano: servicio iniciado") } catch (e: Throwable) { Timeline.add("segundo plano: no se pudo iniciar el servicio: $e") }
            }
            music && st == 3 -> if (serviceOn) mainH.postDelayed(stopIdle, 15 * 60_000L)
            else -> stopService()
        }
    }

    private val mainH = android.os.Handler(android.os.Looper.getMainLooper())

    private fun stopService() {
        if (!serviceOn) return
        serviceOn = false
        val c = ctx ?: return
        try { c.stopService(Intent(c, PlaybackService::class.java)) } catch (e: Throwable) {}
    }
}

/** Keeps the app alive while its music plays in the background, with the system's media notification. */
class PlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("music", "Música", NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_IMMUTABLE) }
        val x = Playback.item?.a
        val b = Notification.Builder(this, "music")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(x?.optString("name")?.ifEmpty { null } ?: "encore")
            .setContentText(x?.optString("artistName").orEmpty())
            .setOngoing(true)
        open?.let { b.setContentIntent(it) }
        NowPlaying.token()?.let { b.setStyle(Notification.MediaStyle().setMediaSession(it)) }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(8, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(8, b.build())
        } catch (e: Throwable) { Timeline.add("segundo plano: $e"); stopSelf() }
        return START_NOT_STICKY
    }
}
