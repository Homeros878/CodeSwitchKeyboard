package am.homeros.codeswitch.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

enum class ShiftState { OFF, ON, LOCK }

@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onKey(key: Key)
        /** Return true if the long press was handled (then the tap is not sent). */
        fun onLongPress(key: Key): Boolean
        fun onDeleteRepeat()
    }

    var haptics = true
    var enterLabel = "⏎"
        set(v) { field = v; invalidate() }
    var spaceLabel = ""
        set(v) { field = v; invalidate() }
    var shift = ShiftState.OFF
        set(v) { field = v; invalidate() }
    var layout: KbLayout = Layouts.EN
        set(v) { if (field !== v) { field = v; requestLayout(); layoutKeys(); invalidate() } }

    private val dp = resources.displayMetrics.density
    private val rowHeight get() = (if (layout.rows.size >= 5 || layout.units >= 11f) 50f else 54f) * dp
    private val padTop = 4f * dp
    private val padBottom = 6f * dp
    private val gapX = 4f * dp
    private val gapY = 7f * dp

    private class Placed(val key: Key, val rect: RectF, val row: Int)
    private val placed = ArrayList<Placed>()

    private val bgPaint = Paint().apply { color = 0xFF16171B.toInt() }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2D34.toInt() }
    private val funcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3B3E48.toInt() }
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5A5F6E.toInt() }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2A33A.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F3F5.toInt(); textAlign = Paint.Align.CENTER; textSize = 22f * dp
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2F3F5.toInt(); textAlign = Paint.Align.CENTER; textSize = 14f * dp
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8E93A0.toInt(); textAlign = Paint.Align.RIGHT; textSize = 10f * dp
    }
    private val spacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9DA2AE.toInt(); textAlign = Paint.Align.CENTER; textSize = 12f * dp; typeface = Typeface.DEFAULT
    }
    private val previewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF474B57.toInt() }

    private val uiHandler = Handler(Looper.getMainLooper())
    private var pressed: Placed? = null
    private var pressedSent = false
    private var longFired = false
    private var repeating = false
    private var pressedPointer = -1

    private val longPressRunnable = Runnable {
        val p = pressed ?: return@Runnable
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

    private fun press(p: Placed?) {
        pressed = p
        pressedSent = false
        longFired = false
        repeating = false
        uiHandler.removeCallbacks(longPressRunnable)
        if (p == null) return
        haptic()
        if (p.key.code == Layouts.DELETE) {
            // Delete acts on press so that holding it feels immediate.
            listener.onKey(p.key); pressedSent = true
            uiHandler.postDelayed(longPressRunnable, 380)
        } else if (p.key.alt != null || p.key.code == Layouts.SPACE || p.key.code == Layouts.LANG || p.key.code == Layouts.SHIFT) {
            uiHandler.postDelayed(longPressRunnable, 400)
        }
        invalidate()
    }

    private fun release() {
        val p = pressed ?: return
        uiHandler.removeCallbacks(longPressRunnable)
        repeating = false
        if (!pressedSent && !longFired) listener.onKey(p.key)
        pressed = null
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressedPointer = e.getPointerId(0); press(keyAt(e.x, e.y)) }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast two-thumb typing: finish the previous key, start the new one.
                release()
                val i = e.actionIndex
                pressedPointer = e.getPointerId(i)
                press(keyAt(e.getX(i), e.getY(i)))
            }
            MotionEvent.ACTION_MOVE -> {
                val p = pressed
                if (p != null && !longFired && p.key.code != Layouts.DELETE) {
                    val i = e.findPointerIndex(pressedPointer)
                    if (i < 0) return true
                    val now = keyAt(e.getX(i), e.getY(i))
                    if (now != null && now !== p && !p.rect.contains(e.getX(i), e.getY(i))) {
                        // Finger slid to a neighbour before lifting: follow it.
                        if (kotlin.math.abs(e.getY(i) - p.rect.centerY()) < rowHeight * 1.2f) {
                            uiHandler.removeCallbacks(longPressRunnable)
                            pressed = now
                            invalidate()
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> release()
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pressedPointer) release()
            MotionEvent.ACTION_CANCEL -> {
                uiHandler.removeCallbacks(longPressRunnable); repeating = false; pressed = null; invalidate()
            }
        }
        return true
    }

    private fun shownLabel(k: Key): String {
        if (k.func || k.code != 0) return k.label
        return if (shift != ShiftState.OFF && layout.letters) upper(k.label, shift) else k.label
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val r = 7f * dp
        for (p in placed) {
            val k = p.key
            val paint = when {
                p === pressed -> pressedPaint
                k.code == Layouts.ENTER -> accentPaint
                k.code == Layouts.SHIFT && shift != ShiftState.OFF -> pressedPaint
                k.func -> funcPaint
                else -> keyPaint
            }
            canvas.drawRoundRect(p.rect, r, r, paint)
            val cx = p.rect.centerX()
            val label = when (k.code) {
                Layouts.SHIFT -> when (shift) { ShiftState.LOCK -> "⇪"; ShiftState.ON -> "⬆"; else -> "⇧" }
                Layouts.ENTER -> enterLabel
                Layouts.SPACE -> spaceLabel
                else -> shownLabel(k)
            }
            val tp = when {
                k.code == Layouts.SPACE -> spacePaint
                label.length > 2 && k.func -> smallPaint
                label.length > 2 -> smallPaint
                else -> textPaint
            }
            val cy = p.rect.centerY() - (tp.descent() + tp.ascent()) / 2
            canvas.drawText(label, cx, cy, tp)
            k.alt?.let { a ->
                canvas.drawText(a, p.rect.right - 4f * dp, p.rect.top + 12f * dp, hintPaint)
            }
        }
        // Small preview bubble over the pressed character key (not on the top row: no room).
        val p = pressed
        if (p != null && p.key.code == 0 && !p.key.func && p.row > 0) {
            val label = if (longFired && p.key.alt != null) p.key.alt else shownLabel(p.key)
            val bw = p.rect.width() * 1.25f
            val bh = rowHeight * 0.95f
            val left = (p.rect.centerX() - bw / 2).coerceIn(0f, width - bw)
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
