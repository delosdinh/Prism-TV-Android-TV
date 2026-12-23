package com.prismtv.tv.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps Prism TV running behind other apps and the screensaver while the phone app is on (Trung, 23 Dec 2026: "app
 * doesn't work if the box goes on screensaver mode"). On 23 Dec the Shield closed Prism TV to free memory two seconds
 * after its screensaver started, and the phone's link went with it: a foreground service tells Android the app is in
 * use. It does nothing itself; the phone's server runs in Prism TV as before. Android TV shows no notification for it.
 */
class PhoneService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ok = runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Phone app", NotificationManager.IMPORTANCE_MIN))
            }
            val n: Notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(applicationInfo.icon)
                .setContentTitle("Prism TV: the phone app is on")
                .setOngoing(true)
                .build()
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, ID, n, type)
        }
        if (ok.isFailure) {
            Log.w("PrismTV", "phone app: couldn't stay on behind (${ok.exceptionOrNull()?.javaClass?.simpleName})")
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "phone"
        private const val ID = 1002

        /** Starts (Prism TV on the screen) or stops the service. */
        fun keep(context: Context, on: Boolean) {
            val i = Intent(context, PhoneService::class.java)
            runCatching {
                if (on) ContextCompat.startForegroundService(context, i) else context.stopService(i)
            }.onFailure { Log.w("PrismTV", "phone app: the service didn't ${if (on) "start" else "stop"} (${it.javaClass.simpleName})") }
        }
    }
}
