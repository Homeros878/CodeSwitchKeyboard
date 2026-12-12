package am.homeros.codeswitch.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import am.homeros.codeswitch.EngineHolder

/** Emoji picker shown in place of the keys. */
@SuppressLint("ViewConstructor")
class EmojiPanel(context: Context, private val listener: Listener) : LinearLayout(context) {

    interface Listener {
        fun onEmoji(emoji: String)
        fun onEmojiDelete()
        fun onEmojiClose()
    }

    private val dp = resources.displayMetrics.density
    private var theme = KbTheme.DARK
    private var current: List<String> = emptyList()
    private val grid = GridView(context)
    private val tabs = LinearLayout(context)
    private var selected = 1

    private val categories: List<Pair<String, List<String>>> = listOf(
        "🕒" to emptyList(),
        "😀" to split("😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 ☺️ 😚 😙 🥲 😋 😛 😜 🤪 😝 🤑 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😮‍💨 🤥 😌 😔 😪 🤤 😴 😷 🤒 🤕 🤢 🤮 🥵 🥶 🥴 😵 🤯 🤠 🥳 🥸 😎 🤓 🧐 😕 😟 🙁 ☹️ 😮 😯 😲 😳 🥺 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 ☠️ 💩 🤡 👹 👺 👻 👽 👾 🤖 😺 😸 😹 😻 😼 😽 🙀 😿 😾 🙈 🙉 🙊"),
        "👍" to split("👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 🖕 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 ✍️ 💅 🤳 💪 🦾 👀 👁️ 👅 👄 🫶 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 👷 💂 🕵️ 👩‍⚕️ 👨‍🎓 👩‍💻 👨‍💻 👩‍🎤 👨‍🍳 🤴 👸 🤵 👰 🤰 🎅 🧑‍🎄 🦸 🦹 🧙 🧚 🧛 🧜 🧝 💃 🕺 👯 🧖 🚶 🏃 👫 👬 👭 💏 💑 👪"),
        "❤️" to split("❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 💌 💋 💯 💢 💥 💫 💦 💨 🕳️ 💬 💭 💤 ✨ 🔥 ⭐ 🌟 ⚡ ☀️ 🌈 ☁️ ❄️ 💧 🎉 🎊 🎈 🎁 🏆 🥇 🥈 🥉 ✅ ❌ ❗ ❓ ‼️ ⁉️ ⚠️ 🚫 🔞 ♻️ ✔️ ➕ ➖ ➗ ✖️ 💲 ©️ ®️ ™️ 🆗 🆕 🆒 🆓 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🔺 🔻 ▶️ ⏸️ ⏹️ ⏺️ ⏭️ ⏮️ 🔀 🔁 🔂"),
        "🐶" to split("🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🦇 🐺 🐗 🐴 🦄 🐝 🐛 🦋 🐌 🐞 🐜 🕷️ 🦂 🐢 🐍 🦎 🐙 🦑 🦐 🦀 🐡 🐠 🐟 🐬 🐳 🐋 🦈 🐊 🐅 🐆 🦓 🦍 🐘 🦛 🦏 🐪 🐫 🦒 🦘 🐃 🐂 🐄 🐎 🐖 🐏 🐑 🐐 🦌 🐕 🐩 🐈 🐓 🦃 🦚 🦜 🦢 🕊️ 🐇 🦝 🦨 🦡 🦦 🦥 🐁 🐀 🐿️ 🦔 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🍁 🍂 🍃 🌷 🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌚 🌙 🌍 🌋 🏔️ ⛰️ 🌊"),
        "🍔" to split("🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍈 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥬 🥒 🌶️ 🌽 🥕 🧄 🧅 🥔 🍠 🥐 🥯 🍞 🥖 🥨 🧀 🥚 🍳 🧈 🥞 🧇 🥓 🥩 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🥙 🧆 🌮 🌯 🥗 🥘 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍙 🍚 🍘 🍥 🥠 🍢 🍡 🍧 🍨 🍦 🥧 🧁 🍰 🎂 🍮 🍭 🍬 🍫 🍿 🍩 🍪 🌰 🥜 🍯 🥛 🍼 ☕ 🍵 🧃 🥤 🍶 🍺 🍻 🥂 🍷 🥃 🍸 🍹 🧉 🍾 🧊 🥄 🍴 🍽️"),
        "⚽" to split("⚽ 🏀 🏈 ⚾ 🥎 🎾 🏐 🏉 🥏 🎱 🏓 🏸 🏒 🥅 ⛳ 🏹 🎣 🥊 🥋 🎽 🛹 ⛸️ 🎿 🏂 🏋️ 🤼 🤸 ⛹️ 🤺 🤾 🏌️ 🏇 🧘 🏄 🏊 🚣 🧗 🚵 🚴 🎖️ 🏅 🎗️ 🎫 🎟️ 🎪 🎭 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🪕 🎻 🎲 ♟️ 🎯 🎳 🎮 🎰 🧩"),
        "🚗" to split("🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚛 🚜 🏍️ 🛵 🚲 🛴 🚨 🚔 🚍 🚘 🚖 🚡 🚠 🚟 🚃 🚋 🚞 🚝 🚄 🚅 🚈 🚂 🚆 🚇 🚊 🚉 ✈️ 🛫 🛬 💺 🚀 🛸 🚁 🛶 ⛵ 🚤 🛳️ ⛴️ 🚢 ⚓ ⛽ 🚧 🚦 🚥 🗺️ 🗿 🗽 🗼 🏰 🏯 🏟️ 🎡 🎢 🎠 ⛲ ⛱️ 🏖️ 🏝️ 🏜️ 🏕️ ⛺ 🏠 🏡 🏘️ 🏚️ 🏗️ 🏭 🏢 🏬 🏣 🏤 🏥 🏦 🏨 🏪 🏫 🏩 💒 🏛️ ⛪ 🕌 🕍 🛕 🌅 🌄 🌠 🎇 🎆 🌇 🌆 🏙️ 🌃 🌌 🌉 🌁"),
        "💡" to split("⌚ 📱 💻 ⌨️ 🖥️ 🖨️ 🖱️ 💽 💾 💿 📀 📷 📸 📹 🎥 📞 ☎️ 📺 📻 🎙️ ⏱️ ⏰ 🕰️ ⌛ ⏳ 📡 🔋 🔌 💡 🔦 🕯️ 💸 💵 💴 💶 💷 💰 💳 💎 ⚖️ 🔧 🔨 ⚒️ 🛠️ ⛏️ 🔩 ⚙️ 🔫 💣 🔪 🗡️ ⚔️ 🛡️ 🚬 🔮 💈 🔭 🔬 💊 💉 🩸 🧬 🦠 🧪 🌡️ 🧹 🧺 🧻 🚽 🚿 🛁 🧼 🔑 🗝️ 🚪 🛋️ 🛏️ 🧸 🖼️ 🛍️ 🛒 🎁 ✉️ 📩 📨 📦 🏷️ 📜 📄 📅 📆 🗒️ 📇 📈 📉 📊 📋 📌 📍 📎 🖇️ 📏 📐 ✂️ 🗃️ 🗑️ 🔒 🔓 🔏 🔐 📝 ✏️ 🖊️ 🖋️ ✒️ 🖌️ 🖍️ 📚 📖 🔖 🔗"),
        "🇦🇲" to split("🇦🇲 🇺🇸 🇷🇺 🇬🇧 🇫🇷 🇩🇪 🇮🇹 🇪🇸 🇬🇪 🇮🇷 🇺🇦 🇧🇾 🇰🇿 🇨🇦 🇦🇺 🇯🇵 🇰🇷 🇨🇳 🇮🇳 🇧🇷 🇦🇷 🇲🇽 🇳🇱 🇧🇪 🇨🇭 🇦🇹 🇸🇪 🇳🇴 🇫🇮 🇩🇰 🇵🇱 🇨🇿 🇬🇷 🇨🇾 🇱🇧 🇸🇾 🇦🇪 🇪🇬 🇮🇱 🏳️ 🏴 🏁 🚩 🏳️‍🌈 🇪🇺 🇺🇳"),
    )

    private fun split(s: String) = s.split(' ').filter { it.isNotBlank() }

    private val prefs get() = EngineHolder.prefs(context)

    private fun recent(): List<String> =
        prefs.getString("emoji_recent", "")!!.split('\u0001').filter { it.isNotEmpty() }

    private fun addRecent(e: String) {
        val list = (listOf(e) + recent().filter { it != e }).take(32)
        prefs.edit().putString("emoji_recent", list.joinToString("\u0001")).apply()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = current.size
        override fun getItem(position: Int): Any = current[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val tv = (convertView as? TextView) ?: TextView(context).apply {
                textSize = 26f
                gravity = Gravity.CENTER
                layoutParams = android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * dp).toInt())
            }
            tv.text = current[position]
            return tv
        }
    }

    init {
        orientation = VERTICAL
        grid.numColumns = 8
        grid.adapter = adapter
        grid.isVerticalScrollBarEnabled = false
        grid.setOnItemClickListener { _, _, pos, _ ->
            val e = current.getOrNull(pos) ?: return@setOnItemClickListener
            addRecent(e)
            listener.onEmoji(e)
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        tabs.orientation = HORIZONTAL
        addView(tabs, LayoutParams(LayoutParams.MATCH_PARENT, (46 * dp).toInt()))
        buildTabs()
        select(if (recent().isNotEmpty()) 0 else 1)
    }

    private fun tab(label: String, small: Boolean, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = if (small) 14f else 19f
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun buildTabs() {
        tabs.removeAllViews()
        tabs.addView(tab("ABC", true) { listener.onEmojiClose() }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f))
        categories.forEachIndexed { i, (icon, _) ->
            tabs.addView(tab(icon, false) { select(i) }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        tabs.addView(tab("⌫", false) { listener.onEmojiDelete() }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.3f))
        styleTabs()
    }

    private fun styleTabs() {
        for (i in 0 until tabs.childCount) {
            val v = tabs.getChildAt(i) as TextView
            v.setTextColor(theme.text)
            val isSel = i - 1 == selected
            v.background = if (isSel) GradientDrawable().apply { setColor(theme.key); cornerRadius = 8 * dp } else null
        }
    }

    fun select(i: Int) {
        selected = i
        current = if (i == 0) recent() else categories[i].second
        adapter.notifyDataSetChanged()
        grid.setSelection(0)
        styleTabs()
    }

    fun applyTheme(t: KbTheme) {
        theme = t
        styleTabs()
    }
}
