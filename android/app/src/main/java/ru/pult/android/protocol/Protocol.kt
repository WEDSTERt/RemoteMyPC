package ru.pult.android.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/** Конверт протокола {type, requestId, payload} (docs/protocol.md, раздел 2). */
data class Envelope(
    val type: String,
    val requestId: String,
    val payload: JsonObject,
) {
    fun toJson(): String = buildJsonObject {
        put("type", JsonPrimitive(type))
        put("requestId", JsonPrimitive(requestId))
        put("payload", payload)
    }.toString()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Разбор входящего сообщения. Бросает IllegalArgumentException при нарушении конверта. */
        fun parse(raw: String): Envelope {
            val root = try {
                json.parseToJsonElement(raw).jsonObject
            } catch (e: Exception) {
                throw IllegalArgumentException("Сообщение не является JSON-объектом", e)
            }
            val type = root.stringField("type")
            val requestId = root.stringField("requestId")
            val payload = root["payload"]?.let {
                it as? JsonObject ?: throw IllegalArgumentException("Поле payload должно быть объектом")
            } ?: JsonObject(emptyMap())
            return Envelope(type, requestId, payload)
        }

        fun newRequestId(): String = UUID.randomUUID().toString()

        private fun JsonObject.stringField(name: String): String {
            val element: JsonElement = this[name]
                ?: throw IllegalArgumentException("Отсутствует обязательное поле $name")
            val primitive = element as? JsonPrimitive
            if (primitive == null || !primitive.isString || primitive.content.isBlank()) {
                throw IllegalArgumentException("Поле $name должно быть непустой строкой")
            }
            return primitive.content
        }
    }
}

/** Версия протокола MAJOR.MINOR. Совместимость — по мажорной части (раздел 10). */
data class ProtocolVersion(val major: Int, val minor: Int) {
    override fun toString(): String = "$major.$minor"

    fun compatibleWith(other: ProtocolVersion): Boolean = major == other.major

    companion object {
        /** Текущая версия протокола клиента Android. Совпадает с сервером ПК (1.3). */
        val CURRENT = ProtocolVersion(1, 3)

        fun parse(text: String): ProtocolVersion {
            val parts = text.split(".")
            require(parts.size == 2) { "Версия должна быть в формате MAJOR.MINOR: $text" }
            val major = parts[0].toIntOrNull() ?: throw IllegalArgumentException("Неверная версия: $text")
            val minor = parts[1].toIntOrNull() ?: throw IllegalArgumentException("Неверная версия: $text")
            return ProtocolVersion(major, minor)
        }
    }
}
