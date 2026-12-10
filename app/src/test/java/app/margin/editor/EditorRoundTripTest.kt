package app.margin.editor

import androidx.test.core.app.ApplicationProvider
import margin.core.vault.TextCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The EditText itself must not change a single byte of what it is given. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class EditorRoundTripTest {
    private fun fixture(): File {
        var d: File? = File("").absoluteFile
        while (d != null && !File(d, "testdata/vault").isDirectory) d = d.parentFile
        return File(d!!, "testdata/vault")
    }

    @Test fun everyFixtureSurvivesTheEditor() {
        val ed = MarginEditText(ApplicationProvider.getApplicationContext())
        val files = fixture().walk().filter { it.isFile && it.name.endsWith(".md") && it.name != "latin1-invalid.md" }.toList()
        assertTrue(files.size >= 8)
        for (f in files) {
            val bytes = f.readBytes()
            val text = (TextCodec.decode(bytes) as TextCodec.Decoded.Text).text
            ed.setDocument(text)
            assertArrayEquals("editor changed ${f.name}", bytes, TextCodec.encode(ed.bufferText()))
        }
    }

    @Test fun typingThenUndoRestoresExactText() {
        val ed = MarginEditText(ApplicationProvider.getApplicationContext())
        val original = "Line one\r\nLine two\r\n"
        ed.setDocument(original)
        assertFalse(ed.history.canUndo)
        ed.editableText.insert(8, " more")
        ed.editableText.delete(0, 4)
        assertTrue(ed.history.canUndo)
        while (ed.history.canUndo) ed.undo()
        assertEquals(original, ed.bufferText())
        ed.redo(); ed.redo()
        assertEquals(" one more\r\nLine two\r\n", ed.bufferText())
    }

    @Test fun editsAreReported() {
        val ed = MarginEditText(ApplicationProvider.getApplicationContext())
        ed.setDocument("abc")
        val seen = mutableListOf<Triple<Int, Int, Int>>()
        ed.onEdit = { s, r, i -> seen.add(Triple(s, r, i)) }
        ed.editableText.replace(1, 2, "XYZ")
        assertEquals(listOf(Triple(1, 1, 3)), seen)
    }

    @Test fun stylingDoesNotChangeText() {
        val ed = MarginEditText(ApplicationProvider.getApplicationContext())
        val t = "# H\n**b** *i* %%c%% [[L]]\n"
        ed.setDocument(t)
        ed.setReadingHighlight(0..2, 2..2)
        assertEquals(t, ed.bufferText())
    }

    private fun laidOut(): MarginEditText {
        val ed = MarginEditText(ApplicationProvider.getApplicationContext())
        ed.setDocument((1..400).joinToString("\n") { "Line $it lorem ipsum" })
        val w = android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY)
        val h = android.view.View.MeasureSpec.makeMeasureSpec(1500, android.view.View.MeasureSpec.EXACTLY)
        ed.measure(w, h)
        ed.layout(0, 0, 1000, 1500)
        ed.scrollTo(0, 5000)
        return ed
    }

    /** A quick drag from y0 to y1 and release. */
    private fun swipe(ed: MarginEditText, y0: Float, y1: Float) {
        val t0 = 1000L
        fun ev(action: Int, t: Long, y: Float) = android.view.MotionEvent.obtain(t0, t, action, 500f, y, 0)
        ed.onTouchEvent(ev(android.view.MotionEvent.ACTION_DOWN, t0, y0))
        for (i in 1..5) ed.onTouchEvent(ev(android.view.MotionEvent.ACTION_MOVE, t0 + i * 10L, y0 + (y1 - y0) * i / 5))
        ed.onTouchEvent(ev(android.view.MotionEvent.ACTION_UP, t0 + 60L, y1))
    }

    @Test fun flingCarriesOnInBothDirections() {
        val down = laidOut()
        swipe(down, 1200f, 300f) // finger up: text moves on toward the end
        val endDown = down.flingTargetY
        assertTrue("no fling toward end", endDown != null && endDown > down.scrollY)

        val up = laidOut()
        swipe(up, 300f, 1200f) // finger down: text moves back toward the start
        val endUp = up.flingTargetY
        assertTrue("no fling toward start", endUp != null && endUp < up.scrollY)
    }

    @Test fun tapDuringFlingStopsIt() {
        val ed = laidOut()
        swipe(ed, 1200f, 300f)
        val sel = ed.selectionStart
        val t = 5000L
        ed.onTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 500f, 700f, 0))
        ed.onTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 500f, 700f, 0))
        assertEquals(null, ed.flingTargetY)
        assertEquals(sel, ed.selectionStart)
    }
}
