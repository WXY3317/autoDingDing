package com.wxy.dailynote.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.wxy.dailynote.R
import com.wxy.dailynote.ui.MainActivity
import com.wxy.dailynote.utils.CloudWebSocketManager
import com.wxy.dailynote.utils.HeartbeatReporter
import java.util.concurrent.Executors

/**
 * Keeps the :sync process in a foreground-service state and maintains the
 * persistent cloud WebSocket connection with anti-sleep hardening (WifiLock,
 * NetworkCallback auto-reconnect, and AlarmManager Doze watchdog).
 */
class PushKeepAliveService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var wifiLock: WifiManager.WifiLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val fallbackHeartbeat = object : Runnable {
        override fun run() {
            if (HeartbeatReporter.isConfigured()) {
                CloudWebSocketManager.ensureConnected(applicationContext, "service_timer")
                if (!CloudWebSocketManager.isConnected()) {
                    executor.execute { HeartbeatReporter.report(applicationContext) }
                }
            }
            handler.postDelayed(this, FALLBACK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "后台同步服务", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val launchIntent = Intent(this, MainActivity::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val openApp = PendingIntent.getActivity(this, 0, launchIntent, flags)
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }.setSmallIcon(R.mipmap.logo_round)
            .setContentTitle("日常笔记后台运行中")
            .setContentText("点击查看运行状态")
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)

        acquireWifiLock()
        registerNetworkWatcher()
        if (HeartbeatReporter.isConfigured()) {
            CloudWebSocketManager.start(applicationContext)
            KeepAliveAlarmReceiver.scheduleNext(applicationContext)
            handler.postDelayed(fallbackHeartbeat, FALLBACK_INTERVAL_MS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (HeartbeatReporter.isConfigured()) {
            KeepAliveAlarmReceiver.scheduleNext(applicationContext)
            when (intent?.action) {
                ACTION_WAKE_RECONNECT -> {
                    CloudWebSocketManager.ensureConnected(applicationContext, "mail_wake")
                    // Also trigger an HTTP heartbeat shortly if WebSocket hasn't finished handshaking.
                    handler.postDelayed({
                        if (!CloudWebSocketManager.isConnected()) {
                            executor.execute { HeartbeatReporter.report(applicationContext) }
                        }
                    }, 4_000L)
                }
                ACTION_WATCHDOG_PING -> {
                    CloudWebSocketManager.ensureConnected(applicationContext, "alarm_watchdog")
                    handler.postDelayed({
                        if (!CloudWebSocketManager.isConnected()) {
                            executor.execute { HeartbeatReporter.report(applicationContext) }
                        }
                    }, 5_000L)
                }
                else -> {
                    CloudWebSocketManager.ensureConnected(applicationContext, "start_command")
                }
            }
        }
        return START_STICKY
    }

    private fun acquireWifiLock() {
        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager?.createWifiLock(mode, "dailyNote:wsWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to acquire WifiLock", e)
        }
    }

    private fun registerNetworkWatcher() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (HeartbeatReporter.isConfigured()) {
                        CloudWebSocketManager.ensureConnected(applicationContext, "network")
                    }
                }
            }
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register NetworkCallback", e)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        networkCallback?.let { cb ->
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
        networkCallback = null
        wifiLock?.let { lock ->
            if (lock.isHeld) {
                try {
                    lock.release()
                } catch (_: Exception) {
                }
            }
        }
        wifiLock = null
        CloudWebSocketManager.stop()
        executor.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "PushKeepAliveService"
        private const val CHANNEL_ID = "note_sync_channel"
        private const val NOTIFICATION_ID = 112
        private const val FALLBACK_INTERVAL_MS = 5 * 60 * 1000L
        const val ACTION_WAKE_RECONNECT = "com.wxy.dailynote.ACTION_WAKE_RECONNECT"
        const val ACTION_WATCHDOG_PING = "com.wxy.dailynote.ACTION_WATCHDOG_PING"
    }
}
