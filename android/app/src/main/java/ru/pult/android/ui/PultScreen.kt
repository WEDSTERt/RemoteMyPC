package ru.pult.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip

import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.pult.android.R
import ru.pult.android.net.PcAddresses
import ru.pult.android.net.PcResult
import ru.pult.android.net.PultClient
import ru.pult.android.net.EventChannel
import ru.pult.android.net.PcEvents
import ru.pult.android.pairing.PairingQr
import ru.pult.android.security.PairingStore

/**
 * Экран этапа 2: первое сопряжение по QR (pair → токен),
 * затем подключение по сохранённому токену (auth) без повторного QR.
 */
@Composable
fun PultScreen(deviceId: String, deviceName: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PairingStore(context) }

    var saved by remember { mutableStateOf(store.load()) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val client = remember { PultClient(deviceId = deviceId, deviceName = deviceName) }

    fun runAuth(data: PairingStore.Saved) {
        busy = true
        status = context.getString(R.string.status_checking)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                client.auth(
                    addresses = PcAddresses(data.host, data.tailscaleHost, data.port),
                    fingerprint = data.fingerprint,
                    token = data.token,
                )
            }
            status = when (result) {
                is PcResult.Ok -> {
                    result.addresses?.let { a ->
                        store.updateAddresses(a.host, a.tailscaleHost, a.port)
                        saved = store.load()
                    }
                    context.getString(R.string.status_ok, result.serverName, result.protocolVersion)
                }
                is PcResult.Failed -> failureText(context, result.code, result.message)
                is PcResult.Token -> null
            }
            busy = false
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { scan ->
        val contents = scan.contents
        if (contents == null) {
            status = context.getString(R.string.status_scan_cancelled)
            return@rememberLauncherForActivityResult
        }
        val qr = try {
            PairingQr.parse(contents)
        } catch (e: IllegalArgumentException) {
            status = context.getString(R.string.status_failed, e.message ?: "")
            return@rememberLauncherForActivityResult
        }
        busy = true
        status = context.getString(R.string.status_pairing)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                client.pair(
                    addresses = PcAddresses(qr.host, qr.tailscaleHost, qr.port),
                    fingerprint = qr.fingerprint,
                    pairingCode = qr.pairingCode,
                )
            }
            when (result) {
                is PcResult.Token -> {
                    val addr = result.addresses
                    store.save(
                        PairingStore.Saved(
                            token = result.token,
                            fingerprint = qr.fingerprint,
                            host = addr?.host ?: qr.host,
                            tailscaleHost = addr?.tailscaleHost ?: qr.tailscaleHost,
                            port = addr?.port ?: qr.port,
                            serverName = result.serverName,
                        ),
                    )
                    saved = store.load()
                    status = context.getString(R.string.status_paired, result.serverName)
                }
                is PcResult.Failed -> status = failureText(context, result.code, result.message)
                is PcResult.Ok -> status = null
            }
            busy = false
        }
    }

    val current = saved
    if (current != null) {
        DisposableEffect(current.token, current.host) {
            val channel = EventChannel(
                deviceId = deviceId,
                token = current.token,
                fingerprint = current.fingerprint,
                clientFor = client::clientFor,
                onEvent = PcEvents::publish,
            )
            val address = current.host ?: current.tailscaleHost
            if (address != null) channel.start(address, current.port)
            onDispose { channel.stop() }
        }
        MainShell(
            saved = current,
            client = client,
            onForget = {
                store.clear()
                saved = null
                status = context.getString(R.string.status_forgotten)
            },
        )
        return
    }

    PairingIntro(
        status = status,
        busy = busy,
        onScan = {
            val options = ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(context.getString(R.string.scan_prompt))
                .setBeepEnabled(false)
                .setOrientationLocked(true)
            scanLauncher.launch(options)
        },
    )
}

/** Экран до сопряжения: три шага, статус и крупная кнопка сканирования. */
@Composable
private fun PairingIntro(status: String?, busy: Boolean, onScan: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.intro_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.intro_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                StepRow(1, stringResource(R.string.intro_step_1))
                StepRow(2, stringResource(R.string.intro_step_2))
                StepRow(3, stringResource(R.string.intro_step_3))
            }
        }

        Button(
            onClick = onScan,
            enabled = !busy,
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.button_scan), style = MaterialTheme.typography.titleMedium)
        }

        status?.let { message ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** Один шаг сопряжения: номер в круге и текст. */
@Composable
private fun StepRow(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}
/** Текст ошибки для пользователя по коду протокола (раздел 3). */
private fun failureText(context: android.content.Context, code: String?, message: String): String =
    when (code) {
        "PAIRING_DISABLED" -> context.getString(R.string.err_pairing_disabled)
        "PAIRING_CODE_INVALID" -> context.getString(R.string.err_pairing_code)
        "UNAUTHORIZED" -> context.getString(R.string.err_unauthorized)
        "AUTH_LOCKED" -> context.getString(R.string.err_locked)
        "DEVICE_REVOKED" -> context.getString(R.string.err_revoked)
        "PROTOCOL_MISMATCH" -> context.getString(R.string.err_protocol)
        else -> context.getString(R.string.status_failed, message)
    }
