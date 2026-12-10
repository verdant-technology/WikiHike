package app.margin

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App settings in SharedPreferences, exposed as StateFlows. Nothing here lives in the vault. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("margin", Context.MODE_PRIVATE)

    private fun str(key: String, def: String?) = MutableStateFlow(prefs.getString(key, def))
    private fun float(key: String, def: Float) = MutableStateFlow(prefs.getFloat(key, def))

    private val _vaultPath = str("vaultPath", null)
    val vaultPath: StateFlow<String?> = _vaultPath
    fun setVaultPath(v: String?) { prefs.edit().putString("vaultPath", v).apply(); _vaultPath.value = v }

    private val _lastNote = str("lastNote", null)
    val lastNote: StateFlow<String?> = _lastNote
    fun setLastNote(v: String?) { prefs.edit().putString("lastNote", v).apply(); _lastNote.value = v }

    /** "mono", "serif" or "sans". */
    private val _font = str("font", "serif")
    val font: StateFlow<String?> = _font
    fun setFont(v: String) { prefs.edit().putString("font", v).apply(); _font.value = v }

    private val _fontSize = float("fontSize", 18f)
    val fontSize: StateFlow<Float> = _fontSize
    fun setFontSize(v: Float) { prefs.edit().putFloat("fontSize", v).apply(); _fontSize.value = v }

    // Read-aloud
    private val _ttsEngine = str("ttsEngine", null)
    val ttsEngine: StateFlow<String?> = _ttsEngine
    fun setTtsEngine(v: String?) { prefs.edit().putString("ttsEngine", v).putString("ttsVoice", null).apply(); _ttsEngine.value = v; _ttsVoice.value = null }

    private val _ttsVoice = str("ttsVoice", null)
    val ttsVoice: StateFlow<String?> = _ttsVoice
    fun setTtsVoice(v: String?) { prefs.edit().putString("ttsVoice", v).apply(); _ttsVoice.value = v }

    private val _ttsRate = float("ttsRate", 1.0f)
    val ttsRate: StateFlow<Float> = _ttsRate
    fun setTtsRate(v: Float) { prefs.edit().putFloat("ttsRate", v).apply(); _ttsRate.value = v }

    /** Per-note resume position (source offset), keyed by vault-relative path. */
    fun resumeOffset(key: String): Int = prefs.getInt("resume:$key", -1)
    fun setResumeOffset(key: String, offset: Int) { prefs.edit().putInt("resume:$key", offset).apply() }
}
