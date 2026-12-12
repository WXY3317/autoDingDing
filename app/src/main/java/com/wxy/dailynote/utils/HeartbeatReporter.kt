package com.wxy.dailynote.utils

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import com.wxy.dailynote.BuildConfig
import com.wxy.dailynote.ui.MainActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object HeartbeatReporter {
    fun isConfigured(): Boolean {
        return BuildConfig.HEARTBEAT_URL.trim().isNotEmpty() &&
            BuildConfig.HEARTBEAT_TOKEN.trim().isNotEmpty()
    }

    fun endpointUrl(): String = BuildConfig.HEARTBEAT_URL.trim()

    fun token(): String = BuildConfig.HEARTBEAT_TOKEN.trim()

    fun deviceId(context: Context): String {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,80}")) } ?: "unknown"
    }

    /** Derives ws(s)://<host>:<port>/ws/device from BuildConfig.HEARTBEAT_URL. */
    fun webSocketUrl(): String? {
        val raw = endpointUrl()
        if (raw.isEmpty()) return null
        if (raw.startsWith("ws://") || raw.startsWith("wss://")) return raw
        return try {
            val parsed = URL(raw)
            val scheme = if (parsed.protocol.equals("https", ignoreCase = true)) "wss" else "ws"
            val portPart = if (parsed.port != -1) ":${parsed.port}" else ""
            "$scheme://${parsed.host}$portPart/ws/device"
        } catch (e: Exception) {
            Log.w("HeartbeatReporter", "Invalid HEARTBEAT_URL: $raw", e)
            null
        }
    }

    fun report(context: Context) {
        val endpoint = endpointUrl()
        val authToken = token()
        if (endpoint.isEmpty() || authToken.isEmpty()) return
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-Heartbeat-Token", authToken)
            }
            val id = deviceId(context)
            connection.outputStream.use {
                it.write(
                    JSONObject().put("device_id", id)
                        .toString().toByteArray(Charsets.UTF_8)
                )
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val reply = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            PushDiagnostics.heartbeat(context, "HTTP 报备成功")
            DingLaunchPolicy.update(context, reply.optJSONArray("launch_windows"))
            val command = reply.optJSONObject("command")
            if (command != null && command.optString("action") in setOf("launch_ding", "battery", "wake")) {
                val ackPayload = executeCommand(context, command.optString("id"), command.optString("action"))
                if (ackPayload != null) {
                    postAckHttp(endpoint, authToken, ackPayload)
                }
            }
        } catch (e: Exception) {
            Log.w("HeartbeatReporter", "Heartbeat failed", e)
            PushDiagnostics.heartbeat(context, "HTTP 报备失败：${e.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    /** Executes one cloud command and returns the JSON acknowledgement payload, or null if invalid. */
    fun executeCommand(context: Context, id: String, action: String): JSONObject? {
        if (!id.matches(Regex("[a-f0-9]{32}"))) return null
        val prefs = context.getSharedPreferences("cloud_command", Context.MODE_PRIVATE)
        var accepted = action == "battery" ||
            (action == "launch_ding" && prefs.getString("last_id", "") == id) ||
            (action == "wake" && prefs.getString("last_wake_id", "") == id)
        var failureReason: String? = null
        if (action == "wake" && !accepted) {
            accepted = try {
                val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dailyNote:cloudWakeCpu")
                    .acquire(10_000L)
                if (!power.isInteractive) {
                    @Suppress("DEPRECATION")
                    power.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "dailyNote:cloudWakeScreen"
                    ).acquire(3_000L)
                }
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_WAKE_ONLY)
                )
                prefs.edit().putString("last_wake_id", id).apply()
                PushDiagnostics.execution(context, "云端 WebSocket 唤醒指令已执行：$id")
                true
            } catch (e: Exception) {
                failureReason = "WebSocket 唤醒失败（${e.javaClass.simpleName}）"
                PushDiagnostics.execution(context, "云端 WebSocket 唤醒失败：${e.javaClass.simpleName}")
                false
            }
        }
        if (action == "launch_ding" && !accepted) {
            if (!DingLaunchPolicy.isLaunchAllowedNow()) {
                failureReason = DingLaunchPolicy.blockedReason()
                PushDiagnostics.execution(context, "云端打卡指令已拦截：$failureReason")
                accepted = false
            } else {
                accepted = try {
                    val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dailyNote:cloudLaunch")
                        .acquire(10_000L)
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(MainActivity.EXTRA_ACTION, MainActivity.ACTION_LAUNCH_DING)
                    )
                    prefs.edit().putString("last_id", id).apply()
                    PushDiagnostics.execution(context, "云端打卡指令已提交到系统：$id")
                    true
                } catch (e: Exception) {
                    failureReason = "拉起页面失败（${e.javaClass.simpleName}），请检查后台弹出界面权限"
                    PushDiagnostics.execution(context, "云端打卡指令启动失败：${e.javaClass.simpleName}")
                    false
                }
            }
        }
        val result = JSONObject().put("id", id).put("accepted", accepted)
        if (action == "battery") {
            val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (level in 0..100) {
                result.put("battery_percent", level).put("charging", battery.isCharging)
                PushDiagnostics.execution(context, "已向云端回报电量：$level%")
            } else {
                result.put("accepted", false)
                failureReason = "未能读取设备电量"
            }
        }
        if (!result.optBoolean("accepted", false) && !failureReason.isNullOrBlank()) {
            result.put("reason", failureReason)
        }
        return result
    }

    fun postAckHttp(endpoint: String, token: String, result: JSONObject): Boolean {
        if (endpoint.isEmpty() || token.isEmpty()) return false
        var ack: HttpURLConnection? = null
        return try {
            ack = (URL(URL(endpoint), "/api/command/ack").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-Heartbeat-Token", token)
            }
            ack.outputStream.use {
                it.write(result.toString().toByteArray(Charsets.UTF_8))
            }
            if (ack.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("Ack HTTP ${ack.responseCode}")
            }
            true
        } catch (e: Exception) {
            Log.w("HeartbeatReporter", "Command acknowledgement failed", e)
            false
        } finally {
            ack?.disconnect()
        }
    }
}
