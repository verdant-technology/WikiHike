package app.margin.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.Scroller
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import margin.core.text.EditHistory

/**
 * The note editor. A plain EditText so long documents and per-range spans stay cheap.
 * The buffer is never modified except by the user or by undo/redo: styling is spans only.
 */
@SuppressLint("AppCompatCustomView")
class MarginEditText(context: Context) : EditText(context) {

    val history = EditHistory()

    /** Called after every buffer change, including undo/redo: (start, removedLen, insertedLen). */
    var onEdit: ((Int, Int, Int) -> Unit)? = null

    /** Single tap at a text offset. Return true to consume (the cursor will not move). */
    var onTapOffset: ((Int) -> Boolean)? = null

    /** The user scrolled by hand (drag or fling). */
    var onUserScroll: (() -> Unit)? = null

    var onHistoryChanged: (() -> Unit)? = null

    private var recording = true
    private var silent = false
    private var pendingStart = 0
    private var pendingRemoved = ""
    private var touching = false

    // TextView scrolls on drag but has no fling. These add momentum.
    private val scroller = Scroller(context)
    private var velocity: VelocityTracker? = null
    private val viewConfig = ViewConfiguration.get(context)
    private var downY = 0f
    private var stoppedFling = false

    private val handler = Handler(Looper.getMainLooper())
    private val styler = MarkdownStyler(context)
    private val restyle = Runnable { styler.apply(editableText) }

    private val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val sentenceSpan = BackgroundColorSpan(if (dark) 0x2E9CCFB3 else 0x262E5A44)
    private val wordSpan = BackgroundColorSpan(if (dark) 0x889CCFB3.toInt() else 0x66E0A040)

    private val watcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
            pendingStart = start
            pendingRemoved = s.subSequence(start, start + count).toString()
        }
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
            if (silent) return
            val inserted = s.subSequence(start, start + count).toString()
            if (recording) {
                history.record(EditHistory.Edit(pendingStart, pendingRemoved, inserted))
                onHistoryChanged?.invoke()
            }
            onEdit?.invoke(start, before, count)
        }
        override fun afterTextChanged(s: Editable) {
            if (silent) return
            handler.removeCallbacks(restyle)
            handler.postDelayed(restyle, 250)
        }
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val cb = onTapOffset ?: return false
            return cb(getOffsetForPosition(e.x, e.y))
        }
    })

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setHorizontallyScrolling(false)
        isVerticalScrollBarEnabled = true
        setLineSpacing(0f, 1.25f)
        addTextChangedListener(watcher)
        // TextView.computeScroll drives this scroller; it also makes cursor-follow scrolls smooth.
        setScroller(scroller)
    }

    /** Replace the whole buffer (open or reload a note). Not recorded and not reported as an edit. */
    fun setDocument(text: String, selection: Int = 0) {
        silent = true
        setText(text)
        silent = false
        history.clear()
        onHistoryChanged?.invoke()
        styler.apply(editableText)
        setSelection(selection.coerceIn(0, text.length))
    }

    /** The buffer as a String. This is exactly what is written on save. */
    fun bufferText(): String = editableText.toString()

    fun undo() = applyHistory(history.undo())
    fun redo() = applyHistory(history.redo())

    private fun applyHistory(e: EditHistory.Edit?) {
        e ?: return
        recording = false
        try {
            editableText.replace(e.start, e.start + e.removed.length, e.inserted)
        } finally {
            recording = true
        }
        setSelection((e.start + e.inserted.length).coerceAtMost(length()))
        onHistoryChanged?.invoke()
    }

    private var fontKey: Pair<String?, Float>? = null

    /** Only touches the view when the font actually changes: a change forces a relayout, and
     *  after a relayout TextView scrolls the cursor back into view. */
    fun setFont(kind: String?, sizeSp: Float) {
        if (fontKey == kind to sizeSp) return
        fontKey = kind to sizeSp
        typeface = when (kind) { "mono" -> Typeface.MONOSPACE; "sans" -> Typeface.SANS_SERIF; else -> Typeface.SERIF }
        textSize = sizeSp
    }

    /** Read-aloud highlight. Ranges are source offsets; null clears. */
    fun setReadingHighlight(sentence: IntRange?, word: IntRange?) {
        val e = editableText
        place(e, sentenceSpan, sentence)
        place(e, wordSpan, word)
    }

    private fun place(e: Editable, span: BackgroundColorSpan, r: IntRange?) {
        if (r == null || r.isEmpty() || r.first >= e.length) { e.removeSpan(span); return }
        val s = r.first.coerceIn(0, e.length)
        val end = (r.last + 1).coerceIn(s, e.length)
        if (e.getSpanStart(span) != s || e.getSpanEnd(span) != end) e.setSpan(span, s, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                downY = event.y
                // A touch during a fling only stops it; it should not also move the cursor.
                stoppedFling = !scroller.isFinished
                scroller.forceFinished(true)
                velocity?.recycle()
                velocity = VelocityTracker.obtain()
            }
        }
        velocity?.addMovement(event)

        if (event.actionMasked == MotionEvent.ACTION_UP) {
            touching = false
            // Judge by finger travel, not by whether the text moved. Long-press drag-select
            // can travel too; leave that gesture to TextView.
            val scrolled = kotlin.math.abs(event.y - downY) > viewConfig.scaledTouchSlop && !hasSelection()
            if (scrolled) fling()
            velocity?.recycle(); velocity = null
            if (scrolled || stoppedFling) {
                // The gesture was a scroll or a fling stop: no tap, no cursor move.
                withCancel(event) { gestures.onTouchEvent(it); super.onTouchEvent(it) }
                return true
            }
        } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
            touching = false
            velocity?.recycle(); velocity = null
        }

        val consumed = gestures.onTouchEvent(event)
        if (consumed && event.actionMasked == MotionEvent.ACTION_UP) {
            withCancel(event) { super.onTouchEvent(it) }
            return true
        }
        return super.onTouchEvent(event)
    }

    private inline fun withCancel(e: MotionEvent, block: (MotionEvent) -> Unit) {
        val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
        try { block(c) } finally { c.recycle() }
    }

    /** Where the current fling will stop, or null if none is running. For tests. */
    internal val flingTargetY: Int? get() = if (scroller.isFinished) null else scroller.finalY

    private fun fling() {
        val vt = velocity ?: return
        vt.computeCurrentVelocity(1000, viewConfig.scaledMaximumFlingVelocity.toFloat())
        val vy = -vt.yVelocity.toInt()
        if (kotlin.math.abs(vy) < viewConfig.scaledMinimumFlingVelocity) return
        val l = layout ?: return
        val maxY = (l.height + totalPaddingTop + totalPaddingBottom - height).coerceAtLeast(0)
        scroller.fling(0, scrollY, 0, vy, 0, 0, 0, maxY)
        postInvalidateOnAnimation()
    }

    override fun onScrollChanged(horiz: Int, vert: Int, oldHoriz: Int, oldVert: Int) {
        super.onScrollChanged(horiz, vert, oldHoriz, oldVert)
        if (touching && vert != oldVert) onUserScroll?.invoke()
    }

    /** Scroll so source offset [offset] sits in the upper third of the view, if it is off screen. */
    fun keepInView(offset: Int) {
        val l = layout ?: return
        val line = l.getLineForOffset(offset.coerceIn(0, length()))
        val top = l.getLineTop(line)
        val bottom = l.getLineBottom(line)
        val viewTop = scrollY
        val viewBottom = scrollY + height - totalPaddingTop - totalPaddingBottom
        if (top < viewTop || bottom > viewBottom - height / 5) {
            scroller.forceFinished(true)
            val target = (top - height / 3).coerceAtLeast(0)
            val max = (l.height - (height - totalPaddingTop - totalPaddingBottom)).coerceAtLeast(0)
            scrollTo(0, target.coerceAtMost(max))
        }
    }
}
