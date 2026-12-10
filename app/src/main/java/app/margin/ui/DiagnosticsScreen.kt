package app.margin.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.AudioFormat
import android.media.MediaPlayer
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.margin.BuildConfig
import app.margin.MarginApp
import app.margin.tts.TtsEngine
import app.margin.tts.installedEngines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import margin.core.speech.WavInfo
import java.io.File

/** Hidden screen (long-press the version in Settings). Probes the current TTS engine. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf("Tap \"Run test\". It synthesizes two short sentences with the selected engine and voice.") }
    var running by remember { mutableStateOf(false) }
    var lastWav by remember { mutableStateOf<File?>(null) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Speech diagnostics") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
            Row {
                Button(enabled = !running, onClick = {
                    running = true
                    scope.launch {
                        val (text, wav) = runDiagnostics(ctx) { report = it }
                        report = text; lastWav = wav; running = false
                    }
                }) { Text(if (running) "Running…" else "Run test") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Margin diagnostics", report))
                }) { Text("Copy") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(enabled = lastWav != null, onClick = {
                    lastWav?.let { f -> MediaPlayer().apply { setDataSource(f.absolutePath); setOnCompletionListener { it.release() }; prepare(); start() } }
                }) { Text("Play") }
            }
            Spacer(Modifier.height(16.dp))
            SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                Text(report, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private const val SENTENCE_1 = "The quick brown fox jumps over the lazy dog."
private const val SENTENCE_2 = "Pack my box with five dozen liquor jugs, then wait a moment before reading on."

private suspend fun runDiagnostics(ctx: Context, progress: (String) -> Unit): Pair<String, File?> {
    val s = MarginApp.instance.settings
    val sb = StringBuilder()
    fun line(t: String = "") { sb.appendLine(t); progress(sb.toString()) }

    line("Margin ${BuildConfig.VERSION_NAME}  Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})  ${Build.MANUFACTURER} ${Build.MODEL}")
    line("Installed engines: " + installedEngines(ctx).joinToString { "${it.label} [${it.pkg}]" })
    val eng = TtsEngine(ctx, s.ttsEngine.value)
    if (!eng.init()) { line("Engine failed to initialise (${eng.initMs} ms)."); eng.shutdown(); return sb.toString() to null }
    line("Engine: ${s.ttsEngine.value ?: "system default"} -> default is ${eng.defaultEnginePackage}; init ${eng.initMs} ms")
    eng.setVoice(s.ttsVoice.value)
    eng.setRate(1.0f)
    val v = eng.currentVoice()
    line("Voice: ${v?.name} ${v?.locale?.toLanguageTag()} quality=${v?.quality} latency=${v?.latency} network=${v?.isNetworkConnectionRequired}")
    line("Voices available: ${eng.voices().size}; max input length ${eng.maxInputLength}")
    line()

    var exact = false
    var lastFile: File? = null
    for ((label, text) in listOf("cold" to SENTENCE_1, "warm" to SENTENCE_2)) {
        val f = File(ctx.cacheDir, "diag-$label.wav")
        val r = eng.synthesize(text, f)
        line("synthesizeToFile ($label): ${if (r.ok) "ok" else "FAILED error=${r.error}"}")
        line("  onBeginSynthesis: rate=${r.sampleRate} format=${fmt(r.audioFormat)} channels=${r.channels}")
        line("  onRangeStart callbacks: ${r.ranges.size}" + if (r.ranges.isNotEmpty()) "  first: " + r.ranges.take(4).joinToString { "[${it.start},${it.end})@${it.frame}" } else "")
        if (r.ranges.isNotEmpty()) exact = true
        val info = withContext(Dispatchers.IO) { WavInfo.read(f) }
        if (info != null) {
            val (lead, trail) = withContext(Dispatchers.IO) { WavInfo.silence(f, info) }
            val rtf = r.elapsedMs.toDouble() / info.durationMs.coerceAtLeast(1)
            line("  WAV: ${info.sampleRate} Hz, ${info.channels} ch, ${info.bitsPerSample}-bit, ${info.durationMs} ms audio (lead ${lead} ms, trail ${trail} ms silence)")
            line("  Synthesis ${r.elapsedMs} ms for ${info.durationMs} ms audio = %.2fx real time (below 1.0 is faster than playback)".format(rtf))
            line("  First audio chunk after ${r.firstAudioMs ?: -1} ms")
            lastFile = f
        } else if (r.ok) line("  WAV unreadable (${f.length()} bytes)")
        line()
    }

    val sp = eng.speakForDiagnostics(SENTENCE_1)
    line("speak(): ${if (sp.ok) "ok" else "error=${sp.error}"}; onRangeStart callbacks: ${sp.ranges.size}")
    if (sp.ranges.isNotEmpty() && !exact) line("  Note: ranges fire with speak() but not synthesizeToFile().")
    line()
    line("Word timing mode: " + if (exact) "EXACT (engine reports word positions)" else "ESTIMATED (spread across the audio by word length)")
    eng.shutdown()
    return sb.toString() to lastFile
}

private fun fmt(f: Int?) = when (f) {
    AudioFormat.ENCODING_PCM_16BIT -> "PCM16"
    AudioFormat.ENCODING_PCM_8BIT -> "PCM8"
    AudioFormat.ENCODING_PCM_FLOAT -> "FLOAT"
    null -> "none"
    else -> f.toString()
}
