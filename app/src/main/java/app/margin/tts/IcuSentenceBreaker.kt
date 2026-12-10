package app.margin.tts

import android.icu.text.BreakIterator
import android.icu.util.ULocale
import margin.core.speech.SentenceBreaker
import java.util.Locale

/** ICU sentence breaks with standard abbreviation suppression, so "Mr. Smith" stays whole. */
object IcuSentenceBreaker : SentenceBreaker {
    private val locale: ULocale = ULocale.forLocale(Locale.getDefault()).setKeywordValue("ss", "standard")

    override fun boundaries(text: String): IntArray {
        val it = BreakIterator.getSentenceInstance(locale)
        it.setText(text)
        val out = ArrayList<Int>()
        var b = it.first()
        while (b != BreakIterator.DONE) { out.add(b); b = it.next() }
        return out.toIntArray()
    }
}
