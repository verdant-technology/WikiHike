package margin.core.vault

import margin.core.TestVault
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ConflictTest {
    private fun open(f: File) = (DocumentFile.open(f) as DocumentFile.Companion.OpenResult.Opened).doc

    @Test fun externalChangeBlocksSave() {
        val f = File(TestVault.copy(), "Notes/Dolor.md")
        val doc = open(f)
        f.writeText("Changed by sync.\n")
        f.setLastModified(f.lastModified() + 5000)
        val r = doc.save(doc.savedText + "my edit")
        assertEquals(DocumentFile.SaveResult.Conflict("Changed by sync.\n"), r)
        assertEquals("Changed by sync.\n", f.readText())
    }

    @Test fun forcedSaveResolvesConflict() {
        val f = File(TestVault.copy(), "Notes/Dolor.md")
        val doc = open(f)
        f.writeText("Changed by sync.\n")
        f.setLastModified(f.lastModified() + 5000)
        assertEquals(DocumentFile.SaveResult.Saved, doc.save("mine", force = true))
        assertEquals("mine", f.readText())
    }

    @Test fun touchWithoutContentChangeIsNotAConflict() {
        val f = File(TestVault.copy(), "Notes/Dolor.md")
        val doc = open(f)
        f.setLastModified(f.lastModified() + 5000)
        assertEquals(DocumentFile.External.Unchanged, doc.checkExternal())
        assertEquals(DocumentFile.SaveResult.Saved, doc.save("edit"))
    }

    @Test fun diskEqualsBufferIsNotAConflict() {
        val f = File(TestVault.copy(), "Notes/Dolor.md")
        val doc = open(f)
        f.writeText("same")
        f.setLastModified(f.lastModified() + 5000)
        assertEquals(DocumentFile.SaveResult.NoChange, doc.save("same"))
    }

    @Test fun ownWriteIsRecognised() {
        val f = File(TestVault.copy(), "Notes/Dolor.md")
        val doc = open(f)
        doc.save("new text")
        assertTrue(doc.isOwnWrite())
    }

    @Test fun deletionDetected() {
        val f = File(TestVault.copy(), "Notes/Dolor.md")
        val doc = open(f)
        f.delete()
        assertEquals(DocumentFile.External.Deleted, doc.checkExternal())
    }
}
