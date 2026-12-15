package org.kostja.reci.data

// The word index of a deck, made with the dictionary rather than on the device: for each card a
// tap may open, the forms by which it is found besides its headword. The same as
// web/js/word-index.js, which tells the rule and the file (one for the decks that teach the same
// language), and ReciCore WordIndex.swift; tests/word-index.json keeps them and the build in step.
object WordIndex {
    const val VERSION = 2
    private const val HEADER = "reci-index"

    class Card(val key: String, val head: String, val forms: List<String>)

    // The cards in the order they are offered in (rank, then key).
    class Index(val deck: String, val target: String, val cards: List<Card>)

    // The data of forms.json that forms are made from, for a deck that teaches Serbian.
    class FormData(val nouns: Forms.Data?, val adjectives: Forms.AdjData?, val verbs: Forms.VerbData?) {
        companion object {
            fun parse(json: String) = FormData(Forms.Data.parse(json), Forms.AdjData.parse(json), Forms.VerbData.parse(json))
        }
    }

    private val byRank = compareBy<Word>({ it.rank }, { it.key })

    private fun words(x: Any?, out: MutableList<String>) {
        when (x) {
            is String -> if (Lemmas.ONE_WORD.matches(x)) out += x
            is Collection<*> -> for (y in x) words(y, out)
            is Map<*, *> -> for (y in x.values) words(y, out)
        }
    }

    // The forms made for a card, as written: those of a Serbian adjective and verb from forms.json,
    // and table(w), if given, those of a card from a table of forms (word-index.js generated).
    fun generated(w: Word, target: String, forms: FormData?, table: ((Word) -> List<String>?)?): List<String> {
        val out = ArrayList<String>()
        if (target == "sr" && forms != null) {
            forms.adjectives?.let { Forms.adjective(w.pos, w.cyr, w.forms, it) }?.let { a ->
                for (part in listOf(a.short, a.long, a.sg, a.accLiving, a.pl, a.comp, a.sup, a.adverb, a.adverbComp)) words(part, out)
            }
            forms.verbs?.let { Forms.verb(w.pos, w.cyr, w.gram, w.forms, it) }?.let { v ->
                for (part in listOf(v.pres, v.lp, v.fut, v.imp, v.adv, v.aor)) words(part, out)
            }
        }
        table?.invoke(w)?.let { out += it }
        return out
    }

    // The forms of a card folded, without its headword, in order. heads: the headwords of the cards
    // of the deck that a tap may open, folded.
    fun cardForms(w: Word, target: String, forms: FormData?, table: ((Word) -> List<String>?)?, heads: Set<String>): List<String> {
        val h = SearchCore.fold(w.cyr, target)
        val out = HashSet(Lemmas.formsOf(w, target, forms?.nouns))
        for (f in generated(w, target, forms, table)) {
            val k = SearchCore.fold(f, target)
            if (k.isNotEmpty() && k != h && k !in heads) out += k
        }
        return out.sorted()
    }

    fun build(deck: Deck, cards: List<Word>, forms: FormData?, table: ((Word) -> List<String>?)?): Index {
        val target = deck.target
        val open = cards.filter(Lemmas::opens).sortedWith(byRank)
        val heads = open.mapTo(HashSet()) { SearchCore.fold(it.cyr, target) }
        return Index(deck.id, target, open.map { Card(it.key, SearchCore.fold(it.cyr, target), cardForms(it, target, forms, table, heads)) })
    }

    // The table of ru-forms.tsv as table(w) takes it: the forms of a headword and part of speech.
    fun readTable(text: String, target: String): (Word) -> List<String>? {
        val by = HashMap<String, List<String>>()
        for (line in text.split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val (word, pos, forms) = line.split("\t")
            by[SearchCore.fold(word, target) + "\t" + pos] = forms.split(" ")
        }
        return { w -> by[SearchCore.fold(w.cyr, target) + "\t" + w.pos] }
    }

    private fun shared(a: String, b: String): Int {
        var n = 0
        while (n < a.length && n < b.length && a[n] == b[n]) n++
        return n
    }

    private fun lineOf(c: Card, target: String): String {
        val sb = StringBuilder(c.key).append('\t')
        if (c.head != SearchCore.fold(c.key, target)) sb.append(c.head)
        sb.append('\t')
        c.forms.forEachIndexed { i, f ->
            if (i > 0) sb.append(',')
            val n = shared(c.head, f)
            sb.append(n).append(f, n, f.length)
        }
        return sb.toString()
    }

    private val ENTRY = Regex("""^(\d+)(.*)$""", RegexOption.DOT_MATCHES_ALL)

    private fun cardOf(line: String, target: String): Card {
        val parts = line.split("\t")
        val key = parts[0]
        val head = parts.getOrNull(1)?.ifEmpty { null } ?: SearchCore.fold(key, target)
        val list = parts.getOrNull(2).orEmpty()
        val forms = if (list.isEmpty()) emptyList() else list.split(",").map { e ->
            val m = ENTRY.find(e)!!
            head.take(m.groupValues[1].toInt()) + m.groupValues[2]
        }
        return Card(key, head, forms)
    }

    // How the index of a deck differs from the first one's, as the lines of its part of the file.
    private fun delta(base: Index, ix: Index): List<String> {
        val inBase = base.cards.associateBy { it.key }
        val inIx = ix.cards.mapTo(HashSet()) { it.key }
        require(base.cards.filter { it.key in inIx }.map { it.key } == ix.cards.filter { it.key in inBase }.map { it.key }) {
            "the cards of ${ix.deck} are in another order than those of ${base.deck}"
        }
        val out = ArrayList<String>()
        for (c in base.cards) if (c.key !in inIx) out += "-" + c.key
        ix.cards.forEachIndexed { i, c ->
            val b = inBase[c.key]
            if (b == null) out += "+" + (if (i > 0) ix.cards[i - 1].key else "") + "\t" + lineOf(c, ix.target)
            else if (lineOf(b, ix.target) != lineOf(c, ix.target)) out += "=" + lineOf(c, ix.target)
        }
        return out
    }

    // The file of the indexes of decks that teach the same language, the first one whole.
    fun writeAll(ixs: List<Index>): String {
        val base = ixs[0]
        val sb = StringBuilder("$HEADER $VERSION ${base.target} ${base.deck}\n")
        for (c in base.cards) {
            require(!c.key.startsWith("@")) { "a key starts with @: ${c.key}" }
            sb.append(lineOf(c, base.target)).append('\n')
        }
        for (ix in ixs.drop(1)) {
            require(ix.target == base.target) { "${ix.deck} teaches another language than ${base.deck}" }
            sb.append('@').append(ix.deck).append('\n')
            for (l in delta(base, ix)) sb.append(l).append('\n')
        }
        return sb.toString()
    }

    // The file of the index of one deck.
    fun write(ix: Index): String = writeAll(listOf(ix))

    // The index of deck from the file, null for a file of another version or language, or without
    // that deck.
    fun read(text: String, deck: Deck): Index? {
        val lines = text.split("\n")
        val head = lines[0].split(" ")
        if (head.size != 4 || head[0] != HEADER || head[1] != VERSION.toString() || head[2] != deck.target) return null
        val cards = ArrayList<Card>(lines.size)
        var i = 1
        while (i < lines.size && !lines[i].startsWith("@")) {
            if (lines[i].isNotEmpty()) cards += cardOf(lines[i], deck.target)
            i++
        }
        if (head[3] != deck.id) {
            while (i < lines.size && lines[i] != "@" + deck.id) i++
            if (i == lines.size) return null
            i++
            while (i < lines.size && !lines[i].startsWith("@")) {
                val l = lines[i++]
                when {
                    l.isEmpty() -> {}
                    l[0] == '-' -> cards.removeAt(cards.indexOfFirst { it.key == l.substring(1) })
                    l[0] == '=' -> cardOf(l.substring(1), deck.target).let { c -> cards[cards.indexOfFirst { it.key == c.key }] = c }
                    else -> {
                        val tab = l.indexOf('\t')
                        val after = l.substring(1, tab)
                        val at = if (after.isEmpty()) 0 else cards.indexOfFirst { it.key == after } + 1
                        cards.add(at, cardOf(l.substring(tab + 1), deck.target))
                    }
                }
            }
        }
        return Index(deck.id, deck.target, cards)
    }

    // The cards by form folded, headwords too: their places in ix.cards, in order.
    fun lookup(ix: Index): Map<String, List<Int>> {
        val by = HashMap<String, MutableList<Int>>()
        fun put(k: String, i: Int) {
            val l = by.getOrPut(k) { ArrayList(1) }
            if (l.lastOrNull() != i) l += i
        }
        ix.cards.forEachIndexed { i, c ->
            put(c.head, i)
            for (f in c.forms) put(f, i)
        }
        return by
    }

    // The cards each of the words opens, as Lemmas.resolve gives them: by the word folded
    // (Lemmas.lookupKey), in the order they are offered in; a word of the card self opens none.
    fun resolve(ix: Index, by: Map<String, List<Int>>, words: Collection<String>, self: String = ""): Map<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        for (s in words) {
            val k = SearchCore.fold(s, ix.target)
            if (k.isEmpty() || k in out) continue
            val found = by[k] ?: continue
            val keys = found.distinct().sorted().map { ix.cards[it].key }
            if (self in keys) continue
            out[k] = keys
        }
        return out
    }
}
