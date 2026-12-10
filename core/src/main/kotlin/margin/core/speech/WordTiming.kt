package margin.core.speech

/**
 * Per-word start times for one rendered sentence.
 *
 * Exact mode uses the engine's onRangeStart frames. Estimated mode spreads the audible part of
 * the clip across words by character count, with extra weight after punctuation where the
 * voice pauses.
 */
class WordTiming(val words: List<IntRange>, val startsMs: LongArray, val exact: Boolean) {
    /** Index of the word being spoken at [ms] into the clip, or -1 before the first. */
    fun wordAt(ms: Long): Int {
        var lo = 0; var hi = startsMs.size - 1; var ans = -1
        while (lo <= hi) { val mid = (lo + hi) ushr 1; if (startsMs[mid] <= ms) { ans = mid; lo = mid + 1 } else hi = mid - 1 }
        return ans
    }

    companion object {
        /** Word ranges inside [text]: runs of letters, digits, apostrophes and joining marks. */
        fun words(text: String): List<IntRange> {
            val out = ArrayList<IntRange>()
            var i = 0
            while (i < text.length) {
                if (isWordChar(text, i)) {
                    val s = i
                    while (i < text.length && (isWordChar(text, i) || (isJoiner(text[i]) && i + 1 < text.length && isWordChar(text, i + 1)))) i++
                    out.add(s until i)
                } else i++
            }
            return out
        }

        private fun isWordChar(t: String, i: Int): Boolean {
            val c = t[i]
            if (Character.isLetterOrDigit(c)) return true
            val type = Character.getType(c)
            return type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.SURROGATE.toInt() || type == Character.OTHER_SYMBOL.toInt()
        }

        private fun isJoiner(c: Char) = c == '\'' || c == '’' || c == '-' || c == '.' || c == '‍'

        /** Pause weight after a word, in "characters". */
        private fun pauseWeight(text: String, from: Int, to: Int): Double {
            var w = 0.0
            for (k in from until to) {
                w += when (text[k]) {
                    '.', '!', '?', '…' -> 6.0
                    ',', ';', ':' -> 4.0
                    '—', '–' -> 3.0
                    ')', '(', '"', '“', '”' -> 0.5
                    else -> 0.0
                }
            }
            return w
        }

        fun estimate(text: String, durationMs: Long, leadMs: Long = 0, trailMs: Long = 0): WordTiming {
            val words = words(text)
            if (words.isEmpty()) return WordTiming(words, LongArray(0), false)
            val weights = DoubleArray(words.size)
            for (i in words.indices) {
                val w = words[i]
                val gapEnd = if (i + 1 < words.size) words[i + 1].first else text.length
                weights[i] = (w.last - w.first + 1) + 1.0 + pauseWeight(text, w.last + 1, gapEnd)
            }
            // The last word's trailing pause is part of the trailing silence; drop it.
            val last = words.last()
            weights[weights.size - 1] = (last.last - last.first + 1) + 1.0
            val total = weights.sum()
            val span = (durationMs - leadMs - trailMs).coerceAtLeast(1)
            val starts = LongArray(words.size)
            var acc = 0.0
            for (i in words.indices) {
                starts[i] = leadMs + (span * acc / total).toLong()
                acc += weights[i]
            }
            return WordTiming(words, starts, false)
        }

        /** One onRangeStart callback: [start, end) into the utterance text, at audio [frame]. */
        data class Range(val start: Int, val end: Int, val frame: Int)

        fun exact(text: String, ranges: List<Range>, sampleRate: Int): WordTiming {
            val words = words(text)
            val starts = LongArray(words.size)
            var r = 0
            val sorted = ranges.sortedBy { it.start }
            var lastMs = 0L
            for (i in words.indices) {
                val w = words[i]
                // The range covering or preceding this word's start.
                while (r + 1 < sorted.size && sorted[r + 1].start <= w.first) r++
                val ms = if (sorted.isEmpty()) lastMs else sorted[r].frame * 1000L / sampleRate.coerceAtLeast(1)
                lastMs = maxOf(lastMs, ms)
                starts[i] = lastMs
            }
            return WordTiming(words, starts, true)
        }
    }
}
