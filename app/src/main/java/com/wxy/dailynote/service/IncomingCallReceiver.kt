package com.wxy.dailynote.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.wxy.dailynote.ui.MainActivity
import com.wxy.dailynote.utils.PushDiagnostics

/**
 * Wakes PushKeepAliveService and triggers an immediate cloud WebSocket reconnect on incoming call ringing.
 * Does NOT open DingTalk; works 24/7 as a cellular-level wake-up channel.
 */
class IncomingCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return

        val now = System.currentTimeMillis()
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                val pendingAt = prefs.getLong(KEY_PENDING_AT, 0L)
                if (pendingAt != 0L && now - pendingAt in 0L..MAX_CALL_DURATION_MS) return
                prefs.edit().putLong(KEY_PENDING_AT, now).apply()
                PushDiagnostics.phoneCall(context, "来电响铃，正在唤醒日常笔记并重连云端")
                val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dailyNote:incomingCallWake")
                    .acquire(15_000L)
                KeepAliveAlarmReceiver.scheduleNext(context)
                try {
                    val serviceIntent = Intent(context, PushKeepAliveService::class.java)
                        .setAction(PushKeepAliveService.ACTION_WAKE_RECONNECT)
                    ContextCompat.startForegroundService(context, serviceIntent)
                } catch (e: Exception) {
                    Log.w("IncomingCallReceiver", "Unable to start keep-alive service directly, falling back to activity", e)
                    PushDiagnostics.phoneCall(context, "后台拉起服务受限，尝试通过页面唤醒：${e.javaClass.simpleName}")
                    try {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                .putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_WAKE_ONLY)
                        )
                    } catch (ex: Exception) {
                        Log.e("IncomingCallReceiver", "Unable to wake via MainActivity", ex)
                        PushDiagnostics.phoneCall(context, "来电唤醒失败：${ex.javaClass.simpleName}")
                    }
                }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                prefs.edit().remove(KEY_PENDING_AT).apply()
            }
        }
    }

    companion object {
        const val PREFS_NAME = "incoming_call_command"
        const val KEY_ENABLED = "enabled"
        private const val KEY_PENDING_AT = "pending_at"
        private const val MAX_CALL_DURATION_MS = 30 * 60 * 1000L
    }
}
