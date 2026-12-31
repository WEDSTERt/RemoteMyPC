package ru.pult.android.overlay

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Программа в трее из tray.list (раздел 4.13): процесс запущен, окно может отсутствовать. */
data class TrayProgram(
    val process: String,
    val name: String,
    val appId: String?,
    val hasWindow: Boolean,
    val windowId: Long?,
)

/** Открытое окно из windows.list (раздел 4.14, версия 1.10): видимое или свёрнутое. */
data class MinimizedWindow(
    val windowId: Long,
    val title: String,
    val process: String,
    val appId: String?,
    val minimized: Boolean = false,
)

/** Разбор windows.list и формирование window.restore (раздел 4.12). Чистые функции, тестируются на JVM. */
object OverlayParser {

    /**
     * Списки окон совпадают по windowId, заголовку, свёрнутости и appId (порядок не важен).
     * Нужно, чтобы событие windows.changed не перерисовывало список без изменений (версия 1.15).
     */
    fun sameWindows(a: List<MinimizedWindow>, b: List<MinimizedWindow>): Boolean {
        if (a.size != b.size) return false
        val byId = a.associateBy { it.windowId }
        return b.all { w ->
            val old = byId[w.windowId]
            old != null && old.title == w.title && old.minimized == w.minimized &&
                old.appId == w.appId && old.process == w.process
        }
    }

    fun parseList(payload: JsonObject): List<MinimizedWindow> {
        val array = payload["windows"]?.jsonArray ?: return emptyList()
        return array.map { element ->
            val o = element.jsonObject
            MinimizedWindow(
                windowId = o["windowId"]?.jsonPrimitive?.longOrNull ?: 0L,
                title = o["title"]?.jsonPrimitive?.content ?: "",
                process = o["process"]?.jsonPrimitive?.content ?: "",
                appId = o["appId"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content,
                minimized = o["minimized"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
    }

    /** Программа в трее из tray.list (раздел 4.13). */
    fun parseTray(payload: JsonObject): List<TrayProgram> {
        val array = payload["programs"]?.jsonArray ?: return emptyList()
        return array.map { element ->
            val o = element.jsonObject
            TrayProgram(
                process = o["process"]?.jsonPrimitive?.content ?: "",
                name = o["name"]?.jsonPrimitive?.content ?: "",
                appId = o["appId"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content,
                hasWindow = o["hasWindow"]?.jsonPrimitive?.booleanOrNull ?: false,
                windowId = o["windowId"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.longOrNull,
            )
        }
    }

    /** Тело app.launch для программы без окна (раздел 4.5). Пусто, если appId не сопоставлен. */
    fun launchRequest(program: TrayProgram): JsonObject? =
        program.appId?.let { buildJsonObject { put("appId", it) } }
    /**
     * Тело window.restore. process и title передаются, чтобы ПК перепроверил окно,
     * если дескриптор windowId устарел (раздел 4.12).
     */
    fun restoreRequest(window: MinimizedWindow): JsonObject = buildJsonObject {
        put("windowId", window.windowId)
        put("process", window.process)
        put("title", window.title)
    }

    /** Тело window.restore для программы из трея. */
    fun restoreRequest(program: TrayProgram): JsonObject = buildJsonObject {
        put("windowId", program.windowId ?: 0L)
        put("process", program.process)
        put("title", program.name)
    }

    /** Подпись для программы из трея. */
    fun label(program: TrayProgram): String =
        program.name.ifBlank { program.process }
    /** Подпись для строки списка: заголовок, а если он пуст — имя процесса. */
    fun label(window: MinimizedWindow): String =
        window.title.ifBlank { window.process }
}
