package app.margin.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.margin.BuildConfig
import app.margin.MainViewModel
import app.margin.MarginApp
import app.margin.tts.TtsEngine
import app.margin.tts.installedEngines

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onDiagnostics: () -> Unit) {
    val ctx = LocalContext.current
    val app = MarginApp.instance
    val s = app.settings
    val vault by vm.vault.collectAsState()
    val font by s.font.collectAsState()
    val size by s.fontSize.collectAsState()
    val enginePkg by s.ttsEngine.collectAsState()
    val voice by s.ttsVoice.collectAsState()
    val rate by s.ttsRate.collectAsState()
    val engines by produceState(emptyList<app.margin.tts.EngineEntry>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { installedEngines(ctx) }
    }

    // A short-lived engine instance, only to list voices.
    var probe by remember { mutableStateOf<TtsEngine?>(null) }
    val voices by produceState(emptyList<Pair<String, String>>(), enginePkg) {
        probe?.shutdown()
        val e = TtsEngine(ctx, enginePkg)
        probe = e
        value = if (e.init()) e.voices().map { it.name to "${it.locale.displayName}  ·  ${it.name}${if (it.isNetworkConnectionRequired) "  (network)" else ""}" } else emptyList()
    }
    DisposableEffect(Unit) { onDispose { probe?.shutdown() } }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Settings") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Section("Vault")
            Text(vault?.root?.absolutePath ?: "", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { vm.closeVault(); onBack() }) { Text("Change vault") }

            Section("Editor")
            Row {
                listOf("serif" to "Serif", "sans" to "Sans", "mono" to "Mono").forEach { (k, l) ->
                    FilterChip(selected = font == k, onClick = { s.setFont(k) }, label = { Text(l) }, modifier = Modifier.padding(end = 8.dp))
                }
            }
            Text("Text size ${size.toInt()}", style = MaterialTheme.typography.bodyMedium)
            Slider(value = size, onValueChange = { s.setFontSize(it) }, valueRange = 12f..30f, steps = 17)

            Section("Read aloud")
            Picker(
                label = "Engine",
                value = engines.firstOrNull { it.pkg == enginePkg }?.label ?: "System default",
                options = listOf<Pair<String?, String>>(null to "System default") + engines.map { it.pkg to it.label },
                onPick = { s.setTtsEngine(it); app.readAloud.onVoiceSettingsChanged() },
            )
            Picker(
                label = "Voice",
                value = voices.firstOrNull { it.first == voice }?.second ?: "Engine default",
                options = listOf<Pair<String?, String>>(null to "Engine default") + voices,
                onPick = { s.setTtsVoice(it); app.readAloud.onVoiceSettingsChanged() },
            )
            Text("Speed %.2fx".format(rate), style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = rate, onValueChange = { s.setTtsRate((it * 20).toInt() / 20f) },
                onValueChangeFinished = { app.readAloud.onVoiceSettingsChanged() },
                valueRange = 0.5f..2.5f,
            )

            Section("About")
            Text(
                "Margin ${BuildConfig.VERSION_NAME}",
                Modifier.fillMaxWidth().combinedClickable(onClick = {}, onLongClick = onDiagnostics).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(20.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
}

@Composable
internal fun Picker(label: String, value: String, options: List<Pair<String?, String>>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.fillMaxWidth().combinedClickableCompat { open = true }.padding(vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (k, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { open = false; onPick(k) }) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)
