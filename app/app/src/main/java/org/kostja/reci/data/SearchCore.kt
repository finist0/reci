package org.kostja.reci.data

import java.text.Normalizer

// The search over the cards and the reference of one or more decks, without the screen: text
// folding, the fields of a card, match tiers, order and sections. The same as web/js/search.js
// and SearchCore.swift; tests/search-text.json and tests/search.json hold the cases all three run.
object SearchCore {
    // A field of a card or of a section of the reference, folded: the language it is in, its
    // strict key and its loose one.
    class Field(val lang: String, val strict: String, val loose: String)

    // A card or a section of the reference: its type, its place among the articles (a note
    // before a section of the reference), its frequency rank, its headwords in its own language
    // and the items of its translations folded.
    class Doc(
        val key: String,
        val type: String,
        val order: Int,
        val rank: Int,
        val titles: List<Field>,
        val trans: List<Field>,
        val literal: Boolean = false,
        val imported: Boolean = false,
        internal val raw: () -> List<Pair<String, String>>,
    )

    // The search index of a deck. The text is folded on the first search that asks for it, once
    // even when two searches ask at the same time. The places in docs of the imported cards by
    // other keys of their headwords: forms and looseForms, by the forms of a Serbian headword,
    // strict and loose; stems, by the stems of the words of a headword, loose. stemmer makes a
    // stemmer of the language of the deck, null for none.
    class Index(
        val deck: Deck,
        val docs: List<Doc>,
        internal val forms: Map<String, List<Int>> = emptyMap(),
        internal val looseForms: Map<String, List<Int>> = emptyMap(),
        internal val stems: Map<String, List<Int>> = emptyMap(),
        internal val stemmer: (() -> (String) -> String)? = null,
    ) {
        internal val texts: List<List<Field>> by lazy { docs.map { fields(it.raw(), it.literal, it.imported) } }
    }

    class Section(val lang: String, val type: String, val hits: List<String>) {
        val total: Int get() = hits.size
    }

    val TYPES = listOf("words", "compare", "articles")

    // Text needs two letters at least: a single one would find most cards.
    const val TEXT_MIN = 2

    // The 30 Serbian Cyrillic letters in lower case, as Translit.toLatin writes them, by code
    // from U+0400.
    private val LATIN = arrayOfNulls<String>(0x60).also { a ->
        val pairs = "аaбbвvгgдdђđеeжžзzиiјjкkлlмmнnоoпpрrсsтtћćуuфfхhцcчčшš"
        for (k in pairs.indices step 2) a[pairs[k].code - 0x400] = pairs[k + 1].toString()
        a['љ'.code - 0x400] = "lj"
        a['њ'.code - 0x400] = "nj"
        a['џ'.code - 0x400] = "dž"
    }

    // Serbian by its primary subtag: an imported deck may name its script or region (sr-Latn).
    fun serbian(lang: String) = lang == "sr" || lang.startsWith("sr-")

    // Our decks mark stress on Latin vowels too: Serbian in Latin letters, quoted in their Russian
    // and English text. In another language an acute or a grave on a Latin vowel is a letter of
    // its own (é), and only the stress marks of Cyrillic vowels go.
    private fun latinStress(lang: String) = lang.isEmpty() || lang == "ru" || lang == "en" || serbian(lang)

    // Turkish and Azerbaijani have a dotless ı: I is its capital, İ that of i.
    private fun turkic(lang: String) = lang.substringBefore('-').let { it == "tr" || it == "az" }

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)
    private fun nfd(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)

    // Characters NFC and NFD leave alone, as in search.js: ASCII and Latin-1 up to the accented
    // letters, đ, the Serbian and Russian Cyrillic letters but й, ё and those with marks, and the
    // punctuation of U+2010-U+205E. Text of them only needs neither, the common case: a deck has
    // tens of thousands of fields.
    private const val DECOMPOSABLE = "\u0400\u0401\u0403\u0407\u040C\u040D\u040E\u0419\u0439\u0450\u0451\u0453\u0457\u045C\u045D\u045E"

    private fun stable(c: Char) = when {
        c < '\u00C0' -> true
        c == '\u0110' || c == '\u0111' -> true
        c in '\u0400'..'\u045F' -> c !in DECOMPOSABLE
        else -> c in '\u2010'..'\u2027' || c in '\u2030'..'\u205E'
    }

    // Й and ё are NFC as they are, and NFD gives them no mark Accents.copied takes off.
    private fun noMarks(c: Char) = stable(c) || c == 'Ё' || c == 'Й' || c == 'й' || c == 'ё'

    // Letters, decimal digits and combining marks stay in a key.
    internal fun kept(cp: Int): Boolean = when {
        cp < 0x80 -> cp in 0x61..0x7a || cp in 0x30..0x39 || cp in 0x41..0x5a
        cp in 0x400..0x4ff -> cp != 0x482
        cp in 0x300..0x36f -> true
        else -> when (Character.getType(cp).toByte()) {
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER,
            Character.OTHER_LETTER, Character.DECIMAL_DIGIT_NUMBER, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK,
            Character.COMBINING_SPACING_MARK -> true
            else -> false
        }
    }

    private fun StringBuilder.latin(c: Char): StringBuilder {
        val l = if (c in '\u0400'..'\u045F') LATIN[c.code - 0x400] else null
        return if (l != null) append(l) else append(c)
    }

    // The key a text is looked up by, in the language it is in:
    // 1. stress and length marks off, as Accents.copied takes them (only those of Cyrillic vowels
    //    in a language other than ours, as Accents.strip does);
    // 2. NFC, lower case (Turkish I as ı), ё as е;
    // 3. brackets [ ] { } off, any run of characters other than letters, decimal digits and
    //    combining marks a single space, no space at the ends;
    // 4. Serbian in Latin letters: NFD, the 30 Serbian Cyrillic letters as Translit.toLatin
    //    writes them in lower case, NFC; so кућа and kuća are one key.
    // Done in one pass over the text, with checks that only spare work.
    fun fold(text: String, lang: String): String {
        var s = text
        if (!s.all(::noMarks)) s = nfc(if (latinStress(lang)) Accents.copied(s) else Accents.strip(s))
        if (turkic(lang)) s = s.replace('I', 'ı').replace('İ', 'i')
        s = s.lowercase().replace('ё', 'е')
        // A Serbian letter with a mark goes into Latin letters apart from it (NFD), so the text of
        // such letters is put into Latin after the pass.
        val later = serbian(lang) && !s.all(::stable)
        val sr = serbian(lang) && !later
        val sb = StringBuilder(s.length + 4)
        var gap = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '[' || c == ']' || c == '{' || c == '}') {
                i++
                continue
            }
            val cp = if (c.isHighSurrogate()) s.codePointAt(i) else c.code
            i += Character.charCount(cp)
            if (!kept(cp)) {
                gap = true
                continue
            }
            if (gap && sb.isNotEmpty()) sb.append(' ')
            gap = false
            if (cp > 0xffff) sb.appendCodePoint(cp) else if (sr) sb.latin(c) else sb.append(c)
        }
        if (!later) return sb.toString()
        val d = nfd(sb.toString())
        val out = StringBuilder(d.length + 4)
        for (c in d) out.latin(c)
        return nfc(out.toString())
    }

    // A folded Serbian key without the letters a keyboard without Serbian lacks: kuća as kuca,
    // đak and djak as dak, džep as dzep. Other languages have none: their loose key is the
    // strict one.
    fun loose(key: String): String {
        // Most keys have none: the same string, not a copy of it.
        if (key.none { it == 'č' || it == 'ć' || it == 'š' || it == 'ž' || it == 'đ' } && !key.contains("dj")) return key
        val sb = StringBuilder(key.length)
        for (ch in key) sb.append(looseOf(ch))
        return sb.toString().replace("dj", "d")
    }

    // The same with its dj left.
    fun markless(key: String) = String(CharArray(key.length) { looseOf(key[it]) })

    // A folded key of an imported card in a language other than Serbian without what a keyboard
    // of another language lacks: the marks of Latin letters (é ü ñ å as e u n a) and the Latin
    // letters NFD leaves whole (ß ø ł æ œ ı đ ð þ). Other scripts keep their marks: a vowel sign
    // of Hindi or the dakuten of Japanese is part of the letter.
    fun loosen(key: String): String {
        if (key.all { it < '\u00C0' }) return key
        val sb = StringBuilder(key.length + 2)
        var latin = false
        for (c in nfd(key)) {
            if (c in '\u0300'..'\u036F') {
                if (!latin) sb.append(c)
                continue
            }
            latin = c in 'a'..'z' || c in '\u00C0'..'\u024F' || c in '\u1E00'..'\u1EFF'
            when (c) {
                'ß' -> sb.append("ss")
                'ø' -> sb.append('o')
                'ł' -> sb.append('l')
                'æ' -> sb.append("ae")
                'œ' -> sb.append("oe")
                'ı' -> sb.append('i')
                'đ', 'ð' -> sb.append('d')
                'þ' -> sb.append("th")
                else -> sb.append(c)
            }
        }
        return nfc(sb.toString())
    }

    private fun isRussian(lang: String) = lang.substringBefore('-') == "ru"

    // A Russian field as a Serbian keyboard types it, the way Pravopis transcribes Russian: ь and
    // ъ dropped, э as е, ы as и, щ as шч. Its loose key.
    fun ruSoft(key: String): String {
        if (key.none { it == 'ь' || it == 'ъ' || it == 'э' || it == 'ы' || it == 'щ' }) return key
        val sb = StringBuilder(key.length + 2)
        for (c in key) {
            when (c) {
                'ь', 'ъ' -> {}
                'э' -> sb.append('е')
                'ы' -> sb.append('и')
                'щ' -> sb.append("шч")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    // A soft key as plain Latin letters type it: ш ж ч as с з ц.
    private fun roughOf(c: Char) = when (c) {
        'ш' -> 'с'
        'ж' -> 'з'
        'ч' -> 'ц'
        else -> c
    }

    private fun ruRough(key: String) = if (key.none { it == 'ш' || it == 'ж' || it == 'ч' }) key else String(CharArray(key.length) { roughOf(key[it]) })

    private val RU_LETTERS: Map<Char, String> = mapOf(
        'a' to "а", 'b' to "б", 'c' to "ц", 'č' to "ч", 'ć' to "ч", 'd' to "д", 'đ' to "дж", 'e' to "е", 'f' to "ф", 'g' to "г",
        'h' to "х", 'i' to "и", 'k' to "к", 'l' to "л", 'm' to "м", 'n' to "н", 'o' to "о", 'p' to "п", 'r' to "р", 's' to "с",
        'š' to "ш", 't' to "т", 'u' to "у", 'v' to "в", 'y' to "и", 'z' to "з", 'ž' to "ж",
    )

    // The vowel a j before it makes: ja я, je and jo е (ё folds to е), ju ю; ji is ьи, soft и.
    private val J_VOWELS = mapOf('a' to 'я', 'e' to 'е', 'o' to 'е', 'u' to 'ю')

    // Letters a Russian word is typed with on a Serbian keyboard and not on a Russian one.
    private fun serbianLetter(c: Char) = c in 'a'..'z' || c in "čćđšžјљњћђџ"

    // Letters only a Russian keyboard types: a query with one is looked up as written.
    private fun russianOnly(c: Char) = c in "ьъэыщ"

    // A folded Russian key with the Serbian letters of either alphabet in it as Russian ones,
    // soft. The Cyrillic ones go into Latin letters first, so that ја is ja.
    private fun asRussian(key: String): String {
        val s = StringBuilder(key.length + 4).also { sb -> for (c in key) sb.latin(c) }
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val next = s.getOrNull(i + 1)
            when {
                c == 'd' && next == 'ž' -> {
                    out.append("дж")
                    i++
                }
                (c == 'l' || c == 'n') && next == 'j' && s.getOrNull(i + 2)?.let { J_VOWELS[it] } == null -> {
                    out.append(RU_LETTERS.getValue(c))
                    i++
                }
                c == 'j' -> {
                    val v = next?.let { J_VOWELS[it] }
                    if (v != null) {
                        out.append(v)
                        i++
                    } else if (next != 'i') {
                        out.append('й')
                    }
                }
                else -> out.append(RU_LETTERS[c] ?: c.toString())
            }
            i++
        }
        return ruSoft(out.toString())
    }

    // The Russian key of a query typed on a Serbian keyboard; in plain Latin letters, rough.
    fun ruQuery(query: String): String {
        val key = asRussian(fold(query, "ru"))
        return if (isPlain(query)) ruRough(key) else key
    }

    // The key of a field a query is matched against: strict, loose (the
    // soft one of a Russian field) or rough.
    private enum class Mode { STRICT, LOOSE, ROUGH }

    // soft: what only this key finds comes after what is as typed.
    private class Query(val q: String, val mode: Mode, val soft: Int = 0) {
        val sq = " $q"
    }

    // The keys a query is looked up by in one language, each with the key of a field it is
    // matched against. learn: the language learned. A query in plain Latin letters is loose. In
    // a Russian pair a Russian field is also looked up by the letters of a Serbian keyboard: a
    // query with them as Russian, soft or, in plain Latin letters, rough; one without them as
    // typed and then soft. One with a letter only a Russian keyboard types finds only itself.
    private fun queryKeys(query: String, lang: String, plain: Boolean, learn: String): List<Query> {
        val key = fold(query, lang)
        return when {
            key.isEmpty() -> emptyList()
            // Plain Turkish I folds to ı: loosened as a loose key is.
            !isRussian(lang) || !isRussian(learn) ->
                listOf(if (plain) Query(if (serbian(lang)) loose(key) else loosen(key), Mode.LOOSE) else Query(key, Mode.STRICT))
            key.any(::serbianLetter) -> listOf(Query(key, Mode.STRICT), Query(ruQuery(query), if (plain) Mode.ROUGH else Mode.LOOSE))
            key.any(::russianOnly) -> listOf(Query(key, Mode.STRICT))
            else -> listOf(Query(key, Mode.STRICT), Query(key, Mode.LOOSE, soft = 1))
        }
    }

    private fun Field.key(mode: Mode) = when (mode) {
        Mode.STRICT -> strict
        Mode.LOOSE -> loose
        Mode.ROUGH -> ruRough(loose)
    }

    // The keys of a query in one language.
    private class Queries(val keys: List<Query>, val twins: Map<String, Int>? = null) {
        private val rough = keys.last().takeIf { it.mode == Mode.ROUGH }?.q
        private val soft = keys.last().soft > 0 && keys[0].q.all { it in '\u0400'..'\u04ff' || it == ' ' }

        // Whether a field may match, so that few Russian fields are matched by both keys of a
        // query. In plain Latin letters: only if a word of the soft key starts as typed or as the
        // rough key, and only such fields are made rough. In Cyrillic, without a letter the soft
        // key changes: only if a word of it starts as typed.
        fun mayFind(f: Field): Boolean {
            val typed = keys[0].q
            if (rough == null) return !soft || f.loose.startsWith(typed) || f.loose.contains(keys[0].sq)
            var at = 0
            do {
                if (f.loose.startsWith(typed, at) || startsRough(f.loose, at, rough)) return true
                at = f.loose.indexOf(' ', at) + 1
            } while (at > 0)
            return false
        }
    }

    private fun startsRough(key: String, at: Int, rough: String): Boolean {
        if (at + rough.length > key.length) return false
        for (i in rough.indices) if (roughOf(key[at + i]) != rough[i]) return false
        return true
    }

    // A query in plain Latin letters says nothing of the marks it lacks: it is looked up loosely,
    // and frequency alone tells кућа from куца. One with marks or in Cyrillic is looked up as
    // written.
    fun isPlain(query: String) = nfc(Accents.copied(query)).lowercase().all { it.code < 128 }

    // How well a field matches: 0 all of it, 1 its start, 2 the start of a word in it; text only
    // by the start of a word, 3. -1 when it does not.
    fun titleTier(field: String, q: String, sq: String = " $q") = when {
        field == q -> 0
        field.startsWith(q) -> 1
        field.contains(sq) -> 2
        else -> -1
    }

    fun textTier(field: String, q: String, sq: String = " $q") = if (field.startsWith(q) || field.contains(sq)) 3 else -1

    // Text in a deck's own language n with words of its other language t in {…}: the two parts,
    // each in its language.
    private fun split(text: String, n: String, t: String, out: MutableList<Pair<String, String>>) {
        if (text.isEmpty()) return
        if ('{' !in text) {
            out += n to text
            return
        }
        val own = StringBuilder()
        val other = StringBuilder()
        var i = 0
        while (i < text.length) {
            val open = text.indexOf('{', i)
            val close = if (open < 0) -1 else text.indexOf('}', open + 1)
            if (close < 0) {
                own.append(text, i, text.length)
                break
            }
            own.append(text, i, open).append(' ')
            other.append(text, open + 1, close).append(' ')
            i = close + 1
        }
        out += n to own.toString()
        if (other.isNotBlank()) out += t to other.toString()
    }

    private val leadingNote = Regex("""^\([^)]*\)\s*""")
    private val trailingNote = Regex("""\([^()]*\)$""")

    // A headword without a note in brackets at its start or its end: "(о человеке) добрый" is
    // "добрый", "что (союз)" is "что".
    fun bare(item: String) = item.trim().replace(leadingNote, "").replace(trailingNote, "").trim()

    // The items of a translation as headwords: parted by commas and semicolons outside brackets,
    // without their notes in brackets.
    fun items(meaning: String): List<String> {
        val parts = mutableListOf<String>()
        var depth = 0
        val cur = StringBuilder()
        for (ch in meaning) {
            if (ch == '(') depth++
            if (ch == ')') depth = maxOf(0, depth - 1)
            if ((ch == ',' || ch == ';') && depth == 0) {
                parts += cur.toString()
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
        }
        parts += cur.toString()
        return parts.map(::bare).filter { it.isNotEmpty() }
    }

    private fun typeOf(w: Word) = when (w.pos) {
        "compare" -> "compare"
        "note" -> "articles"
        else -> "words"
    }

    private fun examples(w: Word, d: Deck, out: MutableList<Pair<String, String>>) {
        for (e in w.examples) {
            if (e.text.isNotEmpty()) out += d.target to e.text
            split(e.tr, d.native, d.target, out)
        }
    }

    // The translations of a card: a comparison and a note have none, their meanings are titles.
    private fun meaningsOf(w: Word) = if (w.pos == "compare" || w.pos == "note") emptyList() else w.meanings

    // The headwords of a card in its own language: what is found without «Перевод».
    private fun cardTitles(w: Word, d: Deck): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        when (w.pos) {
            "compare" -> w.cyr.split(" · ").forEach { out += d.target to it }
            "note" -> split(w.cyr, d.native, d.target, out)
            else -> out += d.target to w.cyr
        }
        return out
    }

    // The items of a card's translations: with «Перевод» they match as headwords do, just after
    // them, but by two letters at least, as the text: one letter finds headwords only. A phrase
    // is translated by a phrase, whose commas are its own ("я слышал, что"): it is one item.
    private fun cardTranslations(w: Word, d: Deck): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (m in meaningsOf(w)) {
            for (item in if (w.pos == "phrase") listOf(bare(m)) else items(m)) if (item.isNotEmpty()) split(item, d.native, d.target, out)
        }
        return out
    }

    // The text of a card: its translations, both lines of its examples and its note.
    private fun cardTexts(w: Word, d: Deck): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (m in meaningsOf(w)) split(m, d.native, d.target, out)
        examples(w, d, out)
        split(w.note, d.native, d.target, out)
        return out
    }

    // A section of the reference: its blocks are written in the deck's native language, with the
    // learned one in {…}; an example has both.
    private fun topicTexts(tp: GrammarTopic, d: Deck): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (b in tp.blocks) {
            if (b.type == "ex") {
                if (b.sr.isNotEmpty()) out += "sr" to b.sr
                if (b.ru.isNotEmpty()) out += "ru" to b.ru
                continue
            }
            split(b.text, d.native, d.target, out)
            for (it in b.items) split(it, d.native, d.target, out)
            for (h in b.head) split(h, d.native, d.target, out)
            for (r in b.rows) for (c in r) split(c, d.native, d.target, out)
        }
        return out
    }

    internal fun literalKey(text: String) = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFC)

    // The keys of fields: a literal one as written in lower case; else folded, the loose key of
    // Serbian without the letters with marks, of an imported card in another language loosened,
    // while our cards in English need none; that of Russian soft.
    private fun fields(raw: List<Pair<String, String>>, literal: Boolean = false, imported: Boolean = false) = raw.mapNotNull { (lang, text) ->
        val strict = if (literal) literalKey(text) else fold(text, lang)
        val lo = when {
            literal -> strict
            serbian(lang) -> loose(strict)
            else -> (if (imported) loosen(strict) else strict).let { if (isRussian(lang)) ruSoft(it) else it }
        }
        if (strict.isEmpty()) null else Field(lang, strict, lo)
    }

    // The search index of a deck: its cards and the sections of its reference with their
    // headwords and the items of their translations folded. The cards of an imported deck that
    // teaches Serbian are folded as ours are and found by the forms of their headword too when our
    // deck has it: forms(head) gives them folded, for the headword folded. Those of a language
    // stemmer makes stemmers of are folded with a loose key for a keyboard without the marks of the
    // language, and found by the stems of the words of their headword. Those of other languages
    // are matched as written.
    fun index(
        deck: Deck,
        words: List<Word>,
        topics: List<GrammarTopic> = emptyList(),
        forms: (String) -> List<String> = { emptyList() },
        stemmer: (() -> (String) -> String)? = null,
    ): Index {
        val docs = ArrayList<Doc>(words.size + topics.size)
        val strictForms = HashMap<String, MutableList<Int>>()
        val looseForms = HashMap<String, MutableList<Int>>()
        val stems = HashMap<String, MutableList<Int>>()
        val sr = serbian(deck.target)
        val stemming = if (sr || words.none { it.imported }) null else stemmer
        val stem = stemming?.invoke()
        val literal = !sr && stem == null
        for (w in words) {
            if (w.imported) {
                val translation = requireNotNull(w.importedTranslation)
                val translations = w.meanings.map { translation to it }
                val head = fold(w.cyr, deck.target)
                if (sr) {
                    for (f in forms(head)) {
                        strictForms.getOrPut(f) { ArrayList(1) } += docs.size
                        looseForms.getOrPut(loose(f)) { ArrayList(1) } += docs.size
                    }
                }
                if (stem != null) for (p in head.split(' ')) stems.getOrPut(loosen(stem(p))) { ArrayList(1) } += docs.size
                docs += Doc(w.key, "words", 0, w.rank, fields(listOf(deck.target to w.cyr), literal, true), fields(translations, literal, true), literal, true) {
                    translations + w.examples.flatMap { listOf(deck.target to plainExample(it.text), translation to it.tr) } + (translation to w.note)
                }
            } else docs += Doc(w.key, typeOf(w), 0, w.rank, fields(cardTitles(w, deck)), fields(cardTranslations(w, deck))) { cardTexts(w, deck) }
        }
        topics.forEachIndexed { i, tp ->
            val titles = mutableListOf<Pair<String, String>>()
            split(tp.title, deck.native, deck.target, titles)
            docs += Doc("topic:${tp.id}", "articles", 1, i, fields(titles), emptyList()) { topicTexts(tp, deck) }
        }
        return Index(deck, docs, strictForms, looseForms, stems, stemming)
    }

    // The direction of the search a user left: the language of the query, "" for either. A
    // setting stored by an older version, searchByMeaning, means the deck's native language when
    // true. A language the deck does not have, after a change of deck, is either.
    fun effectiveDir(stored: String?, legacy: Boolean?, target: String, native: String): String = when {
        stored != null -> if (stored == target || stored == native) stored else ""
        legacy == true -> native
        else -> ""
    }

    // The types left out of the search, as stored: names parted by commas. Unknown names are
    // passed over, and with every type left out none is: a search with nothing to look in is no
    // search.
    fun offTypes(stored: String?): List<String> {
        val names = stored.orEmpty().split(",").map { it.trim() }.toSet()
        val off = TYPES.filter { it in names }
        return if (off.size == TYPES.size) emptyList() else off
    }

    // What a search asks: learn, the language learned, whose sections come first; dir, the
    // language of the query ("" for any); off, the types left out; inText, «Перевод»: whether
    // the translations and the text of the cards are searched too, not only their headwords;
    // ijekavian, by which an Ijekavian spelling finds the Ekavian headword;
    // skipText, the text left out even so, for a first pass at once while the text is folded.
    data class Settings(
        val learn: String = "",
        val dir: String = "",
        val off: Set<String> = emptySet(),
        val inText: Boolean = false,
        val skipText: Boolean = false,
        val ijekavian: Ijekavian? = null,
    )

    private class Hit(val lang: String, val type: String, val score: Int, val di: Int, val order: Int, val rank: Int, val key: String, val id: String)

    private val hitOrder = compareBy<Hit>({ it.score }, { it.di }, { it.order }, { it.rank }).thenBy { it.key }

    // The hits of a query in the indexes, the first one the deck learned, in sections by the
    // language of the field matched and by type, each hit as "deck:key", all of them. check is
    // called now and then on the way: a search off the main thread stops there once cancelled.
    fun run(indexes: List<Index>, settings: Settings, query: String, check: () -> Unit = {}): List<Section> {
        val present = indexes.flatMap { listOf(it.deck.target, it.deck.native) }.distinct()
        var langs = (listOf(settings.learn) + present).distinct().filter { it in present }
        if (settings.dir.isNotEmpty()) langs = langs.filter { it == settings.dir }
        val plain = isPlain(query)
        // The text needs two letters typed: љ is one letter, though lj in a Serbian key.
        val typed = fold(query, "").let { it.codePointCount(0, it.length) }
        val qs = HashMap<String, Queries>()
        for (l in langs) {
            val keys = queryKeys(query, l, plain, settings.learn)
            if (keys.isNotEmpty()) qs[l] = Queries(keys, if (serbian(l)) settings.ijekavian?.find(fold(query, l), plain) else null)
        }
        val literal = literalKey(query)
        val privateQueries = if (literal.isEmpty()) emptyMap() else langs.associateWith { Queries(listOf(Query(literal, Mode.STRICT))) }
        val hits = ArrayList<Hit>()
        indexes.forEachIndexed { di, ix ->
            val all = if (settings.inText && !settings.skipText) ix.texts else null
            // An imported card a whole form of its headword or the stem of a word finds, by two
            // letters at least as a translation: one letter is a form of many words.
            val own = ix.deck.target
            val whole = qs[own]?.keys?.first()?.q?.takeIf { typed >= TEXT_MIN }
            val formed = whole?.let { (if (plain) ix.looseForms else ix.forms)[it] }.orEmpty().toHashSet()
            // A stemmer takes the query with its marks: isPlain() reads é as a stress mark.
            val word = if (whole != null && ix.stemmer != null) fold(query, own) else ""
            val stemKey = if (word.isNotEmpty() && ' ' !in word) ix.stemmer?.invoke()?.let { loosen(it(word)) } else null
            val stemmed = stemKey?.let { ix.stems[it] }.orEmpty().toHashSet()
            ix.docs.forEachIndexed { i, doc ->
                if (i % 256 == 255) check()
                if (doc.type in settings.off || doc.imported && own != settings.learn) return@forEachIndexed
                // The score of a hit: a headword by its tier, an item of a translation just after a
                // headword of the same tier, the text after both; at each place what only the soft
                // key matches comes after what is as typed.
                val queries = if (doc.literal) privateQueries else qs
                val best = LinkedHashMap<String, Int>()
                fun take(lang: String, tier: Int, then: Int, soft: Int = 0) {
                    val score = (tier * 2 + then) * 2 + soft
                    if (tier >= 0 && (best[lang]?.let { score < it } != false)) best[lang] = score
                }
                fun look(fields: List<Field>, then: Int, head: Boolean) {
                    for (f in fields) {
                        val query = queries[f.lang] ?: continue
                        // An Ijekavian spelling of the headword comes after what is as typed.
                        if (head) query.twins?.get(f.strict)?.let { take(f.lang, it, then, 1) }
                        if (query.mayFind(f)) for (q in query.keys) {
                            take(f.lang, if (head) titleTier(f.key(q.mode), q.q, q.sq) else textTier(f.key(q.mode), q.q, q.sq), then, q.soft)
                        }
                    }
                }
                look(doc.titles, 0, head = true)
                if (i in formed) take(own, 0, 1)
                // A stem may be another word's: such a hit comes after a headword with a word the query starts.
                if (i in stemmed) take(own, 2, 1)
                if (settings.inText && typed >= TEXT_MIN) look(doc.trans, 1, head = true)
                if (all != null && typed >= TEXT_MIN) look(all[i], 0, head = false)
                for ((lang, score) in best) hits += Hit(lang, doc.type, score, di, doc.order, doc.rank, doc.key, "${ix.deck.id}:${doc.key}")
            }
        }
        hits.sortWith(hitOrder)
        val sections = ArrayList<Section>()
        for (lang in langs) {
            for (type in TYPES) {
                val list = hits.filter { it.lang == lang && it.type == type }.map { it.id }
                if (list.isNotEmpty()) sections += Section(lang, type, list)
            }
        }
        return sections
    }

    // The deck searched along with d (all: the decks listed): its mirror, the two languages the
    // other way round (sr-ru and ru-sr), else the first deck of the same translations and another
    // language learned (sr-en and ru-en). null when there is none.
    fun pairedDeck(d: Deck, all: List<Deck>): Deck? =
        mirror(d, all) ?: all.firstOrNull { it.native == d.native && it.target != d.target }

    private fun mirror(d: Deck, all: List<Deck>) = all.firstOrNull { it.target == d.native && it.native == d.target }

    // The decks a search looks in, the pair of languages searched first and always: its cards
    // are found from either side. The query in the language learned (dir pair.target) is looked
    // up in the pair alone; in the other one in its mirror too, the dictionary of that
    // direction; in either ("") in the deck searched along with it too.
    fun searchedDecks(pair: Deck, dir: String, all: List<Deck>): List<Deck> = when (dir) {
        pair.target -> listOf(pair)
        pair.native -> listOfNotNull(pair, mirror(pair, all))
        else -> listOfNotNull(pair, pairedDeck(pair, all))
    }

    // The pair of languages searched: the deck stored (Prefs.searchPair), the deck learned when
    // none is or the one stored is no longer listed.
    fun searchPair(stored: String?, learned: Deck, all: List<Deck>): Deck = all.firstOrNull { it.id == stored } ?: learned

    // A character of a text with the marks that follow it, as the folding sees them.
    private val cluster = Regex("""\P{M}\p{M}*|\p{M}+""")

    // The folded text of one language and, for each of its UTF-16 units, the span of the text it
    // comes from: what fold() makes, one character at a time. A character away from the part of
    // the text in that language (away(at) true) parts words, as a space does.
    private class Spans(val out: String, val from: IntArray, val to: IntArray)

    private fun foldedSpans(text: String, lang: String, mode: Mode, away: (Int) -> Boolean = { false }): Spans {
        val out = StringBuilder()
        val from = ArrayList<Int>()
        val to = ArrayList<Int>()
        var gap = false
        for (m in cluster.findAll(text)) {
            val c = m.value
            val s = m.range.first
            val e = m.range.last + 1
            if (c == "[" || c == "]" || c == "{" || c == "}") continue
            // A plain query looks a language other than Serbian up loosened, as fields() keeps it.
            val f = if (away(s)) "" else fold(c, lang).let { if (mode != Mode.STRICT && !serbian(lang)) loosen(it) else it }
            if (f.isEmpty()) {
                gap = true
                continue
            }
            if (gap && out.isNotEmpty()) {
                out.append(' ')
                from += s
                to += s
            }
            gap = false
            for (ch in f) {
                out.append(ch)
                from += s
                to += e
            }
        }
        if (mode == Mode.STRICT || !serbian(lang) && !isRussian(lang)) return Spans(out.toString(), from.toIntArray(), to.toIntArray())
        if (isRussian(lang)) {
            // The soft key, and the rough one: a letter gone takes no unit, щ takes two.
            val ro = StringBuilder()
            val rf = ArrayList<Int>()
            val rt = ArrayList<Int>()
            for (i in out.indices) {
                for (ch in ruSoft(out[i].toString())) {
                    ro.append(if (mode == Mode.ROUGH) roughOf(ch) else ch)
                    rf += from[i]
                    rt += to[i]
                }
            }
            return Spans(ro.toString(), rf.toIntArray(), rt.toIntArray())
        }
        // The loose key: the letters a keyboard without Serbian lacks, and dj as d.
        val lo = StringBuilder()
        val lf = ArrayList<Int>()
        val lt = ArrayList<Int>()
        var i = 0
        while (i < out.length) {
            val ch = looseOf(out[i])
            if (ch == 'd' && i + 1 < out.length && looseOf(out[i + 1]) == 'j') {
                lo.append('d')
                lf += from[i]
                lt += to[i + 1]
                i += 2
                continue
            }
            lo.append(ch)
            lf += from[i]
            lt += to[i]
            i++
        }
        return Spans(lo.toString(), lf.toIntArray(), lt.toIntArray())
    }

    // A letter of a folded Serbian key as a keyboard without Serbian types it.
    private fun looseOf(c: Char) = when (c) {
        'č', 'ć' -> 'c'
        'š' -> 's'
        'ž' -> 'z'
        'đ' -> 'd'
        else -> c
    }

    // A text without the braces of its parts in the other language, and for each of its UTF-16
    // units whether it is in one. A brace without its pair is a character of the text, as split()
    // takes it.
    private fun unbraced(text: String): Pair<String, BooleanArray> {
        val shown = StringBuilder(text.length)
        val quoted = BooleanArray(text.length)
        var inside = false
        val last = text.lastIndexOf('}')
        for ((i, c) in text.withIndex()) {
            if (c == '{' && !inside && last > i) {
                inside = true
                continue
            }
            if (c == '}' && inside) {
                inside = false
                continue
            }
            quoted[shown.length] = inside
            shown.append(c)
        }
        return shown.toString() to quoted
    }

    // Where a query is in a text shown on a card, as the search finds it: folded the same way, at
    // the start of a word, in the languages the search looked in. langs: the language of the text
    // and, for a text that quotes words of the other language of its deck in {…} as a card's
    // texts do, the language of those; a part of no language given is not marked. The braces are
    // not shown: the spans leave them out. dir: the language of the query, "" for either; a part
    // in another language is not marked, as the search did not look there. A shown text may be in
    // Latin letters or without stress marks: the folding makes no matter of it. The text needs two
    // letters typed, as in the search, but a headword (head) any. learn: the language learned,
    // which makes a Russian query on a Serbian keyboard as the search does. The spans
    // [start, end) in UTF-16 units of the text without its braces, in order and apart.
    fun marks(text: String, query: String, langs: List<String>, head: Boolean = false, dir: String = "", learn: String = ""): List<IntRange> {
        val typed = fold(query, "").let { it.codePointCount(0, it.length) }
        if (typed == 0 || text.isEmpty() || (!head && typed < TEXT_MIN)) return emptyList()
        val plain = isPlain(query)
        val (shown, quoted) = unbraced(text)
        val spans = ArrayList<IntArray>()
        for (k in 0 until minOf(2, langs.size)) {
            val lang = langs[k]
            if (lang.isEmpty() || (dir.isNotEmpty() && lang != dir)) continue
            for (key in queryKeys(query, lang, plain, learn)) {
                val q = key.q
                val f = foldedSpans(shown, lang, key.mode) { quoted[it] != (k == 1) }
                var p = f.out.indexOf(q)
                while (p >= 0) {
                    if (p == 0 || f.out[p - 1] == ' ') spans += intArrayOf(f.from[p], f.to[p + q.length - 1])
                    p = f.out.indexOf(q, p + 1)
                }
            }
        }
        spans.sortWith(compareBy<IntArray>({ it[0] }, { it[1] }))
        val merged = ArrayList<IntArray>()
        for (s in spans) {
            val last = merged.lastOrNull()
            if (last != null && s[0] <= last[1]) last[1] = maxOf(last[1], s[1]) else merged += s.copyOf()
        }
        return merged.map { it[0] until it[1] }
    }

    // The alphabet of the search letters: "cyr" for the Cyrillic row only, "lat" for the Latin
    // one, "" for both. The alphabet of the last letter typed tells: a keyboard may change its
    // alphabet and keep the language it tells (Samsung Keyboard and SwiftKey switch layouts in
    // one input type). With no letter typed a keyboard whose language is known (layout: a
    // language tag such as "sr-Latn" or "ru_RU", "" when unknown) tells, as it types one
    // alphabet: the letters it lacks are of the same one. Else the one shown before (last) stays,
    // both at first.
    fun keyAlphabet(layout: String?, query: String, last: String = ""): String {
        var i = query.length
        while (i > 0) {
            val cp = query.codePointBefore(i)
            i -= Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            val script = Character.UnicodeScript.of(cp)
            if (script == Character.UnicodeScript.CYRILLIC) return "cyr"
            if (script == Character.UnicodeScript.LATIN) return "lat"
        }
        layoutAlphabet(layout.orEmpty()).let { if (it.isNotEmpty()) return it }
        return if (last == "cyr" || last == "lat") last else ""
    }

    // Languages a keyboard types in Cyrillic, unless its tag says Latin: Serbian among them.
    private val cyrillicKeyboards = setOf("ru", "sr", "uk", "be", "bg", "mk", "kk", "ky", "mn", "tg", "tt", "ba", "cv", "sah", "ce")

    // Languages a keyboard types in Latin letters.
    private val latinKeyboards = setOf(
        "en", "hr", "bs", "sl", "sh", "cnr", "de", "fr", "es", "it", "pt", "pl", "cs", "sk", "hu", "ro", "nl", "sv", "no", "nb",
        "nn", "da", "fi", "et", "lv", "lt", "tr", "az", "uz", "sq", "id", "ms", "vi", "ca", "eu", "gl", "ga", "cy", "is", "mt",
        "af", "sw", "tl", "fil",
    )

    private fun layoutAlphabet(layout: String): String {
        val parts = layout.lowercase().split('-', '_', '#').filter { it.isNotEmpty() }
        return when {
            parts.isEmpty() -> ""
            "latn" in parts -> "lat"
            "cyrl" in parts -> "cyr"
            parts[0] in cyrillicKeyboards -> "cyr"
            parts[0] in latinKeyboards -> "lat"
            else -> ""
        }
    }
}
