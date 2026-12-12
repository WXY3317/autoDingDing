package com.wxy.dailynote.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Maintains a persistent WebSocket connection to the cloud Flask server (/ws/device)
 * inside the :sync process, with exponential-backoff reconnection and app-level heartbeat.
 */
object CloudWebSocketManager {
    private const val TAG = "CloudWebSocket"
    private const val APP_PING_INTERVAL_MS = 40_000L
    private const val STALE_THRESHOLD_MS = 95_000L
    private val BACKOFF_MS = longArrayOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L, 60_000L)

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val commandExecutor = Executors.newSingleThreadExecutor()
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var connected = false
    @Volatile
    private var connecting = false
    @Volatile
    private var stopped = true
    @Volatile
    private var lastActivityElapsed = 0L
    private var backoffIndex = 0

    private val reconnectTask = Runnable {
        val ctx = appContext ?: return@Runnable
        if (!stopped) connectNow(ctx, "backoff")
    }

    private val pingTask = object : Runnable {
        override fun run() {
            val ctx = appContext ?: return
            if (stopped) return
            sendPingOrReconnect(ctx, "periodic_ping")
            mainHandler.postDelayed(this, APP_PING_INTERVAL_MS)
        }
    }

    fun start(context: Context) {
        if (!HeartbeatReporter.isConfigured()) return
        val ctx = context.applicationContext
        synchronized(lock) {
            appContext = ctx
            stopped = false
        }
        mainHandler.removeCallbacks(pingTask)
        mainHandler.postDelayed(pingTask, APP_PING_INTERVAL_MS)
        ensureConnected(ctx, "service_start")
    }

    fun stop() {
        val wsToClose: WebSocket?
        synchronized(lock) {
            stopped = true
            connected = false
            connecting = false
            wsToClose = webSocket
            webSocket = null
        }
        mainHandler.removeCallbacks(reconnectTask)
        mainHandler.removeCallbacks(pingTask)
        wsToClose?.close(1000, "service_stopped")
    }

    fun isConnected(): Boolean = connected && webSocket != null

    /**
     * Verifies connection health or triggers immediate reconnection.
     * Called on network recovery, AlarmManager watchdog wake-ups, and wake-up mail triggers.
     */
    fun ensureConnected(context: Context, reason: String) {
        if (!HeartbeatReporter.isConfigured()) return
        val ctx = context.applicationContext
        synchronized(lock) {
            appContext = ctx
            stopped = false
        }
        if (reason == "network" || reason == "mail_wake" || reason == "alarm_watchdog") {
            synchronized(lock) { backoffIndex = 0 }
        }
        sendPingOrReconnect(ctx, reason)
    }

    private fun sendPingOrReconnect(ctx: Context, reason: String) {
        val activeWs: WebSocket?
        val stale: Boolean
        synchronized(lock) {
            activeWs = webSocket
            val now = SystemClock.elapsedRealtime()
            stale = connected && lastActivityElapsed > 0L && (now - lastActivityElapsed) > STALE_THRESHOLD_MS
            if (connected && activeWs != null && !stale) {
                val ping = JSONObject()
                    .put("type", "ping")
                    .put("device_id", HeartbeatReporter.deviceId(ctx))
                    .toString()
                if (activeWs.send(ping)) {
                    if (reason == "alarm_watchdog" || reason == "mail_wake") {
                        PushDiagnostics.heartbeat(ctx, "WebSocket 心跳保活（$reason）")
                    }
                    return
                }
            }
        }
        if (stale) {
            Log.w(TAG, "WebSocket stale during $reason, reconnecting")
            forceCloseActive("stale")
        }
        connectNow(ctx, reason)
    }

    private fun forceCloseActive(reason: String) {
        val old: WebSocket?
        synchronized(lock) {
            old = webSocket
            webSocket = null
            connected = false
            connecting = false
        }
        old?.cancel()
        Log.d(TAG, "Closed previous socket: $reason")
    }

    private fun connectNow(ctx: Context, reason: String) {
        val wsUrl = HeartbeatReporter.webSocketUrl() ?: return
        val token = HeartbeatReporter.token()
        if (token.isEmpty()) return

        synchronized(lock) {
            if (stopped || connecting || (connected && webSocket != null)) return
            connecting = true
        }
        mainHandler.removeCallbacks(reconnectTask)

        val request = Request.Builder()
            .url(wsUrl)
            .header("X-Heartbeat-Token", token)
            .build()

        Log.d(TAG, "Connecting WebSocket ($reason) -> $wsUrl")
        val listener = object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                synchronized(lock) {
                    if (stopped) {
                        ws.close(1000, "stopped")
                        return
                    }
                    webSocket = ws
                    connected = true
                    connecting = false
                    backoffIndex = 0
                    lastActivityElapsed = SystemClock.elapsedRealtime()
                }
                val hello = JSONObject()
                    .put("type", "hello")
                    .put("device_id", HeartbeatReporter.deviceId(ctx))
                    .put("connect_reason", reason)
                    .put("token", token)
                    .toString()
                ws.send(hello)
                PushDiagnostics.heartbeat(ctx, "WebSocket 长连接已建立（$reason）")
            }

            override fun onMessage(ws: WebSocket, text: String) {
                synchronized(lock) {
                    if (webSocket === ws) {
                        lastActivityElapsed = SystemClock.elapsedRealtime()
                    }
                }
                handleIncomingMessage(ctx, ws, text)
            }

            override fun onClosing(ws: WebSocket, code: Int, reasonText: String) {
                ws.close(1000, null)
                onDisconnected(ctx, ws, "closing:$code")
            }

            override fun onClosed(ws: WebSocket, code: Int, reasonText: String) {
                onDisconnected(ctx, ws, "closed:$code")
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "WebSocket failure: ${t.javaClass.simpleName}: ${t.message}")
                onDisconnected(ctx, ws, "failure:${t.javaClass.simpleName}")
            }
        }

        try {
            client.newWebSocket(request, listener)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to initiate WebSocket", e)
            synchronized(lock) { connecting = false }
            scheduleReconnect(ctx, "init:${e.javaClass.simpleName}")
        }
    }

    private fun handleIncomingMessage(ctx: Context, ws: WebSocket, text: String) {
        val msg = try {
            JSONObject(text)
        } catch (e: Exception) {
            return
        }
        DingLaunchPolicy.update(ctx, msg.optJSONArray("launch_windows"))
        when (msg.optString("type")) {
            "welcome" -> {
                PushDiagnostics.heartbeat(ctx, "WebSocket 在线（已握手）")
            }
            "pong" -> {
                // Keep-alive confirmed; lastActivityElapsed already updated.
            }
            "command" -> {
                val cmdId = msg.optString("id")
                val action = msg.optString("action")
                if (action !in setOf("launch_ding", "battery", "wake")) return
                commandExecutor.execute {
                    val ackPayload = HeartbeatReporter.executeCommand(ctx, cmdId, action) ?: return@execute
                    val wsAck = JSONObject(ackPayload.toString()).put("type", "ack").toString()
                    val sent = try {
                        ws.send(wsAck)
                    } catch (_: Exception) {
                        false
                    }
                    if (!sent) {
                        HeartbeatReporter.postAckHttp(
                            HeartbeatReporter.endpointUrl(),
                            HeartbeatReporter.token(),
                            ackPayload
                        )
                    }
                }
            }
        }
    }

    private fun onDisconnected(ctx: Context, ws: WebSocket, detail: String) {
        val shouldSchedule: Boolean
        synchronized(lock) {
            if (webSocket === ws || webSocket == null) {
                webSocket = null
                connected = false
                connecting = false
                shouldSchedule = !stopped
            } else {
                shouldSchedule = false
            }
        }
        if (shouldSchedule) {
            scheduleReconnect(ctx, detail)
        }
    }

    private fun scheduleReconnect(ctx: Context, detail: String) {
        val delayMs = synchronized(lock) {
            val d = BACKOFF_MS[backoffIndex.coerceAtMost(BACKOFF_MS.lastIndex)]
            if (backoffIndex < BACKOFF_MS.lastIndex) backoffIndex++
            d
        }
        PushDiagnostics.heartbeat(ctx, "WebSocket 断开（$detail），${delayMs / 1000}s 后重连")
        mainHandler.removeCallbacks(reconnectTask)
        mainHandler.postDelayed(reconnectTask, delayMs)
    }
}
