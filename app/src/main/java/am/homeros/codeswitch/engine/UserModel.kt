package am.homeros.codeswitch.engine

import java.io.File

/**
 * What the keyboard learns from the user, kept only on the device:
 * - words the user types that are not in the dictionaries
 * - which word follows which (bigrams), across both languages
 */
class UserModel {
    val words = HashMap<String, Int>()            // lowercased word -> times typed
    val display = HashMap<String, String>()       // lowercased -> how the user writes it (case)
    val bigrams = HashMap<String, HashMap<String, Int>>()
    val trusted = HashSet<String>()               // words the user insisted on (undid an autocorrect)
    private var changes = 0

    fun learnWord(word: String) {
        val k = word.lowercase()
        words.merge(k, 1, Int::plus)
        if (word != k && word.drop(1) != k.drop(1)) display[k] = word
        changes++
    }

    fun learnPair(prev: String, word: String) {
        bigrams.getOrPut(prev.lowercase()) { HashMap() }.merge(word.lowercase(), 1, Int::plus)
        changes++
        if (bigrams.size > 30000) prune()
    }

    fun trust(word: String) {
        trusted.add(word.lowercase()); learnWord(word); learnWord(word)
    }

    fun forget(word: String) {
        val k = word.lowercase()
        words.remove(k); trusted.remove(k); display.remove(k)
        bigrams.remove(k); bigrams.values.forEach { it.remove(k) }
        changes++
    }

    fun count(word: String) = words[word.lowercase()] ?: 0
    fun isKnown(word: String): Boolean {
        val k = word.lowercase()
        return k in trusted || (words[k] ?: 0) >= 2
    }

    fun next(prev: String): List<Pair<String, Int>> =
        bigrams[prev.lowercase()]?.entries?.sortedByDescending { it.value }?.map { it.key to it.value } ?: emptyList()

    private fun prune() {
        val drop = bigrams.entries.filter { e -> e.value.values.sum() <= 1 }.map { it.key }
        drop.take(drop.size / 2 + 1).forEach { bigrams.remove(it) }
    }

    fun clear() { words.clear(); display.clear(); bigrams.clear(); trusted.clear(); changes++ }

    val dirty get() = changes > 0

    /** Snapshot as text (call on the thread that mutates the model), then write it anywhere. */
    fun serialize(): String {
        val sb = StringBuilder()
        for ((w, c) in words) sb.append("W\t").append(w).append('\t').append(c).append('\t').append(display[w] ?: "").append('\n')
        for (w in trusted) sb.append("T\t").append(w).append('\n')
        for ((a, m) in bigrams) for ((b, c) in m) sb.append("B\t").append(a).append('\t').append(b).append('\t').append(c).append('\n')
        changes = 0
        return sb.toString()
    }

    companion object {
        fun write(file: File, text: String) {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
        }
    }

    fun load(file: File) {
        if (!file.exists()) return
        file.forEachLine { line ->
            val p = line.split('\t')
            when (p.getOrNull(0)) {
                "W" -> if (p.size >= 3) {
                    words[p[1]] = p[2].toIntOrNull() ?: 1
                    if (p.size >= 4 && p[3].isNotEmpty()) display[p[1]] = p[3]
                }
                "T" -> if (p.size >= 2) trusted.add(p[1])
                "B" -> if (p.size >= 4) bigrams.getOrPut(p[1]) { HashMap() }[p[2]] = p[3].toIntOrNull() ?: 1
            }
        }
        changes = 0
    }
}
