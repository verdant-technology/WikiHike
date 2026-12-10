package margin.core.speech

import margin.core.TestVault
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class SpeechProjectionTest {

    /** Projects and checks the offset map invariants. Returns the projection. */
    private fun p(src: String): Projection {
        val p = SpeechProjection.project(src)
        assertEquals(p.spokenText.length, p.toSource.size)
        for (i in p.spokenText.indices) {
            val c = p.spokenText[i]
            val s = p.toSource[i]
            assertTrue("toSource[$i]=$s out of range", s in 0 until maxOf(src.length, 1))
            if (i > 0) assertTrue("map goes backwards at $i", p.toSource[i - 1] <= s)
            if (c != ' ' && c != '\n') assertEquals("char $i '$c' maps to '${src[s]}'", c, src[s])
        }
        for (b in p.blocks) assertTrue(b.end > b.start)
        return p
    }

    private fun spoken(src: String) = p(src).spokenText

    @Test fun plainParagraph() = assertEquals("Hello there. Second.", spoken("Hello there. Second."))

    @Test fun softWrapJoinsWithSpace() = assertEquals("one two", spoken("one\ntwo"))

    @Test fun crlfSoftWrap() = assertEquals("one two\nthree", spoken("one\r\ntwo\r\n\r\nthree\r\n"))

    @Test fun paragraphsAreBlocks() {
        val p = p("First para.\n\nSecond para.")
        assertEquals("First para.\nSecond para.", p.spokenText)
        assertEquals(2, p.blocks.size)
        assertEquals(Projection.Kind.PARAGRAPH, p.blocks[0].kind)
    }

    @Test fun frontmatterDropped() {
        assertEquals("Body.", spoken("---\ntitle: X\nlongform:\n  format: scenes\n---\nBody."))
    }

    @Test fun frontmatterOnlyAtStart() {
        // "---" later is a horizontal rule, not frontmatter.
        assertEquals("A\nB", spoken("A\n\n---\n\nB"))
    }

    @Test fun obsidianCommentsInlineAndMultiline() {
        assertEquals("Keep this.", spoken("Keep %%drop%%this."))
        assertEquals("A B", spoken("A %%multi\nline\ncomment%% B"))
        assertEquals("Visible", spoken("Visible %%unclosed runs to end\nmore"))
    }

    @Test fun commentOnlyLineDoesNotBreakParagraph() {
        val p = p("one\n%%note%%\ntwo")
        assertEquals(1, p.blocks.size)
    }

    @Test fun htmlComments() = assertEquals("a b", spoken("a <!-- hidden --> b"))

    @Test fun codeFencesDropped() {
        assertEquals("Before\nAfter", spoken("Before\n```kotlin\nval x = 1 %% not a comment\n```\nAfter"))
        assertEquals("T", spoken("~~~~\ncode\n~~~~\nT"))
    }

    @Test fun inlineCodeSpokenWithoutTicks() = assertEquals("run make now", spoken("run `make` now"))

    @Test fun headingsAreTheirOwnBlocks() {
        val p = p("# Title\nBody text.\n## Sub ##\nMore.")
        assertEquals("Title\nBody text.\nSub\nMore.", p.spokenText)
        assertEquals(Projection.Kind.HEADING, p.blocks[0].kind)
        assertEquals(Projection.Kind.HEADING, p.blocks[2].kind)
        assertTrue(p.blocks[0].kind.pauseAfterMs > 0)
    }

    @Test fun hashtagWithoutSpaceIsATag() = assertEquals("about writing and #1", spoken("about #writing and #1"))

    @Test fun emphasis() {
        assertEquals("bold and italic and both", spoken("**bold** and *italic* and ***both***"))
        assertEquals("under and score", spoken("__under__ and _score_"))
        assertEquals("snake_case stays", spoken("snake_case stays"))
        assertEquals("gone and lit", spoken("~~gone~~ and ==lit=="))
    }

    @Test fun nestedEmphasis() = assertEquals("a very strong word", spoken("a *very **strong** word*"))

    @Test fun wikilinks() {
        assertEquals("see alias here", spoken("see [[Target|alias]] here"))
        assertEquals("see Target here", spoken("see [[Target]] here"))
        assertEquals("see Note Heading", spoken("see [[Note#Heading]]"))
        assertEquals("see Folder/Note", spoken("see [[Folder/Note]]"))
    }

    @Test fun embedsDropped() = assertEquals("before after", spoken("before ![[image.png]] after"))

    @Test fun markdownLinks() {
        assertEquals("visit the site now", spoken("visit [the site](https://x.y/z?a=(1)) now"))
        assertEquals("an image", spoken("an ![alt](pic.png)image"))
    }

    @Test fun linksInsideEmphasis() {
        assertEquals("go to Place now", spoken("*go to [[Place]] now*"))
        assertEquals("go to the place", spoken("**go to [the *place*](u)**"))
    }

    @Test fun emphasisInsideLinkAlias() = assertEquals("x big y", spoken("x [[T|**big**]] y"))

    @Test fun lists() {
        val p = p("- one\n- two\n* three\n1. four\n2) five\n- [ ] task\n- [x] done")
        assertEquals("one\ntwo\nthree\nfour\nfive\ntask\ndone", p.spokenText)
        assertTrue(p.blocks.all { it.kind == Projection.Kind.LIST_ITEM })
    }

    @Test fun listContinuationLine() = assertEquals("item continues", spoken("- item\n  continues"))

    @Test fun blockquote() {
        val p = p("> Quoted line\n> continues\n\nAfter")
        assertEquals("Quoted line continues\nAfter", p.spokenText)
        assertEquals(Projection.Kind.QUOTE, p.blocks[0].kind)
        assertEquals("deep", spoken("> > deep"))
    }

    @Test fun calloutMarkerDropped() {
        assertEquals("Title\nbody", spoken("> [!note] Title\n> body"))
        assertEquals("body", spoken("> [!warning]-\n> body"))
    }

    @Test fun footnotesAndBlockIds() {
        assertEquals("claim.", spoken("claim.[^1]"))
        assertEquals("para", spoken("para ^abc-123"))
    }

    @Test fun htmlTagsDropped() = assertEquals("a b c", spoken("a <span class=\"x\">b</span> c"))

    @Test fun escapes() = assertEquals("literal *stars*", spoken("literal \\*stars\\*"))

    @Test fun horizontalRuleBreaks() = assertEquals("a\nb", spoken("a\n***\nb"))

    @Test fun unicode() {
        val src = "“Curly,” she said — café, naïve, 🌲 tree, é combined."
        assertEquals(src, spoken(src))
    }

    @Test fun nbspCollapsesToSpace() = assertEquals("a b", spoken("a  b"))

    @Test fun bomIgnored() = assertEquals("Hi", spoken("\uFEFFHi"))

    @Test fun emptyAndWhitespace() {
        assertEquals("", spoken(""))
        assertEquals("", spoken("\n\n  \n"))
        assertTrue(p("---\na: 1\n---\n").blocks.isEmpty())
    }

    @Test fun punctuationOnlyBlockDropped() {
        val p = p("Text\n\n* * *\n\n...\n\nMore")
        assertEquals(listOf("Text", "More"), p.blocks.map { p.spokenText.substring(it.start, it.end) })
    }

    @Test fun sourceRangeAndReverseLookup() {
        val src = "# Head\n\nSome **bold** words."
        val p = p(src)
        val i = p.spokenText.indexOf("bold")
        val r = p.sourceRange(i, i + 4)
        assertEquals("bold", src.substring(r.first, r.last + 1))
        assertEquals(i, p.spokenAtOrAfter(src.indexOf("bold")))
        // A source offset inside markup maps to the next spoken char.
        assertEquals(i, p.spokenAtOrAfter(src.indexOf("**bold")))
    }

    @Test fun fixtureVaultProjectsCleanly() {
        val root = TestVault.copy()
        root.walk().filter { it.isFile && it.name.endsWith(".md") && it.name != "latin1-invalid.md" }.forEach {
            p(it.readText())
        }
        val w = p(File(root, "Welcome.md").readText()).spokenText
        assertFalse(w.contains("fixture"))
        assertFalse(w.contains("comment that should not"))
        assertFalse(w.contains("code that is skipped"))
        assertTrue(w.contains("See the other note and Dolor."))
        assertTrue(w.contains("Visit the site."))
    }
}
