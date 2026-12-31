package ru.pult.android.apps

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
/** Программа из apps.list (docs/protocol.md, раздел 4.3). */
data class PcApp(
    val appId: String,
    val name: String,
    val source: String,
    val hidden: Boolean,
    val iconHash: String,
)

/** Результат apps.list: ревизия и список. */
data class AppsList(val revision: Long, val apps: List<PcApp>)

/** Иконка из apps.icon (раздел 4.4). */
data class AppIcon(val appId: String, val iconHash: String, val pngBase64: String)

/** Разбор ответов команд списка программ. Чистые функции, тестируются на JVM. */
object AppsParser {

    fun parseList(payload: JsonObject): AppsList {
        val revision = payload["revision"]?.jsonPrimitive?.long
            ?: throw IllegalArgumentException("В ответе нет revision")
        val apps = payload["apps"]?.jsonArray?.map { element ->
            val o = element.jsonObject
            PcApp(
                appId = o.string("appId"),
                name = o.string("name"),
                source = o.string("source"),
                hidden = o["hidden"]?.jsonPrimitive?.booleanOrNull ?: false,
                iconHash = o["iconHash"]?.jsonPrimitive?.contentOrNull ?: "default",
            )
        } ?: emptyList()
        return AppsList(revision, apps)
    }

    fun parseIcon(payload: JsonObject): AppIcon = AppIcon(
        appId = payload.string("appId"),
        iconHash = payload.string("iconHash"),
        pngBase64 = payload.string("data"),
    )

    /** Фильтр поиска по названию без учёта регистра. Пустой запрос — все программы. */
    /** Понятное название источника программы (версия 1.17): Steam, Магазин, Меню Пуск и т. д. */
    fun sourceLabel(source: String): String = when (source) {
        "steam" -> "Steam"
        "store" -> "Магазин"
        "startmenu" -> "Меню Пуск"
        "epic" -> "Epic"
        "ubisoft" -> "Ubisoft"
        "gog" -> "GOG"
        "window" -> "Окно"
        "manual" -> "Трей"
        else -> source
    }

    /** Название с источником: «Black Desert · Steam», чтобы одинаковые названия различались. */
    fun displayName(app: PcApp): String = "${app.name} · ${sourceLabel(app.source)}"

    /**
     * Поиск по названию и источнику: каждое слово запроса должно встречаться в названии или в источнике.
     * «black steam» найдёт Black Desert из Steam, «black» — все версии Black Desert.
     */
    fun search(apps: List<PcApp>, query: String): List<PcApp> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return apps
        return apps.filter { app ->
            val haystack = "${app.name} ${sourceLabel(app.source)} ${app.source}"
            words.all { haystack.contains(it, ignoreCase = true) }
        }
    }

    /** Запрос apps.list с необязательным includeHidden. */
    fun listRequest(includeHidden: Boolean = false): JsonObject = buildJsonObject {
        put("includeHidden", includeHidden)
    }

    private fun JsonObject.string(name: String): String =
        this[name]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("В ответе нет поля $name")
}
