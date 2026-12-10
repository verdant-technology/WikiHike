package margin.core.vault

/**
 * Resolves [[wikilink]] targets against vault-relative note paths, approximating Obsidian's
 * getFirstLinkpathDest: a path-like target matches by path (from the vault root, then from the
 * source note's folder); a bare name matches by file name, preferring the source's folder,
 * then the shortest path.
 */
object LinkResolver {
    fun resolve(target: String, fromRel: String, notes: List<String>): String? {
        val t = target.trim().removeSuffix(".md")
        if (t.isEmpty()) return null
        val fromDir = fromRel.substringBeforeLast('/', "")
        val byLower = notes.groupBy { it.lowercase() }
        fun exact(p: String) = byLower[(p + ".md").lowercase()]?.firstOrNull()
        if (t.contains('/')) {
            exact(t)?.let { return it }
            if (fromDir.isNotEmpty()) exact(normalize("$fromDir/$t"))?.let { return it }
        }
        val name = t.substringAfterLast('/').lowercase() + ".md"
        val candidates = notes.filter { it.substringAfterLast('/').lowercase() == name && (!t.contains('/') || it.lowercase().endsWith("/" + t.lowercase() + ".md")) }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(compareBy<String>({ it.substringBeforeLast('/', "") != fromDir }, { it.count { c -> c == '/' } }, { it.length }, { it })).first()
    }

    private fun normalize(p: String): String {
        val parts = ArrayList<String>()
        for (s in p.split('/')) when (s) { "", "." -> {}; ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1); else -> parts.add(s) }
        return parts.joinToString("/")
    }
}
