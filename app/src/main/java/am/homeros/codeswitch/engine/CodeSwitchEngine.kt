package am.homeros.codeswitch.engine

import kotlin.math.ln

enum class Lang { HY, EN, HY_LATIN, RU }
enum class Kind { TYPED, CORRECTION, COMPLETION, TRANSLIT, PREDICTION }

data class Suggestion(val text: String, val kind: Kind, val lang: Lang, val score: Float = 0f)

class SuggestResult(
    val typed: String,
    val lang: Lang,
    val valid: Boolean,
    /** Ordered for the strip: [0] goes in the middle, [1] left, [2] right. */
    val suggestions: List<Suggestion>,
    /** What space should turn the typed word into, or null to keep it as typed. */
    val autoCorrect: Suggestion?,
)

class EngineSettings {
    var autoCorrect = true
    var autoTranslit = false   // turn "barev" into "բարև" automatically on space
    var learn = true
}

/**
 * The language brain of the keyboard: detects Armenian / English / romanized Armenian per word,
 * corrects typos without ever "correcting" one language into the other, completes words and
 * predicts the next word across both languages.
 */
class CodeSwitchEngine(
    enLines: Sequence<String>,
    hyLines: Sequence<String>,
    seedLines: Sequence<String>,
    val user: UserModel,
    val settings: EngineSettings = EngineSettings(),
    ruLines: Sequence<String> = emptySequence(),
) {
    private val ru = Trie(1 shl 12)
    private val en = Trie(1 shl 18)
    private val hy = Trie(1 shl 15)
    private val display = HashMap<String, String>()
    private val keyTrie = Trie(1 shl 14)                      // romanized keys of Armenian words
    private val keyWords = HashMap<String, MutableList<Pair<String, Int>>>()
    private val enModel = CharNGram()
    private val hyModel = CharNGram()
    private val seed = HashMap<String, MutableList<Pair<String, Int>>>()

    init {
        var n = 0
        for (line in enLines) {
            val p = line.split('\t'); if (p.size < 2) continue
            val f = p[1].toIntOrNull() ?: continue
            en.add(p[0], f)
            if (p.size > 2) display[p[0]] = p[2]
            if (n++ < 30000) enModel.train(Translit.looseKey(p[0]), ln(f + 1f))
        }
        for (line in hyLines) {
            val p = line.split('\t'); if (p.size < 2) continue
            val f = p[1].toIntOrNull() ?: continue
            val w = p[0]
            hy.add(w, f)
            if (p.size > 2) display[w] = p[2]
            val key = Translit.looseKey(Translit.armToLatin(w))
            keyTrie.add(key, f)
            keyWords.getOrPut(key) { ArrayList(2) }.add(w to f)
            hyModel.train(key, ln(f + 1f))
        }
        for (line in ruLines) {
            val p = line.split('\t'); if (p.size < 2) continue
            ru.add(p[0], p[1].toIntOrNull() ?: continue)
        }
        keyWords.values.forEach { l -> l.sortByDescending { it.second }; while (l.size > 4) l.removeAt(l.size - 1) }
        for (line in seedLines) {
            val p = line.split('\t'); if (p.size < 2 || line.startsWith("#")) continue
            seed.getOrPut(p[0].lowercase()) { ArrayList() }.add(p[1] to (p.getOrNull(2)?.toIntOrNull() ?: 1))
        }
    }

    // ------------------------------------------------------------------ language detection

    private fun hyFreq(w: String) = hy.freqOf(w)
    private fun enFreq(w: String) = en.freqOf(w)

    /** Language of an already finished word (used as context for the next one). */
    fun langOf(word: String, ctx: Lang? = null): Lang {
        val w = norm(word)
        if (Translit.hasArmenian(w)) return Lang.HY
        if (isCyrillic(w)) return Lang.RU
        return detectLatin(w, ctx)
    }

    private fun detectLatin(w: String, ctx: Lang?): Lang {
        if (w.isEmpty()) return ctx ?: Lang.EN
        val key = Translit.looseKey(w)
        val ef = enFreq(w)
        val hf = keyWords[key]?.firstOrNull()?.second ?: 0
        var s = 1.6f * (hyModel.score(key) - enModel.score(key))
        s += 0.8f * (ln(hf + 1f) - ln(ef + 1f))
        if (hf > 0 && ef == 0) s += 2f
        if (ef > 0 && hf == 0) s -= 2f
        s += when (ctx) { Lang.HY, Lang.HY_LATIN -> 1.5f; Lang.EN -> -1.5f; Lang.RU, null -> -1.0f }
        return if (s > 0) Lang.HY_LATIN else Lang.EN
    }

    /** Language of the context: the last word before the cursor. */
    fun contextLang(prev: List<String>): Lang? {
        var ctx: Lang? = null
        for (w in prev.takeLast(2)) ctx = langOf(w, ctx)
        return ctx
    }

    // ------------------------------------------------------------------ helpers

    private fun norm(s: String) = s.lowercase().replace('’', '\'').filter { it != '՞' && it != '՜' && it != '՛' }

    private fun maxCost(len: Int) = when {
        len <= 2 -> 0.6f
        len == 3 -> 1.0f
        len <= 5 -> 1.4f
        else -> 2.0f
    }

    private fun autoThreshold(len: Int) = when {
        len <= 2 -> -1f
        len == 3 -> 0.75f
        len == 4 -> 1.0f
        len <= 6 -> 1.4f
        else -> 1.8f
    }

    private val contractions = mapOf(
        "im" to "I'm", "dont" to "don't", "cant" to "can't", "didnt" to "didn't", "doesnt" to "doesn't",
        "isnt" to "isn't", "wasnt" to "wasn't", "ive" to "I've", "youre" to "you're", "thats" to "that's",
        "whats" to "what's", "theyre" to "they're", "wouldnt" to "wouldn't", "couldnt" to "couldn't",
        "shouldnt" to "shouldn't", "arent" to "aren't", "havent" to "haven't", "id" to "I'd",
    )

    /** Shows a dictionary word the way it should look, following the case the user typed. */
    fun present(word: String, typed: String): String {
        val base = user.display[word] ?: display[word] ?: word
        if (typed.isEmpty()) return base
        val letters = typed.filter { it.isLetter() }
        return when {
            letters.length > 1 && letters.all { it.isUpperCase() } -> base.uppercase()
            typed[0].isUpperCase() -> base.replaceFirstChar { it.uppercaseChar() }
            else -> base
        }
    }

    private fun ctxBoost(prev: String?, word: String): Float {
        if (prev == null) return 0f
        val p = prev.lowercase()
        var b = 0f
        user.bigrams[p]?.get(word)?.let { b += 1.2f * ln(it + 1f) + 1f }
        seed[p]?.firstOrNull { it.first == word }?.let { b += 1.5f }
        return b
    }

    // ------------------------------------------------------------------ suggestions

    fun suggest(typed: String, prev: List<String>): SuggestResult {
        if (typed.isEmpty()) return SuggestResult("", contextLang(prev) ?: Lang.EN, true, predict(prev), null)
        val w = norm(typed)
        val ctx = contextLang(prev)
        val prevWord = prev.lastOrNull()
        val cands = HashMap<String, Suggestion>()
        fun put(word: String, kind: Kind, lang: Lang, score: Float) {
            val cur = cands[word]
            if (cur == null || cur.score < score) cands[word] = Suggestion(word, kind, lang, score)
        }
        val userKnown = user.isKnown(w)
        val lang: Lang
        val valid: Boolean
        var bestFix: Suggestion? = null
        var bestFixCost = 99f

        if (isCyrillic(w)) {
            // Russian: suggestions only (the dictionary is small, so no automatic replacement).
            lang = Lang.RU
            valid = ru.contains(w) || userKnown
            for ((c, cf) in ru.complete(w, 10)) if (c != w)
                put(c, Kind.COMPLETION, Lang.RU, ln(cf + 1f) - 1.5f - 0.12f * (c.length - w.length) + ctxBoost(prevWord, c))
            for (m in ru.fuzzy(w, maxCost(w.length), KeyProximity::subCost, 40)) if (m.word != w)
                put(m.word, Kind.CORRECTION, Lang.RU, ln(m.freq + 1f) - 3f * m.cost + ctxBoost(prevWord, m.word))
            addUserCompletions(w, Lang.RU, ::put)
        } else if (Translit.hasArmenian(w)) {
            lang = Lang.HY
            val f = hyFreq(w)
            valid = f > 0 || userKnown
            for ((c, cf) in hy.complete(w, 10)) if (c != w)
                put(c, Kind.COMPLETION, Lang.HY, ln(cf + 1f) - 1.5f - 0.12f * (c.length - w.length) + ctxBoost(prevWord, c))
            for (m in hy.fuzzy(w, maxCost(w.length), KeyProximity::subCost, 60)) if (m.word != w) {
                val sc = ln(m.freq + 1f) - 3f * m.cost + ctxBoost(prevWord, m.word)
                put(m.word, Kind.CORRECTION, Lang.HY, sc)
                if (bestFix == null || sc > bestFix.score) { bestFix = Suggestion(m.word, Kind.CORRECTION, Lang.HY, sc); bestFixCost = m.cost }
            }
            // "բարեվ" / "բարեւ" -> "բարև"
            val alt = w.replace("էվ", "և").replace("եվ", "և").replace("եւ", "և")
            if (alt != w && hyFreq(alt) > 0) {
                val sc = ln(hyFreq(alt) + 1f) - 0.5f
                put(alt, Kind.CORRECTION, Lang.HY, sc)
                if (bestFix == null || bestFixCost > 0.2f) { bestFix = Suggestion(alt, Kind.CORRECTION, Lang.HY, sc); bestFixCost = 0.2f }
            }
            addUserCompletions(w, Lang.HY, ::put)
        } else {
            val ef = enFreq(w)
            val key = Translit.looseKey(w)
            val exactHy = keyWords[key].orEmpty()
            val raw = ArrayList<Suggestion>()
            fun cand(word: String, kind: Kind, l: Lang, score: Float) { raw.add(Suggestion(word, kind, l, score)) }

            // Armenian-script versions of romanized Armenian.
            for ((a, af) in exactHy) cand(a, Kind.TRANSLIT, Lang.HY, ln(af + 1f) + 1f + ctxBoost(prevWord, a))
            for (m in keyTrie.fuzzy(key, maxCost(key.length) * 0.8f, KeyProximity::subCost, 25)) if (m.word != key)
                for ((a, af) in keyWords[m.word].orEmpty())
                    cand(a, Kind.TRANSLIT, Lang.HY, ln(af + 1f) - 3f * m.cost + ctxBoost(prevWord, a))
            if (key.length >= 2) for ((k, _) in keyTrie.complete(key, 6)) if (k != key)
                for ((a, af) in keyWords[k].orEmpty().take(2))
                    cand(a, Kind.TRANSLIT, Lang.HY, ln(af + 1f) - 2f - 0.15f * (k.length - key.length) + ctxBoost(prevWord, a))

            // English.
            val contraction = contractions[w]
            if (contraction != null) cand(contraction.lowercase(), Kind.CORRECTION, Lang.EN, 12f)
            for ((c, cf) in en.complete(w, 10)) if (c != w)
                cand(c, Kind.COMPLETION, Lang.EN, ln(cf + 1f) - 1.5f - 0.12f * (c.length - w.length) + ctxBoost(prevWord, c))
            val enFix = HashMap<String, Float>()
            for (m in en.fuzzy(w, maxCost(w.length), KeyProximity::subCost, 60, minFreq = 6)) if (m.word != w) {
                cand(m.word, Kind.CORRECTION, Lang.EN, ln(m.freq + 1f) - 3f * m.cost + ctxBoost(prevWord, m.word))
                enFix[m.word] = m.cost
            }

            // Decide the language. Exact dictionary hits use the detector; for unknown words
            // the best-fitting candidate on each side also votes.
            lang = if (ef > 0 || exactHy.isNotEmpty() || userKnown) detectLatin(w, ctx) else {
                val bestHy = raw.filter { it.kind == Kind.TRANSLIT }.maxOfOrNull { it.score } ?: -5f
                val bestEn = raw.filter { it.lang == Lang.EN }.maxOfOrNull { it.score } ?: -5f
                val k2 = Translit.looseKey(w)
                var s = 0.6f * (bestHy - bestEn) + 1.2f * (hyModel.score(k2) - enModel.score(k2))
                s += when (ctx) { Lang.HY, Lang.HY_LATIN -> 1.2f; Lang.EN -> -1.2f; Lang.RU, null -> -0.5f }
                if (s > 0) Lang.HY_LATIN else Lang.EN
            }
            valid = ef > 0 || userKnown || (lang == Lang.HY_LATIN && exactHy.isNotEmpty())
            val hyBias = if (lang == Lang.HY_LATIN) 1.5f else -2.5f
            val enBias = if (lang == Lang.EN) 0f else -2.5f
            for (c in raw) put(c.text, c.kind, c.lang, c.score + if (c.kind == Kind.TRANSLIT) hyBias else enBias)
            if (lang == Lang.HY_LATIN && exactHy.isEmpty() && w.length >= 2)
                put(Translit.latinToArm(w), Kind.TRANSLIT, Lang.HY, 1f)

            if (lang == Lang.EN) {
                if (contraction != null) { bestFix = Suggestion(contraction.lowercase(), Kind.CORRECTION, Lang.EN, 12f); bestFixCost = 0f }
                else for (c in raw) {
                    val cost = enFix[c.text] ?: continue
                    if (c.kind == Kind.CORRECTION && (bestFix == null || c.score > bestFix!!.score)) { bestFix = c; bestFixCost = cost }
                }
            }
            addUserCompletions(w, lang, ::put)
        }
        cands.remove(w)

        // ---- autocorrect decision
        var auto: Suggestion? = null
        val hasInnerCaps = typed.drop(1).any { it.isUpperCase() } && !typed.all { !it.isLetter() || it.isUpperCase() }
        if (settings.autoCorrect && !hasInnerCaps && typed.none { it.isDigit() }) {
            when (lang) {
                Lang.HY_LATIN -> if (settings.autoTranslit) {
                    auto = cands.values.filter { it.kind == Kind.TRANSLIT }.maxByOrNull { it.score }
                }
                Lang.RU -> {}
                Lang.HY, Lang.EN -> {
                    val fix = bestFix
                    if (!valid && fix != null && bestFixCost <= autoThreshold(w.length) && fix.score > 1.5f) auto = fix
                    // Proper capitalization of a valid word ("i" -> "I").
                    if (valid && auto == null && lang == Lang.EN && display[w]?.let { it != w && it.lowercase() == w } == true)
                        auto = Suggestion(w, Kind.CORRECTION, Lang.EN, 99f)
                }
            }
        }

        // ---- order for the strip
        val ranked = cands.values.sortedByDescending { it.score }
        val typedS = Suggestion(typed, Kind.TYPED, lang, 0f)
        val out = ArrayList<Suggestion>(3)
        if (auto != null) {
            val a = auto.copy(text = present(auto.text, typed))
            out.add(a)
            if (!typed.equals(a.text, ignoreCase = false)) out.add(typedS)
            auto = a
        } else {
            out.add(typedS)
        }
        for (s in ranked) {
            if (out.size >= 3) break
            val t = present(s.text, typed)
            if (out.none { it.text.equals(t, ignoreCase = true) }) out.add(s.copy(text = t))
        }
        return SuggestResult(typed, lang, valid, out, auto)
    }

    private inline fun addUserCompletions(w: String, lang: Lang, put: (String, Kind, Lang, Float) -> Unit) {
        for ((u, c) in user.words) {
            if (c >= 2 && u.length > w.length && u.startsWith(w) && scriptOf(u) == scriptOf(w))
                put(u, Kind.COMPLETION, lang, ln(c * 40f + 1f) - 1f)
        }
    }

    // ------------------------------------------------------------------ prediction

    fun predict(prev: List<String>, n: Int = 3): List<Suggestion> {
        val p = prev.lastOrNull()?.let { norm(it) }
        val scores = HashMap<String, Float>()
        if (p != null) {
            user.bigrams[p]?.forEach { (w, c) -> scores.merge(w, 2f + ln(c.toFloat()) * 1.5f, Float::plus) }
            seed[p]?.forEach { (w, c) -> scores.merge(w, 1f + ln(c.toFloat() + 1f) * 0.5f, Float::plus) }
        }
        val ctx = contextLang(prev)
        val fill = when {
            p == null -> listOf("Ես", "Բարև", "I", "Ինչ", "Hi")
            ctx == Lang.EN -> listOf("the", "to", "and", "I", "you")
            ctx == Lang.RU -> listOf("и", "я", "не", "что", "в")
            else -> listOf("ու", "էլ", "որ", "ա", "չէ")
        }
        val out = scores.entries.sortedByDescending { it.value }.map { it.key }.toMutableList()
        for (f in fill) if (out.size < n + 2 && out.none { it.equals(f, true) }) out.add(f)
        return out.take(n).map { w ->
            Suggestion(present(w, ""), Kind.PREDICTION, scriptOf(w))
        }
    }

    // ------------------------------------------------------------------ learning

    fun isDictionaryWord(w: String): Boolean {
        val k = norm(w)
        return when (scriptOf(k)) {
            Lang.HY -> hyFreq(k) > 0
            Lang.RU -> ru.contains(k)
            else -> enFreq(k) > 0 || keyWords.containsKey(Translit.looseKey(k))
        }
    }

    /** Called for every word the user commits. */
    fun learn(prev: String?, word: String) {
        if (!settings.learn || word.none { it.isLetter() }) return
        val k = norm(word)
        if (!isDictionaryWord(k) || user.words.containsKey(k)) user.learnWord(word)
        if (prev != null && prev.any { it.isLetter() }) user.learnPair(norm(prev), k)
    }

    /** The user undid an autocorrection: never correct this word again. */
    fun rejectCorrection(original: String) {
        if (settings.learn) user.trust(original) else user.trusted.add(norm(original))
    }

    // ------------------------------------------------------------------ scripts & gestures

    private fun isCyrillic(w: String) = w.any { it in '\u0400'..'\u04FF' }

    /** HY for Armenian letters, RU for Cyrillic, EN for everything else. */
    fun scriptOf(w: String): Lang = when {
        Translit.hasArmenian(w) -> Lang.HY
        isCyrillic(w) -> Lang.RU
        else -> Lang.EN
    }

    /**
     * Dictionary words for swipe typing: they start with one of [firsts] and end with one of [lasts].
     * Returns (word, frequency) pairs, most frequent first. User-learned words are included.
     */
    fun gestureCandidates(firsts: Collection<Char>, lasts: Collection<Char>, lang: Lang, perStart: Int = 2500): List<Pair<String, Int>> {
        val trie = when (lang) { Lang.HY -> hy; Lang.RU -> ru; else -> en }
        val out = HashMap<String, Int>()
        for (f in firsts) {
            for ((w, fr) in trie.complete(f.toString(), perStart)) {
                if (w.length >= 2 && w.last() in lasts) out[w] = maxOf(out[w] ?: 0, fr)
            }
        }
        for ((u, c) in user.words) {
            if (c >= 2 && u.length >= 2 && u[0] in firsts && u.last() in lasts && scriptOf(u) == (if (lang == Lang.HY_LATIN) Lang.EN else lang))
                out[u] = maxOf(out[u] ?: 0, c * 40)
        }
        return out.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    /** Context bonus for the gesture decoder (same signal as typing). */
    fun contextBonus(prev: String?, word: String) = ctxBoost(prev, word)
}
