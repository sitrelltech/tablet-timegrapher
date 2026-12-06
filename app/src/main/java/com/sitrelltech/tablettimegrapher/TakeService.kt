// SPDX-License-Identifier: GPL-3.0-or-later

package com.sitrelltech.tablettimegrapher

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps a microphone's take heard while the app is off screen. From Android 9 an app in the
 * background is given silence for its microphone, and the take went on recording it with no break
 * said: a take was heard only while the screen stayed on, which ran the tablet flat in about 5.5 h
 * with the USB microphone in its only port. A service in the foreground, from Listen to the take's
 * Stop, with a notification saying a take is being heard, keeps the microphone the app's
 * (DECISIONS 91). It records nothing itself: the engine does, as before.
 */
class TakeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // In the foreground first, always: Android ends the app if a service started for the
        // foreground is let go before it is there.
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            ServiceCompat.startForeground(this, NOTE_ID, notification(), type)
        } catch (e: RuntimeException) {
            // Refused (the microphone not allowed): the take is heard as before, while on screen.
            Log.w(TAG, "Not heard in the foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (wanted) running = this else stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    private fun notification(): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Takes being heard", NotificationManager.IMPORTANCE_LOW),
            )
        }
        // Back to the bench as the launcher opens it: the take on it, not a new one.
        val bench = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val open = PendingIntent.getActivity(this, 0, bench, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_take)
            .setContentTitle("Listening")
            .setContentText("A take is being heard through the microphone.")
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val TAG = "TakeService"
        private const val CHANNEL = "takes"
        private const val NOTE_ID = 1
        private val main = Handler(Looper.getMainLooper())

        // Both only touched on the main thread, as the service's own calls are.
        private var wanted = false
        private var running: TakeService? = null

        /** From Listen, while the app is in front: a microphone's take is about to be heard. */
        fun start(context: Context) {
            val app = context.applicationContext
            main.post {
                wanted = true
                if (running == null) {
                    try {
                        ContextCompat.startForegroundService(app, Intent(app, TakeService::class.java))
                    } catch (e: RuntimeException) {
                        // Not allowed now: the take is heard as before, while on screen.
                        Log.w(TAG, "Not started in the foreground", e)
                        wanted = false
                    }
                }
            }
        }

        /**
         * The take has stopped, or never started. Let go once in the foreground, never before:
         * one started and not yet there is let go as it gets there.
         */
        fun stop() {
            main.post {
                wanted = false
                running?.let {
                    ServiceCompat.stopForeground(it, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    it.stopSelf()
                }
                running = null
            }
        }
    }
}
