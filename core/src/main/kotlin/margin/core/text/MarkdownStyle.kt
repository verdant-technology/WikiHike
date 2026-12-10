package margin.core.text

/** Light source-mode styling. Produces ranges only; the editor maps them to spans. */
object MarkdownStyle {
    enum class Kind { H1, H2, H3, H4, H5, H6, BOLD, ITALIC, STRIKE, HIGHLIGHT, CODE, COMMENT, FRONTMATTER, MARKUP, LINK, QUOTE }

    data class Range(val start: Int, val end: Int, val kind: Kind)

    private val FRONTMATTER = Regex("""\A---\r?\n.*?\r?\n---[ \t]*(\r?\n|\z)""", RegexOption.DOT_MATCHES_ALL)
    private val FENCE = Regex("""(?m)^[ \t]*(```+|~~~+).*?(\r?\n[ \t]*\1[^\r\n]*|\z)""", RegexOption.DOT_MATCHES_ALL)
    private val MD_COMMENT = Regex("""%%.*?(%%|\z)""", RegexOption.DOT_MATCHES_ALL)
    private val HTML_COMMENT = Regex("""<!--.*?(-->|\z)""", RegexOption.DOT_MATCHES_ALL)
    private val HEADING = Regex("""(?m)^(#{1,6})[ \t]+[^\r\n]*""")
    private val QUOTE = Regex("""(?m)^[ \t]*(>[ \t]?)+""")
    private val LIST = Regex("""(?m)^[ \t]*([-*+]|\d{1,9}[.)])(?=[ \t])""")
    private val INLINE_CODE = Regex("""`[^`\r\n]+`""")
    private val BOLD = Regex("""(\*\*|__)(?=\S)([^\r\n]+?)(?<=\S)\1""")
    private val ITALIC_STAR = Regex("""(?<![*\\])\*(?=[^\s*])([^*\r\n]+?)(?<=[^\s*])\*(?!\*)""")
    private val ITALIC_UNDER = Regex("""(?<![\w\\])_(?=[^\s_])([^_\r\n]+?)(?<=[^\s_])_(?!\w)""")
    private val STRIKE = Regex("""~~(?=\S)([^\r\n]+?)(?<=\S)~~""")
    private val HIGHLIGHT = Regex("""==(?=\S)([^\r\n]+?)(?<=\S)==""")
    private val WIKILINK = Regex("""!?\[\[([^\]\r\n]+)]]""")
    private val MDLINK = Regex("""!?\[([^\]\r\n]+)]\(([^)\r\n]+)\)""")

    fun compute(text: String): List<Range> {
        val out = ArrayList<Range>()
        val blocked = BooleanArray(text.length)
        fun block(a: Int, b: Int) { for (k in a until b) blocked[k] = true }
        fun free(a: Int) = a < blocked.size && !blocked[a]

        FRONTMATTER.find(text)?.let { out.add(Range(0, it.range.last + 1, Kind.FRONTMATTER)); block(0, it.range.last + 1) }
        for (m in FENCE.findAll(text)) if (free(m.range.first)) { out.add(Range(m.range.first, m.range.last + 1, Kind.CODE)); block(m.range.first, m.range.last + 1) }
        for (re in listOf(MD_COMMENT, HTML_COMMENT)) for (m in re.findAll(text)) if (free(m.range.first)) {
            out.add(Range(m.range.first, m.range.last + 1, Kind.COMMENT)); block(m.range.first, m.range.last + 1)
        }
        for (m in INLINE_CODE.findAll(text)) if (free(m.range.first)) { out.add(Range(m.range.first, m.range.last + 1, Kind.CODE)); block(m.range.first, m.range.last + 1) }

        for (m in HEADING.findAll(text)) if (free(m.range.first)) {
            val level = m.groupValues[1].length
            out.add(Range(m.range.first, m.range.last + 1, Kind.entries[level - 1]))
            out.add(Range(m.range.first, m.range.first + level, Kind.MARKUP))
        }
        for (m in QUOTE.findAll(text)) if (free(m.range.first)) out.add(Range(m.range.first, m.range.last + 1, Kind.MARKUP))
        for (m in LIST.findAll(text)) if (free(m.range.first)) { val g = m.groups[1]!!.range; out.add(Range(g.first, g.last + 1, Kind.MARKUP)) }

        fun delimited(re: Regex, kind: Kind, delim: Int) {
            for (m in re.findAll(text)) if (free(m.range.first)) {
                val s = m.range.first; val e = m.range.last + 1
                out.add(Range(s, e, kind))
                out.add(Range(s, s + delim, Kind.MARKUP)); out.add(Range(e - delim, e, Kind.MARKUP))
            }
        }
        delimited(BOLD, Kind.BOLD, 2)
        delimited(ITALIC_STAR, Kind.ITALIC, 1)
        delimited(ITALIC_UNDER, Kind.ITALIC, 1)
        delimited(STRIKE, Kind.STRIKE, 2)
        delimited(HIGHLIGHT, Kind.HIGHLIGHT, 2)

        for (m in WIKILINK.findAll(text)) if (free(m.range.first)) {
            val inner = m.groups[1]!!.range
            out.add(Range(m.range.first, inner.first, Kind.MARKUP))
            out.add(Range(inner.first, inner.last + 1, Kind.LINK))
            out.add(Range(inner.last + 1, m.range.last + 1, Kind.MARKUP))
        }
        for (m in MDLINK.findAll(text)) if (free(m.range.first)) {
            val t = m.groups[1]!!.range
            out.add(Range(m.range.first, t.first, Kind.MARKUP))
            out.add(Range(t.first, t.last + 1, Kind.LINK))
            out.add(Range(t.last + 1, m.range.last + 1, Kind.MARKUP))
        }
        return out
    }

    /** The wikilink target under [offset], without alias, heading or block parts. */
    fun wikilinkAt(text: String, offset: Int): String? {
        val lineStart = text.lastIndexOfAny(charArrayOf('\n', '\r'), (offset - 1).coerceAtLeast(0)).let { if (it < 0 || offset == 0) 0 else it + 1 }
        var lineEnd = text.indexOfAny(charArrayOf('\n', '\r'), offset)
        if (lineEnd < 0) lineEnd = text.length
        for (m in WIKILINK.findAll(text.substring(lineStart, lineEnd))) {
            val s = lineStart + m.range.first; val e = lineStart + m.range.last + 1
            if (offset in s until e) return m.groupValues[1].substringBefore('|').substringBefore('#').substringBefore('^').trim()
        }
        return null
    }
}
