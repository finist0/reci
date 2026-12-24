package org.kostja.reci.data

// A tap on a word of the language learned opens the card of its base form: the word as a
// headword, or as a form of one (a noun's case, a form its card lists in "forms", the form of its
// headword in its own examples). The counterpart of web/js/lemmas.js; tests/lemmas.json keeps the
// two in step.
//
// No index of all the forms of a deck is kept: it would take megabytes. A card's words are
// looked up when it is shown, among the cards near them (resolve); the few forms far from their
// headword (сам of бити, мене of ја) are kept once per deck (prepare).
object Lemmas {
    // A word of a text of a card, or what lies between two words. head: in [ ], the headword in an
    // example; other: in { }, the other language; learned: a word of the language learned, which
    // a tap may open a card by; foreign: a word of the user's language, which a tap may open a
    // card of the other deck by (otherDeck).
    data class Piece(val text: String, val word: Boolean, val head: Boolean, val other: Boolean, val learned: Boolean) {
        val foreign get() = word && !learned
    }

    // The deck a word of the user's language on a card of d opens a card of (all: the decks
    // listed): one that teaches that language, the mirror of d first (ru-sr for sr-ru). null
    // when there is none, as for English.
    fun otherDeck(d: Deck, all: List<Deck>): Deck? {
        if (d.words.isEmpty()) return null
        return all.firstOrNull { it.words.isNotEmpty() && it.target == d.native && it.native == d.target }
            ?: all.firstOrNull { it.words.isNotEmpty() && it.target == d.native }
    }

    private val SR_ONLY = Regex("[јљњћђџЈЉЊЋЂЏ]")
    private val RU_ONLY = Regex("[ёйщъыьэюяЁЙЩЪЫЬЭЮЯ]")
    // What ends a clause of a note: a word of the language learned is told from one of the
    // user's by the letters of its clause.
    private val CLAUSE_END = Regex("""[«»“”„"()\[\]:;.!?—–=+/]|\s-\s|^-|-$""")

    private fun cyrillicLang(lang: String) = lang == "sr" || lang == "ru"

    internal fun isLetter(cp: Int) = when (Character.getType(cp).toByte()) {
        Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER,
        Character.OTHER_LETTER, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> false
    }

    private fun cyrillic(s: String) = s.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.CYRILLIC }

    // The words of a text of a card and what lies between them. own: the text is in the language
    // learned (an example) rather than in the user's (a note). [x] marks the headword in an
    // example, {x} words of the other language; the marks are not kept. A word is letters with
    // their marks and the hyphens inside it.
    fun pieces(text: String, own: Boolean, target: String, native: String): List<Piece> {
        val cps = text.codePoints().toArray()
        val out = ArrayList<Piece>()
        var head = false
        var other = false
        var word = false
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) out += Piece(buf.toString(), word, head, other, word && (if (own) !other else other))
            buf.setLength(0)
        }
        for ((i, c) in cps.withIndex()) {
            when (c) {
                '['.code, ']'.code, '{'.code, '}'.code -> {
                    flush()
                    when (c) {
                        '['.code -> head = true
                        ']'.code -> head = false
                        '{'.code -> other = true
                        else -> other = false
                    }
                    continue
                }
            }
            val letter = isLetter(c) || (c == '-'.code && word && buf.isNotEmpty() && i + 1 < cps.size && isLetter(cps[i + 1]))
            if (letter != word) flush()
            word = letter
            buf.appendCodePoint(c)
        }
        flush()
        return if (own) out else learnedInNote(out, target, native)
    }

    // The words of the language learned outside braces in the user's text: by their script where
    // the two languages have different ones. Serbian and Russian share theirs: a word with a
    // letter only one of them has is of that language, and a word without one is of the language
    // learned only in a clause where such words are and none of the user's. A Serbian word in a
    // Russian clause, or a short quote without such a letter, opens nothing: a tap on a Russian
    // word must not open a Serbian card.
    private fun learnedInNote(out: List<Piece>, target: String, native: String): List<Piece> {
        if (cyrillicLang(target) != cyrillicLang(native)) {
            return out.map { if (it.word && !it.other) it.copy(learned = cyrillic(it.text) == cyrillicLang(target)) else it }
        }
        val own = if (native == "ru") RU_ONLY else SR_ONLY
        val learned = if (target == "ru") RU_ONLY else SR_ONLY
        val result = out.toMutableList()
        val clause = ArrayList<Int>()
        fun close() {
            val texts = clause.map { result[it].text }
            val isLearned = texts.any { learned.containsMatchIn(it) } && texts.none { own.containsMatchIn(it) }
            for (i in clause) {
                val t = result[i].text
                result[i] = result[i].copy(learned = learned.containsMatchIn(t) || (isLearned && !own.containsMatchIn(t)))
            }
            clause.clear()
        }
        for ((i, p) in out.withIndex()) {
            if (p.other) continue
            if (p.word) clause += i else if (CLAUSE_END.containsMatchIn(p.text)) close()
        }
        close()
        return result
    }

    // --- The forms a card lists ---

    // The labels before the forms in "forms" that give forms of the word itself: cases, the
    // comparative, the definite and short forms, the past, the future, the negation, variants.
    // Aspect partners, the feminine of a noun and other words derived from it are cards of their
    // own. Gender labels give forms of a pronoun or an adjective only.
    private val FORM_TAGS = setOf(
        "ген", "gen", "мн", "pl", "ед", "sg", "дат", "dat", "вин", "acc", "ак", "твор", "тв", "инстр", "instr", "зв", "вок", "зват", "voc",
        "лок", "loc", "предл", "prep", "сравн", "comp", "комп", "превосх", "superl", "опр", "опред", "одр", "def", "прош", "буд", "fut",
        "отр", "neg", "вар", "var", "разг", "colloq", "кратко", "кр", "л", "ч", "р",
    )
    private val GENDER_TAGS = setOf("ж", "f", "м", "m", "ср", "с", "n", "жен", "муж")
    private val TAG = Regex("""^(?:\d+\.?\s*)?(?:\{([^}]+)\}|([a-z]+)\.)\.?:?\s*(?:/\s*)?""")
    internal val ONE_WORD = Regex("""^[\p{L}\p{M}]+(?:-[\p{L}\p{M}]+)*$""")
    private val OWN_BRACKET = Regex("""(^|\s)\([^)]*\)""")
    private val ENDING = Regex("""([\p{L}\p{M}]+)\(([\p{L}\p{M}]+)\)""")
    private val HEAD = Regex("""\[([^\]]*)]""")
    private val SE = Regex("""^(\S+) \(?се\)?$""")

    // The forms of the word itself that a card's "forms" lists, as written there: "сам, си, је;
    // нисам" of бити, "{ген}./{вин}. мене, ме" of ја, "тог(а)" as тог and тога. Phrases, the words
    // after "+" (the case a preposition takes) and those in a bracket of their own say something
    // else.
    fun listed(forms: String, pos: String = ""): List<String> {
        val out = ArrayList<String>()
        if (forms.isEmpty()) return out
        val text = ENDING.replace(OWN_BRACKET.replace(forms, "$1;"), "$1/$1$2")
        for (part in text.split(";")) {
            var ok = true
            for (piece in part.split(",")) {
                var rest = piece.trim()
                if (rest.startsWith("+")) {
                    ok = false
                    continue
                }
                val tags = ArrayList<String>()
                while (true) {
                    val m = TAG.find(rest) ?: break
                    tags += (m.groups[1]?.value ?: m.groups[2]!!.value).trim()
                    rest = rest.substring(m.value.length)
                }
                if (rest.startsWith("кратко ")) rest = rest.substring(7)
                if (tags.isNotEmpty()) ok = tags.all { it in FORM_TAGS || (pos != "noun" && it in GENDER_TAGS) }
                if (!ok) continue
                for (w in rest.split("/")) if (ONE_WORD.matches(w.trim())) out += w.trim()
            }
        }
        return out
    }

    // --- Looking words up ---

    // The cards a tap may open: those a card mentions open (Repo.wordByCyr), not the articles.
    internal fun opens(w: Word) = w.level > 0 || w.pos == "phrase"

    // All the forms by which a card is found besides its headword, folded. A phrase has none: the
    // words in [ ] in its examples are its parts, not its forms.
    internal fun formsOf(w: Word, target: String, data: Forms.Data?): Set<String> {
        val out = HashSet<String>()
        if (w.pos == "phrase") return out
        fun add(s: String) {
            out += SearchCore.fold(s, target)
        }
        if (target == "sr" && data != null && w.pos == "noun") {
            Forms.noun(w.pos, w.cyr, w.gram, w.forms, w.anim, data)?.let { p ->
                for (r in listOfNotNull(p.sg, p.pl)) for (c in Forms.CASES) r[c]?.forEach(::add)
            }
        }
        for (f in listed(w.forms, w.pos)) add(f)
        for (e in w.examples) for (m in HEAD.findAll(e.text)) if (ONE_WORD.matches(Accents.strip(m.groupValues[1]).trim())) add(m.groupValues[1])
        // A verb with its се is found by the verb alone: смејати of смејати се.
        SE.find(Accents.strip(w.cyr))?.let { add(it.groupValues[1]) }
        out -= ""
        out -= SearchCore.fold(w.cyr, target)
        return out
    }

    // Whether a form is near its card's headword: they start alike, or a short noun starts with
    // the same letter (пас, пса; око, очи). A card whose headword is near none of the words looked
    // up need not be looked into.
    private fun shortNoun(h: String, w: Word) = h.length <= 4 && w.pos == "noun"

    private fun near(h: String, w: Word, f: String) = f.take(3) == h.take(3) || (shortNoun(h, w) && f.firstOrNull() == h.firstOrNull())

    class Head(val h: String, val w: Word)

    // What a deck needs kept for its lookups: its cards by folded headword, in order, and the forms
    // far from their headword, by folded form.
    class Prepared(val target: String, val data: Forms.Data?, val heads: List<Head>, val short: Map<Char, List<Head>>, val far: Map<String, Set<Word>>)

    fun prepare(words: List<Word>, target: String, data: Forms.Data?): Prepared {
        val heads = ArrayList<Head>()
        val short = HashMap<Char, MutableList<Head>>()
        val far = HashMap<String, MutableSet<Word>>()
        for (w in words) {
            if (!opens(w)) continue
            val h = SearchCore.fold(w.cyr, target)
            val e = Head(h, w)
            heads += e
            if (shortNoun(h, w) && h.isNotEmpty()) short.getOrPut(h[0]) { ArrayList() } += e
            for (f in formsOf(w, target, data)) if (!near(h, w, f)) far.getOrPut(f) { LinkedHashSet() } += w
        }
        heads.sortBy { it.h }
        return Prepared(target, data, heads, short, far)
    }

    // The cards whose headword starts with p3, the first three letters of a word, or is p3 when
    // the word is shorter.
    private fun startingWith(heads: List<Head>, p3: String): List<Head> {
        var lo = 0
        var hi = heads.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (heads[mid].h < p3) lo = mid + 1 else hi = mid
        }
        val out = ArrayList<Head>()
        var i = lo
        while (i < heads.size && heads[i].h.startsWith(p3)) {
            if (heads[i].h.take(3) == p3) out += heads[i]
            i++
        }
        return out
    }

    private val byRank = compareBy<Word>({ it.rank }, { it.key })

    // The cards each of the words opens, by the word folded (lookupKey): those it is the headword
    // of, else those it is a form of. «сам» opens its own card, not бити, which it is a form of
    // too; a form of several cards offers them to choose from. The card the words are on opens none
    // of them, as a word of its own, when the word is its headword or a form of it. Words without a
    // card are left out.
    fun resolve(p: Prepared, words: Collection<String>, self: String = "", check: () -> Unit = {}): Map<String, List<String>> {
        val keys = words.map { SearchCore.fold(it, p.target) }.filter { it.isNotEmpty() }.toSet()
        val exact = HashMap<String, MutableSet<Word>>()
        val derived = HashMap<String, MutableSet<Word>>()
        val looked = HashSet<Word>()
        fun look(e: Head) {
            if (!looked.add(e.w)) return
            check()
            if (e.h in keys) exact.getOrPut(e.h) { LinkedHashSet() } += e.w
            for (f in formsOf(e.w, p.target, p.data)) if (f in keys && near(e.h, e.w, f)) derived.getOrPut(f) { LinkedHashSet() } += e.w
        }
        for (p3 in keys.map { it.take(3) }.toSet()) for (e in startingWith(p.heads, p3)) look(e)
        for (c in keys.map { it[0] }.toSet()) for (e in p.short[c].orEmpty()) look(e)
        val out = LinkedHashMap<String, List<String>>()
        for (k in keys) {
            val found = exact[k].orEmpty() + derived[k].orEmpty() + p.far[k].orEmpty()
            if (found.isEmpty() || found.any { it.key == self }) continue
            out[k] = exact[k].orEmpty().ifEmpty { found }.sortedWith(byRank).map { it.key }
        }
        return out
    }

    // The key a word is looked up by in what resolve gives.
    fun lookupKey(word: String, target: String) = SearchCore.fold(word, target)
}

// What the lookups of the words of the cards keep, made once per deck, off the main thread. A deck
// is looked up in its word index (WordIndex), which needs no card of it: the one the app carries,
// assets/index-<language>.txt, or for a deck with a patch of the dictionary the one that came with
// the patch (DictUpdate.index). A patch that came without one is looked up in the lookup made of
// its cards (Lemmas.prepare), as before there were indexes; a switch of the deck or a new patch
// brings a new list of cards, and a new lookup. The nouns' forms come from assets/forms.json in a deck that
// teaches Serbian.
object LemmaCache {
    class Lookup(private val finder: WordIndex.Finder?, private val prepared: Lemmas.Prepared?) {
        // The cards each of the words opens, by Lemmas.lookupKey; a word of the card self opens none.
        fun resolve(texts: Collection<String>, self: String = ""): Map<String, List<String>> =
            if (finder != null) finder.resolve(texts, self) else Lemmas.resolve(prepared!!, texts, self)

        // The cards whose headword is one of the words (WordIndex.Finder.headed); null without an
        // index.
        fun headed(words: Collection<String>): List<String>? = finder?.headed(words)

        // The forms of the headword k folded (WordIndex.Finder.forms); none without an index.
        fun forms(k: String): List<String> = finder?.forms(k).orEmpty()
    }

    // How long the index of each deck took to read, for the timing test.
    val readMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // By deck: what a lookup was made of (the cards, or which index) and the lookup. The current
    // deck and the one last looked into are kept.
    private val kept = HashMap<String, Pair<Any, Lookup>>()

    private fun keep(d: Deck, from: Any, l: Lookup): Lookup {
        kept.keys.retainAll(setOf(Decks.current.id, d.id))
        kept[d.id] = from to l
        return l
    }

    // The index of deck d: the one the app carries, or the one that came with its patch; null for
    // a patch that came without one, or a deck without an index.
    // Read outside the lock of the lookups kept: a lookup does not wait for a read of another deck.
    // The texts of a card may all ask at once: one of them reads and the others wait for it. None
    // waits for the read ahead of the other deck (readAhead), which goes at a low priority.
    fun shipped(d: Deck): Lookup? = synchronized(reading.getOrPut(d.id) { Any() }) { read(d) }

    private val reading = java.util.concurrent.ConcurrentHashMap<String, Any>()

    private fun read(d: Deck): Lookup? {
        if (d.words.isEmpty()) return null
        val from = if (DictUpdate.patched(d)) "patch " + (DictUpdate.indexId(d) ?: return null) else "shipped"
        synchronized(this) { kept[d.id]?.takeIf { it.first == from }?.let { return it.second } }
        val t = System.nanoTime()
        val text = if (from == "shipped") Repo.asset("index-${d.target}.txt") else DictUpdate.index(d)
        val finder = text?.let { WordIndex.finder(it, d) } ?: return null
        synchronized(this) {
            kept[d.id]?.takeIf { it.first == from }?.let { return it.second }
            readMs[d.id] = (System.nanoTime() - t) / 1_000_000
            return keep(d, from, Lookup(finder, null))
        }
    }

    @Volatile
    private var readingAhead = false

    // Reads the index of the deck a word of the user's language opens a card of (Lemmas.otherDeck)
    // once the first card shows its links, at a low priority, so that a first tap finds it read and
    // the first card is not held up by it. Once per start.
    fun readAhead() {
        if (readingAhead) return
        readingAhead = true
        val other = Lemmas.otherDeck(Decks.current, Decks.all) ?: return
        Thread({ runCatching { read(other) } }, "index-ahead").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    // The forms of a headword for SearchCore.index of deck d, from the index of our deck that
    // teaches Serbian: d itself, else the first one listed, as a deck of imported cards has no
    // index. Read on the first headword asked for; none for a deck of another language.
    fun searchForms(d: Deck): (String) -> List<String> {
        if (!SearchCore.serbian(d.target)) return { emptyList() }
        val from = if (d.target == "sr" && d.words.isNotEmpty()) d else Decks.all.firstOrNull { it.target == "sr" }
        val look by lazy { from?.let(::shipped) }
        return { look?.forms(it).orEmpty() }
    }

    // The lookup of deck d, whose cards are words.
    fun of(d: Deck, words: List<Word>): Lookup = shipped(d) ?: synchronized(this) {
        kept[d.id]?.takeIf { it.first === words }?.second
            ?: keep(d, words, Lookup(null, Lemmas.prepare(words, d.target, if (d.target == "sr") Forms.data else null)))
    }

    // The cards each word of a card opens, off the main thread.
    fun resolve(words: List<Word>, d: Deck, texts: Collection<String>, self: String): Map<String, List<String>> = of(d, words).resolve(texts, self)

    // Forgets what was made, as a start of the app would: for the timing test.
    fun forget() = synchronized(this) {
        kept.clear()
        readMs.clear()
        readingAhead = false
    }
}
