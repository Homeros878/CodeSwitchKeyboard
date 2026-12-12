package am.homeros.codeswitch.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import am.homeros.codeswitch.engine.Kind
import am.homeros.codeswitch.engine.Lang
import am.homeros.codeswitch.engine.Suggestion

/**
 * The strip above the keys: a language badge on the left, then three suggestion slots.
 * suggestions[0] goes in the middle (what space will type), [1] left, [2] right.
 */
@SuppressLint("ViewConstructor")
class SuggestionBar(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onPick(index: Int)
        fun onPickLong(index: Int)
        fun onBadge()
    }

    private val dp = resources.displayMetrics.density
    private var items: List<Suggestion> = emptyList()
    private var autoIndex = -1
    private var badge = ""
    private var message: String? = null
    private var pressedSlot = -2

    private val bg = Paint().apply { color = 0xFF16171B.toInt() }
    private val sep = Paint().apply { color = 0xFF2E3038.toInt(); strokeWidth = 1f * dp }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2D34.toInt() }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E8EC.toInt(); textSize = 17f * dp; textAlign = Paint.Align.CENTER }
    private val bold = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textSize = 17f * dp; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val hyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2B35E.toInt(); textSize = 17f * dp; textAlign = Paint.Align.CENTER }
    private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2D34.toInt() }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF2A33A.toInt(); textSize = 11f * dp; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val msgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8E93A0.toInt(); textSize = 14f * dp; textAlign = Paint.Align.CENTER }

    private val badgeW get() = 46f * dp
    private val uiHandler = Handler(Looper.getMainLooper())
    private var longFired = false
    private val longRunnable = Runnable {
        if (pressedSlot >= 0) { longFired = true; listener.onPickLong(pressedSlot) }
    }

    fun show(list: List<Suggestion>, auto: Boolean, lang: Lang?) {
        items = list
        autoIndex = if (auto) 0 else -1
        badge = when (lang) { Lang.HY -> "ՀԱՅ"; Lang.EN -> "EN"; Lang.HY_LATIN -> "Hy·lat"; null -> "" }
        message = null
        invalidate()
    }

    fun showMessage(m: String) { message = m; items = emptyList(); invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (44 * dp).toInt())
    }

    /** Slot 0..2 by position: left = item 1, middle = item 0, right = item 2. */
    private fun slotRect(pos: Int): RectF {
        val w = (width - badgeW) / 3f
        return RectF(badgeW + pos * w, 0f, badgeW + (pos + 1) * w, height.toFloat())
    }
    private val posToItem = intArrayOf(1, 0, 2)

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val br = RectF(6f * dp, 9f * dp, badgeW - 4f * dp, height - 9f * dp)
        if (badge.isNotEmpty()) {
            c.drawRoundRect(br, 6f * dp, 6f * dp, badgeBg)
            c.drawText(badge, br.centerX(), br.centerY() - (badgeText.descent() + badgeText.ascent()) / 2, badgeText)
        }
        message?.let {
            c.drawText(it, (width + badgeW) / 2, height / 2f - (msgPaint.descent() + msgPaint.ascent()) / 2, msgPaint)
            return
        }
        for (pos in 0..2) {
            val r = slotRect(pos)
            val idx = posToItem[pos]
            if (pos > 0) c.drawLine(r.left, 12f * dp, r.left, height - 12f * dp, sep)
            val s = items.getOrNull(idx) ?: continue
            if (pressedSlot == idx) c.drawRoundRect(RectF(r.left + 3 * dp, 4 * dp, r.right - 3 * dp, height - 4 * dp), 8 * dp, 8 * dp, pressPaint)
            val p = when {
                idx == autoIndex -> bold
                s.kind == Kind.TRANSLIT -> hyPaint
                else -> text
            }
            val label = TextUtils.ellipsize(s.text, p, r.width() - 10 * dp, TextUtils.TruncateAt.END).toString()
            c.drawText(label, r.centerX(), r.centerY() - (p.descent() + p.ascent()) / 2, p)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longFired = false
                pressedSlot = if (e.x < badgeW) -1 else {
                    val pos = ((e.x - badgeW) / ((width - badgeW) / 3f)).toInt().coerceIn(0, 2)
                    posToItem[pos]
                }
                if (pressedSlot >= 0 && pressedSlot < items.size) uiHandler.postDelayed(longRunnable, 500)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                uiHandler.removeCallbacks(longRunnable)
                val s = pressedSlot
                pressedSlot = -2
                invalidate()
                if (!longFired) {
                    if (s == -1) listener.onBadge()
                    else if (s >= 0 && s < items.size) listener.onPick(s)
                }
            }
            MotionEvent.ACTION_CANCEL -> { uiHandler.removeCallbacks(longRunnable); pressedSlot = -2; invalidate() }
        }
        return true
    }
}
