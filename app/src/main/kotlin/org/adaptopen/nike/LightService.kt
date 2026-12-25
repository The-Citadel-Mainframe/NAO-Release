package org.adaptopen.nike

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import org.adaptopen.nike.core.S

/** Tiene attivo l'effetto luci a schermo spento. La notifica ha il pulsante per spegnerle. */
class LightService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = (application as NaoApp).controller
        if (intent?.action == STOP) {
            if (controller.ui.value.light == null) stopSelf() else controller.lightsOff()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(1, notification())
        running = true
        // effetto gia' finito, oppure servizio ricreato dal sistema senza effetto
        if (controller.ui.value.light == null) { stopSelf(); return START_NOT_STICKY }
        if (lock == null) {
            lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nao:lights").apply { acquire(MAX_MS) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, S.t("notif_channel"), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 11, Intent(this, LightService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle("NAO")
            .setContentText(S.t("notif_text"))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, S.t("light_off"), stop).build())
            .build()
    }

    companion object {
        const val STOP = "org.adaptopen.nike.LIGHTS_OFF"

        /** Vero dopo startForeground: fermare il servizio prima fa chiudere l'app. */
        @Volatile var running = false
            private set

        private const val CHANNEL = "lights"
        private const val MAX_MS = 10L * 60 * 60 * 1000
    }
}
