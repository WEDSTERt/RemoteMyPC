package ru.pult.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import ru.pult.android.combos.ComboInfo
import ru.pult.android.combos.ComboParser
import ru.pult.android.combos.ComboProgressInfo
import ru.pult.android.net.CommandResult
import ru.pult.android.net.PcAddresses
import ru.pult.android.net.PcEvent
import ru.pult.android.net.PcEvents
import ru.pult.android.net.PultClient
import ru.pult.android.security.PairingStore

/**
 * Вкладка «Комбинации» (версия 1.17): список комбинаций, созданных на ПК, запуск и остановка.
 * Ход выполнения приходит событиями combo.progress.
 */
@Composable
fun CombosScreen(saved: PairingStore.Saved, client: PultClient) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val addresses = PcAddresses(saved.host, saved.tailscaleHost, saved.port)

    var combos by remember { mutableStateOf<List<ComboInfo>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<ComboProgressInfo?>(null) }

    fun send(type: String, params: JsonObject, onOk: (CommandResult.Ok) -> Unit) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                client.command(addresses, saved.fingerprint, saved.token, type, params)
            }
            when (result) {
                is CommandResult.Ok -> onOk(result)
                is CommandResult.Failed -> status = result.message.ifBlank { result.code ?: "Ошибка" }
            }
            busy = false
        }
    }

    fun reload() {
        send("combos.list", JsonObject(emptyMap())) { ok ->
            combos = ComboParser.parseList(ok.payload)
            loaded = true
        }
    }

    LaunchedEffect(Unit) { reload() }

    // Ход выполнения комбинации с ПК.
    LaunchedEffect(Unit) {
        PcEvents.events.collect { event ->
            if (event is PcEvent.ComboProgress) {
                val p = ComboParser.parseProgress(event.payload)
                progress = p
                if (ComboParser.isTerminal(p.status)) {
                    running = null
                    status = context.getString(
                        if (p.status == "finished") R.string.combo_done else R.string.combo_stopped,
                    )
                } else {
                    running = p.comboId
                }
            }
        }
    }

    fun stepLabel(type: String): String = when (type) {
        "launch" -> context.getString(R.string.step_launch)
        "tray" -> context.getString(R.string.step_tray)
        "script" -> context.getString(R.string.step_script)
        "delay" -> context.getString(R.string.step_delay)
        else -> type
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        progress?.takeIf { running != null && !ComboParser.isTerminal(it.status) }?.let { p ->
            Text(
                stringResource(R.string.combo_progress, p.stepIndex + 1, p.stepsTotal, stepLabel(p.stepType)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (loaded && combos.isEmpty()) {
            Text(stringResource(R.string.combos_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
            items(combos, key = { it.comboId }) { combo ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(combo.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.combo_steps, combo.stepsCount),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    send("combo.run", buildJsonObject { put("comboId", combo.comboId) }) {
                                        status = context.getString(R.string.combo_started, combo.name)
                                        running = combo.comboId
                                        progress = null
                                    }
                                },
                                enabled = !busy && running == null,
                            ) {
                                Text(stringResource(R.string.button_launch))
                            }
                            if (running == combo.comboId) {
                                OutlinedButton(
                                    onClick = {
                                        send("combo.stop", JsonObject(emptyMap())) {
                                            status = context.getString(R.string.combo_stopping)
                                        }
                                    },
                                    enabled = !busy,
                                ) {
                                    Text(stringResource(R.string.button_combo_stop))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}