package margin.core.text

import margin.core.text.MarkdownStyle.Kind
import org.junit.Assert.*
import org.junit.Test

class MarkdownStyleTest {
    private fun kinds(t: String) = MarkdownStyle.compute(t).map { it.kind to t.substring(it.start, it.end) }

    @Test fun basics() {
        val k = kinds("# Head\n**b** *i* _u_ ~~s~~ %%c%% [[L|a]]")
        assertTrue(Kind.H1 to "# Head" in k)
        assertTrue(Kind.BOLD to "**b**" in k)
        assertTrue(Kind.ITALIC to "*i*" in k)
        assertTrue(Kind.ITALIC to "_u_" in k)
        assertTrue(Kind.STRIKE to "~~s~~" in k)
        assertTrue(Kind.COMMENT to "%%c%%" in k)
        assertTrue(Kind.LINK to "L|a" in k)
    }

    @Test fun noStylingInsideCode() {
        val k = kinds("```\n**x**\n```\n")
        assertEquals(listOf(Kind.CODE), k.map { it.first })
    }

    @Test fun snakeCaseIsNotItalic() = assertTrue(kinds("a_b_c").none { it.first == Kind.ITALIC })

    @Test fun wikilinkAt() {
        val t = "go to [[Folder/Note#Part|alias]] now\nnext [[Other]]"
        assertEquals("Folder/Note", MarkdownStyle.wikilinkAt(t, t.indexOf("alias")))
        assertEquals("Other", MarkdownStyle.wikilinkAt(t, t.indexOf("Other")))
        assertNull(MarkdownStyle.wikilinkAt(t, 1))
    }
}
