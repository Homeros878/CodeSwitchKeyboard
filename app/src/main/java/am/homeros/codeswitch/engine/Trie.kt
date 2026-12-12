package am.homeros.codeswitch.engine

import java.util.PriorityQueue

/**
 * Compact array-based trie (first-child / next-sibling).
 * Stores a frequency per word and the max frequency of each subtree,
 * which makes top-k completion and pruned fuzzy search fast.
 */
class Trie(initialCapacity: Int = 1024) {
    private var ch = CharArray(initialCapacity)
    private var child = IntArray(initialCapacity) { -1 }
    private var next = IntArray(initialCapacity) { -1 }
    private var freq = IntArray(initialCapacity)
    private var maxF = IntArray(initialCapacity)
    private var size = 1 // node 0 = root
    var wordCount = 0
        private set

    private fun ensure() {
        if (size < ch.size) return
        val n = ch.size * 2
        ch = ch.copyOf(n)
        child = child.copyOf(n).also { it.fill(-1, size, n) }
        next = next.copyOf(n).also { it.fill(-1, size, n) }
        freq = freq.copyOf(n)
        maxF = maxF.copyOf(n)
    }

    private fun findChild(node: Int, c: Char): Int {
        var k = child[node]
        while (k != -1) {
            if (ch[k] == c) return k
            k = next[k]
        }
        return -1
    }

    /** Inserts or raises the frequency of [word]. */
    fun add(word: String, f: Int) {
        if (word.isEmpty()) return
        var node = 0
        if (f > maxF[0]) maxF[0] = f
        for (c in word) {
            var k = findChild(node, c)
            if (k == -1) {
                ensure()
                k = size++
                ch[k] = c
                next[k] = child[node]
                child[node] = k
            }
            if (f > maxF[k]) maxF[k] = f
            node = k
        }
        if (freq[node] == 0) wordCount++
        if (f > freq[node]) freq[node] = f
    }

    private fun nodeOf(prefix: String): Int {
        var node = 0
        for (c in prefix) {
            node = findChild(node, c)
            if (node == -1) return -1
        }
        return node
    }

    fun freqOf(word: String): Int {
        val n = nodeOf(word)
        return if (n == -1) 0 else freq[n]
    }

    fun contains(word: String) = freqOf(word) > 0
    fun hasPrefix(prefix: String) = nodeOf(prefix) != -1

    /** Top [k] words starting with [prefix] (may include the prefix itself), best first. */
    fun complete(prefix: String, k: Int): List<Pair<String, Int>> {
        val start = nodeOf(prefix)
        if (start == -1) return emptyList()
        data class Item(val node: Int, val text: String, val prio: Int, val isWord: Boolean)
        val pq = PriorityQueue<Item>(compareByDescending { it.prio })
        pq.add(Item(start, prefix, maxF[start], false))
        val out = ArrayList<Pair<String, Int>>(k)
        while (pq.isNotEmpty() && out.size < k) {
            val it = pq.poll()
            if (it.isWord) { out.add(it.text to it.prio); continue }
            if (freq[it.node] > 0) pq.add(Item(it.node, it.text, freq[it.node], true))
            var c = child[it.node]
            while (c != -1) {
                pq.add(Item(c, it.text + ch[c], maxF[c], false))
                c = next[c]
            }
        }
        return out
    }

    class Match(val word: String, val cost: Float, val freq: Int)

    /**
     * Weighted Damerau-Levenshtein search. [subCost] gives the substitution
     * cost between the typed char and a dictionary char (0 when equal).
     */
    fun fuzzy(
        query: String,
        maxCost: Float,
        subCost: (Char, Char) -> Float,
        limit: Int = 12,
        minFreq: Int = 1,
    ): List<Match> {
        val n = query.length
        if (n == 0) return emptyList()
        val results = ArrayList<Match>()
        val maxDepth = n + maxCost.toInt() + 1
        val rows = Array(maxDepth + 2) { FloatArray(n + 1) }
        for (j in 0..n) rows[0][j] = j.toFloat()
        val path = CharArray(maxDepth + 2)

        fun walk(node: Int, depth: Int) {
            var c = child[node]
            while (c != -1) {
                if (maxF[c] >= minFreq && depth + 1 <= maxDepth) {
                    val d = depth + 1
                    val ch0 = ch[c]
                    path[d] = ch0
                    val prev = rows[d - 1]
                    val row = rows[d]
                    row[0] = d.toFloat()
                    var rowMin = row[0]
                    for (j in 1..n) {
                        val q = query[j - 1]
                        val sc = if (q == ch0) 0f else subCost(q, ch0)
                        // Missing a doubled letter ("helo" -> "hello") or typing one twice is cheap.
                        val omit = if (d > 1 && ch0 == path[d - 1]) 0.45f else 1f
                        val extra = if (j > 1 && q == query[j - 2]) 0.45f else 1f
                        var v = minOf(prev[j] + omit, row[j - 1] + extra, prev[j - 1] + sc)
                        if (d > 1 && j > 1 && q == path[d - 1] && query[j - 2] == ch0) {
                            v = minOf(v, rows[d - 2][j - 2] + 0.7f)
                        }
                        row[j] = v
                        if (v < rowMin) rowMin = v
                    }
                    if (freq[c] >= minFreq && row[n] <= maxCost) {
                        results.add(Match(String(path, 1, d), row[n], freq[c]))
                    }
                    if (rowMin <= maxCost) walk(c, d)
                }
                c = next[c]
            }
        }
        walk(0, 0)
        results.sortWith(compareBy<Match> { it.cost }.thenByDescending { it.freq })
        return if (results.size > limit) results.subList(0, limit) else results
    }
}
