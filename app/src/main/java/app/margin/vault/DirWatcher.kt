package app.margin.vault

import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Watches a set of folders (not recursive) and reports changed file names on the main thread,
 * coalesced over a short window. Used for the open note's folder and expanded tree folders.
 */
class DirWatcher(private val onChange: (dir: File, names: Set<String>) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val observers = HashMap<String, FileObserver>()
    private val pending = HashMap<File, MutableSet<String>>()
    private val flush = Runnable {
        val copy = synchronized(pending) { HashMap(pending).also { pending.clear() } }
        copy.forEach { (d, n) -> onChange(d, n) }
    }

    private val mask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.MOVED_FROM or
        FileObserver.CREATE or FileObserver.DELETE or FileObserver.MODIFY or FileObserver.DELETE_SELF

    fun watch(dirs: Collection<File>) {
        val want = dirs.map { it.absolutePath }.toSet()
        (observers.keys - want).forEach { observers.remove(it)?.stopWatching() }
        for (path in want - observers.keys) {
            val dir = File(path)
            val obs = make(dir)
            obs.startWatching()
            observers[path] = obs
        }
    }

    fun stop() { observers.values.forEach { it.stopWatching() }; observers.clear() }

    private fun make(dir: File): FileObserver {
        val handler: (Int, String?) -> Unit = { _, name ->
            if (name != null && !name.endsWith(".margin-tmp")) {
                synchronized(pending) { pending.getOrPut(dir) { HashSet() }.add(name) }
                main.removeCallbacks(flush)
                main.postDelayed(flush, 300)
            }
        }
        return if (Build.VERSION.SDK_INT >= 29) {
            object : FileObserver(dir, mask) { override fun onEvent(event: Int, path: String?) = handler(event, path) }
        } else {
            @Suppress("DEPRECATION")
            object : FileObserver(dir.absolutePath, mask) { override fun onEvent(event: Int, path: String?) = handler(event, path) }
        }
    }
}
