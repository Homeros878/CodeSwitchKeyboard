package am.homeros.codeswitch.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File

/** Keeps the last copied texts (only on the phone). */
class ClipboardHistory(context: Context) {
    private val file = File(context.applicationContext.filesDir, "clips.txt")
    val items = ArrayList<String>()

    init {
        try { if (file.exists()) items.addAll(file.readText().split('\u0000').filter { it.isNotEmpty() }) } catch (_: Exception) { }
    }

    fun add(text: String) {
        val t = text.take(5000)
        if (t.isBlank()) return
        items.remove(t)
        items.add(0, t)
        while (items.size > 30) items.removeAt(items.size - 1)
        save()
    }

    fun remove(i: Int) { if (i in items.indices) { items.removeAt(i); save() } }
    fun clear() { items.clear(); save() }

    private fun save() {
        try { file.writeText(items.joinToString("\u0000")) } catch (_: Exception) { }
    }
}

/** Clipboard history shown in place of the keys: tap to paste, long-press to delete. */
@SuppressLint("ViewConstructor")
class ClipboardPanel(context: Context, private val history: ClipboardHistory, private val listener: Listener) : LinearLayout(context) {

    interface Listener {
        fun onClipPick(text: String)
        fun onClipClose()
    }

    private val dp = resources.displayMetrics.density
    private var theme = KbTheme.DARK
    private val list = ListView(context)
    private val header = LinearLayout(context)
    private val empty = TextView(context)

    private val adapter = object : BaseAdapter() {
        override fun getCount() = history.items.size
        override fun getItem(position: Int): Any = history.items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val tv = (convertView as? TextView) ?: TextView(context).apply {
                textSize = 15f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            tv.text = history.items[position].replace('\n', ' ')
            tv.setTextColor(theme.text)
            tv.background = GradientDrawable().apply { setColor(theme.key); cornerRadius = 10 * dp }
            return tv
        }
    }

    private fun headerButton(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
        setOnClickListener { onClick() }
    }

    private val title = TextView(context).apply { text = "📋 Պատճենվածներ"; textSize = 15f; gravity = Gravity.CENTER_VERTICAL }
    private val back = headerButton("ABC") { listener.onClipClose() }
    private val clear = headerButton("Ջնջել բոլորը") { history.clear(); refresh() }

    init {
        orientation = VERTICAL
        header.orientation = HORIZONTAL
        header.addView(back, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        header.addView(title, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        header.addView(clear, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
        list.adapter = adapter
        list.divider = null
        list.dividerHeight = (6 * dp).toInt()
        list.setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
        list.clipToPadding = false
        list.setOnItemClickListener { _, _, pos, _ -> history.items.getOrNull(pos)?.let { listener.onClipPick(it) } }
        list.setOnItemLongClickListener { _, _, pos, _ -> history.remove(pos); refresh(); true }
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        empty.text = "Դեռ ոչինչ չի պատճենվել։\nԵրկար սեղմիր տարրը՝ ջնջելու համար։"
        empty.gravity = Gravity.CENTER
        empty.textSize = 14f
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        refresh()
    }

    fun refresh() {
        adapter.notifyDataSetChanged()
        val none = history.items.isEmpty()
        list.visibility = if (none) View.GONE else View.VISIBLE
        empty.visibility = if (none) View.VISIBLE else View.GONE
    }

    fun applyTheme(t: KbTheme) {
        theme = t
        title.setTextColor(t.text); back.setTextColor(t.accent); clear.setTextColor(t.hint); empty.setTextColor(t.hint)
        adapter.notifyDataSetChanged()
    }
}
