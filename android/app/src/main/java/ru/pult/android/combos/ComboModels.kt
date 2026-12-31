package ru.pult.android.combos

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Комбинация из combos.list (docs/protocol.md, раздел 4.18). Шаги телефону не передаются. */
data class ComboInfo(val comboId: String, val name: String, val stepsCount: Int)

/** Ход выполнения из combo.progress (раздел 5.7). */
data class ComboProgressInfo(
    val comboId: String,
    val stepIndex: Int,
    val stepsTotal: Int,
    val stepType: String,
    val status: String,
)

/** Разбор ответов и событий комбинаций. Чистые функции, тестируются на JVM. */
object ComboParser {

    fun parseList(payload: JsonObject): List<ComboInfo> {
        val array = payload["combos"]?.jsonArray ?: return emptyList()
        return array.map { element ->
            val o = element.jsonObject
            ComboInfo(
                comboId = o.string("comboId"),
                name = o.string("name"),
                stepsCount = o["stepsCount"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }

    fun parseProgress(payload: JsonObject): ComboProgressInfo = ComboProgressInfo(
        comboId = payload.string("comboId"),
        stepIndex = payload["stepIndex"]?.jsonPrimitive?.intOrNull ?: 0,
        stepsTotal = payload["stepsTotal"]?.jsonPrimitive?.intOrNull ?: 0,
        stepType = payload["stepType"]?.jsonPrimitive?.content ?: "",
        status = payload.string("status"),
    )

    /** Конец выполнения: finished или stopped. */
    fun isTerminal(status: String): Boolean = status == "finished" || status == "stopped"

    private fun JsonObject.string(name: String): String =
        this[name]?.jsonPrimitive?.content ?: throw IllegalArgumentException("В ответе нет поля $name")
}