package margin.core.text

import margin.core.text.EditHistory.Edit
import org.junit.Assert.*
import org.junit.Test

class EditHistoryTest {
    private fun typeChars(h: EditHistory, start: Int, s: String, t0: Long): Long {
        var t = t0
        s.forEachIndexed { i, c -> h.record(Edit(start + i, "", c.toString()), t); t += 50 }
        return t
    }

    @Test fun typingMergesByWord() {
        val h = EditHistory()
        typeChars(h, 0, "hello world", 0)
        var text = "hello world"
        text = EditHistory.apply(text, h.undo()!!)
        assertEquals("hello ", text)
        text = EditHistory.apply(text, h.undo()!!)
        assertEquals("", text)
        text = EditHistory.apply(text, h.redo()!!)
        assertEquals("hello ", text)
    }

    @Test fun pauseSplitsSteps() {
        val h = EditHistory(mergeWindowMs = 1000)
        h.record(Edit(0, "", "a"), 0)
        h.record(Edit(1, "", "b"), 5000)
        assertEquals(Edit(1, "b", ""), h.undo())
    }

    @Test fun backspaceMerges() {
        val h = EditHistory()
        h.record(Edit(4, "d", ""), 0)
        h.record(Edit(3, "c", ""), 10)
        h.record(Edit(2, "b", ""), 20)
        assertEquals(Edit(2, "", "bcd"), h.undo())
    }

    @Test fun newEditClearsRedo() {
        val h = EditHistory()
        h.record(Edit(0, "", "a"), 0)
        h.undo()
        h.record(Edit(0, "", "b"), 10_000)
        assertNull(h.redo())
    }

    @Test fun replacementRoundTrip() {
        val h = EditHistory()
        val e = Edit(6, "world", "there")
        h.record(e, 0)
        val t = EditHistory.apply("hello world", e)
        assertEquals("hello world", EditHistory.apply(t, h.undo()!!))
    }

    @Test fun imeCompositionMerges() {
        val h = EditHistory()
        h.record(Edit(0, "", "h"), 0)
        h.record(Edit(0, "h", "he"), 10)
        h.record(Edit(0, "he", "hel"), 20)
        h.record(Edit(0, "hel", "help"), 30)
        assertEquals(Edit(0, "help", ""), h.undo())
        assertFalse(h.canUndo)
    }
}
