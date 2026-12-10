package margin.core.text

import org.junit.Assert.assertEquals
import org.junit.Test

class WordCountTest {
    @Test fun basics() {
        assertEquals(4, WordCount.count("Lorem ipsum dolor sit."))
        assertEquals(1, WordCount.count("don't"))
        assertEquals(1, WordCount.count("don’t"))
        assertEquals(1, WordCount.count("well-known"))
        assertEquals(2, WordCount.count("1,000.50 dollars"))
        assertEquals(3, WordCount.count("café naïve über"))
    }

    @Test fun markdownAndCommentsRemoved() {
        val text = "---\ntitle: x\n---\n# Heading\n\n**Bold** [link text](http://x) %%hidden words%% <!-- also hidden -->\n[[Wiki|alias]]"
        // Heading, Bold, link, text, Wikialias. Longform deletes "|" so [[Wiki|alias]] fuses into
        // one word. A quirk, but matching it keeps counts identical to Obsidian.
        assertEquals(5, WordCount.count(text))
    }

    @Test fun cjkCountsPerCharacter() {
        assertEquals(4, WordCount.count("日本語文"))
    }

    @Test fun emDashBetweenWords() {
        assertEquals(2, WordCount.count("one—two"))
    }
}
