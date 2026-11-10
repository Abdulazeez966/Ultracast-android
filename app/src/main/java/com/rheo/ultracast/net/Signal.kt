package com.rheo.ultracast.net

import com.rheo.ultracast.core.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** The text line to the laptop's front desk (server.js). Callbacks may arrive on any thread. */
class Signal(
    private val onMessage: (Map<String, Any?>) -> Unit,
    private val onOpen: () -> Unit,
    private val onClosed: (String) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)   // notices a dead link within seconds, and keeps the hotspot from dropping a quiet one
        .build()
    @Volatile private var ws: WebSocket? = null
    @Volatile private var finished = false

    fun connect(host: String, port: Int) {
        val req = Request.Builder().url("http://$host:$port/ws").build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { onOpen() }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.length > 70000) return
                val m = Json.obj(text) ?: return
                onMessage(m)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { done("closed") }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { done("failed") }
        })
    }

    private fun done(why: String) {
        if (finished) return
        finished = true
        onClosed(why)
    }

    fun send(m: Map<String, Any?>) { try { ws?.send(Json.stringify(m)) } catch (e: Exception) { } }

    fun close() {
        finished = true
        try { ws?.close(1000, "bye") } catch (e: Exception) { }
        ws = null
        try { client.dispatcher.executorService.shutdown() } catch (e: Exception) { }
    }
}
