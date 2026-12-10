package margin.core.speech

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Minimal RIFF/WAVE reader: format, duration, and leading/trailing silence. */
data class WavInfo(
    val sampleRate: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val format: Int, // 1 = PCM int, 3 = IEEE float
    val dataOffset: Long,
    val dataBytes: Long,
) {
    val frameBytes get() = channels * bitsPerSample / 8
    val frames get() = if (frameBytes == 0) 0 else dataBytes / frameBytes
    val durationMs get() = if (sampleRate == 0) 0 else frames * 1000 / sampleRate

    companion object {
        fun read(file: File): WavInfo? = RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(12)
            if (raf.read(head) != 12) return null
            if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") return null
            var pos = 12L
            var fmt: IntArray? = null
            val chunk = ByteArray(8)
            while (pos + 8 <= raf.length()) {
                raf.seek(pos)
                raf.readFully(chunk)
                val id = String(chunk, 0, 4, Charsets.US_ASCII)
                var size = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                if (id == "fmt ") {
                    val b = ByteArray(16); raf.readFully(b)
                    val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                    var f = bb.short.toInt() and 0xffff
                    val ch = bb.short.toInt()
                    val rate = bb.int
                    bb.int; bb.short
                    val bits = bb.short.toInt()
                    if (f == 0xFFFE) f = if (bits == 32) 3 else 1 // WAVE_FORMAT_EXTENSIBLE, assume common case
                    fmt = intArrayOf(f, ch, rate, bits)
                } else if (id == "data") {
                    val f = fmt ?: return null
                    // Streaming writers sometimes leave size 0 or 0xFFFFFFFF; use the file length.
                    val avail = raf.length() - (pos + 8)
                    if (size == 0L || size > avail) size = avail
                    return WavInfo(f[2], f[1], f[3], f[0], pos + 8, size)
                }
                pos += 8 + size + (size and 1)
            }
            null
        }

        /**
         * Appends [ms] of silence to a WAV whose data chunk is last in the file, fixing up the
         * RIFF and data sizes. Returns false (file untouched) if the layout is not supported.
         */
        fun padSilence(file: File, ms: Int): Boolean {
            if (ms <= 0) return true
            val info = read(file) ?: return false
            if (info.dataOffset + info.dataBytes != file.length()) return false
            val frames = info.sampleRate.toLong() * ms / 1000
            val add = frames * info.frameBytes
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(file.length())
                raf.write(ByteArray(add.toInt()))
                val total = raf.length()
                fun putLe(pos: Long, v: Long) {
                    raf.seek(pos)
                    raf.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array())
                }
                putLe(4, total - 8)
                putLe(info.dataOffset - 4, info.dataBytes + add)
            }
            return true
        }

        /**
         * Leading and trailing silence in ms. Silence is any 10 ms window whose peak stays
         * under [threshold] of full scale.
         */
        fun silence(file: File, info: WavInfo, threshold: Double = 0.02): Pair<Long, Long> {
            if (info.format != 1 && info.format != 3) return 0L to 0L
            if (info.format == 1 && info.bitsPerSample != 16) return 0L to 0L
            val bytes = ByteArray(info.dataBytes.toInt())
            RandomAccessFile(file, "r").use { it.seek(info.dataOffset); it.readFully(bytes) }
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val frames = info.frames.toInt()
            val win = (info.sampleRate / 100).coerceAtLeast(1)
            fun peak(fromFrame: Int): Double {
                var p = 0.0
                for (f in fromFrame until minOf(fromFrame + win, frames)) for (c in 0 until info.channels) {
                    val idx = (f * info.channels + c) * (info.bitsPerSample / 8)
                    val v = if (info.format == 1) abs(bb.getShort(idx).toInt()) / 32768.0 else abs(bb.getFloat(idx).toDouble())
                    if (v > p) p = v
                }
                return p
            }
            var lead = 0
            while (lead < frames && peak(lead) < threshold) lead += win
            var trailStart = frames
            while (trailStart - win > lead && peak(trailStart - win) < threshold) trailStart -= win
            val rate = info.sampleRate.toLong()
            return (minOf(lead, frames) * 1000L / rate) to ((frames - trailStart) * 1000L / rate)
        }
    }
}
