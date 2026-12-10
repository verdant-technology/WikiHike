package app.margin.tts

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import margin.core.speech.WordTiming
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** Suspend-friendly wrapper over android.speech.tts.TextToSpeech for one engine. */
class TtsEngine(private val context: Context, val enginePackage: String?) {

    class Result(
        val ok: Boolean,
        val error: Int?,
        val ranges: List<WordTiming.Companion.Range>,
        val sampleRate: Int?,
        val audioFormat: Int?,
        val channels: Int?,
        val elapsedMs: Long,
        val firstAudioMs: Long?,
    )

    private class Pending(val started: Long) {
        val ranges = CopyOnWriteArrayList<WordTiming.Companion.Range>()
        @Volatile var sampleRate: Int? = null
        @Volatile var audioFormat: Int? = null
        @Volatile var channels: Int? = null
        @Volatile var firstAudio: Long? = null
        val done = CompletableDeferred<Int>() // OK = success, else error code
    }

    private var tts: TextToSpeech? = null
    private val pending = ConcurrentHashMap<String, Pending>()
    private val ids = AtomicLong()
    var initMs: Long = 0
        private set

    /** Returns false if the engine failed to start. */
    suspend fun init(): Boolean {
        val ready = CompletableDeferred<Int>()
        val t0 = SystemClock.elapsedRealtime()
        val t = TextToSpeech(context, { status -> ready.complete(status) }, enginePackage)
        tts = t
        val status = withTimeoutOrNull(30_000) { ready.await() } ?: TextToSpeech.ERROR
        initMs = SystemClock.elapsedRealtime() - t0
        if (status != TextToSpeech.SUCCESS) return false
        t.setOnUtteranceProgressListener(listener)
        return true
    }

    val defaultEnginePackage: String? get() = runCatching { tts?.defaultEngine }.getOrNull()
    val engines: List<TextToSpeech.EngineInfo> get() = tts?.engines.orEmpty()
    val maxInputLength: Int get() = TextToSpeech.getMaxSpeechInputLength()

    // Everything below that talks to the engine is a blocking binder call: keep it off the main thread.

    suspend fun voices(): List<Voice> = withContext(Dispatchers.IO) {
        runCatching { tts?.voices?.toList() }.getOrNull().orEmpty()
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.toLanguageTag() }, { it.name }))
    }

    suspend fun currentVoice(): Voice? = withContext(Dispatchers.IO) { runCatching { tts?.voice }.getOrNull() }

    suspend fun setVoice(name: String?) {
        val t = tts ?: return
        if (name == null) return
        val v = voices().firstOrNull { it.name == name } ?: return
        withContext(Dispatchers.IO) { t.voice = v }
    }

    suspend fun setRate(rate: Float) { val t = tts ?: return; withContext(Dispatchers.IO) { t.setSpeechRate(rate) } }

    /** Renders [text] into [file] (WAV). Engines run requests one at a time. */
    suspend fun synthesize(text: String, file: File, timeoutMs: Long = 120_000): Result {
        val t = tts ?: return Result(false, TextToSpeech.ERROR, emptyList(), null, null, null, 0, null)
        val id = "m${ids.incrementAndGet()}"
        val p = Pending(SystemClock.elapsedRealtime())
        pending[id] = p
        file.parentFile?.mkdirs()
        val rc = withContext(Dispatchers.IO) { t.synthesizeToFile(text, Bundle(), file, id) }
        if (rc != TextToSpeech.SUCCESS) { pending.remove(id); return Result(false, rc, emptyList(), null, null, null, 0, null) }
        val code = withTimeoutOrNull(timeoutMs) { p.done.await() } ?: TIMEOUT
        pending.remove(id)
        val elapsed = SystemClock.elapsedRealtime() - p.started
        val err = code.takeIf { it != OK }
        return Result(err == null, err, p.ranges.toList(), p.sampleRate, p.audioFormat, p.channels, elapsed, p.firstAudio?.minus(p.started))
    }

    /** Speaks directly (diagnostics only), to see whether range callbacks fire in this mode. */
    suspend fun speakForDiagnostics(text: String): Result {
        val t = tts ?: return Result(false, TextToSpeech.ERROR, emptyList(), null, null, null, 0, null)
        val id = "d${ids.incrementAndGet()}"
        val p = Pending(SystemClock.elapsedRealtime())
        pending[id] = p
        withContext(Dispatchers.IO) { t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) }
        val code = withTimeoutOrNull(120_000) { p.done.await() } ?: TIMEOUT
        pending.remove(id)
        val err = code.takeIf { it != OK }
        return Result(err == null, err, p.ranges.toList(), p.sampleRate, p.audioFormat, p.channels,
            SystemClock.elapsedRealtime() - p.started, p.firstAudio?.minus(p.started))
    }

    fun stopSpeaking() { tts?.stop() }

    fun shutdown() {
        pending.values.forEach { it.done.complete(-101) }
        pending.clear()
        val t = tts ?: return
        tts = null
        Thread { runCatching { t.shutdown() } }.start()
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) {}
        override fun onDone(utteranceId: String) { pending[utteranceId]?.done?.complete(OK) }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) { pending[utteranceId]?.done?.complete(TextToSpeech.ERROR) }
        override fun onError(utteranceId: String, errorCode: Int) { pending[utteranceId]?.done?.complete(errorCode) }
        override fun onStop(utteranceId: String, interrupted: Boolean) { pending[utteranceId]?.done?.complete(-102) }
        override fun onBeginSynthesis(utteranceId: String, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
            pending[utteranceId]?.let { it.sampleRate = sampleRateInHz; it.audioFormat = audioFormat; it.channels = channelCount }
        }
        override fun onAudioAvailable(utteranceId: String, audio: ByteArray) {
            pending[utteranceId]?.let { if (it.firstAudio == null) it.firstAudio = SystemClock.elapsedRealtime() }
        }
        override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
            pending[utteranceId]?.ranges?.add(WordTiming.Companion.Range(start, end, frame))
        }
    }

    companion object {
        const val OK = 0
        /** No onDone/onError within the timeout. */
        const val TIMEOUT = -100
    }
}
