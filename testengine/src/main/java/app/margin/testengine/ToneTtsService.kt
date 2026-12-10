package app.margin.testengine

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Renders one short tone per word, fast enough for a software-emulated device.
 * Voice "tone-exact" reports word positions with rangeStart; "tone-estimated" does not.
 */
class ToneTtsService : TextToSpeechService() {
    private val rate = 22050
    @Volatile private var stopped = false
    private var voice = EXACT

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?) =
        if (lang == "eng" || lang == "en") TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED
    override fun onGetLanguage() = arrayOf("eng", "USA", "")
    override fun onLoadLanguage(lang: String?, country: String?, variant: String?) = onIsLanguageAvailable(lang, country, variant)
    override fun onStop() { stopped = true }

    override fun onGetVoices(): List<Voice> = listOf(EXACT, ESTIMATED).map {
        Voice(it, Locale.US, Voice.QUALITY_NORMAL, Voice.LATENCY_VERY_LOW, false, emptySet())
    }
    override fun onIsValidVoiceName(voiceName: String?) = if (voiceName == EXACT || voiceName == ESTIMATED) TextToSpeech.SUCCESS else TextToSpeech.ERROR
    override fun onLoadVoice(voiceName: String?) = onIsValidVoiceName(voiceName)
    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?) = EXACT

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        val name = request.voiceName?.takeIf { it.isNotEmpty() } ?: voice
        val ranges = name == EXACT
        val text = request.charSequenceText?.toString() ?: request.text ?: ""
        val speed = (request.speechRate / 100.0).coerceAtLeast(0.1)
        callback.start(rate, AudioFormat.ENCODING_PCM_16BIT, 1)
        var frame = 0
        frame += silence(callback, 120) // leading silence
        for (m in Regex("""\S+""").findAll(text)) {
            if (stopped) { callback.error(); return }
            if (ranges) callback.rangeStart(m.range.first, m.range.last + 1, frame)
            val ms = ((70 * m.value.length + 60) / speed).toInt()
            frame += tone(callback, ms, 330.0 + 40 * (m.value.length % 5))
            val pause = if (m.value.last() in ".,;:!?") 180 else 50
            frame += silence(callback, (pause / speed).toInt())
        }
        frame += silence(callback, 150) // trailing silence
        callback.done()
    }

    private fun tone(cb: SynthesisCallback, ms: Int, hz: Double): Int {
        val n = rate * ms / 1000
        val buf = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (sin(2 * PI * hz * i / rate) * 9000).toInt()
            buf[2 * i] = v.toByte(); buf[2 * i + 1] = (v shr 8).toByte()
        }
        write(cb, buf)
        return n
    }

    private fun silence(cb: SynthesisCallback, ms: Int): Int {
        val n = rate * ms / 1000
        write(cb, ByteArray(n * 2))
        return n
    }

    private fun write(cb: SynthesisCallback, buf: ByteArray) {
        val max = cb.maxBufferSize
        var off = 0
        while (off < buf.size) { val len = minOf(max, buf.size - off); cb.audioAvailable(buf, off, len); off += len }
    }

    companion object {
        const val EXACT = "tone-exact"
        const val ESTIMATED = "tone-estimated"
    }
}
