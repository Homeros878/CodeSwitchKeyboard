package am.homeros.codeswitch.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.widget.LinearLayout
import java.io.File

/** Colours of the keyboard. */
data class KbTheme(
    val id: String,
    val bg: Int,
    val key: Int,
    val func: Int,
    val pressed: Int,
    val accent: Int,
    val enterText: Int,
    val text: Int,
    val hint: Int,
    val sep: Int,
    val translit: Int,
    val overlay: Int = 0,   // tint drawn over the background photo
) {
    companion object {
        val DARK = KbTheme("dark", 0xFF16171B.toInt(), 0xFF2B2D34.toInt(), 0xFF3B3E48.toInt(), 0xFF5A5F6E.toInt(),
            0xFFF2A33A.toInt(), 0xFF1E1F24.toInt(), 0xFFF2F3F5.toInt(), 0xFF8E93A0.toInt(), 0xFF2E3038.toInt(), 0xFFF2B35E.toInt())
        val LIGHT = KbTheme("light", 0xFFE4E6EA.toInt(), 0xFFFFFFFF.toInt(), 0xFFC6CAD2.toInt(), 0xFFAEB4BE.toInt(),
            0xFF2F6BFF.toInt(), 0xFFFFFFFF.toInt(), 0xFF1E1F24.toInt(), 0xFF6E7380.toInt(), 0xFFC6CAD2.toInt(), 0xFFB25E00.toInt())
        val ARMENIA = KbTheme("armenia", 0xFF0C1838.toInt(), 0xFF1B2A57.toInt(), 0xFF283B73.toInt(), 0xFFD90012.toInt(),
            0xFFF2A800.toInt(), 0xFF0C1838.toInt(), 0xFFFFFFFF.toInt(), 0xFFA9B3D6.toInt(), 0xFF283B73.toInt(), 0xFFF2A800.toInt())
        val AMOLED = KbTheme("amoled", 0xFF000000.toInt(), 0xFF151515.toInt(), 0xFF242424.toInt(), 0xFF3C3C3C.toInt(),
            0xFFF2A33A.toInt(), 0xFF000000.toInt(), 0xFFF2F3F5.toInt(), 0xFF8A8A8A.toInt(), 0xFF262626.toInt(), 0xFFF2B35E.toInt())
        val IMAGE = KbTheme("image", 0xFF000000.toInt(), 0x66000000, 0x88000000.toInt(), 0xAA5A5F6E.toInt(),
            0xFFF2A33A.toInt(), 0xFF1E1F24.toInt(), 0xFFFFFFFF.toInt(), 0xFFD0D3DA.toInt(), 0x55FFFFFF, 0xFFFFC56B.toInt(), 0x55000000)

        val ALL = listOf(DARK, LIGHT, ARMENIA, AMOLED, IMAGE)
        fun byId(id: String?) = ALL.firstOrNull { it.id == id } ?: DARK

        fun title(id: String) = when (id) {
            "light" -> "Լուսավոր"; "armenia" -> "Հայկական"; "amoled" -> "Սև (AMOLED)"; "image" -> "Իմ նկարը"; else -> "Մուգ"
        }

        fun backgroundFile(ctx: Context) = File(ctx.applicationContext.filesDir, "kb_bg.jpg")
    }
}

/** Root of the keyboard window: paints the theme background (colour or photo) behind all children. */
class ThemedRoot(context: Context) : LinearLayout(context) {
    private var theme = KbTheme.DARK
    private var photo: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = Rect()

    init { setWillNotDraw(false) }

    fun apply(t: KbTheme) {
        theme = t
        photo = if (t.id == "image") {
            val f = KbTheme.backgroundFile(context)
            if (f.exists()) try { BitmapFactory.decodeFile(f.path) } catch (_: Throwable) { null } else null
        } else null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.bg)
        val b = photo ?: return
        // centre-crop the photo into the view
        val vw = width; val vh = height
        if (vw <= 0 || vh <= 0) return
        val scale = maxOf(vw.toFloat() / b.width, vh.toFloat() / b.height)
        val sw = (vw / scale).toInt(); val sh = (vh / scale).toInt()
        val sx = (b.width - sw) / 2; val sy = (b.height - sh) / 2
        src.set(sx, sy, sx + sw, sy + sh)
        dst.set(0, 0, vw, vh)
        canvas.drawBitmap(b, src, dst, paint)
        if (theme.overlay != 0) canvas.drawColor(theme.overlay)
    }
}
