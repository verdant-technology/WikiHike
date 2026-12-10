package margin.core.vault

import margin.core.TestVault
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class VaultTest {
    @Test fun listHidesDotFoldersAndNonMarkdown() {
        val root = TestVault.copy()
        File(root, "image.png").writeText("x")
        val names = Vault(root).list(root).map { it.name }
        assertEquals(listOf("Edge", "Notes", "Welcome.md"), names)
    }

    @Test fun trashMovesIntoDotTrashWithSuffixOnCollision() {
        val root = TestVault.copy()
        val v = Vault(root)
        val a = v.trash(File(root, "Notes/Dolor.md"))
        assertEquals(File(root, ".trash/Dolor.md").absolutePath, a.absolutePath)
        File(root, "Notes/Dolor.md").writeText("again")
        val b = v.trash(File(root, "Notes/Dolor.md"))
        assertEquals("Dolor 1.md", b.name)
        assertEquals("again", b.readText())
    }

    @Test fun createUsesUntitledNumbering() {
        val root = TestVault.copy()
        val v = Vault(root)
        assertEquals("Untitled.md", v.createNote(root).name)
        assertEquals("Untitled 1.md", v.createNote(root).name)
    }

    @Test(expected = java.io.IOException::class)
    fun moveRefusesOverwrite() {
        val root = TestVault.copy()
        Vault(root).move(File(root, "Notes/Dolor.md"), File(root, "Notes/Lorem.md"))
    }
}
