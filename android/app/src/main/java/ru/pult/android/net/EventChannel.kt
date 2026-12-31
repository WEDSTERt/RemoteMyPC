package ru.pult.android.net

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import ru.pult.android.protocol.Envelope
import ru.pult.android.protocol.ProtocolVersion
import java.util.concurrent.atomic.AtomicBoolean

/** Событие ПК, которое получает приложение по постоянному соединению (раздел 5). */
sealed interface PcEvent {
    /** windows.changed (раздел 5.6): полный список окон. */
    data class WindowsChanged(val payload: JsonObject) : PcEvent
    /** apps.updated (раздел 5.3): список программ изменился. */
    data class AppsUpdated(val revision: Long) : PcEvent
    /** script.finished (раздел 5.5): итог сценария. */
    data class ScriptFinished(val payload: JsonObject) : PcEvent
    /** combo.progress (раздел 5.7): ход комбинации. */
    data class ComboProgress(val payload: JsonObject) : PcEvent
}

/** Разбор входящих событий. Чистые функции, тестируются на JVM. */
object EventParser {

    /** Событие из конверта или null, если тип неизвестен или событие не нужно приложению. */
    fun parse(envelope: Envelope): PcEvent? = when (envelope.type) {
        "windows.changed" -> PcEvent.WindowsChanged(envelope.payload)
        "apps.updated" -> PcEvent.AppsUpdated(
            envelope.payload["revision"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
        "script.finished" -> PcEvent.ScriptFinished(envelope.payload)
        "combo.progress" -> PcEvent.ComboProgress(envelope.payload)
        else -> null
    }
}

/** Политика переподключения: паузы 1, 2, 4, 8, 15 с и дальше по 15 с (раздел 7). */
object ReconnectPolicy {
    private val steps = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000)

    /** Пауза перед попыткой [attempt] (с нуля). */
    fun delayMs(attempt: Int): Long = steps[attempt.coerceIn(0, steps.size - 1)]
}

/**
 * Постоянное соединение с ПК для событий (версия 1.15). Одно на приложение: после auth
 * телефон только слушает. При обрыве переподключается с паузами [ReconnectPolicy].
 * Сам запросов не отправляет: команды остаются в [PultClient] (разовые соединения).
 */
class EventChannel(
    private val deviceId: String,
    private val token: String,
    private val fingerprint: String,
    private val clientFor: (String) -> OkHttpClient,
    private val onEvent: (PcEvent) -> Unit,
) {
    private val running = AtomicBoolean(false)
    @Volatile private var socket: WebSocket? = null
    @Volatile private var attempt = 0

    /** Открывает канал на адрес host:port. Повторный вызов без stop() не делает ничего. */
    fun start(host: String, port: Int) {
        if (!running.compareAndSet(false, true)) return
        connect(host, port)
    }

    fun stop() {
        running.set(false)
        socket?.close(1000, "stop")
        socket = null
    }

    private fun connect(host: String, port: Int) {
        if (!running.get()) return
        val normalized = CertificatePin.normalize(fingerprint) ?: return
        val client = clientFor(normalized)
        val request = Request.Builder().url("wss://$host:$port").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                attempt = 0
                webSocket.send(Envelope("auth", Envelope.newRequestId(), authPayload()).toJson())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val envelope = try {
                    Envelope.parse(text)
                } catch (e: IllegalArgumentException) {
                    return
                }
                // Ответ на auth и обычные result не нужны каналу: интересны только события.
                EventParser.parse(envelope)?.let(onEvent)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scheduleReconnect(host, port)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scheduleReconnect(host, port)
            }
        })
    }

    private fun scheduleReconnect(host: String, port: Int) {
        if (!running.get()) return
        val delay = ReconnectPolicy.delayMs(attempt)
        attempt++
        Thread {
            try {
                Thread.sleep(delay)
            } catch (e: InterruptedException) {
                return@Thread
            }
            connect(host, port)
        }.apply { isDaemon = true }.start()
    }

    private fun authPayload(): JsonObject = buildJsonObject {
        put("deviceId", deviceId)
        put("token", token)
        put("protocolVersion", ProtocolVersion.CURRENT.toString())
        put("clientVersion", "1.0.0")
    }
}