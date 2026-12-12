package am.homeros.codeswitch.ime

/** One key. [out] is what a tap types; [alt] is what a long press types. */
data class Key(
    val label: String,
    val out: String = label,
    val code: Int = 0,
    val width: Float = 1f,
    val alt: String? = null,
    val func: Boolean = false,
)

class KbLayout(val id: Int, val name: String, val units: Float, val rows: List<List<Key>>, val letters: Boolean)

object Layouts {
    const val SHIFT = -1
    const val SYM = -2
    const val ABC = -3
    const val ENTER = -4
    const val DELETE = -5
    const val SYM2 = -6
    const val LANG = -7
    const val SPACE = 32

    const val ID_EN = 0
    const val ID_HY = 1
    const val ID_SYM = 2
    const val ID_SYM2 = 3

    private fun chars(s: String, alts: List<String?> = emptyList()): List<Key> {
        val out = ArrayList<Key>()
        var i = 0
        for (cp in s.codePoints().toArray()) {
            val c = String(Character.toChars(cp))
            out.add(Key(c, c, alt = alts.getOrNull(i)))
            i++
        }
        return out
    }

    private fun alts(s: String) = s.map { it.toString() }

    private fun shift(w: Float) = Key("⇧", "", SHIFT, w, func = true)
    private fun del(w: Float) = Key("⌫", "", DELETE, w, func = true)

    private fun bottom(armenian: Boolean, symbols: Boolean, units: Float): List<Key> {
        val first = if (symbols) Key("ABC", "", ABC, 1.5f, func = true) else Key("?123", "", SYM, 1.5f, func = true)
        return if (units >= 11f) listOf(
            first,
            Key("🌐", "", LANG, 1.2f, func = true),
            Key(",", ",", width = 1.1f, alt = "՝"),
            Key(" ", " ", SPACE, 4.4f),
            Key(".", ".", width = 1.1f, alt = "։"),
            Key("⏎", "", ENTER, 1.7f, func = true),
        ) else listOf(
            first,
            Key("🌐", "", LANG, 1f, func = true),
            Key(",", ",", alt = if (armenian) "՝" else "!"),
            Key(" ", " ", SPACE, 4f),
            Key(".", ".", alt = if (armenian) "։" else "?"),
            Key("⏎", "", ENTER, 1.5f, func = true),
        )
    }

    val EN = KbLayout(
        ID_EN, "English", 10f, listOf(
            chars("qwertyuiop", alts("1234567890")),
            chars("asdfghjkl", alts("@#$&-+()/")),
            listOf(shift(1.5f)) + chars("zxcvbnm", alts("*\"':;!?")) + del(1.5f),
            bottom(armenian = false, symbols = false, units = 10f),
        ), letters = true
    )

    /** Armenian phonetic layout: 38 letters + և, numbers on long press of the top row. */
    val HY = KbLayout(
        ID_HY, "Հայերեն", 11f, listOf(
            chars("էթփձջրչճժծշ", alts("1234567890")),
            chars("քոեռտըւիօպխ", listOf(null, "ու", "և", null, null, null, null, null, null, null, null)),
            chars("ասդֆգհյկլև"),
            listOf(shift(2f)) + chars("զղցվբնմ", alts("՞՜՛«»֏-")) + del(2f),
            bottom(armenian = true, symbols = false, units = 11f),
        ), letters = true
    )

    val SYMBOLS = KbLayout(
        ID_SYM, "123", 10f, listOf(
            chars("1234567890"),
            chars("@#֏_&-+()/"),
            listOf(Key("=\\<", "", SYM2, 1.5f, func = true)) + chars("*\"':;!?") + del(1.5f),
            bottom(armenian = false, symbols = true, units = 10f),
        ), letters = false
    )

    val SYMBOLS2 = KbLayout(
        ID_SYM2, "=\\<", 10f, listOf(
            chars("~`|•√π÷×¶∆"),
            chars("£€$¥^°={}\\"),
            listOf(Key("?123", "", SYM, 1.5f, func = true)) + chars("՞՜՛«»։՝") + del(1.5f),
            bottom(armenian = false, symbols = true, units = 10f),
        ), letters = false
    )

    fun byId(id: Int) = when (id) { ID_HY -> HY; ID_SYM -> SYMBOLS; ID_SYM2 -> SYMBOLS2; else -> EN }
}
