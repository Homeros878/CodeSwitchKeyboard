package am.homeros.codeswitch.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Swipe typing: turns a finger path across the keys into word candidates.
 * Compares the path with the ideal key-to-key path of each dictionary word
 * that starts and ends near the path's ends (shape matching, like SHARK2, simplified).
 */
class GestureDecoder(private val engine: CodeSwitchEngine) {

    class P(val x: Float, val y: Float)

    private val n = 40

    private fun length(pts: List<P>): Float {
        var l = 0f
        for (i in 1 until pts.size) l += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        return l
    }

    private fun resample(pts: List<P>, count: Int): Array<P> {
        if (pts.size == 1) return Array(count) { pts[0] }
        val total = length(pts)
        if (total <= 0f) return Array(count) { pts[0] }
        val step = total / (count - 1)
        val out = ArrayList<P>(count)
        out.add(pts[0])
        var acc = 0f
        var prev = pts[0]
        var i = 1
        while (i < pts.size && out.size < count) {
            val cur = pts[i]
            val d = hypot(cur.x - prev.x, cur.y - prev.y)
            if (acc + d >= step && d > 0f) {
                val t = (step - acc) / d
                val q = P(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                out.add(q)
                prev = q
                acc = 0f
            } else {
                acc += d
                prev = cur
                i++
            }
        }
        while (out.size < count) out.add(pts.last())
        return out.toTypedArray()
    }

    /**
     * @param path finger positions in pixels
     * @param keys centre of every letter key on the current layout (lower case)
     * @param keyWidth width of one key in pixels
     */
    fun decode(path: List<P>, keys: Map<Char, P>, keyWidth: Float, lang: Lang, prevWord: String?, limit: Int = 5): List<String> {
        if (path.size < 2 || keys.isEmpty()) return emptyList()
        val kw = keyWidth
        fun near(p: P, radius: Float) = keys.entries
            .map { it.key to hypot(it.value.x - p.x, it.value.y - p.y) }
            .filter { it.second <= radius * kw }
            .sortedBy { it.second }
            .take(3)
            .map { it.first }
            .ifEmpty { listOf(keys.minByOrNull { hypot(it.value.x - p.x, it.value.y - p.y) }!!.key) }

        val firsts = near(path.first(), 1.0f)
        val lasts = near(path.last(), 1.0f)
        val userPath = resample(path, n)
        val userLen = length(path) / kw

        data class Scored(val word: String, val score: Float)
        val scored = ArrayList<Scored>()
        for ((word, freq) in engine.gestureCandidates(firsts, lasts, lang).take(4000)) {
            val ideal = ArrayList<P>(word.length)
            var ok = true
            for (c in word) {
                val k = keys[c]
                if (k == null) { ok = false; break }
                val last = ideal.lastOrNull()
                if (last == null || last !== k) ideal.add(k)
            }
            if (!ok || ideal.isEmpty()) continue
            val idealLen = length(ideal) / kw
            if (abs(idealLen - userLen) > maxOf(2.5f, 0.55f * userLen)) continue

            // Shape distance: mean distance between the two resampled paths.
            val ip = resample(ideal, n)
            var d = 0f
            for (i in 0 until n) d += hypot(ip[i].x - userPath[i].x, ip[i].y - userPath[i].y)
            d /= n * kw
            if (d > 1.6f) continue

            // Every letter's key must lie close to the path somewhere.
            var worst = 0f
            for (k in ideal) {
                var best = Float.MAX_VALUE
                for (q in userPath) { val dd = hypot(k.x - q.x, k.y - q.y); if (dd < best) best = dd }
                if (best > worst) worst = best
            }
            worst /= kw
            val score = -4.5f * d - 2.5f * maxOf(0f, worst - 0.55f) +
                0.4f * ln(freq + 1f) + 0.5f * engine.contextBonus(prevWord, word)
            scored.add(Scored(word, score))
        }
        return scored.sortedByDescending { it.score }.take(limit).map { it.word }
    }
}
