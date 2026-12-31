package ru.pult.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Scaffold
import ru.pult.android.R
import ru.pult.android.net.PultClient
import ru.pult.android.security.PairingStore

/** Разделы приложения после сопряжения (нижняя навигация). */
enum class Section { PROGRAMS, WINDOWS, TRAY, COMBOS }

/**
 * Каркас с нижней навигацией: «Программы», «Окна» (открытые окна), «В трее» (фоновые программы).
 */
@Composable
fun MainShell(saved: PairingStore.Saved, client: PultClient, onForget: () -> Unit) {
    var section by remember { mutableStateOf(Section.PROGRAMS) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = section == Section.PROGRAMS,
                    onClick = { section = Section.PROGRAMS },
                    icon = { Icon(Icons.Filled.Apps, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_programs)) },
                )
                NavigationBarItem(
                    selected = section == Section.WINDOWS,
                    onClick = { section = Section.WINDOWS },
                    icon = { Icon(Icons.Filled.Visibility, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_windows)) },
                )
                NavigationBarItem(
                    selected = section == Section.TRAY,
                    onClick = { section = Section.TRAY },
                    icon = { Icon(Icons.Filled.Layers, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_tray)) },
                )
                NavigationBarItem(
                    selected = section == Section.COMBOS,
                    onClick = { section = Section.COMBOS },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_combos)) },
                )
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (section) {
                Section.PROGRAMS -> AppsScreen(saved = saved, client = client, onForget = onForget)
                Section.WINDOWS -> ru.pult.android.overlay.WindowsScreen(saved = saved, client = client)
                Section.TRAY -> ru.pult.android.overlay.TrayScreen(saved = saved, client = client)
                Section.COMBOS -> CombosScreen(saved = saved, client = client)
            }
        }
    }
}