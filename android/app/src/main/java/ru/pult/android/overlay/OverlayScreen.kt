package ru.pult.android.overlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.pult.android.R
import ru.pult.android.apps.IconCache
import ru.pult.android.net.CommandResult
import ru.pult.android.net.PcAddresses
import ru.pult.android.net.PultClient
import ru.pult.android.net.PcEvent
import ru.pult.android.net.PcEvents
import ru.pult.android.scripts.ScriptInfo
import ru.pult.android.scripts.ScriptParser
import ru.pult.android.security.PairingStore
import ru.pult.android.ui.IconTile

/**
 * Раздел «Окна»: открытые окна плиткой без кнопок. Нажатие открывает меню окна:
 * «Закрыть окно» (window.close), «Остановить программу» (window.stop) с подтверждением,
 * и список сценариев программы окна (scripts.list по appId) с кнопкой «Запустить» (script.run).
 */
@Composable
fun WindowsScreen(saved: PairingStore.Saved, client: PultClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val addresses = PcAddresses(saved.host, saved.tailscaleHost, saved.port)
    val pc = OverlayCommands(scope, saved, client, addresses, context.cacheDir)

    var windows by remember { mutableStateOf<List<MinimizedWindow>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<MinimizedWindow?>(null) }
    var pendingStop by remember { mutableStateOf<MinimizedWindow?>(null) }
    var scripts by remember { mutableStateOf<List<ScriptInfo>>(emptyList()) }
    var scriptsLoaded by remember { mutableStateOf(false) }

    fun reload() {
        pc.send("windows.list", JsonObject(emptyMap())) { ok ->
            windows = OverlayParser.parseList(ok.payload)
            loaded = true
        }
    }

    // Сценарии программы выбранного окна. Окна без appId сценариев не имеют.
    LaunchedEffect(selected?.windowId) {
        scripts = emptyList()
        scriptsLoaded = false
        val appId = selected?.appId ?: return@LaunchedEffect
        pc.send("scripts.list", buildJsonObject { put("appId", appId) }) { ok ->
            scripts = ScriptParser.parseList(ok.payload)
            scriptsLoaded = true
        }
    }

    LaunchedEffect(Unit) { reload() }

    // Постоянный канал (версия 1.15): windows.changed приходит при изменении списка окон.
    LaunchedEffect(Unit) {
        PcEvents.events.collect { event ->
            if (event is PcEvent.WindowsChanged) {
                val fresh = OverlayParser.parseList(event.payload)
                if (!OverlayParser.sameWindows(windows, fresh)) {
                    windows = fresh
                    loaded = true
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        pc.status.value?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (pc.busy.value && !loaded) {
            CircularProgressIndicator()
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (loaded && windows.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Hint(stringResource(R.string.overlay_windows_empty))
                }
            }
            items(windows, key = { "w:" + it.windowId }) { window ->
                IconTile(
                    name = OverlayParser.label(window),
                    bitmap = window.appId?.let { IconCache.entries[it]?.second },
                    iconKey = (window.appId ?: window.process),
                    onClick = { selected = window },
                    onNeedIcon = { pc.loadIcon(window.appId) },
                )
            }
        }
    }

    selected?.let { window ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(OverlayParser.label(window)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            pc.send("window.close", OverlayParser.restoreRequest(window)) {
                                pc.status.value = context.getString(R.string.status_window_closed, OverlayParser.label(window))
                                selected = null
                                reload()
                            }
                        },
                        enabled = !pc.busy.value,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.button_close_window))
                    }
                    OutlinedButton(
                        onClick = { pendingStop = window },
                        enabled = !pc.busy.value,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.button_stop_program))
                    }
                    if (window.appId != null && scriptsLoaded) {
                        if (scripts.isNotEmpty()) {
                            Text(stringResource(R.string.overlay_scripts_title), style = MaterialTheme.typography.titleSmall)
                        }
                        scripts.forEach { script ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(script.name, modifier = Modifier.weight(1f))
                                Button(
                                    onClick = {
                                        pc.send("script.run", buildJsonObject { put("scriptId", script.scriptId); put("windowId", window.windowId) }) { ok ->
                                            pc.status.value = context.getString(R.string.status_script_started, script.name)
                                            selected = null
                                        }
                                    },
                                    enabled = !pc.busy.value,
                                ) {
                                    Text(stringResource(R.string.button_launch))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selected = null }) { Text(stringResource(R.string.button_cancel)) }
            },
        )
    }
    pendingStop?.let { window ->
        AlertDialog(
            onDismissRequest = { pendingStop = null },
            title = { Text(stringResource(R.string.stop_confirm_title)) },
            text = { Text(stringResource(R.string.stop_confirm_text, OverlayParser.label(window))) },
            confirmButton = {
                Button(
                    onClick = {
                        pc.send("window.stop", OverlayParser.restoreRequest(window)) {
                            pc.status.value = context.getString(R.string.status_program_stopped, OverlayParser.label(window))
                            selected = null
                            pendingStop = null
                            reload()
                        }
                    },
                    enabled = !pc.busy.value,
                ) {
                    Text(stringResource(R.string.button_stop_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingStop = null }) { Text(stringResource(R.string.button_cancel)) }
            },
        )
    }
}
/**
 * Раздел «В трее»: фоновые программы без открытого окна. Кнопка «Запустить» — app.launch по appId.
 * Открытое окно программы появится в разделе «Окна».
 */
@Composable
fun TrayScreen(saved: PairingStore.Saved, client: PultClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val addresses = PcAddresses(saved.host, saved.tailscaleHost, saved.port)
    val pc = OverlayCommands(scope, saved, client, addresses, context.cacheDir)

    var tray by remember { mutableStateOf<List<TrayProgram>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    fun reload() {
        pc.send("tray.list", JsonObject(emptyMap())) { ok ->
            tray = OverlayParser.parseTray(ok.payload)
            loaded = true
        }
    }

    fun launch(program: TrayProgram) {
        val params = OverlayParser.launchRequest(program)
        if (params == null) {
            pc.status.value = context.getString(R.string.err_no_app_for_tray, OverlayParser.label(program))
            return
        }
        pc.send("app.launch", params) {
            pc.status.value = context.getString(R.string.status_app_started, OverlayParser.label(program))
            reload()
        }
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        pc.status.value?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (pc.busy.value && !loaded) {
            CircularProgressIndicator()
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 160.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (loaded && tray.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Hint(stringResource(R.string.overlay_tray_empty))
                }
            }
            items(tray, key = { "t:" + it.process }) { program ->
                IconTile(
                    name = OverlayParser.label(program),
                    bitmap = program.appId?.let { IconCache.entries[it]?.second },
                    iconKey = (program.appId ?: program.process),
                    onNeedIcon = { pc.loadIcon(program.appId) },
                    action = {
                        Button(
                            onClick = { launch(program) },
                            enabled = !pc.busy.value,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.button_launch))
                        }
                    },
                )
            }
        }
    }
}

/** Общие команды раздела «Окна» и «В трее»: отправка, статус и загрузка иконок. */
class OverlayCommands(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val saved: PairingStore.Saved,
    private val client: PultClient,
    private val addresses: PcAddresses,
    private val cacheDir: java.io.File,
) {
    val busy = mutableStateOf(false)
    val status = mutableStateOf<String?>(null)

    /** Команда на ПК. onOk вызывается в главном потоке. */
    fun send(type: String, params: JsonObject, onOk: (CommandResult.Ok) -> Unit) {
        busy.value = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                client.command(addresses, saved.fingerprint, saved.token, type, params)
            }
            when (result) {
                is CommandResult.Ok -> onOk(result)
                is CommandResult.Failed -> status.value = result.message.ifBlank { result.code ?: "Ошибка" }
            }
            busy.value = false
        }
    }

    /** Иконка по appId из общего кэша. Окна без appId показываются буквой. */
    fun loadIcon(appId: String?) {
        if (appId == null) return
        IconCache.load(scope, cacheDir, appId, "") {
            client.command(addresses, saved.fingerprint, saved.token, "apps.icon",
                buildJsonObject { put("appId", appId) })
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
