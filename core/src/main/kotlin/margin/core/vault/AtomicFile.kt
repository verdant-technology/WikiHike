package margin.core.vault

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Writes go to a hidden temp file in the same folder, are flushed to disk, then renamed over
 * the target. A crash mid-write leaves the original intact. The temp name starts with a dot,
 * which Obsidian and its sync ignore.
 */
object AtomicFile {
    fun write(target: File, bytes: ByteArray) {
        val dir = target.absoluteFile.parentFile ?: throw IOException("No parent for $target")
        val tmp = File(dir, ".${target.name}.margin-tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                // Some FUSE layers refuse rename-over; fall back to delete then rename.
                if (!target.delete() || !tmp.renameTo(target)) {
                    throw IOException("Could not replace $target")
                }
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
