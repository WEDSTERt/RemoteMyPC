package ru.pult.android.apps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import ru.pult.android.net.CommandResult
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Кэш иконок: память (быстрый показ) и диск (переживает перезапуск приложения).
 * Файл: `<хеш appId>__<iconHash>.png` в cacheDir/icons. Если ключ иконки из списка программ
 * уже есть на диске, сеть не используется. Загрузка ограничена [MAX_PARALLEL] запросами.
 */
object IconCache {
    private const val MAX_PARALLEL = 3
    private const val SUBDIR = "icons"

    /** appId → (iconHash, bitmap). Чтение из UI, запись только в главном потоке. */
    val entries = mutableStateMapOf<String, Pair<String, Bitmap?>>()

    private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val gate = Semaphore(MAX_PARALLEL)

    /**
     * Иконка программы: из памяти, с диска или с ПК (apps.icon).
     * iconHash пустой — ключ неизвестен (окна): подходит любая сохранённая иконка этой программы.
     */
    fun load(scope: CoroutineScope, cacheDir: File, appId: String, iconHash: String, fetch: () -> CommandResult) {
        val cached = entries[appId]
        if (cached != null && (iconHash.isEmpty() || cached.first == iconHash)) return
        if (!inFlight.add(appId)) return
        scope.launch {
            try {
                val dir = File(cacheDir, SUBDIR)
                val fromDisk = withContext(Dispatchers.IO) { readFromDisk(dir, appId, iconHash) }
                if (fromDisk != null) {
                    entries[appId] = fromDisk
                    return@launch
                }
                gate.withPermit {
                    val result = withContext(Dispatchers.IO) { fetch() }
                    if (result is CommandResult.Ok) {
                        val icon = AppsParser.parseIcon(result.payload)
                        val bitmap = withContext(Dispatchers.IO) { saveToDisk(dir, appId, icon.iconHash, icon.pngBase64) }
                        entries[appId] = icon.iconHash to bitmap
                    }
                }
            } finally {
                inFlight.remove(appId)
            }
        }
    }

    /** Имя файла иконки: префикс по appId и ключ иконки (символы ключа очищаются). */
    fun fileName(appId: String, iconHash: String): String =
        prefix(appId) + iconHash.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".png"

    private fun prefix(appId: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(appId.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) } + "__"
    }

    private fun readFromDisk(dir: File, appId: String, iconHash: String): Pair<String, Bitmap?>? {
        val pre = prefix(appId)
        val file: File
        val hash: String
        if (iconHash.isNotEmpty()) {
            file = File(dir, fileName(appId, iconHash))
            hash = iconHash
        } else {
            file = dir.listFiles()?.firstOrNull { it.name.startsWith(pre) && it.name.endsWith(".png") } ?: return null
            hash = file.name.removePrefix(pre).removeSuffix(".png")
        }
        if (!file.isFile) return null
        val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return null
        return hash to bitmap
    }

    /** Сохраняет иконку и удаляет устаревшие файлы этой программы. */
    private fun saveToDisk(dir: File, appId: String, iconHash: String, base64: String): Bitmap? = runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        dir.mkdirs()
        val name = fileName(appId, iconHash)
        val pre = prefix(appId)
        dir.listFiles()?.filter { it.name.startsWith(pre) && it.name != name }?.forEach { it.delete() }
        File(dir, name).writeBytes(bytes)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

/**
 * Последний список программ: показывается сразу при открытии вкладки и после перезапуска приложения.
 * Хранится на диске вместе с отпечатком ПК; при смене ПК список не используется.
 */
object AppsCache {
    private const val FILE = "apps-list.json"

    private var memory: Pair<String, AppsList>? = null

    fun get(cacheDir: File, fingerprint: String): AppsList? {
        memory?.let { if (it.first == fingerprint) return it.second }
        return runCatching {
            val root = Json.parseToJsonElement(File(cacheDir, FILE).readText()).jsonObject
            if (root["fingerprint"]?.jsonPrimitive?.content != fingerprint) return null
            val list = AppsParser.parseList(root["payload"]!!.jsonObject)
            memory = fingerprint to list
            list
        }.getOrNull()
    }

    fun put(cacheDir: File, fingerprint: String, payload: JsonObject) {
        memory = fingerprint to AppsParser.parseList(payload)
        runCatching {
            cacheDir.mkdirs()
            val root = buildJsonObject {
                put("fingerprint", fingerprint)
                put("payload", payload)
            }
            File(cacheDir, FILE).writeText(root.toString())
        }
    }
}
