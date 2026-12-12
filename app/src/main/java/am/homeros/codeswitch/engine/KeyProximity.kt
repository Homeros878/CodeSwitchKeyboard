package am.homeros.codeswitch.engine

import kotlin.math.hypot

/** Substitution costs based on key distance on the layout and on common spelling confusions. */
object KeyProximity {

    /** Letter rows of the layouts and their horizontal offsets in key widths. */
    val EN_ROWS = listOf("qwertyuiop" to 0f, "asdfghjkl" to 0.5f, "zxcvbnm" to 1.5f)
    val HY_ROWS = listOf("էթփձջրչճժծշ" to 0f, "քոեռտըւիօպխ" to 0f, "ասդֆգհյկլև" to 0.5f, "զղցվբնմ" to 2f)
    val RU_ROWS = listOf("йцукенгшщзх" to 0f, "фывапролджэ" to 0f, "ячсмитьбю" to 1f)

    private val pos = HashMap<Char, Pair<Float, Float>>()
    private val confusable = HashMap<Long, Float>()

    private fun key(a: Char, b: Char) = (minOf(a, b).code.toLong() shl 32) or maxOf(a, b).code.toLong()

    init {
        // Separate coordinate spaces: Latin keys and Armenian keys never compare by distance.
        for ((li, rows) in listOf(EN_ROWS, HY_ROWS, RU_ROWS).withIndex()) {
            for ((r, p) in rows.withIndex()) {
                val (letters, off) = p
                letters.forEachIndexed { i, c -> pos[c] = (i + off + li * 1000f) to r.toFloat() }
            }
        }
        fun conf(a: Char, b: Char, cost: Float) { confusable[key(a, b)] = cost }
        // Armenian letters that sound alike or are mixed up in casual writing.
        conf('ե', 'է', .35f); conf('ո', 'օ', .35f); conf('ր', 'ռ', .4f); conf('տ', 'թ', .5f)
        conf('պ', 'փ', .5f); conf('կ', 'ք', .5f); conf('գ', 'ք', .7f); conf('ց', 'ծ', .5f)
        conf('չ', 'ճ', .45f); conf('ձ', 'ծ', .6f); conf('ջ', 'ճ', .6f); conf('ը', 'ի', .7f)
        conf('դ', 'տ', .7f); conf('բ', 'պ', .7f); conf('ղ', 'խ', .7f); conf('ց', 'ձ', .6f)
        conf('е', 'ё', .2f); conf('ь', 'ъ', .4f); conf('и', 'й', .4f)
        // English vowel confusion.
        conf('a', 'e', .8f); conf('i', 'y', .8f); conf('e', 'i', .8f); conf('o', 'u', .8f); conf('c', 'k', .8f); conf('s', 'z', .8f)
    }

    fun subCost(typed: Char, dict: Char): Float {
        if (typed == dict) return 0f
        confusable[key(typed, dict)]?.let { return it }
        val a = pos[typed] ?: return 1f
        val b = pos[dict] ?: return 1f
        val d = hypot(a.first - b.first, a.second - b.second)
        return when {
            d <= 1.15f -> 0.55f
            d <= 1.6f -> 0.8f
            else -> 1f
        }
    }
}
