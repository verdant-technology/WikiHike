package margin.core.vault

import margin.core.TestVault
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RoundTripTest {
    private fun notes(root: File) = root.walk().filter { it.isFile && it.name.endsWith(".md") && it.name != "latin1-invalid.md" }.toList()

    @Test fun codecRoundTripIsByteExactForEveryFixture() {
        val root = TestVault.copy()
        val files = notes(root)
        assertTrue(files.size >= 8)
        for (f in files) {
            val bytes = f.readBytes()
            val text = (TextCodec.decode(bytes) as TextCodec.Decoded.Text).text
            assertArrayEquals("codec changed ${f.name}", bytes, TextCodec.encode(text))
        }
    }

    @Test fun forcedSaveOfUneditedFileIsByteExact() {
        val root = TestVault.copy()
        for (f in notes(root)) {
            val before = f.readBytes()
            val doc = (DocumentFile.open(f) as DocumentFile.Companion.OpenResult.Opened).doc
            assertEquals(DocumentFile.SaveResult.Saved, doc.save(doc.savedText, force = true))
            assertArrayEquals("save changed ${f.name}", before, f.readBytes())
        }
    }

    @Test fun unchangedSaveDoesNotWrite() {
        val f = File(TestVault.copy(), "Welcome.md")
        f.setLastModified(1_000_000_000_000)
        val doc = (DocumentFile.open(f) as DocumentFile.Companion.OpenResult.Opened).doc
        assertEquals(DocumentFile.SaveResult.NoChange, doc.save(doc.savedText))
        assertEquals(1_000_000_000_000, f.lastModified())
    }

    @Test fun specificBytesSurvive() {
        val root = TestVault.copy()
        fun text(name: String) = ((DocumentFile.open(File(root, "Edge/$name")) as DocumentFile.Companion.OpenResult.Opened).doc.savedText)
        assertTrue(text("crlf.md").contains("\r\n"))
        assertEquals('﻿', text("bom.md")[0])
        assertTrue(text("mixed-endings.md").contains("endings\rhere"))
        assertFalse(text("no-trailing-newline.md").endsWith("\n"))
        assertEquals("", text("empty.md"))
    }

    @Test fun invalidUtf8RefusesToOpen() {
        val f = File(TestVault.copy(), "Edge/latin1-invalid.md")
        assertTrue(DocumentFile.open(f) is DocumentFile.Companion.OpenResult.NotUtf8)
    }

    @Test fun editedSaveWritesExactlyTheBuffer() {
        val f = File(TestVault.copy(), "Edge/crlf.md")
        val doc = (DocumentFile.open(f) as DocumentFile.Companion.OpenResult.Opened).doc
        val edited = doc.savedText.replace("Sit", "Sit\r\nNew line ")
        assertEquals(DocumentFile.SaveResult.Saved, doc.save(edited))
        assertArrayEquals(edited.toByteArray(Charsets.UTF_8), f.readBytes())
        assertFalse(File(f.parentFile, ".crlf.md.margin-tmp").exists())
    }
}
