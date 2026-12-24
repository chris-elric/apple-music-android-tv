package com.megarohas.amtv.airplay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * Keeps the receiver alive while the app is in the background (a foreground service with its notification and a
 * "Detener" action), so the TV stays an AirPlay speaker when another app is in front.
 */
class AirPlayService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { AirPlay.stop(); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "AirPlay", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(this, 1, Intent(this, AirPlayService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle("Receptor AirPlay")
            .setContentText("\"${AirPlay.name()}\" listo para recibir")
            .addAction(Notification.Action.Builder(null, "Detener", stopPi).build())
            .setOngoing(true)
            .build()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(7, n)
        } catch (e: Throwable) { AirPlay.log("servicio en primer plano: $e") }
        AirPlay.start(this)
        return START_STICKY
    }

    override fun onDestroy() { super.onDestroy() }
}

/** "Arrancar al encender la TV": the receiver starts with the TV, without opening the app. */
class AirPlayBoot : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != "android.intent.action.LOCKED_BOOT_COMPLETED") return
        try {
            com.megarohas.amtv.data.Prefs.init(c)
            if (com.megarohas.amtv.data.Prefs.bool("airplay") && com.megarohas.amtv.data.Prefs.bool("airplayBoot")) AirPlayService.start(c)
        } catch (e: Throwable) { android.util.Log.w("amtv.airplay", "boot", e) }
    }

    companion object {
        private const val CH = "airplay"
        private const val STOP = "com.megarohas.amtv.airplay.STOP"
        fun stop(c: Context) { AirPlay.stop(); try { c.stopService(Intent(c, AirPlayService::class.java)) } catch (e: Throwable) {} }
        fun start(c: Context) { try { c.startForegroundService(Intent(c, AirPlayService::class.java)) } catch (e: Throwable) { AirPlay.log("servicio: $e"); AirPlay.start(c) } }
    }
}
