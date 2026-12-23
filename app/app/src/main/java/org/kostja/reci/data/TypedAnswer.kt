package org.kostja.reci.data

import java.text.Normalizer

// The word typed on a card against the word of the card, without the screen. The same as
// typed-answer.js and TypedAnswer.swift; tests/typed-answer.json holds the cases all three run.
//
// The keys are those of the search. Serbian and Russian are folded: stress marks, case, ё, and
// the two scripts of Serbian as one. The other languages stay as written but for case and
// punctuation: fold() takes marks off Latin vowels, and "esta" would pass for "está".
object TypedAnswer {
    // The word, the word in plain Latin letters (kuca), a near miss, another word, nothing typed;
    // of the variants of an answer the earlier kind wins.
    enum class Kind { RIGHT, LOOSE, NEAR, WRONG, EMPTY }

    // What a near miss is about: «се», the article, the marks of the letters, a slip of the finger.
    enum class Hint { SE, ARTICLE, MARKS, TYPO }

    // A letter of the answer typed without its mark is MARKED; EXTRA is typed only, MISSING is in
    // the answer only.
    enum class Type { EQUAL, MARKED, EXTRA, MISSING }

    data class Run(val type: Type, val text: String)

    data class Verdict(val kind: Kind, val hint: Hint?, val diff: List<Run>)

    private const val MAX_WORDS = 3

    private val ARTICLES = mapOf(
        "de" to setOf("der", "die", "das", "ein", "eine"),
        "fr" to setOf("le", "la", "les", "l", "un", "une"),
        "es" to setOf("el", "la", "los", "las", "un", "una"),
        "it" to setOf("il", "lo", "la", "i", "gli", "le", "l", "un", "una", "uno"),
        "pt" to setOf("o", "a", "os", "as", "um", "uma"),
        "nl" to setOf("de", "het", "een"),
    )

    // Written without spaces: one other character is another word there, not a slip.
    private val UNSPACED = setOf("ja", "zh", "yue", "th", "lo", "km", "my", "bo")

    private val BRACKETS = Regex("""\([^()]*\)""")
    private val MARKS = Regex("[\\u0300-\\u036f]")

    // An imported deck may name a script or a region: sr-Latn.
    private fun primary(lang: String) = lang.lowercase().substringBefore('-')

    // Characters, not UTF-16 units: the three languages of the ports count units differently.
    private fun letters(s: String) = s.codePoints().toArray().map { String(Character.toChars(it)) }

    // Letters, digits and marks, with one space for whatever stands between them.
    private fun words(text: String): String {
        val out = StringBuilder()
        var gap = false
        for (cp in text.codePoints().toArray()) {
            if (!SearchCore.kept(cp)) {
                gap = true
                continue
            }
            if (gap && out.isNotEmpty()) out.append(' ')
            gap = false
            out.appendCodePoint(cp)
        }
        return out.toString()
    }

    // An English verb may be written with "to" or without it.
    private fun key(text: String, p: String): String {
        if (p == "sr" || p == "ru") return SearchCore.fold(text, p)
        val k = words(SearchCore.literalKey(text))
        return if (p == "en") k.removePrefix("to ") else k
    }

    private fun withoutBrackets(s: String) = s.replace(BRACKETS, " ")

    // What passes for the answer: all of it, a part of "a / b" or "a; b", the part before a comma
    // ("go, went, gone", "der Hund, -e"), each with the words in brackets and without them.
    private fun variants(answer: String): List<String> {
        val parts = answer.split(';', '/')
        return (listOf(answer) + parts + parts.map { it.substringBefore(',') }).flatMap { listOf(it, withoutBrackets(it)) }
    }

    // Whether a card of this word asks to type it: not a phrase, nor an article of the reference.
    fun typeable(answer: String, pos: String, lang: String): Boolean {
        if (pos == "phrase" || pos == "compare" || pos == "note") return false
        val k = key(withoutBrackets(answer), primary(lang))
        return k.isNotEmpty() && k.split(' ').size <= MAX_WORDS
    }

    // How many letters to change, put in, leave out or swap with the next one.
    private fun distance(x: List<String>, y: List<String>): Int {
        val d = Array(x.size + 1) { i -> IntArray(y.size + 1) { j -> i + j } }
        for (i in 1..x.size) for (j in 1..y.size) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && x[i - 1] == y[j - 2] && x[i - 2] == y[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[x.size][y.size]
    }

    private fun slips(letters: Int) = if (letters < 5) 0 else if (letters < 10) 1 else 2

    private fun withoutSe(k: String) = k.split(' ').filter { it != "se" }.joinToString(" ")

    private fun withoutArticle(k: String, articles: Set<String>): String {
        val at = k.indexOf(' ')
        return if (at > 0 && k.substring(0, at) in articles) k.substring(at + 1) else k
    }

    private fun unmarked(k: String) =
        Normalizer.normalize(Normalizer.normalize(k, Normalizer.Form.NFD).replace(MARKS, ""), Normalizer.Form.NFC).replace("ß", "ss")

    // The typed key t against the key k of one variant: the kind and what a near miss is about.
    private fun compare(t: String, k: String, p: String, plain: Boolean): Pair<Kind, Hint?> {
        if (t == k) return Kind.RIGHT to null
        fun lax(s: String) = if (p == "sr" && plain) SearchCore.loose(s) else s
        val a = lax(t)
        val b = lax(k)
        if (a == b) return Kind.LOOSE to null
        if (p == "sr" && withoutSe(a) == withoutSe(b)) return Kind.NEAR to Hint.SE
        val articles = ARTICLES[p]
        if (articles != null && withoutArticle(a, articles) == withoutArticle(b, articles)) return Kind.NEAR to Hint.ARTICLE
        if (p in UNSPACED) return Kind.WRONG to null
        fun bare(s: String) = unmarked(if (p == "sr") SearchCore.loose(s) else s)
        if (bare(a) == bare(b)) return Kind.NEAR to Hint.MARKS
        val x = letters(a)
        val y = letters(b)
        return if (distance(x, y) <= slips(y.count { it != " " })) Kind.NEAR to Hint.TYPO else Kind.WRONG to null
    }

    // The verdict on what was typed for a word: its kind, what a near miss is about, and the
    // letters of both (diff). The best of the variants counts, the first of equals.
    fun check(typed: String, answer: String, lang: String): Verdict {
        val p = primary(lang)
        val t = key(typed, p)
        if (t.isEmpty()) return Verdict(Kind.EMPTY, null, emptyList())
        val plain = SearchCore.isPlain(typed)
        val (variant, found) = variants(answer).mapNotNull { v ->
            key(v, p).takeIf { it.isNotEmpty() }?.let { v to compare(t, it, p, plain) }
        }.minBy { it.second.first }
        return Verdict(found.first, found.second, diff(typed, variant, p))
    }

    // The answer a verdict gives: true is «Знаю», false «Не знаю»; a near miss gives none, since
    // only the user can tell a slip from a word not known.
    fun knows(kind: Kind): Boolean? = if (kind == Kind.NEAR) null else kind == Kind.RIGHT || kind == Kind.LOOSE

    private fun cyrillic(s: String) = s.any { it in '\u0400'..'\u04ff' }

    // What was typed against the answer, as runs of their keys. Serbian is in Latin letters,
    // unless both are in Cyrillic.
    private fun diff(typed: String, answer: String, p: String): List<Run> {
        val both = p == "sr" && cyrillic(typed) && cyrillic(answer)
        val latin = p == "sr" && !both
        fun split(s: String): List<String> {
            val all = letters(if (both) SearchCore.fold(s, "") else key(s, p))
            if (!latin) return all
            // A keyboard without Serbian types đ as dj: one letter.
            val out = mutableListOf<String>()
            for (c in all) if (c == "j" && out.lastOrNull() == "d") out[out.lastIndex] = "dj" else out += c
            return out
        }
        val x = split(typed)
        val y = split(answer)
        fun marked(a: String, b: String) = latin && a != b && SearchCore.loose(a) == SearchCore.loose(b)
        fun cost(a: String, b: String) = if (a == b) 0 else if (marked(a, b)) 1 else 3
        val d = Array(x.size + 1) { i -> IntArray(y.size + 1) { j -> 2 * (i + j) } }
        for (i in 1..x.size) for (j in 1..y.size) {
            d[i][j] = minOf(d[i - 1][j - 1] + cost(x[i - 1], y[j - 1]), d[i - 1][j] + 2, d[i][j - 1] + 2)
        }
        // From the end back. Of equal ways a pair of letters goes first, then a letter left out:
        // the order makes the runs the same in the three ports.
        val out = ArrayDeque<Run>()
        var extra = ""
        var missing = ""
        fun add(type: Type, text: String) {
            if (text.isEmpty()) return
            val first = out.firstOrNull()
            if (first?.type == type) out[0] = Run(type, text + first.text) else out.addFirst(Run(type, text))
        }
        // Changes in a row read as all that was typed, then all that was meant.
        fun flush() {
            add(Type.MISSING, missing)
            add(Type.EXTRA, extra)
            extra = ""
            missing = ""
        }
        var i = x.size
        var j = y.size
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && d[i][j] == d[i - 1][j - 1] + cost(x[i - 1], y[j - 1])) {
                val a = x[--i]
                val b = y[--j]
                if (a == b || marked(a, b)) {
                    flush()
                    add(if (a == b) Type.EQUAL else Type.MARKED, b)
                } else {
                    extra = a + extra
                    missing = b + missing
                }
            } else if (j > 0 && d[i][j] == d[i][j - 1] + 2) {
                missing = y[--j] + missing
            } else {
                extra = x[--i] + extra
            }
        }
        flush()
        return out
    }
}
