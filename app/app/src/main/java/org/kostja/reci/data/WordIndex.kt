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
    // (Lemmas.lookupKey), in the order they are offered in, the cards it is the headword of if any,
    // else those it is a form of; a word of the card self opens none.
    fun resolve(ix: Index, by: Map<String, List<Int>>, words: Collection<String>, self: String = ""): Map<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        for (s in words) {
            val k = SearchCore.fold(s, ix.target)
            if (k.isEmpty() || k in out) continue
            val found = by[k] ?: continue
            val all = found.distinct().sorted()
            if (all.any { ix.cards[it].key == self }) continue
            out[k] = all.filter { ix.cards[it].head == k }.ifEmpty { all }.map { ix.cards[it].key }
        }
        return out
    }

    // The index of a deck as the app looks words up in it, made from its file without a string
    // for each form: the file's text, and for each form the card it belongs to and where it is in
    // the text, in a hash table. Reading the file into Index and a map of forms took a second and
    // more on a phone; this takes a pass over the text.
    class Finder internal constructor(
        private val target: String,
        private val text: String,
        private val keys: Array<String>,
        private val heads: Array<String>,
        // Per form: its card, how many letters it takes from the start of the headword, and the
        // rest in the text (a headword itself: all its letters, no rest).
        private val card: IntArray,
        private val fromHead: IntArray,
        private val start: IntArray,
        private val end: IntArray,
        // Places of the forms + 1 by their hash, open addressing; 0 is free.
        private val table: IntArray,
    ) {
        val size get() = keys.size

        private fun matches(e: Int, k: String): Boolean {
            val n = fromHead[e]
            val s = start[e]
            if (n + end[e] - s != k.length) return false
            val h = heads[card[e]]
            for (j in 0 until n) if (h[j] != k[j]) return false
            for (j in s until end[e]) if (text[j] != k[n + j - s]) return false
            return true
        }

        // The places of the cards a folded word is the headword or a form of, in order.
        fun cards(k: String): IntArray {
            val mask = table.size - 1
            var slot = mix(hash(k, 0, k.length, 0)) and mask
            var found = IntArray(0)
            while (true) {
                val e = table[slot] - 1
                if (e < 0) break
                if (matches(e, k)) found += card[e]
                slot = (slot + 1) and mask
            }
            found.sort()
            return found.distinct().toIntArray()
        }

        // The keys of the cards whose headword is one of the words, folded, in the order of the
        // index, which is that of the deck: every card Repo.wordByCyr may give for them, whose
        // headword is the word as written, is among them.
        fun headed(words: Collection<String>): List<String> {
            val at = java.util.TreeSet<Int>()
            for (s in words) {
                val k = SearchCore.fold(s, target)
                if (k.isNotEmpty()) for (c in cards(k)) if (heads[c] == k) at += c
            }
            return at.map { keys[it] }
        }

        // The forms of the cards whose headword is the folded k, homonyms together, folded. The
        // forms of a card follow its headword in the table.
        fun forms(k: String): List<String> {
            val out = LinkedHashSet<String>()
            for (c in cards(k)) {
                if (heads[c] != k) continue
                var e = java.util.Arrays.binarySearch(card, c)
                while (e > 0 && card[e - 1] == c) e--
                e++
                while (e < card.size && card[e] == c) {
                    out += heads[c].substring(0, fromHead[e]) + text.substring(start[e], end[e])
                    e++
                }
            }
            return out.toList()
        }

        // The cards each of the words opens, as resolve gives them for an Index.
        fun resolve(words: Collection<String>, self: String = ""): Map<String, List<String>> {
            val out = LinkedHashMap<String, List<String>>()
            for (s in words) {
                val k = SearchCore.fold(s, target)
                if (k.isEmpty() || k in out) continue
                val all = cards(k)
                if (all.isEmpty() || all.any { keys[it] == self }) continue
                out[k] = all.filter { heads[it] == k }.ifEmpty { all.toList() }.map { keys[it] }
            }
            return out
        }
    }

    private fun hash(s: CharSequence, from: Int, to: Int, h0: Int): Int {
        var h = h0
        for (j in from until to) h = 31 * h + s[j].code
        return h
    }

    private fun mix(h: Int): Int {
        val x = h * -0x61c88647
        return x xor (x ushr 16)
    }

    // The Finder of deck from the file, null for a file of another version or language, or without
    // that deck.
    fun finder(text: String, deck: Deck): Finder? {
        val firstEnd = text.indexOf('\n').let { if (it < 0) text.length else it }
        val head = text.substring(0, firstEnd).split(" ")
        if (head.size != 4 || head[0] != HEADER || head[1] != VERSION.toString() || head[2] != deck.target) return null
        // The lines of the cards: where each starts in the text, the ends found at the newline.
        val lines = ArrayList<Int>(16384)
        var at = firstEnd + 1
        while (at < text.length && text[at] != '@') {
            val e = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            if (e > at) lines += at
            at = e + 1
        }
        fun keyAt(line: Int) = text.substring(line, text.indexOf('\t', line))
        if (head[3] != deck.id) {
            val mark = "@" + deck.id + "\n"
            var m = -1
            while (at < text.length) {
                if (text.startsWith(mark, at)) {
                    m = at
                    break
                }
                at = text.indexOf('\n', at).let { if (it < 0) text.length else it } + 1
            }
            if (m < 0) return null
            at = m + mark.length
            // The few changes of a deck: its cards found by key, the lines compared in place.
            fun place(key: String): Int {
                val tabbed = key + "\t"
                return lines.indexOfFirst { text.startsWith(tabbed, it) }
            }
            while (at < text.length && text[at] != '@') {
                val e = text.indexOf('\n', at).let { if (it < 0) text.length else it }
                if (e > at) when (text[at]) {
                    '-' -> lines.removeAt(place(text.substring(at + 1, e)))
                    '=' -> lines[place(keyAt(at + 1))] = at + 1
                    else -> {
                        val tab = text.indexOf('\t', at)
                        val after = text.substring(at + 1, tab)
                        lines.add(if (after.isEmpty()) 0 else place(after) + 1, tab + 1)
                    }
                }
                at = e + 1
            }
        }
        val n = lines.size
        val keys = arrayOfNulls<String>(n)
        val heads = arrayOfNulls<String>(n)
        var cap = n * 16
        var card = IntArray(cap)
        var fromHead = IntArray(cap)
        var start = IntArray(cap)
        var end = IntArray(cap)
        var hs = IntArray(cap)
        var count = 0
        fun add(c: Int, take: Int, s: Int, e: Int, h: Int) {
            if (count == cap) {
                cap *= 2
                card = card.copyOf(cap); fromHead = fromHead.copyOf(cap); start = start.copyOf(cap); end = end.copyOf(cap); hs = hs.copyOf(cap)
            }
            card[count] = c; fromHead[count] = take; start[count] = s; end[count] = e; hs[count] = h
            count++
        }
        for (c in 0 until n) {
            val l = lines[c]
            val lineEnd = text.indexOf('\n', l).let { if (it < 0) text.length else it }
            val t1 = text.indexOf('\t', l)
            val t2 = text.indexOf('\t', t1 + 1)
            val key = text.substring(l, t1)
            val h = if (t2 > t1 + 1) text.substring(t1 + 1, t2) else SearchCore.fold(key, deck.target)
            keys[c] = key
            heads[c] = h
            add(c, h.length, 0, 0, hash(h, 0, h.length, 0))
            var p = t2 + 1
            while (p < lineEnd) {
                var q = p
                var take = 0
                while (text[q] in '0'..'9') { take = take * 10 + (text[q] - '0'); q++ }
                val e = text.indexOf(',', q).let { if (it < 0 || it > lineEnd) lineEnd else it }
                add(c, take, q, e, hash(text, q, e, hash(h, 0, take, 0)))
                p = e + 1
            }
        }
        var size = 1
        while (size < count * 2) size = size shl 1
        val table = IntArray(size)
        val mask = size - 1
        for (e in 0 until count) {
            var slot = mix(hs[e]) and mask
            while (table[slot] != 0) slot = (slot + 1) and mask
            table[slot] = e + 1
        }
        @Suppress("UNCHECKED_CAST")
        return Finder(deck.target, text, keys as Array<String>, heads as Array<String>, card.copyOf(count), fromHead.copyOf(count), start.copyOf(count), end.copyOf(count), table)
    }
}
