package margin.core.vault

import java.io.File
import java.security.MessageDigest

/** What we last knew about a file on disk. */
data class DiskState(val exists: Boolean, val lastModified: Long, val length: Long, val sha256: String?) {
    companion object {
        val MISSING = DiskState(false, 0, 0, null)

        fun of(file: File, bytes: ByteArray? = null): DiskState {
            if (!file.isFile) return MISSING
            val data = bytes ?: file.readBytes()
            return DiskState(true, file.lastModified(), data.size.toLong(), sha256(data))
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/**
 * A note open for editing. Tracks the disk state at load or last save so external changes
 * (Obsidian Sync, Syncthing, Obsidian itself) are detected before we write.
 *
 * Rule: never overwrite a file whose content changed on disk since we last read or wrote it,
 * unless the caller explicitly resolves the conflict.
 */
class DocumentFile private constructor(val file: File, text: String, state: DiskState) {
    /** Text as of the last load or save. Equal to the bytes on disk at [known]. */
    var savedText: String = text
        private set
    var known: DiskState = state
        private set

    sealed interface External {
        data object Unchanged : External
        data class Changed(val diskText: String) : External
        data class ChangedNotUtf8(val message: String) : External
        data object Deleted : External
    }

    sealed interface SaveResult {
        data object Saved : SaveResult
        data object NoChange : SaveResult
        /** Disk changed since we last saw it and differs from what we want to write. */
        data class Conflict(val diskText: String?) : SaveResult
    }

    /** Cheap check: mtime and size first, content hash only when those moved. */
    fun checkExternal(): External {
        if (!file.isFile) return if (known.exists) External.Deleted else External.Unchanged
        if (file.lastModified() == known.lastModified && file.length() == known.length) return External.Unchanged
        val bytes = file.readBytes()
        val state = DiskState.of(file, bytes)
        if (state.sha256 == known.sha256) {
            known = state // touched but identical
            return External.Unchanged
        }
        return when (val d = TextCodec.decode(bytes)) {
            is TextCodec.Decoded.Text -> External.Changed(d.text)
            is TextCodec.Decoded.NotUtf8 -> External.ChangedNotUtf8(d.message)
        }
    }

    /**
     * Save [text]. Writes nothing if it equals what is on disk, so opening and leaving a note
     * never touches the file (and never wakes a sync client).
     */
    fun save(text: String, force: Boolean = false): SaveResult {
        if (!force) {
            when (val ext = checkExternal()) {
                is External.Changed -> {
                    if (ext.diskText == text) { adoptDisk(text); return SaveResult.NoChange }
                    return SaveResult.Conflict(ext.diskText)
                }
                is External.ChangedNotUtf8 -> return SaveResult.Conflict(null)
                External.Deleted -> if (text == savedText) return SaveResult.NoChange
                External.Unchanged -> if (text == savedText) return SaveResult.NoChange
            }
        }
        val bytes = TextCodec.encode(text)
        file.absoluteFile.parentFile?.mkdirs()
        AtomicFile.write(file, bytes)
        savedText = text
        known = DiskState.of(file, bytes)
        return SaveResult.Saved
    }

    /** Accept the disk version as the new baseline (user chose "keep disk version"). */
    fun adoptDisk(diskText: String) {
        savedText = diskText
        known = DiskState.of(file)
    }

    /** True if a FileObserver event for this file was caused by our own last write. */
    fun isOwnWrite(): Boolean = checkExternal() == External.Unchanged

    companion object {
        sealed interface OpenResult {
            data class Opened(val doc: DocumentFile) : OpenResult
            data class NotUtf8(val message: String) : OpenResult
        }

        fun open(file: File): OpenResult {
            if (!file.exists()) return OpenResult.Opened(DocumentFile(file, "", DiskState.MISSING))
            val bytes = file.readBytes()
            return when (val d = TextCodec.decode(bytes)) {
                is TextCodec.Decoded.Text -> OpenResult.Opened(DocumentFile(file, d.text, DiskState.of(file, bytes)))
                is TextCodec.Decoded.NotUtf8 -> OpenResult.NotUtf8(d.message)
            }
        }
    }
}
