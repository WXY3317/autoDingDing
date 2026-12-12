package com.wxy.dailynote.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.wxy.dailynote.utils.CloudWebSocketManager
import com.wxy.dailynote.utils.HeartbeatReporter
import com.wxy.dailynote.utils.PushDiagnostics

/**
 * System-level AlarmManager watchdog to prevent Android Doze from freezing
 * the WebSocket heartbeat timer, plus best-effort restart after device boot/update.
 */
class KeepAliveAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_WATCHDOG &&
            action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        if (!HeartbeatReporter.isConfigured()) return

        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dailyNote:wsWatchdog")
        wakeLock.acquire(15_000L)
        try {
            scheduleNext(context)
            val serviceIntent = Intent(context, PushKeepAliveService::class.java)
                .setAction(
                    if (action == ACTION_WATCHDOG) PushKeepAliveService.ACTION_WATCHDOG_PING
                    else PushKeepAliveService.ACTION_WAKE_RECONNECT
                )
            try {
                ContextCompat.startForegroundService(context, serviceIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start foreground service from alarm ($action)", e)
                // Even if FGS start is restricted after reboot, try connecting directly.
                CloudWebSocketManager.ensureConnected(context, "alarm_direct")
            }
        } finally {
            if (wakeLock.isHeld) {
                try {
                    wakeLock.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val TAG = "KeepAliveAlarm"
        const val ACTION_WATCHDOG = "com.wxy.dailynote.ACTION_WS_WATCHDOG"
        private const val WATCHDOG_INTERVAL_MS = 3 * 60 * 1000L
        private const val REQUEST_CODE = 3112

        fun scheduleNext(context: Context) {
            if (!HeartbeatReporter.isConfigured()) return
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, KeepAliveAlarmReceiver::class.java).setAction(ACTION_WATCHDOG)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
            val triggerAt = SystemClock.elapsedRealtime() + WATCHDOG_INTERVAL_MS
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (alarmManager.canScheduleExactAlarms()) {
                        alarmManager.setExactAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            triggerAt,
                            pending
                        )
                    } else {
                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            triggerAt,
                            pending
                        )
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        triggerAt,
                        pending
                    )
                } else {
                    alarmManager.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "Exact alarm denied, falling back to inexact allowWhileIdle", e)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        triggerAt,
                        pending
                    )
                } else {
                    alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule keep-alive alarm", e)
                PushDiagnostics.heartbeat(context, "防休眠巡检调度失败：${e.javaClass.simpleName}")
            }
        }
    }
}
