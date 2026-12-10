package app.margin.editor

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.text.Editable
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import margin.core.text.MarkdownStyle
import margin.core.text.MarkdownStyle.Kind

/** Marker so we only ever remove our own styling spans. */
interface MdSpan
private class MdStyle(s: Int) : StyleSpan(s), MdSpan
private class MdColor(c: Int) : ForegroundColorSpan(c), MdSpan
private class MdBack(c: Int) : BackgroundColorSpan(c), MdSpan
private class MdSize(f: Float) : RelativeSizeSpan(f), MdSpan
private class MdStrike : StrikethroughSpan(), MdSpan
private class MdMono : TypefaceSpan("monospace"), MdSpan

class MarkdownStyler(context: Context) {
    private val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val dim = if (dark) 0xFF7A7F7A.toInt() else 0xFF9A9A92.toInt()
    private val comment = if (dark) 0xFF6E8A7A.toInt() else 0xFF8AA595.toInt()
    private val link = if (dark) 0xFF9CCFB3.toInt() else 0xFF2E5A44.toInt()
    private val mark = if (dark) 0x553D6B4F else 0x55F2D46B

    fun apply(e: Editable) {
        for (s in e.getSpans(0, e.length, MdSpan::class.java)) e.removeSpan(s)
        val ranges = MarkdownStyle.compute(e.toString())
        for (r in ranges) {
            if (r.end <= r.start || r.end > e.length) continue
            for (span in spansFor(r.kind)) e.setSpan(span, r.start, r.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun spansFor(k: Kind): List<Any> = when (k) {
        Kind.H1 -> listOf(MdSize(1.45f), MdStyle(Typeface.BOLD))
        Kind.H2 -> listOf(MdSize(1.3f), MdStyle(Typeface.BOLD))
        Kind.H3 -> listOf(MdSize(1.18f), MdStyle(Typeface.BOLD))
        Kind.H4, Kind.H5, Kind.H6 -> listOf(MdSize(1.06f), MdStyle(Typeface.BOLD))
        Kind.BOLD -> listOf(MdStyle(Typeface.BOLD))
        Kind.ITALIC -> listOf(MdStyle(Typeface.ITALIC))
        Kind.STRIKE -> listOf(MdStrike())
        Kind.HIGHLIGHT -> listOf(MdBack(mark))
        Kind.CODE -> listOf(MdMono(), MdColor(dim))
        Kind.COMMENT -> listOf(MdColor(comment))
        Kind.FRONTMATTER -> listOf(MdColor(dim), MdSize(0.85f))
        Kind.MARKUP -> listOf(MdColor(dim))
        Kind.LINK -> listOf(MdColor(link))
        Kind.QUOTE -> listOf(MdColor(dim))
    }
}
