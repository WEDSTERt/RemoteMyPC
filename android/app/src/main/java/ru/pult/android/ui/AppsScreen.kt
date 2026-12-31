package ru.pult.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.pult.android.R
import ru.pult.android.apps.AppsCache
import ru.pult.android.apps.AppsList
import ru.pult.android.apps.IconCache
import ru.pult.android.apps.AppsParser
import ru.pult.android.apps.PcApp
import ru.pult.android.net.CommandResult
import ru.pult.android.net.PcAddresses
import ru.pult.android.net.PultClient
import ru.pult.android.net.PcEvent
import ru.pult.android.net.PcEvents
import ru.pult.android.security.PairingStore

/**
 * Список программ ПК. Логика (команды, кэш иконок по iconHash) сохранена;
 * изменено оформление: верхняя панель с поиском, карточки с иконкой, состояния загрузки и пустого списка.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(saved: PairingStore.Saved, client: PultClient, onForget: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var list by remember { mutableStateOf<AppsList?>(AppsCache.get(context.cacheDir, saved.fingerprint)) }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }

    val addresses = PcAddresses(saved.host, saved.tailscaleHost, saved.port)

    fun run(type: String, params: JsonObject, onOk: (CommandResult.Ok) -> Unit) {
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
        run("apps.list", AppsParser.listRequest(includeHidden = false)) { ok ->
            list = AppsParser.parseList(ok.payload)
            AppsCache.put(context.cacheDir, saved.fingerprint, ok.payload)
            status = null
        }
    }

    fun loadIcon(app: PcApp) {
        IconCache.load(scope, context.cacheDir, app.appId, app.iconHash) {
            client.command(addresses, saved.fingerprint, saved.token, "apps.icon",
                buildJsonObject { put("appId", app.appId) })
        }
    }
    LaunchedEffect(Unit) { reload() }

    // Постоянный канал (версия 1.15): apps.updated — список программ изменился, перечитываем.
    LaunchedEffect(Unit) {
        PcEvents.events.collect { event ->
            if (event is PcEvent.AppsUpdated) reload()
        }
    }

    val apps = list?.apps.orEmpty()
    val shown = AppsParser.search(apps, query)

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                if (searching) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.label_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = stringResource(R.string.label_paired_pc, saved.serverName),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            actions = {
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.label_search))
                }
                IconButton(onClick = { reload() }, enabled = !busy) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.button_refresh))
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        )

        status?.let { message ->
            StatusBanner(message) { status = null }
        }

        when {
            busy && list == null -> LoadingState()
            list != null && apps.isEmpty() -> EmptyState(
                title = stringResource(R.string.empty_title),
                hint = stringResource(R.string.empty_hint),
            )
            shown.isEmpty() && query.isNotBlank() -> EmptyState(
                title = stringResource(R.string.empty_search_title),
                hint = stringResource(R.string.empty_search_hint, query),
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.appId }) { app ->
                    IconTile(
                        name = ru.pult.android.apps.AppsParser.displayName(app),
                        bitmap = IconCache.entries[app.appId]?.second,
                        iconKey = app.appId + app.iconHash,
                        onNeedIcon = { loadIcon(app) },
                        action = {
                            Button(
                                onClick = {
                                    run("app.launch", buildJsonObject { put("appId", app.appId) }) {
                                        status = context.getString(R.string.status_app_started, app.name)
                                    }
                                },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.button_launch))
                            }
                        },
                    )                }
            }
        }
    }
}

/** Полоска статуса вместо всплывающего текста: видна до закрытия пользователем. */
@Composable
private fun StatusBanner(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

@Composable
private fun LoadingState() {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.status_checking), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyState(title: String, hint: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Outlined.Apps,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Плитка программы или окна: иконка в круге и название. Без кнопок. Нажатие — onClick.
 * Общая для раздела «Программы» и «Оверлей», чтобы вид был одинаковым.
 */
@Composable
fun IconTile(
    name: String,
    bitmap: Bitmap?,
    onClick: (() -> Unit)? = null,
    onNeedIcon: () -> Unit = {},
    iconKey: String = name,
    action: (@Composable () -> Unit)? = null,
) {
    LaunchedEffect(iconKey) { onNeedIcon() }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(
            modifier = Modifier
                .clickable(enabled = onClick != null) { onClick?.invoke() }
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = name,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.size(48.dp),
                    )
                } else {
                    Text(
                        text = name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            if (action != null) {
                Spacer(Modifier.height(10.dp))
                action()
            }
        }
    }
}
