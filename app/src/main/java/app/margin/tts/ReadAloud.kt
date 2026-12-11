package app.margin.tts

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import app.margin.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import margin.core.speech.Projection
import margin.core.speech.SentenceSplitter
import margin.core.speech.SpeechProjection
import margin.core.speech.WavInfo
import margin.core.speech.WordTiming
import java.io.File
import java.security.MessageDigest

/**
 * The read-aloud pipeline: sentences -> synthesizeToFile (rendered ahead) -> ExoPlayer playlist.
 * Main-thread confined. Highlights are reported as source offsets into the note being read.
 */
class ReadAloud(private val context: Context, private val settings: Settings) {

    enum class Status { IDLE, PREPARING, PLAYING, PAUSED }

    /** Source ranges in the note identified by [key]. */
    data class Highlight(val key: String, val sentence: IntRange, val word: IntRange?)

    private val _status = MutableStateFlow(Status.IDLE)
    val status: StateFlow<Status> = _status
    private val _highlight = MutableStateFlow<Highlight?>(null)
    val highlight: StateFlow<Highlight?> = _highlight
    /** True once a sentence rendered with engine word timings, false if estimated, null unknown. */
    private val _exactTiming = MutableStateFlow<Boolean?>(null)
    val exactTiming: StateFlow<Boolean?> = _exactTiming
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _key = MutableStateFlow<String?>(null)
    /** The note being read (vault-relative path), or null. */
    val key: StateFlow<String?> = _key

    var title: String = ""

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cacheDir = File(context.cacheDir, "tts")

    private class Rendered(val file: File, val timing: WordTiming)
    private val renderCache = HashMap<String, Rendered>()

    /** One sentence in the queue. [src] holds the source offset of each character of [text]. */
    private class Item(val text: String, var src: IntArray, val pauseMs: Int) {
        var rendered: Rendered? = null
        var failed = false
        var rendering = false
        var inPlayer = false
        /** Text under this item changed; its audio no longer matches the note. */
        var stale = false
        val first get() = src.first()
        val last get() = src.last()
    }

    private var items: List<Item> = emptyList()
    private var cur = 0
    private var gen = 0
    private var wantPlaying = false

    private var engine: TtsEngine? = null
    private var engineSig: String? = null
    /** Cache identity: engine, the voice the engine actually reports, and rate. With
     *  "Engine default" the engine's own app decides the voice (ElevenReader does), so the
     *  setting alone would serve audio in a voice the user has since changed. */
    private var cacheSig: String? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    val player: ExoPlayer by lazy {
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build().also { it.addListener(playerListener) }
    }

    init {
        scope.launch { renderLoop() }
        scope.launch { tickLoop() }
        scope.launch(Dispatchers.IO) { trimCache() }
    }

    // ---- public control -----------------------------------------------------------------------

    /** Start reading [text] (the live editor buffer) from the sentence containing [fromSource]. */
    fun start(key: String, title: String, text: String, fromSource: Int) {
        resetPlayer()
        // Rebind on every start: the voice may have changed inside the engine's own app.
        engine?.shutdown()
        engine = null
        engineSig = null
        this.title = title
        _key.value = key
        items = buildItems(text)
        if (items.isEmpty()) { stop(); return }
        cur = indexForSource(fromSource)
        wantPlaying = true
        _status.value = Status.PREPARING
        _error.value = null
        wake.trySend(Unit)
    }

    fun pause() {
        wantPlaying = false
        player.pause()
        if (_status.value != Status.IDLE) _status.value = Status.PAUSED
    }

    fun resume() {
        if (items.isEmpty()) return
        wantPlaying = true
        _status.value = Status.PREPARING
        if (player.mediaItemCount == 0) { wake.trySend(Unit); return }
        feedPlayer()
    }

    fun toggle() = if (_status.value == Status.PLAYING || _status.value == Status.PREPARING) pause() else resume()

    fun stop() {
        resetPlayer()
        wantPlaying = false
        items = emptyList()
        _status.value = Status.IDLE
        _highlight.value = null
        _key.value = null
    }

    fun next() = jumpToIndex(cur + 1)

    fun previous() {
        // Like a music player: restart the sentence unless we are at its very beginning.
        if (player.currentPosition > 1500 && player.mediaItemCount > 0) jumpToIndex(cur) else jumpToIndex(cur - 1)
    }

    /** Jump to the sentence containing [source] in the note being read. */
    fun jumpToSource(source: Int) { if (items.isNotEmpty()) jumpToIndex(indexForSource(source)) }

    /** Jump to the sentence holding [source] and play from there, even if paused. */
    fun playFromSource(source: Int) { if (items.isNotEmpty()) jumpToIndex(indexForSource(source), play = true) }

    /** Speech rate, voice or engine changed: drop audio not yet heard and render again. */
    fun onVoiceSettingsChanged() {
        engineSig = null
        if (items.isEmpty()) return
        // Audio is cached by engine, voice and rate, so clearing the item only forces a lookup.
        items.forEach { it.rendered = null; it.failed = false }
        jumpToIndex(cur)
    }

    /**
     * The user edited the note being read. Shifts queued source ranges so highlights stay
     * aligned; sentences touched by the edit are marked stale. (Milestone 3 re-renders them.)
     */
    fun onSourceEdit(key: String, start: Int, removedLen: Int, insertedLen: Int) {
        if (key != _key.value || items.isEmpty()) return
        val delta = insertedLen - removedLen
        val editEnd = start + removedLen
        for (it in items) {
            if (it.last < start) continue
            val arr = it.src
            var touched = false
            for (k in arr.indices) {
                val s = arr[k]
                if (s >= editEnd) arr[k] = s + delta
                else if (s >= start) { arr[k] = start; touched = true }
            }
            if (touched || (it.first < start && it.last >= start)) it.stale = true
        }
    }

    fun release() {
        stop()
        engine?.shutdown()
        engine = null
        player.release()
    }

    // ---- internals ----------------------------------------------------------------------------

    private fun buildItems(text: String): List<Item> {
        val p: Projection = SpeechProjection.project(text)
        return SentenceSplitter.split(p, IcuSentenceBreaker).map { s ->
            Item(s.text, IntArray(s.end - s.start) { p.toSource[s.start + it] }, s.pauseAfterMs)
        }
    }

    private fun indexForSource(src: Int): Int {
        val i = items.indexOfFirst { it.last >= src }
        return if (i < 0) 0 else i
    }

    private fun resetPlayer() {
        gen++
        player.stop()
        player.clearMediaItems()
        items.forEach { it.inPlayer = false }
    }

    private fun jumpToIndex(i: Int, play: Boolean = false) {
        if (items.isEmpty()) return
        val keepPlaying = play || _status.value == Status.PLAYING || _status.value == Status.PREPARING
        resetPlayer()
        cur = i.coerceIn(0, items.lastIndex)
        wantPlaying = keepPlaying
        _status.value = if (keepPlaying) Status.PREPARING else Status.PAUSED
        publishHighlight(items[cur], null)
        wake.trySend(Unit)
    }

    private suspend fun renderLoop() {
        for (signal in wake) {
            while (true) {
                val myGen = gen
                val idx = (cur..minOf(cur + RENDER_AHEAD, items.lastIndex)).firstOrNull {
                    val item = items[it]
                    item.rendered == null && !item.failed && !item.rendering
                } ?: break
                val item = items[idx]
                item.rendering = true
                val r = try { render(item) } catch (e: Exception) { Log.w(TAG, "render failed", e); null }
                item.rendering = false
                if (r == null) {
                    item.failed = true
                    if (idx == cur) _error.value = "The speech engine could not read a sentence; skipping it."
                } else item.rendered = r
                if (myGen == gen) feedPlayer()
            }
        }
    }

    private suspend fun ensureEngine(): TtsEngine? {
        val sig = "${settings.ttsEngine.value}|${settings.ttsVoice.value}|${settings.ttsRate.value}"
        val e = engine
        if (e != null && engineSig == sig) return e
        if (e == null || e.enginePackage != settings.ttsEngine.value) {
            e?.shutdown()
            val fresh = TtsEngine(context, settings.ttsEngine.value)
            if (!fresh.init()) {
                _error.value = "Could not start the speech engine."
                engine = null
                return null
            }
            engine = fresh
        }
        engine!!.setVoice(settings.ttsVoice.value)
        engine!!.setRate(settings.ttsRate.value)
        val actual = engine!!.currentVoice()?.name ?: settings.ttsVoice.value
        cacheSig = "${settings.ttsEngine.value}|$actual|${settings.ttsRate.value}"
        engineSig = sig
        return engine
    }

    private suspend fun render(item: Item): Rendered? {
        val eng = ensureEngine() ?: return null
        val key = sha1("${cacheSig}|${item.pauseMs}|${item.text}")
        renderCache[key]?.let { if (it.file.exists()) return it }
        val out = File(cacheDir, "$key.wav")
        val tmp = File(cacheDir, "$key.tmp.wav")
        val res = eng.synthesize(item.text, tmp)
        Log.i(TAG, "render ok=${res.ok} err=${res.error} ranges=${res.ranges.size} rate=${res.sampleRate} ${res.elapsedMs}ms \"${item.text.take(40)}\"")
        if (!res.ok) { tmp.delete(); return null }
        val rendered = withContext(Dispatchers.IO) {
            val info = WavInfo.read(tmp) ?: return@withContext null
            val timing = if (res.ranges.isNotEmpty()) {
                WordTiming.exact(item.text, res.ranges, res.sampleRate ?: info.sampleRate)
            } else {
                val (lead, trail) = WavInfo.silence(tmp, info)
                WordTiming.estimate(item.text, info.durationMs, lead, trail)
            }
            WavInfo.padSilence(tmp, item.pauseMs)
            tmp.renameTo(out)
            Rendered(out, timing)
        } ?: return null
        _exactTiming.value = rendered.timing.exact
        renderCache[key] = rendered
        return rendered
    }

    /** Append rendered items, in order, after what the player already has. */
    private fun feedPlayer() {
        if (items.isEmpty()) return
        var i = cur
        // Skip past items already queued.
        while (i < items.size && items[i].inPlayer) i++
        while (i < items.size) {
            val it = items[i]
            if (it.failed) { i++; continue }
            val r = it.rendered ?: break
            player.addMediaItem(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(r.file))
                    .setMediaId("$gen:$i")
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("Margin").build())
                    .build()
            )
            it.inPlayer = true
            i++
        }
        if (!wantPlaying) return
        when (player.playbackState) {
            Player.STATE_IDLE -> {}
            Player.STATE_ENDED -> {
                // We ran dry and new audio arrived: continue from the first unplayed item.
                val nextIdx = (0 until player.mediaItemCount).firstOrNull { indexOf(player.getMediaItemAt(it)) >= cur }
                if (nextIdx != null) { player.seekTo(nextIdx, 0); player.play() }
            }
            else -> player.play()
        }
        if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) { player.prepare(); player.play() }
    }

    private fun indexOf(mi: MediaItem?): Int {
        val id = mi?.mediaId ?: return -1
        val parts = id.split(':')
        if (parts.size != 2 || parts[0].toIntOrNull() != gen) return -1
        return parts[1].toIntOrNull() ?: -1
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val i = indexOf(mediaItem)
            if (i >= 0) { cur = i; wake.trySend(Unit) }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
                val lastQueued = indexOf(player.currentMediaItem)
                if (lastQueued >= items.lastIndex || items.isEmpty()) {
                    settings.setResumeOffset(_key.value ?: "", 0)
                    stop()
                } else {
                    cur = lastQueued + 1
                    _status.value = Status.PREPARING
                    wake.trySend(Unit)
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) _status.value = Status.PLAYING
            else if (!wantPlaying && _status.value == Status.PLAYING) _status.value = Status.PAUSED
        }
    }

    private suspend fun tickLoop() {
        while (scope.isActive) {
            delay(33)
            if (!player.isPlaying) continue
            val i = indexOf(player.currentMediaItem)
            if (i < 0 || i >= items.size) continue
            val item = items[i]
            val t = item.rendered?.timing ?: continue
            val w = t.wordAt(player.currentPosition)
            publishHighlight(item, if (w >= 0) t.words[w] else null)
        }
    }

    private fun publishHighlight(item: Item, word: IntRange?) {
        val key = _key.value ?: return
        val sentence = item.first..item.last
        val wordSrc = word?.let { item.src[it.first]..item.src[it.last] }
        val h = Highlight(key, sentence, wordSrc)
        if (_highlight.value != h) _highlight.value = h
        if (lastSaved != item.first) { lastSaved = item.first; settings.setResumeOffset(key, item.first) }
    }
    private var lastSaved = -1

    private fun trimCache() {
        cacheDir.mkdirs()
        val files = cacheDir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total < CACHE_BYTES && f.lastModified() > System.currentTimeMillis() - 7L * 86_400_000) break
            total -= f.length(); f.delete()
        }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TAG = "ReadAloud"
        const val RENDER_AHEAD = 2
        private const val CACHE_BYTES = 300L * 1024 * 1024
    }
}
