package app.margin.tts

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech

data class EngineEntry(val pkg: String, val label: String)

/** Installed TTS engines, found without starting one. */
fun installedEngines(context: Context): List<EngineEntry> {
    val pm = context.packageManager
    return pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
        .map { EngineEntry(it.serviceInfo.packageName, it.loadLabel(pm).toString()) }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}
