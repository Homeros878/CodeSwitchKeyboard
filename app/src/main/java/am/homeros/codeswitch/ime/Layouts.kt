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
    const val EMOJI = -8
    const val SPACE = 32

    const val ID_EN = 0
    const val ID_HY = 1
    const val ID_SYM = 2
    const val ID_SYM2 = 3
    const val ID_RU = 4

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
        val first = if (symbols) Key("ABC", "", ABC, 1f, func = true) else Key("?123", "", SYM, 1f, func = true)
        val s = units / 10f   // stretch to the row width (10 or 11 units)
        return listOf(
            first.copy(width = 1.3f * s),
            Key("😊", "", EMOJI, 1f * s, func = true),
            Key("🌐", "", LANG, 1f * s, func = true),
            Key(",", ",", width = 1f * s, alt = if (armenian) "՝" else "!"),
            Key(" ", " ", SPACE, 3.2f * s),
            Key(".", ".", width = 1f * s, alt = if (armenian) "։" else "?"),
            Key("⏎", "", ENTER, 1.5f * s, func = true),
        )
    }

    private fun numberRow(units: Float): List<Key> =
        chars("1234567890").map { it.copy(width = units / 10f) }

    private fun en(numbers: Boolean) = KbLayout(
        ID_EN, "English", 10f, listOfNotNull(
            if (numbers) numberRow(10f) else null,
            chars("qwertyuiop", if (numbers) emptyList() else alts("1234567890")),
            chars("asdfghjkl", alts("@#$&-+()/")),
            listOf(shift(1.5f)) + chars("zxcvbnm", alts("*\"':;!?")) + del(1.5f),
            bottom(armenian = false, symbols = false, units = 10f),
        ), letters = true
    )

    /** Armenian phonetic layout: 38 letters + և. */
    private fun hy(numbers: Boolean) = KbLayout(
        ID_HY, "Հայերեն", 11f, listOfNotNull(
            if (numbers) numberRow(11f) else null,
            chars("էթփձջրչճժծշ", if (numbers) emptyList() else alts("1234567890")),
            chars("քոեռտըւիօպխ", listOf(null, "ու", "և", null, null, null, null, null, null, null, null)),
            chars("ասդֆգհյկլև"),
            listOf(shift(2f)) + chars("զղցվբնմ", alts("՞՜՛«»֏-")) + del(2f),
            bottom(armenian = true, symbols = false, units = 11f),
        ), letters = true
    )

    private fun ru(numbers: Boolean) = KbLayout(
        ID_RU, "Русский", 11f, listOfNotNull(
            if (numbers) numberRow(11f) else null,
            chars("йцукенгшщзх", if (numbers) listOf(null, null, null, null, "ё") else listOf("1", "2", "3", "4", "ё", "6", "7", "8", "9", "0", "ъ")),
            chars("фывапролджэ"),
            listOf(shift(1f)) + chars("ячсмитьбю", listOf(null, null, null, null, null, null, "ъ", null, null)) + del(1f),
            bottom(armenian = false, symbols = false, units = 11f),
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

    private val cache = HashMap<Pair<Int, Boolean>, KbLayout>()

    fun byId(id: Int, numbers: Boolean = false): KbLayout = when (id) {
        ID_SYM -> SYMBOLS
        ID_SYM2 -> SYMBOLS2
        else -> cache.getOrPut(id to numbers) {
            when (id) { ID_HY -> hy(numbers); ID_RU -> ru(numbers); else -> en(numbers) }
        }
    }

    fun displayName(id: Int) = when (id) { ID_HY -> "Հայերեն"; ID_RU -> "Русский"; else -> "English" }
    fun shortName(id: Int) = when (id) { ID_HY -> "ՀԱՅ"; ID_RU -> "РУ"; else -> "EN" }
}
