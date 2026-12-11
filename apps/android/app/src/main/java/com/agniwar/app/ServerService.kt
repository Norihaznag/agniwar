
package com.agniwar.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import java.util.concurrent.Executors

class ServerService : Service() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val preferences = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE)
        val receiveDir = intent?.getStringExtra(EXTRA_RECEIVE_DIR)
            ?: preferences.getString(MainActivity.KEY_RECEIVE_DIR, null)
        val shareDir = intent?.getStringExtra(EXTRA_SHARE_DIR)
            ?: preferences.getString(MainActivity.KEY_SHARE_DIR, null)
        val pairingCode = intent?.getStringExtra(EXTRA_PAIRING_CODE)
            ?: preferences.getString(MainActivity.KEY_PAIRING_CODE, null)

        if (receiveDir.isNullOrBlank() || shareDir.isNullOrBlank() ||
            pairingCode.isNullOrBlank()
        ) {
            preferences.edit()
                .putBoolean(MainActivity.KEY_HOSTING_REQUESTED, false)
                .putString(MainActivity.KEY_SERVER_ERROR, "Sharing settings are missing. Start a new session.")
                .apply()
            stopSelf()
            return START_NOT_STICKY
        }

        preferences.edit()
            .putString(MainActivity.KEY_RECEIVE_DIR, receiveDir)
            .putString(MainActivity.KEY_SHARE_DIR, shareDir)
            .putString(MainActivity.KEY_PAIRING_CODE, pairingCode)
            .putString(MainActivity.KEY_SERVER_ERROR, "")
            .apply()

        executor.execute {
            val result = try {
                NativeTransfer.startServer(receiveDir, shareDir, pairingCode)
            } catch (error: Exception) {
                "ERROR:" + (error.message ?: "Native server could not start.")
            }

            if (result.startsWith("ERROR:")) {
                preferences.edit()
                    .putBoolean(MainActivity.KEY_HOSTING_REQUESTED, false)
                    .putString(MainActivity.KEY_SERVER_ERROR, result.removePrefix("ERROR:"))
                    .apply()
                stopSelf()
            } else {
                preferences.edit()
                    .putBoolean(MainActivity.KEY_HOSTING_REQUESTED, true)
                    .putString(MainActivity.KEY_SERVER_ERROR, "")
                    .apply()
                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                manager.notify(NOTIFICATION_ID, buildNotification())
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf(startId)
    }

    override fun onDestroy() {
        executor.shutdownNow()
        try {
            NativeTransfer.stopServer()
        } catch (_: Exception) {
        }
        getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putBoolean(MainActivity.KEY_HOSTING_REQUESTED, false)
            .apply()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Agniwar sharing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps your local file-sharing session available to your laptop."
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ServerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Agniwar is sharing")
            .setContentText("Your laptop can connect over the same Wi-Fi.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent)
            .build()
    }

    companion object {
        const val EXTRA_PAIRING_CODE = "pairing_code"
        const val EXTRA_RECEIVE_DIR = "receive_dir"
        const val EXTRA_SHARE_DIR = "share_dir"

        private const val CHANNEL_ID = "agniwar-sharing"
        private const val NOTIFICATION_ID = 38889
        private const val ACTION_STOP = "com.agniwar.app.STOP_SHARING"
    }
}
