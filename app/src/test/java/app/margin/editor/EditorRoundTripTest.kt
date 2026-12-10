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
}
