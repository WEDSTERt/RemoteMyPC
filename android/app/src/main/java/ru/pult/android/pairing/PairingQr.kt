package ru.pult.android.pairing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64

/** Данные QR-кода сопряжения (docs/protocol.md, раздел 6). */
data class PairingQr(
    val host: String?,
    val tailscaleHost: String?,
    val port: Int,
    val fingerprint: String,
    val pairingCode: String,
    val expiresAt: Long,
    val serverName: String,
) {
    /** Адрес для первой попытки: домашний, если есть, иначе Tailscale. */
    val primaryHost: String? get() = host ?: tailscaleHost

    companion object {
        private const val SCHEME = "pult://pair?d="

        /** Разбор URI из QR-кода. Бросает IllegalArgumentException при ошибке формата. */
        fun parse(uri: String): PairingQr {
            require(uri.startsWith(SCHEME)) { "Это не QR-код Пульта" }
            val encoded = uri.removePrefix(SCHEME)
            val json = try {
                String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("QR-код повреждён", e)
            }
            val root = Json.parseToJsonElement(json).jsonObject
            val version = root["v"]?.jsonPrimitive?.content?.toIntOrNull()
            require(version == 1) { "Неподдерживаемая версия QR-кода" }

            val port = root["port"]?.jsonPrimitive?.content?.toIntOrNull()
                ?: throw IllegalArgumentException("В QR нет порта")
            require(port in 1..65535) { "Неверный порт в QR" }
            val fingerprint = root["fingerprint"]?.jsonPrimitive?.content
                ?: throw IllegalArgumentException("В QR нет отпечатка")

            return PairingQr(
                host = root.optionalString("host"),
                tailscaleHost = root.optionalString("tailscaleHost"),
                port = port,
                fingerprint = fingerprint,
                pairingCode = root["pairingCode"]?.jsonPrimitive?.content ?: "",
                expiresAt = root["expiresAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
                serverName = root["serverName"]?.jsonPrimitive?.content ?: "ПК",
            )
        }

        private fun JsonObject.optionalString(name: String): String? {
            val value = this[name] ?: return null
            if (value is JsonNull) return null
            return value.jsonPrimitive.content.takeIf { it.isNotBlank() }
        }
    }
}
