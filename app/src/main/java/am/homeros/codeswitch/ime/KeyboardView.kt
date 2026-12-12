package am.homeros.codeswitch.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import am.homeros.codeswitch.engine.GestureDecoder
import kotlin.math.abs
import kotlin.math.hypot

enum class ShiftState { OFF, ON, LOCK }

@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onKey(key: Key)
        /** Return true if the long press was handled (then the tap is not sent). */
        fun onLongPress(key: Key): Boolean
        fun onDeleteRepeat()
        /** Finger slid along the space bar: move the cursor by [steps] characters. */
        fun onCursor(steps: Int)
        /** Finger slid left from the delete key: delete one more word. */
        fun onDeleteWord()
        /** Swipe typing finished. */
        fun onGesture(path: List<GestureDecoder.P>)
    }

    var haptics = true
    var swipeTyping = true
    var theme: KbTheme = KbTheme.DARK
        set(v) { field = v; applyTheme(); invalidate() }
    var enterLabel = "⏎"
        set(v) { field = v; invalidate() }
    var spaceLabel = ""
        set(v) { field = v; invalidate() }
    var shift = ShiftState.OFF
        set(v) { field = v; invalidate() }
    var layout: KbLayout = Layouts.byId(Layouts.ID_EN)
        set(v) { if (field !== v) { field = v; requestLayout(); layoutKeys(); invalidate() } }

    private val dp = resources.displayMetrics.density
    private val rowHeight get() = (if (layout.rows.size >= 5) 48f else 54f) * dp
    private val padTop = 4f * dp
    private val padBottom = 6f * dp
    private val gapX = 4f * dp
    private val gapY = 7f * dp

    private class Placed(val key: Key, val rect: RectF, val row: Int)
    private val placed = ArrayList<Placed>()
    var keyWidth = 1f
        private set

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val funcPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 22f * dp }
    private val enterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 20f * dp }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 14f * dp }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; textSize = 10f * dp }
    private val spacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 12f * dp; typeface = Typeface.DEFAULT }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6f * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun applyTheme() {
        keyPaint.color = theme.key
        funcPaint.color = theme.func
        pressedPaint.color = theme.pressed
        accentPaint.color = theme.accent
        previewPaint.color = theme.func or 0xFF000000.toInt()
        textPaint.color = theme.text
        smallPaint.color = theme.text
        enterPaint.color = theme.enterText
        hintPaint.color = theme.hint
        spacePaint.color = theme.hint
        trailPaint.color = (theme.accent and 0x00FFFFFF) or 0xCC000000.toInt()
    }

    init { applyTheme() }

    // ---------------------------------------------------------------- touch state
    private enum class Mode { NONE, KEY, CURSOR, DELWORD, GESTURE }
    private var mode = Mode.NONE
    private val uiHandler = Handler(Looper.getMainLooper())
    private var pressed: Placed? = null
    private var pressedSent = false
    private var longFired = false
    private var repeating = false
    private var pressedPointer = -1
    private var startX = 0f
    private var startY = 0f
    private var anchorX = 0f
    private val gesture = ArrayList<GestureDecoder.P>()
    private val trail = Path()

    private val longPressRunnable = Runnable {
        val p = pressed ?: return@Runnable
        if (mode != Mode.KEY) return@Runnable
        when (p.key.code) {
            Layouts.DELETE -> { repeating = true; longFired = true; uiHandler.post(repeatRunnable) }
            else -> if (listener.onLongPress(p.key)) { longFired = true; haptic(); invalidate() }
        }
    }
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (!repeating) return
            listener.onDeleteRepeat()
            uiHandler.postDelayed(this, 55)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (padTop + padBottom + rowHeight * layout.rows.size).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutKeys()

    private fun layoutKeys() {
        placed.clear()
        val w = width.toFloat()
        if (w <= 0f) return
        val unit = (w - gapX) / layout.units
        keyWidth = unit
        layout.rows.forEachIndexed { r, row ->
            val rowUnits = row.sumOf { it.width.toDouble() }.toFloat()
            var x = gapX / 2 + (layout.units - rowUnits) / 2f * unit
            val top = padTop + r * rowHeight
            for (k in row) {
                val kw = k.width * unit
                placed.add(Placed(k, RectF(x + gapX / 2, top + gapY / 2, x + kw - gapX / 2, top + rowHeight - gapY / 2), r))
                x += kw
            }
        }
    }

    /** Centres of the letter keys (lower case), for the swipe decoder. */
    fun letterCenters(): Map<Char, GestureDecoder.P> {
        val m = HashMap<Char, GestureDecoder.P>()
        for (p in placed) {
            val k = p.key
            if (k.code == 0 && !k.func && k.out.length == 1 && k.out[0].isLetter())
                m[k.out[0].lowercaseChar()] = GestureDecoder.P(p.rect.centerX(), p.rect.centerY())
        }
        return m
    }

    private fun keyAt(x: Float, y: Float): Placed? {
        if (placed.isEmpty()) return null
        val row = ((y - padTop) / rowHeight).toInt().coerceIn(0, layout.rows.size - 1)
        var best: Placed? = null
        var bestD = Float.MAX_VALUE
        for (p in placed) {
            if (p.row != row) continue
            val d = when {
                x < p.rect.left -> p.rect.left - x
                x > p.rect.right -> x - p.rect.right
                else -> 0f
            }
            if (d < bestD) { bestD = d; best = p }
        }
        return best
    }

    private fun haptic() {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun press(p: Placed?, x: Float, y: Float) {
        pressed = p
        pressedSent = false
        longFired = false
        repeating = false
        uiHandler.removeCallbacks(longPressRunnable)
        mode = if (p == null) Mode.NONE else Mode.KEY
        startX = x; startY = y
        gesture.clear(); trail.reset()
        gesture.add(GestureDecoder.P(x, y))
        if (p == null) return
        haptic()
        val k = p.key
        if (k.code == Layouts.DELETE) uiHandler.postDelayed(longPressRunnable, 380)
        else if (k.alt != null || k.code == Layouts.SPACE || k.code == Layouts.LANG || k.code == Layouts.SHIFT)
            uiHandler.postDelayed(longPressRunnable, 400)
        invalidate()
    }

    private fun release() {
        val p = pressed
        uiHandler.removeCallbacks(longPressRunnable)
        repeating = false
        when (mode) {
            Mode.KEY -> if (p != null && !pressedSent && !longFired) listener.onKey(p.key)
            Mode.GESTURE -> if (gesture.size >= 2) listener.onGesture(ArrayList(gesture))
            else -> {}
        }
        mode = Mode.NONE
        pressed = null
        trail.reset()
        invalidate()
    }

    private fun onMoveTo(x: Float, y: Float) {
        val p = pressed ?: return
        val k = p.key
        when (mode) {
            Mode.KEY -> {
                if (longFired) return
                val dx = x - startX
                when {
                    k.code == Layouts.SPACE && abs(dx) > 14f * dp -> {
                        uiHandler.removeCallbacks(longPressRunnable); mode = Mode.CURSOR; anchorX = x
                    }
                    k.code == Layouts.DELETE && dx < -28f * dp -> {
                        uiHandler.removeCallbacks(longPressRunnable); repeating = false
                        mode = Mode.DELWORD; anchorX = x; listener.onDeleteWord(); haptic()
                    }
                    swipeTyping && layout.letters && k.code == 0 && !k.func &&
                        hypot(x - startX, y - startY) > keyWidth * 0.9f -> {
                        uiHandler.removeCallbacks(longPressRunnable)
                        mode = Mode.GESTURE
                        gesture.add(GestureDecoder.P(x, y))
                        trail.moveTo(startX, startY); trail.lineTo(x, y)
                        invalidate()
                    }
                    !swipeTyping && k.code == 0 && !p.rect.contains(x, y) && abs(y - p.rect.centerY()) < rowHeight * 1.2f -> {
                        // Finger slid to a neighbour before lifting: follow it.
                        keyAt(x, y)?.let { if (it.key.code == 0) { pressed = it; uiHandler.removeCallbacks(longPressRunnable); invalidate() } }
                    }
                }
            }
            Mode.CURSOR -> {
                val step = 11f * dp
                var moved = 0
                while (x - anchorX > step) { anchorX += step; moved++ }
                while (anchorX - x > step) { anchorX -= step; moved-- }
                if (moved != 0) listener.onCursor(moved)
            }
            Mode.DELWORD -> {
                val step = 42f * dp
                while (anchorX - x > step) { anchorX -= step; listener.onDeleteWord(); haptic() }
            }
            Mode.GESTURE -> {
                val last = gesture.last()
                if (hypot(x - last.x, y - last.y) > 3f * dp) {
                    gesture.add(GestureDecoder.P(x, y))
                    trail.lineTo(x, y)
                    invalidate()
                }
            }
            Mode.NONE -> {}
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedPointer = e.getPointerId(0); press(keyAt(e.x, e.y), e.x, e.y) }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (mode == Mode.KEY || mode == Mode.NONE) {
                    // Fast two-thumb typing: finish the previous key, start the new one.
                    release()
                    val i = e.actionIndex
                    pressedPointer = e.getPointerId(i)
                    press(keyAt(e.getX(i), e.getY(i)), e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pressedPointer)
                if (i >= 0) {
                    for (h in 0 until e.historySize) onMoveTo(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                    onMoveTo(e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP -> release()
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pressedPointer) release()
            MotionEvent.ACTION_CANCEL -> {
                uiHandler.removeCallbacks(longPressRunnable); repeating = false
                mode = Mode.NONE; pressed = null; trail.reset(); invalidate()
            }
        }
        return true
    }

    private fun shownLabel(k: Key): String {
        if (k.func || k.code != 0) return k.label
        return if (shift != ShiftState.OFF && layout.letters) upper(k.label, shift) else k.label
    }

    override fun onDraw(canvas: Canvas) {
        val r = 7f * dp
        for (p in placed) {
            val k = p.key
            val isPressed = p === pressed && mode == Mode.KEY
            val paint = when {
                isPressed -> pressedPaint
                k.code == Layouts.ENTER -> accentPaint
                k.code == Layouts.SHIFT && shift != ShiftState.OFF -> pressedPaint
                k.code == Layouts.SPACE && p === pressed && mode == Mode.CURSOR -> pressedPaint
                k.func -> funcPaint
                else -> keyPaint
            }
            canvas.drawRoundRect(p.rect, r, r, paint)
            val cx = p.rect.centerX()
            val label = when (k.code) {
                Layouts.SHIFT -> when (shift) { ShiftState.LOCK -> "⇪"; ShiftState.ON -> "⬆"; else -> "⇧" }
                Layouts.ENTER -> enterLabel
                Layouts.SPACE -> if (p === pressed && mode == Mode.CURSOR) "◀  ▶" else spaceLabel
                else -> shownLabel(k)
            }
            val tp = when {
                k.code == Layouts.SPACE -> spacePaint
                k.code == Layouts.ENTER -> enterPaint
                label.length > 2 -> smallPaint
                else -> textPaint
            }
            val cy = p.rect.centerY() - (tp.descent() + tp.ascent()) / 2
            canvas.drawText(label, cx, cy, tp)
            k.alt?.let { a -> canvas.drawText(a, p.rect.right - 4f * dp, p.rect.top + 12f * dp, hintPaint) }
        }
        if (mode == Mode.GESTURE) canvas.drawPath(trail, trailPaint)
        // Preview bubble over the pressed character key (not on the top row: no room above it).
        val p = pressed
        if (p != null && mode == Mode.KEY && p.key.code == 0 && !p.key.func && p.row > 0) {
            val label = if (longFired && p.key.alt != null) p.key.alt else shownLabel(p.key)
            val bw = p.rect.width() * 1.25f
            val bh = rowHeight * 0.95f
            val left = (p.rect.centerX() - bw / 2).coerceIn(0f, maxOf(0f, width - bw))
            val top = p.rect.top - bh - 2f * dp
            val br = RectF(left, top, left + bw, top + bh)
            canvas.drawRoundRect(br, r, r, previewPaint)
            canvas.drawText(label, br.centerX(), br.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        uiHandler.removeCallbacksAndMessages(null)
    }

    companion object {
        /** Upper-cases a key label; "և" becomes "Եվ" (not "ԵՒ") at the start of a word. */
        fun upper(s: String, state: ShiftState): String = when (s) {
            "և" -> if (state == ShiftState.LOCK) "ԵՎ" else "Եվ"
            "ու" -> if (state == ShiftState.LOCK) "ՈՒ" else "Ու"
            else -> s.uppercase()
        }
    }
}
