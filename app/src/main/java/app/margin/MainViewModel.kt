package app.margin

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.margin.vault.DirWatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import margin.core.text.WordCount
import margin.core.vault.DocumentFile
import margin.core.vault.LinkResolver
import margin.core.vault.Vault
import java.io.File

/**
 * Vault and open-note state. The editor widget owns the live text; this class asks it for the
 * buffer through [EditorPort] when saving.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = (app as MarginApp).settings

    interface EditorPort {
        fun buffer(): String
        fun load(text: String, selection: Int)
        fun selection(): Int
    }
    var editor: EditorPort? = null

    val vault = MutableStateFlow<Vault?>(null)
    val treeVersion = MutableStateFlow(0)
    val expanded = MutableStateFlow<Set<String>>(emptySet())

    data class OpenNote(val file: File, val rel: String, val title: String)
    val note = MutableStateFlow<OpenNote?>(null)
    private var doc: DocumentFile? = null

    val dirty = MutableStateFlow(false)
    val wordCount = MutableStateFlow(0)
    val message = MutableStateFlow<String?>(null)

    /** Disk changed under unsaved edits. Null when there is nothing to decide. */
    data class Conflict(val diskText: String?)
    val conflict = MutableStateFlow<Conflict?>(null)

    private var autosaveJob: Job? = null
    private var countJob: Job? = null
    private val io = Dispatchers.IO.limitedParallelism(1)

    private val watcher = DirWatcher { dir, names -> onDiskEvent(dir, names) }

    init {
        settings.vaultPath.value?.let { openVault(File(it)) }
    }

    fun openVault(dir: File) {
        vault.value = Vault(dir)
        settings.setVaultPath(dir.absolutePath)
        expanded.value = emptySet()
        rewatch()
        settings.lastNote.value?.let { rel ->
            val f = File(dir, rel)
            if (f.isFile) open(f)
        }
    }

    fun closeVault() {
        saveNow()
        note.value = null; doc = null
        vault.value = null
        settings.setVaultPath(null)
        settings.setLastNote(null)
        watcher.stop()
    }

    // ---- tree -------------------------------------------------------------------------------

    fun toggle(dir: File) {
        val p = dir.absolutePath
        expanded.value = if (p in expanded.value) expanded.value - p else expanded.value + p
        rewatch()
    }

    fun refreshTree() { treeVersion.value++ }

    private fun rewatch() {
        val v = vault.value ?: return
        val dirs = mutableSetOf(v.root)
        expanded.value.forEach { dirs.add(File(it)) }
        note.value?.file?.parentFile?.let { dirs.add(it) }
        watcher.watch(dirs.filter { it.isDirectory })
    }

    // ---- open / save ------------------------------------------------------------------------

    /** Returns true if the note is now open. */
    fun open(file: File, selection: Int = 0): Boolean {
        val v = vault.value ?: return false
        if (doc != null && !saveNow()) return false // a conflict is pending; resolve it first
        when (val r = DocumentFile.open(file)) {
            is DocumentFile.Companion.OpenResult.NotUtf8 -> {
                message.value = "${file.name} is not UTF-8 text. Margin will not open it, so it cannot be damaged."
                return false
            }
            is DocumentFile.Companion.OpenResult.Opened -> {
                doc = r.doc
                val rel = v.relPath(file)
                note.value = OpenNote(file, rel, file.name.removeSuffix(".md"))
                settings.setLastNote(rel)
                editor?.load(r.doc.savedText, selection)
                dirty.value = false
                recount(r.doc.savedText, immediate = true)
                rewatch()
                return true
            }
        }
    }

    /** Re-push the open note into a freshly created editor view. */
    fun attachEditor(port: EditorPort) {
        editor = port
        doc?.let { port.load(it.savedText, 0) }
    }

    fun onEdited() {
        dirty.value = true
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch { delay(1500); saveNow() }
        countJob?.cancel()
        countJob = viewModelScope.launch { delay(600); editor?.let { recount(it.buffer(), true) } }
    }

    private fun recount(text: String, immediate: Boolean) {
        if (immediate) viewModelScope.launch { wordCount.value = withContext(Dispatchers.Default) { WordCount.count(text) } }
    }

    /**
     * Saves synchronously on the calling (main) thread. Small files only, and it must complete
     * before the app is backgrounded. Returns false if a conflict needs the user.
     */
    fun saveNow(): Boolean {
        val d = doc ?: return true
        val e = editor ?: return true
        if (conflict.value != null) return false
        val text = e.buffer()
        return when (val r = runCatching { d.save(text) }.getOrElse { message.value = "Save failed: ${it.message}"; return false }) {
            DocumentFile.SaveResult.Saved, DocumentFile.SaveResult.NoChange -> { dirty.value = false; true }
            is DocumentFile.SaveResult.Conflict -> { conflict.value = Conflict(r.diskText); false }
        }
    }

    enum class Resolution { KEEP_MINE, USE_DISK, KEEP_BOTH }

    fun resolve(res: Resolution) {
        val d = doc ?: return
        val e = editor ?: return
        val c = conflict.value ?: return
        conflict.value = null
        when (res) {
            Resolution.KEEP_MINE -> { d.save(e.buffer(), force = true); dirty.value = false }
            Resolution.USE_DISK -> reloadFromDisk(d, c.diskText)
            Resolution.KEEP_BOTH -> {
                val v = vault.value ?: return
                val base = d.file.name.removeSuffix(".md") + " (Margin conflict)"
                val copy = v.uniqueChild(d.file.parentFile!!, base)
                DocumentFile.open(copy).let { (it as DocumentFile.Companion.OpenResult.Opened).doc.save(e.buffer(), force = true) }
                reloadFromDisk(d, c.diskText)
                message.value = "Your version was saved as ${copy.name}"
                refreshTree()
            }
        }
    }

    private fun reloadFromDisk(d: DocumentFile, diskText: String?) {
        val text = diskText ?: run { message.value = "The disk version is not UTF-8 text; closing the note."; note.value = null; doc = null; return }
        d.adoptDisk(text)
        val sel = editor?.selection() ?: 0
        editor?.load(text, sel)
        dirty.value = false
        recount(text, true)
    }

    /** Call on resume and when the folder watcher fires. */
    fun checkExternal() {
        val d = doc ?: return
        if (conflict.value != null) return
        when (val ext = d.checkExternal()) {
            DocumentFile.External.Unchanged -> {}
            is DocumentFile.External.Changed -> {
                if (!dirty.value && editor?.buffer() == d.savedText) reloadFromDisk(d, ext.diskText)
                else if (editor?.buffer() == ext.diskText) d.adoptDisk(ext.diskText).also { dirty.value = false }
                else conflict.value = Conflict(ext.diskText)
            }
            is DocumentFile.External.ChangedNotUtf8 -> conflict.value = Conflict(null)
            DocumentFile.External.Deleted -> {
                message.value = "${d.file.name} was deleted or moved outside Margin. Your text is still in the editor; it will be saved again if you keep editing."
            }
        }
    }

    private fun onDiskEvent(dir: File, names: Set<String>) {
        refreshTree()
        val f = note.value?.file ?: return
        if (f.parentFile?.absolutePath == dir.absolutePath && f.name in names) checkExternal()
    }

    // ---- file operations --------------------------------------------------------------------

    fun newNote(dir: File) = runOp { open(vault.value!!.createNote(dir)) }
    fun newFolder(dir: File) = runOp { vault.value!!.createFolder(dir) }

    fun rename(file: File, newName: String) = runOp {
        val clean = newName.trim().let { if (!file.isDirectory && !it.endsWith(".md")) "$it.md" else it }
        val to = File(file.parentFile, clean)
        moveTo(file, to)
    }

    fun move(file: File, toDir: File) = runOp { moveTo(file, File(toDir, file.name)) }

    private fun moveTo(file: File, to: File) {
        val open = note.value?.file
        val affected = open != null && (open == file || open.absolutePath.startsWith(file.absolutePath + "/"))
        if (!affected) { vault.value!!.move(file, to); return }
        if (!saveNow()) return
        val sel = editor?.selection() ?: 0
        val newOpen = if (open == file) to else File(to, open!!.relativeTo(file).path)
        vault.value!!.move(file, to)
        doc = null
        open(newOpen, sel)
    }

    fun trash(file: File) = runOp {
        val open = note.value?.file
        if (open != null && (open == file || open.absolutePath.startsWith(file.absolutePath + "/"))) {
            doc = null; note.value = null; editor?.load("", 0); settings.setLastNote(null)
        }
        vault.value!!.trash(file)
    }

    private fun runOp(block: () -> Any?) {
        try { block() } catch (e: Exception) { message.value = e.message ?: e.toString() }
        refreshTree()
    }

    // ---- links / switcher -------------------------------------------------------------------

    suspend fun allNotes(): List<String> = withContext(Dispatchers.IO) {
        val v = vault.value ?: return@withContext emptyList()
        v.allNotes().map { v.relPath(it) }.sorted()
    }

    fun openLink(target: String) {
        val v = vault.value ?: return
        val from = note.value?.rel ?: ""
        viewModelScope.launch {
            val rel = LinkResolver.resolve(target, from, allNotes())
            if (rel != null) open(File(v.root, rel))
            else pendingCreate.value = target
        }
    }

    /** A link target that does not exist yet; the UI asks whether to create it. */
    val pendingCreate = MutableStateFlow<String?>(null)

    fun createLinked(target: String) {
        val v = vault.value ?: return
        pendingCreate.value = null
        // Obsidian's default location for new notes is the vault root.
        val f = File(v.root, target.removeSuffix(".md") + ".md")
        runOp { f.parentFile?.mkdirs(); if (!f.exists()) f.createNewFile(); open(f) }
    }

    override fun onCleared() { watcher.stop() }
}
