package com.wxy.dailynote.utils

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Restricts launching DingTalk through this app to specific daily time windows:
 * - Morning: 08:20 - 09:00 (inclusive)
 * - Evening: 20:20 - 20:45 (inclusive)
 * All other times are disabled.
 */
object DingLaunchPolicy {
    private var policyFile: java.io.File? = null
    @JvmStatic fun initialize(context: android.content.Context) {
        policyFile = java.io.File(context.filesDir, "launch_windows.json")
    }
    fun update(context: android.content.Context, windows: org.json.JSONArray?) {
        if (windows == null || windows.length() !in 1..10) return
        initialize(context)
        for (i in 0 until windows.length()) {
            val w = windows.optJSONArray(i) ?: return
            if (w.length() != 2 || w.optInt(0, -1) !in 0..1439 || w.optInt(1, -1) !in 0..1439) return
        }
        val file = policyFile ?: return
        val tmp = java.io.File(file.path + ".tmp")
        tmp.writeText(windows.toString())
        tmp.renameTo(file)
    }
    private fun windows(): List<Pair<Int, Int>> = try {
        val data = org.json.JSONArray(policyFile!!.readText())
        (0 until data.length()).map { data.getJSONArray(it).let { w -> w.getInt(0) to w.getInt(1) } }
    } catch (_: Exception) { listOf(500 to 540, 1220 to 1245) }
    @JvmStatic fun isLaunchAllowedAt(hour: Int, minute: Int): Boolean {
        val now = hour * 60 + minute
        return windows().any { (start, end) -> if (start <= end) now in start..end else now >= start || now <= end }
    }

    @JvmStatic
    fun isLaunchAllowedNow(): Boolean {
        val cal = Calendar.getInstance()
        return isLaunchAllowedAt(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    @JvmStatic
    fun windowDescription(): String = windows().joinToString(" / ") { (start, end) ->
        "%02d:%02d-%02d:%02d".format(start / 60, start % 60, end / 60, end % 60)
    }

    @JvmStatic
    fun blockedReason(): String {
        val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        return "当前时间 $now 不在允许时段（仅允许 08:20-09:00 / 20:20-20:45）"
    }
}
