package com.focusproof.app.ws

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OkHttp WebSocket wrapper for the laptop protocol.
 *
 * * [connect] is idempotent-safe; calling it again tears down the old socket.
 * * [sendEvent] queues events while offline so "start"/"config" issued during a
 *   brief drop are not lost; frames are fire-and-forget (always latest-only).
 * * The listener never touches UI state directly; the caller receives plain
 *   callbacks on the OkHttp thread and is expected to switch to the main thread
 *   inside the ViewModel.
 */
class FocusSocket(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build(),
) {

    interface Listener {
        fun onConnected()
        fun onDisconnected(reason: String)
        fun onHello(wsUrl: String)
        fun onState(state: ServerState)
        fun onReport(report: ServerReport)
        fun onServerMessage(text: String)
    }

    var listener: Listener? = null

    @Volatile private var socket: WebSocket? = null
    private val connecting = AtomicBoolean(false)
    private val connected = AtomicBoolean(false)

    /** Last text messages (config/start/…) sent while the socket was not ready. */
    private val pendingText = ArrayDeque<String>()

    fun connect(url: String) {
        disconnect()
        pendingText.clear()
        // OkHttp parses and validates the URL inside Request.Builder.url();
        // a malformed URL throws IllegalArgumentException here, which is
        // caught by connectSafely() below.
        val req = Request.Builder().url(url).build()
        connecting.set(true)
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connecting.set(false)
                connected.set(true)
                flushPending(webSocket)
                listener?.onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleText(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected.set(false)
                connecting.set(false)
                listener?.onDisconnected("closed ($code)")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected.set(false)
                connecting.set(false)
                Log.w(TAG, "socket failure: ${t.message}")
                listener?.onDisconnected(t.message ?: "failed")
            }
        })
    }

    private fun handleText(text: String) {
        try {
            val o = JSONObject(text)
            when (o.optString("type")) {
                "hello" -> listener?.onHello(o.optString("ws_url", ""))
                "state" -> listener?.onState(ServerState.fromJson(o))
                "report" -> ServerReport.fromJson(o)?.let { listener?.onReport(it) }
                else -> listener?.onServerMessage(text)
            }
        } catch (e: Exception) {
            Log.w(TAG, "bad message: ${e.message}")
        }
    }

    fun sendEvent(event: FocusEvent) = sendText(event.toJson().toString())

    fun sendConfig(config: SessionConfig) = sendText(config.toJson().toString())

    fun sendText(text: String) {
        val ws = socket
        if (ws != null && connected.get()) {
            ws.send(text)
        } else {
            synchronized(pendingText) { pendingText.addLast(text) }
        }
    }

    /**
     * connect() that never throws on a bad URL (OkHttp throws IAE for e.g.
     * "ws://" without a host). Reports the failure through the listener.
     */
    fun connectSafely(url: String) {
        try {
            connect(url)
        } catch (e: IllegalArgumentException) {
            connecting.set(false)
            listener?.onDisconnected("Bad URL: ${e.message}")
        }
    }

    /** Sends one JPEG frame (~50-80 KB). Dropped silently when offline. */
    fun sendFrame(jpeg: ByteArray): Boolean {
        val ws = socket ?: return false
        if (!connected.get()) return false
        return ws.send(jpeg.toByteString())
    }

    private fun flushPending(ws: WebSocket) {
        synchronized(pendingText) {
            while (pendingText.isNotEmpty()) {
                ws.send(pendingText.removeFirst())
            }
        }
    }

    val isConnected: Boolean get() = connected.get()
    val isConnecting: Boolean get() = connecting.get()

    fun disconnect() {
        connected.set(false)
        connecting.set(false)
        socket?.let { ws ->
            ws.close(1000, "client disconnect")
        }
        socket = null
    }

    companion object {
        private const val TAG = "FocusSocket"
    }
}
