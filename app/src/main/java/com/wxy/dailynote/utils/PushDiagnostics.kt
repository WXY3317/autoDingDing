package com.wxy.dailynote.utils

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local observations only; a historical event is not a live online check. */
object PushDiagnostics {
    private fun preferences(context: Context) =
        context.getSharedPreferences("push_diagnostics", Context.MODE_PRIVATE)

    private fun stamp() = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

    fun execution(context: Context, state: String) {
        preferences(context).edit().putString("execution", "${stamp()} $state").apply()
    }

    fun mailNotification(context: Context, state: String) {
        preferences(context).edit().putString("mail_notification", "${stamp()} $state").apply()
    }

    fun phoneCall(context: Context, state: String) {
        preferences(context).edit().putString("phone_call", "${stamp()} $state").apply()
    }

    fun heartbeat(context: Context, state: String) {
        preferences(context).edit().putString("heartbeat", "${stamp()} $state").apply()
    }

    fun report(context: Context): String {
        val prefs = preferences(context)
        val cloudConfigured = if (HeartbeatReporter.isConfigured()) "已配置" else "未配置"
        val launchState = if (DingLaunchPolicy.isLaunchAllowedNow()) "允许" else "已禁用"
        return """
            设备 ID：${HeartbeatReporter.deviceId(context)}
            云端长连接配置：$cloudConfigured
            拉起钉钉时段：${DingLaunchPolicy.windowDescription()}（当前：$launchState）
            最近云端连接/报备：${prefs.getString("heartbeat", "暂无记录")}
            最近执行进度：${prefs.getString("execution", "暂无记录")}
            最近邮件通知：${prefs.getString("mail_notification", "暂无记录")}
            最近来电触发：${prefs.getString("phone_call", "暂无记录")}

            以上为本机历史记录；实时在线状态请以云端网页控制台显示为准。
        """.trimIndent()
    }
}
