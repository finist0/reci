package org.kostja.reci.data

import java.text.Normalizer

// The word typed on a card against the word of the card, without the screen. The same as
// typed-answer.js and TypedAnswer.swift; tests/typed-answer.json holds the cases all three run.
//
// The keys are those of the search. Serbian and Russian are folded: stress marks, case, ё, and
// the two scripts of Serbian as one; Turkish and Azerbaijani too, for the capital of ı. The other
// languages stay as written but for case and punctuation.
object TypedAnswer {
    // The word, the word in plain Latin letters (kuca), a near miss, another word, nothing typed;
    // of the variants of an answer the earlier kind wins.
    enum class Kind { RIGHT, LOOSE, NEAR, WRONG, EMPTY }

    // What a near miss is about: «се», the article, the marks of the letters, a slip of the finger,
    // one of several words of the answer, the word of another card with the same translation.
    enum class Hint { SE, ARTICLE, MARKS, TYPO, PART, SYNONYM }

    // A letter of the answer typed without its mark is MARKED; EXTRA is typed only, MISSING is in
    // the answer only.
    enum class Type { EQUAL, MARKED, EXTRA, MISSING }

    data class Run(val type: Type, val text: String)

    data class Verdict(val kind: Kind, val hint: Hint?, val diff: List<Run>)

    private const val MAX_WORDS = 3

    private val ARTICLES = mapOf(
        "en" to setOf("a", "an", "the"),
        "de" to setOf("der", "die", "das", "ein", "eine"),
        "fr" to setOf("le", "la", "les", "l", "un", "une"),
        "es" to setOf("el", "la", "los", "las", "un", "una"),
        "it" to setOf("il", "lo", "la", "i", "gli", "le", "l", "un", "una", "uno"),
        "pt" to setOf("o", "a", "os", "as", "um", "uma"),
        "nl" to setOf("de", "het", "een"),
        "sv" to setOf("en", "ett", "den", "det"),
        "da" to setOf("en", "et", "den", "det"),
        "no" to setOf("en", "ei", "et", "den", "det"),
        "nb" to setOf("en", "ei", "et", "den", "det"),
        "nn" to setOf("ein", "ei", "eit", "den", "det"),
        "el" to setOf("ο", "η", "το", "οι", "τα", "ένας", "μία", "μια", "ένα"),
    )

    private val REFLEXIVE = mapOf(
        "sr" to setOf("se"), "hr" to setOf("se"), "bs" to setOf("se"), "sh" to setOf("se"), "cnr" to setOf("se"),
        "sl" to setOf("se", "si"), "cs" to setOf("se", "si"), "sk" to setOf("sa", "si"), "pl" to setOf("się"),
        "bg" to setOf("се"), "mk" to setOf("се"), "de" to setOf("sich"), "nl" to setOf("zich"), "fr" to setOf("se", "s"),
    )

    // The abbreviations of a dictionary for the object of a verb: jdn./etw. beobachten.
    private val OBJECTS = mapOf(
        "de" to setOf("jdn", "jdm", "jds", "jmd", "jmdn", "jmdm", "jmds", "etw"),
        "en" to setOf("sb", "sth", "smb", "smth"),
        "fr" to setOf("qn", "qc", "qqn", "qqch"),
    )

    // The neighbours of Serbian that write đ, which a keyboard without it types as dj.
    private val DJ = setOf("hr", "bs", "sh", "cnr")

    // Written without spaces: one other character is another word there, not a slip.
    private val UNSPACED = setOf("ja", "zh", "yue", "th", "lo", "km", "my", "bo")

    private val BRACKETS = Regex("""\([^()]*\)""")
    private val MARKS = Regex("[\\u0300-\\u036f]")
    private val SPACES = Regex("""\s+""")
    private val ENDING = Regex("""\s*[-–~].*""", RegexOption.DOT_MATCHES_ALL)

    private val FOLDED = setOf("sr", "ru", "tr", "az")

    // The signs a dictionary puts between the parts of one word: auf|fallen, um·schreiben.
    private val JOINTS = Regex("(\\S)[|·‧\\u00ad](?=\\S)")

    // A transcription or a reading: dog [dɒɡ].
    private val SQUARE = Regex("""\[[^\[\]]*\]""")

    // Outside the brackets: what parts whole answers, what parts the forms or synonyms of one, and
    // a slash that joins single words (le/la collègue).
    private val BREAK = Regex("""(?:[;؛；]|\s[/／]|[/／]\s)(?![^()]*\))""")
    private val COMMA = Regex("""[,،、，](?![^()]*\))""")
    private val SLASH = Regex("""[/／](?![^()]*\))""")

    // The vowel points of Hebrew and Arabic: most texts leave them out.
    private val POINTS = Regex("[\\u0591-\\u05bd\\u05bf\\u05c1\\u05c2\\u05c4\\u05c5\\u05c7\\u064b-\\u0652\\u0670]")

    // An imported deck may name a script or a region: sr-Latn.
    internal fun primary(lang: String) = lang.lowercase().substringBefore('-')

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
        val s = text.replace(JOINTS, "$1")
        if (p in FOLDED) return SearchCore.fold(s, p)
        val k = words(SearchCore.literalKey(s))
        return if (p == "en") k.removePrefix("to ") else k
    }

    private fun withoutBrackets(s: String) = s.replace(BRACKETS, "")

    // An article, a reflexive word or an object on its own is no answer, but belongs to what
    // follows.
    private fun minor(s: String, p: String) = listOf(ARTICLES, REFLEXIVE, OBJECTS).any { m -> m[p]?.contains(key(s, p)) == true }

    // "le/la petit/petite ami" is "le petit ami" and "la petite ami": the first words of the
    // slashes together, then the second ones.
    private fun sides(s: String): List<String> {
        val ws = s.split(SPACES).map { it.split('/', '／') }
        val n = ws.maxOf { it.size }
        return if (n == 1) emptyList() else List(n) { i -> ws.joinToString(" ") { it[minOf(i, it.size - 1)] } }
    }

    private fun withoutObjects(s: String, p: String) = s.split(SPACES).filter { OBJECTS[p]?.contains(key(it, p)) != true }.joinToString(" ")

    // The ways to write one answer: with the words or letters in brackets and without them, each
    // side of a slash, without the abbreviation of an object.
    private fun ways(s: String, p: String) = listOf(s, s.replace("(", "").replace(")", ""), withoutBrackets(s))
        .flatMap { listOf(it) + sides(it) }
        .flatMap { listOf(it, withoutObjects(it, p)) }

    // What passes for the answer: all of it, a part of "a / b" or "a; b", the part before a comma
    // ("go, went, gone", "der Hund, -e"). And what is only one of its words: the parts after a
    // comma and the sides of a slash that joins them ("der Hund/die Hunde").
    private class Variants(val full: List<String>, val part: List<String>)

    private fun variants(answer: String, p: String): Variants {
        val whole = answer.replace(SQUARE, "")
        val parts = mutableListOf<String>()
        for (s in whole.split(BREAK)) {
            if (parts.isNotEmpty() && minor(parts.last(), p)) parts[parts.lastIndex] = "${parts.last().trim()}/${s.trim()}" else parts += s
        }
        // "Haus, das" does not ask for "das", "der, die, das" does. After "-" comes an ending.
        val rest = parts.flatMap { s ->
            val pieces = s.split(COMMA)
            val list = minor(pieces[0], p)
            pieces.drop(1).filter { !ENDING.matches(it) && (list || !minor(it, p)) } + s.split(SLASH).filter { !minor(it, p) }
        }
        return Variants(
            (listOf(whole) + parts + parts.map { it.split(COMMA)[0] }).flatMap { ways(it, p) },
            rest.flatMap { ways(it, p) },
        )
    }

    // Whether a card of this word asks to type it: not a phrase, nor an article of the reference,
    // nor a text of a deck far longer than a word, whose variants take long to make.
    private const val LONGEST = 1024
    fun typeable(answer: String, pos: String, lang: String): Boolean {
        if (pos == "phrase" || pos == "compare" || pos == "note" || answer.length > LONGEST) return false
        val k = key(withoutBrackets(answer.replace(SQUARE, "")), primary(lang))
        return k.isNotEmpty() && k.split(' ').size <= MAX_WORDS
    }

    // The word that letter tiles build (LetterTiles), and what stands before it and is given: an
    // article, the "to" of an English verb. A phrase is whole with its commas.
    class Whole(val given: String, val text: String)

    private val SIDES = Regex("[/／]")
    private val BRACKET = Regex("[()]")
    private val LEAD = Regex("""^\p{L}+(?:['’]|\s+)(?=\S)""")
    private val TO = Regex("""^to\s""", RegexOption.IGNORE_CASE)

    fun whole(answer: String, lang: String, phrase: Boolean = false): Whole {
        val p = primary(lang)
        val plain = answer.replace(SQUARE, "")
        val part = plain.split(BREAK)[0]
        val some = (if (phrase) listOf(part) else listOf(part.split(COMMA)[0], part)).map(::withoutBrackets).find { key(it, p).isNotEmpty() && !minor(it, p) }
        val all = (some ?: plain.replace(BRACKET, " ")).replace(JOINTS, "$1")
        // The first side of a slash: "le" of le/la, but all of "der Hund" of der Hund/die Hunde.
        val words = mutableListOf<String>()
        for (word in all.trim().split(SPACES)) {
            val sides = word.split(SIDES)
            words += sides[0]
            if (sides.size > 1 && minor(sides[1], p) && !minor(sides[0], p)) break
        }
        val text = withoutObjects(words.joinToString(" "), p)
        val lead = LEAD.find(text)?.value ?: return Whole("", text)
        val rest = text.substring(lead.length)
        val article = ARTICLES[p]?.contains(key(lead, p)) == true || p == "en" && TO.containsMatchIn(lead)
        return if (article && !rest.split(" ").all { minor(it, p) }) Whole(lead, rest) else Whole("", text)
    }

    // Every way to write the answer that passes for it.
    fun accepted(answer: String, lang: String): List<String> = variants(answer, primary(lang)).full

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

    private fun without(k: String, some: Set<String>) = k.split(' ').filter { it !in some }.joinToString(" ")

    private fun withoutArticle(k: String, articles: Set<String>): String {
        val at = k.indexOf(' ')
        return if (at > 0 && k.substring(0, at) in articles) k.substring(at + 1) else k
    }

    private fun unmarked(k: String) =
        SearchCore.loosen(Normalizer.normalize(Normalizer.normalize(k, Normalizer.Form.NFD).replace(MARKS, "").replace(POINTS, ""), Normalizer.Form.NFC))

    // The typed key t against the key k of one variant: the kind and what a near miss is about.
    private fun compare(t: String, k: String, p: String, plain: Boolean): Pair<Kind, Hint?> {
        if (t == k) return Kind.RIGHT to null
        // Not by loose(): it takes the "dj" of подједнако for đ too, and "podednako" would pass.
        if (p == "sr" && plain && (t == SearchCore.loosen(k) || t == SearchCore.loosen(k.replace("đ", "dj")))) return Kind.LOOSE to null
        // đ typed as dj is a mark left out. Only where the answer has đ: the dj of odjednom is
        // two letters.
        if (p in DJ && "dj" in t && "đ" in k) {
            val (kind, hint) = compare(t.replace("dj", "đ"), k.replace("dj", "đ"), p, plain)
            if (kind != Kind.WRONG) return Kind.NEAR to (hint ?: Hint.MARKS)
        }
        fun lax(s: String) = if (p == "sr" && plain) SearchCore.loose(s) else s
        val a = lax(t)
        val b = lax(k)
        val reflexive = REFLEXIVE[p]
        if (a != b && reflexive != null && without(a, reflexive) == without(b, reflexive)) return Kind.NEAR to Hint.SE
        val articles = ARTICLES[p]
        if (articles != null && withoutArticle(a, articles) == withoutArticle(b, articles)) return Kind.NEAR to Hint.ARTICLE
        if (p in UNSPACED) return Kind.WRONG to null
        fun bare(s: String) = unmarked(if (p == "sr") SearchCore.loose(s) else s)
        if (bare(a) == bare(b)) return Kind.NEAR to Hint.MARKS
        val x = letters(a)
        val y = letters(b)
        return if (distance(x, y) <= slips(y.count { it != " " })) Kind.NEAR to Hint.TYPO else Kind.WRONG to null
    }

    // One word of several, typed as it is, says more than a near miss of the whole.
    private fun rank(kind: Kind, hint: Hint?) = if (hint == Hint.PART) 2 * Kind.NEAR.ordinal - 1 else 2 * kind.ordinal

    private fun passes(kind: Kind) = kind == Kind.RIGHT || kind == Kind.LOOSE

    // A variant weighed: what was typed and the answer, as they were compared.
    private class Found(val kind: Kind, val hint: Hint?, val typed: String, val answer: String)

    private fun weigh(typed: String, variant: String, p: String, plain: Boolean, partial: Boolean): Found? {
        // Points count only where both have them.
        val points = POINTS.containsMatchIn(typed) && POINTS.containsMatchIn(variant)
        val x = if (points) typed else typed.replace(POINTS, "")
        val y = if (points) variant else variant.replace(POINTS, "")
        val k = key(y, p)
        if (k.isEmpty()) return null
        val (kind, hint) = compare(key(x, p), k, p, plain)
        return if (partial && passes(kind)) Found(Kind.NEAR, Hint.PART, x, y) else Found(kind, hint, x, y)
    }

    // The verdict on what was typed for a word: its kind, what a near miss is about, and the
    // letters of both (diff). The best of the variants counts, the first of equals. synonyms gives
    // the words of other cards that the question of this one asks for as well; it reads the whole
    // deck, so it is called only for an answer that does not pass.
    fun check(typed: String, answer: String, lang: String, synonyms: () -> List<String> = { emptyList() }): Verdict {
        val p = primary(lang)
        if (key(typed, p).isEmpty()) return Verdict(Kind.EMPTY, null, emptyList())
        val plain = SearchCore.isPlain(typed)
        val v = variants(answer, p)
        val best = (v.full.mapNotNull { weigh(typed, it, p, plain, false) } + v.part.mapNotNull { weigh(typed, it, p, plain, true) })
            .minBy { rank(it.kind, it.hint) }
        val guess = best.kind == Kind.WRONG || best.hint == Hint.TYPO || best.hint == Hint.MARKS
        if (guess && synonyms().any { passes(check(typed, it, lang).kind) }) return Verdict(Kind.NEAR, Hint.SYNONYM, emptyList())
        return Verdict(best.kind, best.hint, diff(best.typed, best.answer, p))
    }

    // The words of the other cards of the deck that the translation of w asks for as well: the
    // same part of speech and a translation in common.
    fun synonyms(w: Word, words: List<Word>): List<String> {
        fun senses(c: Word) = c.meanings.asSequence().flatMap { SearchCore.items(it.lowercase()) }
        val own = senses(w).toSet()
        return words.filter { c -> c.key != w.key && c.pos == w.pos && senses(c).any { it in own } }.map { it.cyr }
    }

    // The answer a verdict gives: true is «Знаю», false «Не знаю»; a near miss gives none, since
    // only the user can tell a slip from a word not known.
    fun knows(kind: Kind): Boolean? = if (kind == Kind.NEAR) null else passes(kind)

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
