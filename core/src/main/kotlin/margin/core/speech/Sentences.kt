package margin.core.speech

import java.text.BreakIterator
import java.util.Locale

/** One utterance. Offsets are into [Projection.spokenText]. */
data class Sentence(val start: Int, val end: Int, val text: String, val pauseAfterMs: Int)

/** Pluggable so Android can use ICU with abbreviation suppression ("Mr.", "e.g."). */
fun interface SentenceBreaker {
    /** Boundaries inside [text], including 0 and text.length, ascending. */
    fun boundaries(text: String): IntArray
}

object JavaSentenceBreaker : SentenceBreaker {
    override fun boundaries(text: String): IntArray {
        val it = BreakIterator.getSentenceInstance(Locale.getDefault())
        it.setText(text)
        val out = ArrayList<Int>()
        var b = it.first()
        while (b != BreakIterator.DONE) { out.add(b); b = it.next() }
        return out.toIntArray()
    }
}

object SentenceSplitter {
    /** Sentences longer than this are split at clause punctuation, then spaces. */
    const val MAX_CHARS = 300

    fun split(p: Projection, breaker: SentenceBreaker = JavaSentenceBreaker, maxChars: Int = MAX_CHARS): List<Sentence> {
        val out = ArrayList<Sentence>()
        for (block in p.blocks) {
            val text = p.spokenText.substring(block.start, block.end)
            val bounds = breaker.boundaries(text)
            val pieces = ArrayList<IntRange>()
            for (k in 0 until bounds.size - 1) {
                var s = bounds[k]; var e = bounds[k + 1]
                while (s < e && text[s].isWhitespace()) s++
                while (e > s && text[e - 1].isWhitespace()) e--
                if (e <= s) continue
                if (!(s until e).any { Character.isLetterOrDigit(text[it]) || Character.getType(text[it]) == Character.SURROGATE.toInt() }) {
                    // Punctuation-only fragment ("—", "..."): fold into the previous piece.
                    if (pieces.isNotEmpty()) pieces[pieces.size - 1] = pieces.last().first until e
                    continue
                }
                splitLong(text, s, e, maxChars, pieces)
            }
            pieces.forEachIndexed { idx, r ->
                val pause = if (idx == pieces.lastIndex) block.kind.pauseAfterMs else 0
                val s = block.start + r.first
                val e = block.start + r.last + 1
                out.add(Sentence(s, e, p.spokenText.substring(s, e), pause))
            }
        }
        return out
    }

    private fun splitLong(text: String, s: Int, e: Int, max: Int, out: MutableList<IntRange>) {
        var a = s
        while (e - a > max) {
            val limit = a + max
            var cut = -1
            // Prefer clause punctuation followed by a space, in the back half of the window.
            for (k in limit downTo a + max / 2) {
                if (k < e && text[k - 1] in ",;:—–)" && text[k].isWhitespace()) { cut = k; break }
            }
            if (cut < 0) for (k in limit downTo a + 1) { if (text[k].isWhitespace()) { cut = k; break } }
            if (cut < 0) cut = limit
            var end = cut
            while (end > a && text[end - 1].isWhitespace()) end--
            out.add(a until end)
            a = cut
            while (a < e && text[a].isWhitespace()) a++
        }
        if (a < e) out.add(a until e)
    }
}
