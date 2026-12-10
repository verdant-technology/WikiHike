package margin.core.speech

import org.junit.Assert.*
import org.junit.Test

class SentencesTest {
    private fun s(src: String, max: Int = SentenceSplitter.MAX_CHARS) =
        SentenceSplitter.split(SpeechProjection.project(src), maxChars = max)

    @Test fun splitsSentences() {
        assertEquals(listOf("One.", "Two?", "Three!"), s("One. Two? Three!").map { it.text })
    }

    @Test fun neverSpansBlocks() {
        assertEquals(listOf("Heading", "No period here", "Next para."), s("# Heading\nNo period here\n\nNext para.").map { it.text })
    }

    @Test fun pauseOnlyAtBlockEnd() {
        val r = s("A one. A two.\n\nB.")
        assertEquals(listOf(0, Projection.Kind.PARAGRAPH.pauseAfterMs, Projection.Kind.PARAGRAPH.pauseAfterMs), r.map { it.pauseAfterMs })
    }

    @Test fun offsetsMatchText() {
        val p = SpeechProjection.project("First one. *Second* one.\n\n- item")
        for (x in SentenceSplitter.split(p)) assertEquals(x.text, p.spokenText.substring(x.start, x.end))
    }

    @Test fun quotesStayWithSentence() {
        assertEquals(listOf("“Hello.”", "She left."), s("“Hello.” She left.").map { it.text })
    }

    @Test fun longSentenceSplitAtClause() {
        val long = (1..30).joinToString(", ") { "word$it here" } + "."
        val r = s(long, max = 100)
        assertTrue(r.size > 1)
        assertTrue(r.all { it.text.length <= 100 })
        assertTrue(r.dropLast(1).all { it.text.endsWith(",") })
        assertEquals(long.replace(" ", ""), r.joinToString("") { it.text }.replace(" ", ""))
    }

    @Test fun longSentenceWithoutPunctuationSplitAtSpaces() {
        val long = (1..80).joinToString(" ") { "w$it" }
        val r = s(long, max = 50)
        assertTrue(r.all { it.text.length <= 50 && !it.text.startsWith(" ") && !it.text.endsWith(" ") })
    }

    @Test fun ellipsisAndDashFragmentsFold() {
        val r = s("Wait… then. —")
        assertTrue(r.none { it.text == "—" })
    }
}
