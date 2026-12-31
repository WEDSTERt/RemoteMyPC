package ru.pult.android.net

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import ru.pult.android.protocol.Envelope
import ru.pult.android.protocol.ProtocolVersion
import java.security.cert.X509Certificate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Адреса ПК (docs/protocol.md, раздел 4.2). */
data class PcAddresses(val host: String?, val tailscaleHost: String?, val port: Int) {
    /** Порядок попыток: домашний адрес, затем Tailscale. */
    fun candidates(): List<String> = listOfNotNull(host, tailscaleHost)
}

/** Результат pair/auth. */
sealed interface PcResult {
    data class Ok(val serverName: String, val protocolVersion: String, val addresses: PcAddresses?) : PcResult
    data class Token(val token: String, val serverName: String, val addresses: PcAddresses?) : PcResult
    data class Failed(val code: String?, val message: String) : PcResult
}

/** Результат команды после авторизации (раздел 4.2: команды идут только после auth). */
sealed interface CommandResult {
    data class Ok(val payload: JsonObject, val addresses: PcAddresses?) : CommandResult
    data class Failed(val code: String?, val message: String) : CommandResult
}

/**
 * Клиент протокола. Сессия: в одном соединении сначала auth, затем команды (раздел 4.2).
 * pair не требует сессии. Адреса пробуются параллельно, побеждает первый успешный (раздел 7).
 */
class PultClient(
    private val deviceId: String,
    private val deviceName: String,
    private val clientVersion: String = "1.0.0",
) {

    /** Сопряжение: код из QR, получение токена. Блокирующий вызов — вне главного потока. */
    fun pair(addresses: PcAddresses, fingerprint: String, pairingCode: String): PcResult {
        val payload = buildJsonObject {
            put("pairingCode", pairingCode)
            put("deviceId", deviceId)
            put("deviceName", deviceName)
            put("protocolVersion", ProtocolVersion.CURRENT.toString())
            put("clientVersion", clientVersion)
        }
        val outcome = exchange(addresses, fingerprint, listOf(Step("pair", payload))) { envelope ->
            val token = envelope.payload["token"]?.jsonPrimitive?.content
                ?: return@exchange PcResult.Failed(null, "В ответе нет токена")
            PcResult.Token(token, serverName(envelope), parseAddresses(envelope.payload))
        }
        return fromStep(outcome.single())
    }

    /** Проверка токена отдельно (используется при подключении без команд). */
    fun auth(addresses: PcAddresses, fingerprint: String, token: String): PcResult {
        val outcome = exchange(addresses, fingerprint, listOf(Step("auth", authPayload(token)))) { envelope ->
            PcResult.Ok(
                serverName = serverName(envelope),
                protocolVersion = envelope.payload["protocolVersion"]?.jsonPrimitive?.content ?: "",
                addresses = parseAddresses(envelope.payload),
            )
        }
        return fromStep(outcome.single())
    }

    /**
     * Команда протокола в авторизованной сессии: auth, затем команда в ТОМ ЖЕ соединении.
     * Иначе сервер ответит UNAUTHORIZED (раздел 4.2).
     */
    fun command(
        addresses: PcAddresses,
        fingerprint: String,
        token: String,
        type: String,
        params: JsonObject,
    ): CommandResult {
        val steps = listOf(
            Step("auth", authPayload(token)),
            Step(type, params),
        )
        val outcome = exchange(addresses, fingerprint, steps) { envelope ->
            CommandResult.Ok(envelope.payload, parseAddresses(envelope.payload))
        }
        // Первый шаг — auth: если он провален, команда не выполнялась.
        val authResult = outcome.getOrNull(0)
        if (authResult is ExchangeStep.Failed) {
            return CommandResult.Failed(authResult.code, authResult.message)
        }
        val commandOutcome = when (val last = outcome.getOrNull(1)) {
            is ExchangeStep.Result -> last.value as? CommandResult
            is ExchangeStep.Failed -> CommandResult.Failed(last.code, last.message)
            null -> CommandResult.Failed(null, "Нет ответа от ПК")
        }
        return commandOutcome ?: CommandResult.Failed(null, "Неожиданный ответ ПК")
    }

    /** Преобразование шага обмена в PcResult для pair и auth. */
    private fun fromStep(step: ExchangeStep<Any?>): PcResult = when (step) {
        is ExchangeStep.Result -> step.value as? PcResult ?: PcResult.Failed(null, "Неожиданный ответ ПК")
        is ExchangeStep.Failed -> PcResult.Failed(step.code, step.message)
    }
    private fun authPayload(token: String): JsonObject = buildJsonObject {
        put("deviceId", deviceId)
        put("token", token)
        put("protocolVersion", ProtocolVersion.CURRENT.toString())
        put("clientVersion", clientVersion)
    }

    /** Один шаг обмена: тип команды и параметры. */
    private data class Step(val type: String, val payload: JsonObject)

    /** Результат одного шага обмена. */
    private sealed interface ExchangeStep<out T> {
        data class Result<T>(val value: T) : ExchangeStep<T>
        data class Failed(val code: String?, val message: String) : ExchangeStep<Nothing>
    }

    /**
     * Открывает соединение (параллельно по адресам), отправляет шаги по очереди
     * и собирает ответы. Первое соединение, которое прошло все шаги, выигрывает.
     */
    private fun <T> exchange(
        addresses: PcAddresses,
        fingerprint: String,
        steps: List<Step>,
        onResult: (Envelope) -> T,
    ): List<ExchangeStep<Any?>> {
        val normalized = CertificatePin.normalize(fingerprint)
            ?: return listOf(ExchangeStep.Failed(null, "Отпечаток должен содержать 64 hex-символа"))
        val candidates = addresses.candidates()
        if (candidates.isEmpty()) {
            return listOf(ExchangeStep.Failed(null, "Нет адреса ПК"))
        }

        val race = CompletableFuture<List<ExchangeStep<Any?>>>()
        candidates.forEach { host ->
            val client = clientFor(normalized)
            val request = Request.Builder().url("wss://$host:${addresses.port}").build()
            val collected = java.util.Collections.synchronizedList(mutableListOf<ExchangeStep<Any?>>())
            val next = java.util.concurrent.atomic.AtomicInteger(0)

            client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    sendNext(webSocket)
                }

                private fun sendNext(webSocket: WebSocket) {
                    val step = steps[next.get()]
                    webSocket.send(Envelope(step.type, Envelope.newRequestId(), step.payload).toJson())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val envelope = try {
                        Envelope.parse(text)
                    } catch (e: IllegalArgumentException) {
                        collected.add(ExchangeStep.Failed(null, "Неверный ответ ПК"))
                        race.complete(collected.toList())
                        webSocket.close(1000, null)
                        return
                    }
                    if (envelope.type == "error") {
                        val code = envelope.payload["code"]?.jsonPrimitive?.content
                        val message = envelope.payload["message"]?.jsonPrimitive?.content ?: ""
                        collected.add(ExchangeStep.Failed(code, message))
                        race.complete(collected.toList())
                        webSocket.close(1000, null)
                        return
                    }
                    collected.add(ExchangeStep.Result(onResult(envelope)))
                    val done = next.incrementAndGet()
                    if (done >= steps.size) {
                        race.complete(collected.toList())
                        webSocket.close(1000, null)
                    } else {
                        sendNext(webSocket)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    // Одна неудача не отменяет попытку по другому адресу.
                }
            })
        }

        return try {
            race.get(15, TimeUnit.SECONDS)
        } catch (e: Exception) {
            listOf(ExchangeStep.Failed(null, "Нет ответа от ПК"))
        }
    }

    private fun serverName(envelope: Envelope): String =
        envelope.payload["serverName"]?.jsonPrimitive?.content ?: "ПК"

    private fun parseAddresses(payload: JsonObject): PcAddresses? {
        val block = payload["addresses"] as? JsonObject ?: return null
        fun field(name: String): String? =
            (block[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
        val port = (block["port"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return null
        return PcAddresses(host = field("host"), tailscaleHost = field("tailscaleHost"), port = port)
    }

    /** Один клиент на отпечаток: соединения переиспользуются, TLS не согласуется заново на каждую команду. */
    private val clientCache = java.util.concurrent.ConcurrentHashMap<String, OkHttpClient>()

    internal fun clientFor(fingerprint: String): OkHttpClient =
        clientCache.getOrPut(fingerprint) { buildClient(fingerprint) }

    /** OkHttp-клиент, доверяющий только сертификату с заданным отпечатком (раздел 1). */
    private fun buildClient(expectedFingerprint: String): OkHttpClient {
        val pinning = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = Unit

            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                if (chain.isEmpty() || !CertificatePin.matches(chain[0], expectedFingerprint)) {
                    throw SSLPeerUnverifiedException("Отпечаток сертификата не совпал")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(pinning), null)
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, pinning)
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
