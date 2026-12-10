package margin.core.vault

import java.io.File
import java.io.IOException

/** Plain java.io.File access to an Obsidian vault folder. */
class Vault(root: File) {
    val root: File = root.absoluteFile

    data class Entry(val file: File, val isDir: Boolean) {
        val name: String get() = file.name
        val title: String get() = if (isDir) file.name else file.name.removeSuffix(".md")
    }

    fun relPath(file: File): String = file.absoluteFile.relativeTo(root).invariantSeparatorsPath

    fun resolve(rel: String): File = File(root, rel)

    /** Folders first, then .md notes; dot entries hidden. Case-insensitive name order. */
    fun list(dir: File): List<Entry> {
        val kids = dir.listFiles() ?: return emptyList()
        return kids.asSequence()
            .filter { !it.name.startsWith(".") }
            .filter { it.isDirectory || it.name.endsWith(".md", ignoreCase = true) }
            .map { Entry(it, it.isDirectory) }
            .sortedWith(compareBy<Entry>({ !it.isDir }, { it.name.lowercase() }, { it.name }))
            .toList()
    }

    /** All notes, for the quick switcher and link resolution. Skips dot folders. */
    fun allNotes(): List<File> {
        val out = ArrayList<File>()
        fun walk(d: File) {
            val kids = d.listFiles() ?: return
            for (k in kids) {
                if (k.name.startsWith(".")) continue
                if (k.isDirectory) walk(k) else if (k.name.endsWith(".md", ignoreCase = true)) out.add(k)
            }
        }
        walk(root)
        return out
    }

    /** "Untitled.md", "Untitled 1.md", ... like Obsidian. */
    fun uniqueChild(dir: File, base: String, ext: String = ".md"): File {
        var f = File(dir, base + ext)
        var n = 1
        while (f.exists()) { f = File(dir, "$base $n$ext"); n++ }
        return f
    }

    fun createNote(dir: File, base: String = "Untitled"): File {
        val f = uniqueChild(dir, base)
        if (!f.createNewFile()) throw IOException("Could not create ${f.name}")
        return f
    }

    fun createFolder(dir: File, base: String = "Untitled"): File {
        val f = uniqueChild(dir, base, "")
        if (!f.mkdirs()) throw IOException("Could not create ${f.name}")
        return f
    }

    /** Rename or move. Refuses to overwrite. */
    fun move(from: File, to: File): File {
        if (to.exists()) throw IOException("${to.name} already exists")
        to.absoluteFile.parentFile?.mkdirs()
        if (!from.renameTo(to)) throw IOException("Could not move ${from.name}")
        return to
    }

    /**
     * Matches Obsidian's "Move to Obsidian trash": files go to <vault>/.trash/ by name.
     * Name collisions get a numeric suffix, as Obsidian does.
     */
    fun trash(file: File): File {
        val trash = File(root, ".trash")
        trash.mkdirs()
        val isDir = file.isDirectory
        val base = if (isDir) file.name else file.nameWithoutExtension
        val ext = if (isDir || file.extension.isEmpty()) "" else ".${file.extension}"
        val target = uniqueChild(trash, base, ext)
        return move(file, target)
    }
}
