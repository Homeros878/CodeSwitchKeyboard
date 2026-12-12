package am.homeros.codeswitch.engine

import kotlin.math.ln

/** Tiny character trigram model used to tell English from romanized Armenian. */
class CharNGram {
    private val tri = HashMap<String, Float>()
    private val bi = HashMap<String, Float>()
    private var vocab = 40f

    fun train(word: String, weight: Float) {
        val s = "^^$word$"
        for (i in 2 until s.length) {
            val ctx = s.substring(i - 2, i)
            tri.merge(s.substring(i - 2, i + 1), weight, Float::plus)
            bi.merge(ctx, weight, Float::plus)
        }
    }

    /** Average log-probability per character (higher = more typical). */
    fun score(word: String): Float {
        if (word.isEmpty()) return -10f
        val s = "^^$word$"
        var sum = 0.0
        for (i in 2 until s.length) {
            val t = tri[s.substring(i - 2, i + 1)] ?: 0f
            val b = bi[s.substring(i - 2, i)] ?: 0f
            sum += ln((t + 0.1) / (b + 0.1 * vocab))
        }
        return (sum / (s.length - 2)).toFloat()
    }
}
