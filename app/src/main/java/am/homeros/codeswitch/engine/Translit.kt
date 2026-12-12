package am.homeros.codeswitch.engine

/**
 * Armenian <-> Latin transliteration helpers.
 *
 * People write Armenian in Latin letters in many ways ("vonc es", "voncs", "inch ka", "4ka").
 * We map both the Armenian dictionary and the typed Latin text to a "loose key"
 * where ambiguous spellings collapse together, then look the key up.
 */
object Translit {

    private val ARM_TO_LAT = mapOf(
        'ա' to "a", 'բ' to "b", 'գ' to "g", 'դ' to "d", 'ե' to "e", 'զ' to "z", 'է' to "e",
        'ը' to "@", 'թ' to "t", 'ժ' to "zh", 'ի' to "i", 'լ' to "l", 'խ' to "x", 'ծ' to "ts",
        'կ' to "k", 'հ' to "h", 'ձ' to "dz", 'ղ' to "gh", 'ճ' to "ch", 'մ' to "m", 'յ' to "y",
        'ն' to "n", 'շ' to "sh", 'ո' to "o", 'չ' to "ch", 'պ' to "p", 'ջ' to "j", 'ռ' to "r",
        'ս' to "s", 'վ' to "v", 'տ' to "t", 'ր' to "r", 'ց' to "ts", 'ւ' to "v", 'փ' to "p",
        'ք' to "q", 'և' to "ev", 'օ' to "o", 'ֆ' to "f",
    )

    fun isArmenian(c: Char) = c in 'Ա'..'֏' || c == 'ﬓ' || c in 'ﬔ'..'ﬗ'
    fun hasArmenian(s: String) = s.any { isArmenian(it) }

    /** Canonical Latin spelling of an Armenian word (lower case). */
    fun armToLatin(word: String): String {
        val w = word.lowercase()
        val sb = StringBuilder()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            if (c == 'ո' && i + 1 < w.length && w[i + 1] == 'ւ') { sb.append('u'); i += 2; continue }
            if (c == 'ո' && i == 0) { sb.append("vo"); i++; continue }
            if (c == 'ե' && i == 0) { sb.append("ye"); i++; continue }
            sb.append(ARM_TO_LAT[c] ?: c.toString())
            i++
        }
        return sb.toString()
    }

    /** Collapses spelling variants so that different romanizations meet. */
    fun looseKey(latin: String): String {
        var s = latin.lowercase()
            .replace('’', '\'')
            .replace("4", "ch")          // "4ka" = չկա
            .replace("&", "ev")
            .replace("tch", "c")
            .replace("ch", "c")
            .replace("ts", "c")
            .replace("tz", "c")
            .replace("kh", "x")
            .replace("gh", "g")
            .replace("zh", "z")
            .replace("sh", "s")
            .replace("dz", "z")
            .replace("th", "t")
            .replace("ph", "p")
            .replace("ou", "u")
            .replace("rr", "r")
            .replace("q", "k")
            .replace("w", "v")
            .replace("@", "")
            .replace("'", "")
            .replace("ee", "e")
        if (s.startsWith("ye")) s = s.substring(1)
        if (s.startsWith("vo")) s = s.substring(1)
        return s
    }

    /** Rule-based fallback conversion of a romanized Armenian word to Armenian script. */
    fun latinToArm(latin: String): String {
        val w = latin.lowercase()
        val sb = StringBuilder()
        var i = 0
        fun at(s: String) = w.startsWith(s, i)
        while (i < w.length) {
            val start = i == 0
            when {
                at("tch") -> { sb.append('ճ'); i += 3 }
                start && at("vo") -> { sb.append('ո'); i += 2 }
                start && at("ye") -> { sb.append('ե'); i += 2 }
                at("sh") -> { sb.append('շ'); i += 2 }
                at("ch") -> { sb.append('չ'); i += 2 }
                at("zh") -> { sb.append('ժ'); i += 2 }
                at("gh") -> { sb.append('ղ'); i += 2 }
                at("kh") -> { sb.append('խ'); i += 2 }
                at("ts") || at("tz") -> { sb.append('ց'); i += 2 }
                at("dz") -> { sb.append('ձ'); i += 2 }
                at("th") -> { sb.append('թ'); i += 2 }
                at("ph") -> { sb.append('փ'); i += 2 }
                at("rr") -> { sb.append('ռ'); i += 2 }
                at("ou") -> { sb.append("ու"); i += 2 }
                at("ev") && (i + 2 == w.length || w[i + 2] !in "aeiouy") -> { sb.append('և'); i += 2 }
                else -> {
                    val c = w[i]
                    sb.append(
                        when (c) {
                            'a' -> "ա"; 'b' -> "բ"; 'g' -> "գ"; 'd' -> "դ"
                            'e' -> if (start) "է" else "ե"
                            'z' -> "զ"; 'i' -> "ի"; 'l' -> "լ"; 'x' -> "խ"; 'k' -> "կ"; 'h' -> "հ"
                            'm' -> "մ"; 'y' -> "յ"; 'n' -> "ն"
                            'o' -> if (start) "օ" else "ո"
                            'p' -> "պ"; 'j' -> "ջ"; 'r' -> "ր"; 's' -> "ս"; 'v', 'w' -> "վ"
                            't' -> "տ"; 'c' -> "ց"; 'u' -> "ու"; 'q' -> "ք"; 'f' -> "ֆ"
                            '@' -> "ը"; '4' -> "չ"; '&' -> "և"; '\'' -> ""
                            else -> c.toString()
                        }
                    )
                    i++
                }
            }
        }
        return sb.toString()
    }
}
