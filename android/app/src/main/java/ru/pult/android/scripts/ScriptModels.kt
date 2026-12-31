package ru.pult.android.scripts

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.contentOrNull

/** Метаданные сценария из scripts.list (docs/protocol.md, раздел 4.7). Шаги телефону не передаются. */
data class ScriptInfo(
    val scriptId: String,
    val appId: String,
    val name: String,
    val stepsCount: Int,
)

/** Разбор ответа scripts.list. Чистая функция, тестируется на JVM. */
object ScriptParser {

    fun parseList(payload: JsonObject): List<ScriptInfo> {
        val array = payload["scripts"]?.jsonArray ?: return emptyList()
        return array.map { element ->
            val o = element.jsonObject
            ScriptInfo(
                scriptId = o.string("scriptId"),
                appId = o.string("appId"),
                name = o.string("name"),
                stepsCount = o["stepsCount"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }

    private fun JsonObject.string(name: String): String =
        this[name]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("В ответе нет поля $name")
}