package margin.core.speech

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavTest {
    private fun wav(rate: Int, samples: ShortArray, extraChunk: Boolean = false): File {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { samples.forEach { putShort(it) } }.array()
        val extra = if (extraChunk) 8 + 4 else 0
        val bb = ByteBuffer.allocate(44 + extra + data.size).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + extra + data.size).put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        if (extraChunk) bb.put("LIST".toByteArray()).putInt(4).put("abcd".toByteArray())
        bb.put("data".toByteArray()).putInt(data.size).put(data)
        return File.createTempFile("margin-test", ".wav").apply { writeBytes(bb.array()); deleteOnExit() }
    }

    @Test fun readsDurationAndSkipsUnknownChunks() {
        val f = wav(24000, ShortArray(24000), extraChunk = true)
        val info = WavInfo.read(f)!!
        assertEquals(24000, info.sampleRate)
        assertEquals(1000, info.durationMs)
    }

    @Test fun detectsSilence() {
        val s = ShortArray(24000)
        for (i in 6000 until 18000) s[i] = if (i % 2 == 0) 8000 else -8000
        val f = wav(24000, s)
        val info = WavInfo.read(f)!!
        val (lead, trail) = WavInfo.silence(f, info)
        assertEquals(250.0, lead.toDouble(), 10.0)
        assertEquals(250.0, trail.toDouble(), 10.0)
    }

    @Test fun padSilenceExtendsDuration() {
        val f = wav(24000, ShortArray(24000) { 1000 })
        assertTrue(WavInfo.padSilence(f, 350))
        val info = WavInfo.read(f)!!
        assertEquals(1350, info.durationMs)
        assertEquals(f.length(), info.dataOffset + info.dataBytes)
        val (_, trail) = WavInfo.silence(f, info)
        assertEquals(350.0, trail.toDouble(), 10.0)
    }
}
