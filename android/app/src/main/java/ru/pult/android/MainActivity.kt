package ru.pult.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import ru.pult.android.ui.PultScreen
import ru.pult.android.ui.theme.PultTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PultTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    PultScreen(deviceId = deviceId(this), deviceName = android.os.Build.MODEL)
                }
            }
        }
    }
}

/** Стабильный идентификатор устройства для этапа 1 (сохраняется в SharedPreferences). */
private fun deviceId(activity: ComponentActivity): String {
    val prefs = activity.getSharedPreferences("pult", android.content.Context.MODE_PRIVATE)
    return prefs.getString("deviceId", null) ?: java.util.UUID.randomUUID().toString().also {
        prefs.edit().putString("deviceId", it).apply()
    }
}
