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
 * The strip above the keys. Normal mode: language badge, three suggestions, "⋯" button.
 * Toolbar mode: clipboard, voice, theme, number row, settings.
 * suggestions[0] goes in the middle (what space will type), [1] left, [2] right.
 */
@SuppressLint("ViewConstructor")
class SuggestionBar(context: Context, private val listener: Listener) : View(context) {

    interface Listener {
        fun onPick(index: Int)
        fun onPickLong(index: Int)
        fun onBadge()
        fun onTool(tool: Int)
    }

    companion object {
        const val TOOL_CLIPBOARD = 1
        const val TOOL_VOICE = 2
        const val TOOL_THEME = 3
        const val TOOL_NUMBERS = 4
        const val TOOL_SETTINGS = 5
        private val TOOLS = listOf(TOOL_CLIPBOARD to "📋", TOOL_VOICE to "🎤", TOOL_THEME to "🎨", TOOL_NUMBERS to "🔢", TOOL_SETTINGS to "⚙️")
    }

    private val dp = resources.displayMetrics.density
    private var items: List<Suggestion> = emptyList()
    private var autoIndex = -1
    private var badge = ""
    private var message: String? = null
    private var pressedSlot = -9
    var toolbar = false
        set(v) { field = v; invalidate() }
    var voiceActive = false
        set(v) { field = v; invalidate() }

    private val sep = Paint().apply { strokeWidth = 1f * dp }
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17f * dp; textAlign = Paint.Align.CENTER }
    private val bold = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17f * dp; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val hyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 17f * dp; textAlign = Paint.Align.CENTER }
    private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f * dp; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val msgPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * dp; textAlign = Paint.Align.CENTER }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f * dp; textAlign = Paint.Align.CENTER }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun applyTheme(t: KbTheme) {
        sep.color = t.sep
        pressPaint.color = t.key
        text.color = t.text
        bold.color = t.text
        hyPaint.color = t.translit
        badgeBg.color = t.key
        badgeText.color = t.accent
        msgPaint.color = t.hint
        iconPaint.color = t.text
        activePaint.color = t.accent
        invalidate()
    }

    private val badgeW get() = 46f * dp
    private val moreW get() = 40f * dp
    private val uiHandler = Handler(Looper.getMainLooper())
    private var longFired = false
    private val longRunnable = Runnable {
        if (pressedSlot >= 0) { longFired = true; listener.onPickLong(pressedSlot) }
    }

    fun show(list: List<Suggestion>, auto: Boolean, lang: Lang?) {
        items = list
        autoIndex = if (auto) 0 else -1
        badge = when (lang) { Lang.HY -> "ՀԱՅ"; Lang.EN -> "EN"; Lang.HY_LATIN -> "Hy·lat"; Lang.RU -> "РУ"; null -> "" }
        message = null
        invalidate()
    }

    fun showMessage(m: String) { message = m; invalidate() }
    fun clearMessage() { message = null; invalidate() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (44 * dp).toInt())
    }

    private fun slotRect(pos: Int): RectF {
        val w = (width - badgeW - moreW) / 3f
        return RectF(badgeW + pos * w, 0f, badgeW + (pos + 1) * w, height.toFloat())
    }
    private val posToItem = intArrayOf(1, 0, 2)

    private fun center(p: Paint, r: RectF) = r.centerY() - (p.descent() + p.ascent()) / 2

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val more = RectF(width - moreW, 0f, width.toFloat(), h)
        if (pressedSlot == -2) c.drawRoundRect(RectF(more.left + 4 * dp, 6 * dp, more.right - 4 * dp, h - 6 * dp), 8 * dp, 8 * dp, pressPaint)
        c.drawText(if (toolbar) "✕" else "⋯", more.centerX(), center(iconPaint, more), iconPaint)

        if (toolbar) {
            val w = (width - moreW) / TOOLS.size
            TOOLS.forEachIndexed { i, (id, icon) ->
                val r = RectF(i * w, 0f, (i + 1) * w, h)
                if (pressedSlot == -100 - id || (id == TOOL_VOICE && voiceActive))
                    c.drawRoundRect(RectF(r.left + 4 * dp, 5 * dp, r.right - 4 * dp, h - 5 * dp), 8 * dp, 8 * dp,
                        if (id == TOOL_VOICE && voiceActive) activePaint else pressPaint)
                c.drawText(icon, r.centerX(), center(iconPaint, r), iconPaint)
            }
            return
        }

        val br = RectF(6f * dp, 9f * dp, badgeW - 4f * dp, h - 9f * dp)
        if (badge.isNotEmpty()) {
            c.drawRoundRect(br, 6f * dp, 6f * dp, badgeBg)
            c.drawText(badge, br.centerX(), center(badgeText, br), badgeText)
        }
        message?.let {
            val r = RectF(badgeW, 0f, width - moreW, h)
            c.drawText(TextUtils.ellipsize(it, msgPaint, r.width() - 8 * dp, TextUtils.TruncateAt.END).toString(), r.centerX(), center(msgPaint, r), msgPaint)
            return
        }
        for (pos in 0..2) {
            val r = slotRect(pos)
            val idx = posToItem[pos]
            if (pos > 0) c.drawLine(r.left, 12f * dp, r.left, h - 12f * dp, sep)
            val s = items.getOrNull(idx) ?: continue
            if (pressedSlot == idx) c.drawRoundRect(RectF(r.left + 3 * dp, 4 * dp, r.right - 3 * dp, h - 4 * dp), 8 * dp, 8 * dp, pressPaint)
            val p = when {
                idx == autoIndex -> bold
                s.kind == Kind.TRANSLIT -> hyPaint
                else -> text
            }
            val label = TextUtils.ellipsize(s.text, p, r.width() - 10 * dp, TextUtils.TruncateAt.END).toString()
            c.drawText(label, r.centerX(), center(p, r), p)
        }
    }

    /** -1 badge, -2 "⋯" button, -100-id toolbar tool, 0..2 suggestion index. */
    private fun hit(x: Float): Int {
        if (x >= width - moreW) return -2
        if (toolbar) {
            val w = (width - moreW) / TOOLS.size
            val i = (x / w).toInt().coerceIn(0, TOOLS.size - 1)
            return -100 - TOOLS[i].first
        }
        if (x < badgeW) return -1
        val pos = ((x - badgeW) / ((width - badgeW - moreW) / 3f)).toInt().coerceIn(0, 2)
        return posToItem[pos]
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longFired = false
                pressedSlot = hit(e.x)
                if (pressedSlot >= 0 && pressedSlot < items.size && message == null) uiHandler.postDelayed(longRunnable, 500)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                uiHandler.removeCallbacks(longRunnable)
                val s = pressedSlot
                pressedSlot = -9
                invalidate()
                if (!longFired) when {
                    s == -2 -> { toolbar = !toolbar }
                    s <= -100 -> listener.onTool(-100 - s)
                    s == -1 -> listener.onBadge()
                    s >= 0 && s < items.size && message == null -> listener.onPick(s)
                }
            }
            MotionEvent.ACTION_CANCEL -> { uiHandler.removeCallbacks(longRunnable); pressedSlot = -9; invalidate() }
        }
        return true
    }
}
