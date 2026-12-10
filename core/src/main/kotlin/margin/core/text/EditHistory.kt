package margin.core.text

/**
 * Undo/redo over text replacements. An edit replaces [removed] at [start] with [inserted].
 * Consecutive typing or deleting at an adjacent position within [mergeWindowMs] merges into
 * one step, so undo removes a burst of typing rather than one character.
 */
class EditHistory(private val maxSteps: Int = 1000, private val mergeWindowMs: Long = 1500) {
    data class Edit(val start: Int, val removed: String, val inserted: String) {
        fun inverse() = Edit(start, inserted, removed)
    }

    private class Step(var edit: Edit, var time: Long, var sealed: Boolean = false)

    private val undo = ArrayDeque<Step>()
    private val redo = ArrayDeque<Edit>()

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun record(edit: Edit, now: Long = System.currentTimeMillis()) {
        if (edit.removed.isEmpty() && edit.inserted.isEmpty()) return
        redo.clear()
        val last = undo.lastOrNull()
        if (last != null && !last.sealed && now - last.time <= mergeWindowMs) {
            merge(last.edit, edit)?.let { last.edit = it; last.time = now; return }
        }
        undo.addLast(Step(edit, now))
        while (undo.size > maxSteps) undo.removeFirst()
    }

    /** End the current merge group, e.g. on cursor jump or save. */
    fun seal() { undo.lastOrNull()?.sealed = true }

    /** Returns the edit to apply to the text to undo one step. */
    fun undo(): Edit? {
        val s = undo.removeLastOrNull() ?: return null
        redo.addLast(s.edit)
        return s.edit.inverse()
    }

    fun redo(): Edit? {
        val e = redo.removeLastOrNull() ?: return null
        undo.addLast(Step(e, 0, sealed = true))
        return e
    }

    fun clear() { undo.clear(); redo.clear() }

    private fun merge(a: Edit, b: Edit): Edit? {
        // Typing: pure insert right after the previous insert. Break on whitespace after a word
        // so undo goes word by word.
        if (a.removed.isEmpty() && b.removed.isEmpty() && b.start == a.start + a.inserted.length) {
            if (a.inserted.isNotEmpty() && a.inserted.last().isWhitespace() && !b.inserted.first().isWhitespace()) return null
            return Edit(a.start, "", a.inserted + b.inserted)
        }
        // IME composition: the new edit rewrites text inside what the last edit inserted.
        val aEnd = a.start + a.inserted.length
        if (b.start >= a.start && b.start + b.removed.length <= aEnd && b.start < aEnd &&
            a.inserted.regionMatches(b.start - a.start, b.removed, 0, b.removed.length)
        ) {
            val off = b.start - a.start
            val ins = a.inserted.substring(0, off) + b.inserted + a.inserted.substring(off + b.removed.length)
            return Edit(a.start, a.removed, ins)
        }
        // Backspace: pure delete ending where the previous delete started.
        if (a.inserted.isEmpty() && b.inserted.isEmpty() && b.start + b.removed.length == a.start) {
            return Edit(b.start, b.removed + a.removed, "")
        }
        // Forward delete at the same position.
        if (a.inserted.isEmpty() && b.inserted.isEmpty() && b.start == a.start) {
            return Edit(a.start, a.removed + b.removed, "")
        }
        return null
    }

    companion object {
        fun apply(text: String, e: Edit): String {
            require(text.regionMatches(e.start, e.removed, 0, e.removed.length)) { "Edit does not match text" }
            return text.substring(0, e.start) + e.inserted + text.substring(e.start + e.removed.length)
        }
    }
}
