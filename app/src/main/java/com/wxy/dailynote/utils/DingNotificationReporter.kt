package com.wxy.dailynote.utils

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object DingNotificationReporter {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var started = false
    @Synchronized fun start(context: Context) {
        if (started) return
        started = true
        executor.scheduleWithFixedDelay({ flush(context.applicationContext) }, 0, 60, TimeUnit.SECONDS)
    }
    fun enqueue(context: Context, id: String, title: String, text: String, postedAt: Long) {
        start(context)
        executor.execute {
            val prefs = context.getSharedPreferences("ding_notification_upload", Context.MODE_PRIVATE)
            val queue = JSONArray(prefs.getString("queue", "[]"))
            for (i in 0 until queue.length()) if (queue.getJSONObject(i).optString("id") == id) return@execute
            queue.put(JSONObject().put("id", id).put("device_id", HeartbeatReporter.deviceId(context))
                .put("title", title.take(500)).put("text", text.take(4000)).put("posted_at", postedAt))
            val bounded = JSONArray()
            for (i in maxOf(0, queue.length() - 200) until queue.length()) bounded.put(queue.get(i))
            prefs.edit().putString("queue", bounded.toString()).commit()
            flush(context)
        }
    }
    private fun flush(context: Context) {
        if (!HeartbeatReporter.isConfigured()) return
        val prefs = context.getSharedPreferences("ding_notification_upload", Context.MODE_PRIVATE)
        val queue = JSONArray(prefs.getString("queue", "[]"))
        if (queue.length() == 0) return
        var connection: HttpURLConnection? = null
        try {
            val endpoint = URL(HeartbeatReporter.endpointUrl())
            connection = (URL(endpoint, "/api/device/notifications").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 10000; readTimeout = 10000; doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-Heartbeat-Token", HeartbeatReporter.token())
            }
            connection.outputStream.use { it.write(JSONObject().put("items", queue).toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode == 200) prefs.edit().putString("queue", "[]").commit()
        } catch (_: Exception) {
            // Keep pending notifications for the next retry.
        } finally { connection?.disconnect() }
    }
}
