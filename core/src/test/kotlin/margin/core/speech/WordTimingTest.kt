package margin.core.speech

import org.junit.Assert.*
import org.junit.Test

class WordTimingTest {
    @Test fun wordsSkipPunctuation() {
        val t = "“Don’t go,” she said—quietly. U.S. well-known 🌲"
        val w = WordTiming.words(t).map { t.substring(it) }
        assertEquals(listOf("Don’t", "go", "she", "said", "quietly", "U.S", "well-known", "🌲"), w)
    }

    @Test fun estimateIsMonotonicAndWithinClip() {
        val t = "Short words, then a considerably longer one. End"
        val wt = WordTiming.estimate(t, 4000, leadMs = 200, trailMs = 300)
        assertEquals(200, wt.startsMs[0])
        for (i in 1 until wt.startsMs.size) assertTrue(wt.startsMs[i] > wt.startsMs[i - 1])
        assertTrue(wt.startsMs.last() < 3700)
    }

    @Test fun punctuationAddsPause() {
        val a = WordTiming.estimate("aaa bbb ccc", 3000)
        val b = WordTiming.estimate("aaa, bbb ccc", 3000)
        // With a comma after the first word, the second word starts relatively later.
        assertTrue(b.startsMs[1] > a.startsMs[1])
    }

    @Test fun wordAt() {
        val wt = WordTiming(listOf(0..1, 3..4), longArrayOf(100, 500), false)
        assertEquals(-1, wt.wordAt(50))
        assertEquals(0, wt.wordAt(100))
        assertEquals(0, wt.wordAt(499))
        assertEquals(1, wt.wordAt(10_000))
    }

    @Test fun exactFromRanges() {
        val t = "Hello brave world"
        val r = listOf(WordTiming.Companion.Range(0, 5, 0), WordTiming.Companion.Range(6, 11, 4800), WordTiming.Companion.Range(12, 17, 12000))
        val wt = WordTiming.exact(t, r, 24000)
        assertTrue(wt.exact)
        assertArrayEquals(longArrayOf(0, 200, 500), wt.startsMs)
    }
}
