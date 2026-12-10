package margin.core.speech

/**
 * Turns markdown source into the text that should be spoken, with a map back to the source.
 *
 * spokenText[i] came from source offset toSource[i]. Synthetic characters (the space that
 * joins two soft-wrapped lines, the "\n" between blocks) map to the source character that
 * caused them. Blocks never share a sentence; each carries the pause to insert after it.
 */
class Projection(
    val spokenText: String,
    val toSource: IntArray,
    val blocks: List<Block>,
    val sourceLength: Int,
) {
    enum class Kind(val pauseAfterMs: Int) { PARAGRAPH(350), HEADING(550), LIST_ITEM(200), QUOTE(350) }

    /** [start, end) in spokenText. */
    data class Block(val start: Int, val end: Int, val kind: Kind)

    /** Source offset for spoken offset [i]; i == length maps past the last spoken char. */
    fun source(i: Int): Int = when {
        toSource.isEmpty() -> 0
        i >= toSource.size -> toSource.last() + 1
        else -> toSource[i]
    }

    /** Source range [start, end) covering spoken range [s, e). */
    fun sourceRange(s: Int, e: Int): IntRange {
        if (e <= s) return source(s) until source(s)
        return toSource[s] until (toSource[e - 1] + 1)
    }

    /** First spoken offset whose source offset is >= [src]. */
    fun spokenAtOrAfter(src: Int): Int {
        var lo = 0; var hi = toSource.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (toSource[mid] < src) lo = mid + 1 else hi = mid }
        return lo
    }
}

object SpeechProjection {

    fun project(src: String): Projection = Scanner(src).run()

    private class Scanner(val src: String) {
        val n = src.length
        val skip = BooleanArray(n)
        /** Subset of [skip]: frontmatter and fenced code, which act as block breaks. */
        val blockSkip = BooleanArray(n)
        val out = StringBuilder(n)
        var map = IntArray(maxOf(16, n))
        val blocks = ArrayList<Projection.Block>()

        var blockStart = -1
        var blockKind = Projection.Kind.PARAGRAPH

        fun run(): Projection {
            markBlocksToSkip()
            markComments()
            lines()
            closeBlock(n)
            // Drop a trailing separator.
            if (out.isNotEmpty() && out.last() == '\n') out.setLength(out.length - 1)
            return Projection(out.toString(), map.copyOf(out.length), blocks, n)
        }

        // ---- output ---------------------------------------------------------------------

        fun put(c: Char, srcIdx: Int) {
            if (out.length == map.size) map = map.copyOf(map.size * 2)
            map[out.length] = srcIdx
            out.append(c)
        }

        fun lastOut(): Char? = if (blockStart >= 0 && out.length > blockStart) out.last() else null

        fun emit(c: Char, srcIdx: Int) {
            if (blockStart < 0) openBlock(Projection.Kind.PARAGRAPH)
            if (isSpace(c)) {
                val last = lastOut()
                if (last == null || last == ' ') return // collapse, no leading space
                put(' ', srcIdx)
            } else {
                put(c, srcIdx)
            }
        }

        fun openBlock(kind: Projection.Kind) {
            if (blockStart >= 0) return
            blockStart = out.length
            blockKind = kind
        }

        /** Ends the current block. [srcIdx] is where the break happened in source. */
        fun closeBlock(srcIdx: Int) {
            if (blockStart < 0) return
            while (out.length > blockStart && out.last() == ' ') out.setLength(out.length - 1)
            if (out.length > blockStart && hasSpeakable(blockStart, out.length)) {
                blocks.add(Projection.Block(blockStart, out.length, blockKind))
                put('\n', minOf(srcIdx, maxOf(n - 1, 0)))
            } else {
                out.setLength(blockStart)
            }
            blockStart = -1
        }

        fun hasSpeakable(a: Int, b: Int): Boolean {
            for (i in a until b) if (Character.isLetterOrDigit(out[i])) return true
            // Emoji-only or symbol-only blocks still count if non-punctuation symbols exist.
            for (i in a until b) {
                val t = Character.getType(out[i])
                if (t == Character.OTHER_SYMBOL.toInt() || t == Character.SURROGATE.toInt()) return true
            }
            return false
        }

        // ---- block-level skips ------------------------------------------------------------

        fun lineEnd(i: Int): Int { var j = i; while (j < n && src[j] != '\n' && src[j] != '\r') j++; return j }
        fun nextLine(i: Int): Int { var j = lineEnd(i); if (j < n && src[j] == '\r') j++; if (j < n && src[j] == '\n') j++; return j }

        fun markBlocksToSkip() {
            var i = 0
            // YAML frontmatter: first line exactly "---".
            if (lineText(0) == "---") {
                var j = nextLine(0)
                while (j < n) {
                    val t = lineText(j)
                    if (t == "---" || t == "...") { val e = nextLine(j); mark(0, e, block = true); i = e; break }
                    j = nextLine(j)
                }
            }
            // Fenced code: ``` or ~~~ (3+), closed by the same char run at least as long.
            while (i < n) {
                val t = lineText(i).trimStart()
                val fence = fenceOf(t)
                if (fence != null) {
                    var j = nextLine(i)
                    var end = n
                    while (j < n) {
                        val u = lineText(j).trimStart()
                        if (u.startsWith(fence) && u.trimEnd().all { it == fence[0] }) { end = nextLine(j); break }
                        j = nextLine(j)
                    }
                    mark(i, end, block = true)
                    i = end
                } else {
                    i = nextLine(i)
                }
            }
        }

        fun fenceOf(t: String): String? {
            if (t.length < 3) return null
            val c = t[0]
            if (c != '`' && c != '~') return null
            var k = 0
            while (k < t.length && t[k] == c) k++
            return if (k >= 3) c.toString().repeat(k) else null
        }

        fun lineText(i: Int) = src.substring(i, lineEnd(i))

        fun mark(a: Int, b: Int, block: Boolean = false) {
            for (k in a until minOf(b, n)) { skip[k] = true; if (block) blockSkip[k] = true }
        }

        /** %% Obsidian comments %% and <!-- HTML comments -->. Unclosed runs to the end. */
        fun markComments() {
            var i = 0
            while (i < n) {
                if (skip[i]) { i++; continue }
                if (src.startsWith("%%", i)) {
                    val e = src.indexOf("%%", i + 2).let { if (it < 0) n else it + 2 }
                    mark(i, e); i = e; continue
                }
                if (src.startsWith("<!--", i)) {
                    val e = src.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                    mark(i, e); i = e; continue
                }
                i++
            }
        }

        // ---- lines ------------------------------------------------------------------------

        private val HR = Regex("""^ {0,3}([-*_])( *\1){2,} *$""")
        private val SETEXT = Regex("""^ {0,3}=+ *$""")
        private val TABLE_SEP = Regex("""^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$""")
        private val LIST = Regex("""^([-*+]|\d{1,9}[.)])(\s+|$)""")
        private val CALLOUT = Regex("""^\[![^\]]+][+-]?\s*""")
        private val TASK = Regex("""^\[.]\s+""")

        fun lines() {
            var i = 0
            while (i < n) {
                val e = lineEnd(i)
                line(i, e)
                i = nextLine(i)
            }
        }

        fun line(a: Int, e: Int) {
            // Lines with nothing visible: blank lines and fenced code/frontmatter end the
            // paragraph; a line holding only a comment does not (Obsidian joins around it).
            if (e == a) { closeBlock(a); return }
            var visible = false; var code = false; var comment = false
            for (k in a until e) {
                if (skip[k]) { if (blockSkip[k]) code = true else comment = true }
                else if (!isSpace(src[k])) visible = true
            }
            if (!visible) { if (code || !comment) closeBlock(a); return }

            var p = a
            // Indentation.
            while (p < e && (src[p] == ' ' || src[p] == '\t')) p++

            // Blockquote markers, possibly nested ("> > ").
            var quote = false
            while (p < e && src[p] == '>' && !skip[p]) {
                quote = true; p++
                if (p < e && src[p] == ' ') p++
                while (p < e && (src[p] == ' ' || src[p] == '\t')) p++
            }
            var rest = src.substring(p, e)

            // Obsidian callout header: "> [!note]- Title". Drop the marker; the title stands alone.
            if (quote) {
                val callout = CALLOUT.find(rest)
                if (callout != null) {
                    closeBlock(a)
                    openBlock(Projection.Kind.HEADING)
                    inline(p + callout.value.length, e)
                    closeBlock(e)
                    return
                }
            }

            if (rest.isBlank()) { closeBlock(a); return }
            if (HR.matches(rest) || SETEXT.matches(rest) || TABLE_SEP.matches(rest)) { closeBlock(a); return }

            val heading = Regex("""^(#{1,6})(\s+|$)""").find(rest)
            if (heading != null) {
                closeBlock(a)
                openBlock(Projection.Kind.HEADING)
                var c = p + heading.value.length
                // Optional closing #'s.
                var end = e
                val trimmed = src.substring(c, e).trimEnd()
                val closing = Regex("""\s#+$""").find(trimmed)
                if (closing != null) end = c + closing.range.first
                inline(c, end)
                closeBlock(e)
                return
            }

            val list = LIST.find(rest)
            if (list != null) {
                closeBlock(a)
                openBlock(Projection.Kind.LIST_ITEM)
                p += list.value.length
                TASK.find(src.substring(p, e))?.let { p += it.value.length }
                inline(p, e)
                return
            }

            if (blockStart >= 0) {
                if (quote != (blockKind == Projection.Kind.QUOTE) && blockKind != Projection.Kind.LIST_ITEM) {
                    closeBlock(a)
                } else {
                    emit(' ', maxOf(a - 1, 0)) // soft line break, mapped to the newline
                }
            }
            if (blockStart < 0) openBlock(if (quote) Projection.Kind.QUOTE else Projection.Kind.PARAGRAPH)
            inline(p, e)
        }

        // ---- inline -----------------------------------------------------------------------

        fun inline(a: Int, b: Int) {
            var i = a
            while (i < b) {
                if (skip[i]) { i++; continue }
                val c = src[i]
                when {
                    c == '\\' && i + 1 < b && isAsciiPunct(src[i + 1]) -> { emit(src[i + 1], i + 1); i += 2 }

                    src.startsWith("![[", i) -> { i = closeOf(i + 3, b, "]]")?.plus(2) ?: run { emit(c, i); i + 1 } }

                    src.startsWith("[[", i) -> {
                        val close = closeOf(i + 2, b, "]]")
                        if (close == null) { emit(c, i); i++ } else { wikilink(i + 2, close); i = close + 2 }
                    }

                    c == '!' && i + 1 < b && src[i + 1] == '[' -> {
                        val link = mdLink(i + 1, b)
                        if (link != null) i = link.second else { emit(c, i); i++ }
                    }

                    c == '[' -> {
                        if (i + 1 < b && src[i + 1] == '^') { // footnote reference
                            val close = src.indexOf(']', i)
                            if (close in 0 until b) { i = close + 1; continue }
                        }
                        val link = mdLink(i, b)
                        if (link != null) { inline(i + 1, link.first); i = link.second } else { emit(c, i); i++ }
                    }

                    c == '<' -> {
                        val m = HTML_TAG.matchAt(src, i)
                        if (m != null && m.range.last < b) {
                            val inner = m.value
                            if (inner.startsWith("<http")) inline(i + 1, m.range.last) // autolink: speak the URL
                            i = m.range.last + 1
                        } else { emit(c, i); i++ }
                    }

                    c == '*' -> i++
                    c == '\uFEFF' -> i++ // byte order mark
                    c == '_' -> {
                        val prev = if (i > a) src[i - 1] else ' '
                        val next = if (i + 1 < b) src[i + 1] else ' '
                        if (Character.isLetterOrDigit(prev) && Character.isLetterOrDigit(next)) emit(c, i)
                        i++
                    }
                    src.startsWith("~~", i) -> i += 2
                    src.startsWith("==", i) -> i += 2
                    c == '`' -> i++

                    c == '#' -> {
                        val prev = if (i > a) src[i - 1] else ' '
                        val next = if (i + 1 < b) src[i + 1] else ' '
                        // A #tag: drop the hash, speak the word. "#1" keeps its hash.
                        if (isSpace(prev) && Character.isLetter(next)) i++ else { emit(c, i); i++ }
                    }

                    c == '^' && isBlockId(i, b) -> i = b

                    else -> { emit(c, i); i++ }
                }
            }
        }

        fun wikilink(a: Int, b: Int) {
            // [[target#heading^block|alias]]
            val pipe = src.indexOf('|', a).takeIf { it in a until b }
            if (pipe != null) { inline(pipe + 1, b); return }
            var i = a
            while (i < b) {
                val c = src[i]
                when (c) {
                    '#' -> { emit(' ', i); i++ } // "Note#Heading" -> "Note Heading"
                    '^' -> i = b
                    else -> { if (!skip[i]) emit(c, i); i++ }
                }
            }
        }

        /** For "[text](url)" starting at [open] ('['), returns (closeBracket, indexAfterParen). */
        fun mdLink(open: Int, b: Int): Pair<Int, Int>? {
            var depth = 0
            var j = open
            while (j < b) {
                val c = src[j]
                if (c == '\\') { j += 2; continue }
                if (c == '[') depth++
                if (c == ']') { depth--; if (depth == 0) break }
                j++
            }
            if (j >= b || j + 1 >= b || src[j + 1] != '(') return null
            var k = j + 2
            var pd = 1
            while (k < b) {
                val c = src[k]
                if (c == '(') pd++
                if (c == ')') { pd--; if (pd == 0) return j to k + 1 }
                k++
            }
            return null
        }

        fun closeOf(from: Int, b: Int, token: String): Int? = src.indexOf(token, from).takeIf { it in from until b }

        fun isBlockId(i: Int, b: Int): Boolean {
            if (i == 0 || !isSpace(src[i - 1])) return false
            var j = i + 1
            if (j >= b) return false
            while (j < b && (src[j].isLetterOrDigit() || src[j] == '-')) j++
            while (j < b && isSpace(src[j])) j++
            return j == b
        }

        companion object {
            val HTML_TAG = Regex("""</?[A-Za-z][^>\n]*>""")
        }
    }

    internal fun isSpace(c: Char) = c == ' ' || c == '\t' || c == ' ' || c == ' ' || c == ' ' || c == '　'
    internal fun isAsciiPunct(c: Char) = c in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
}
