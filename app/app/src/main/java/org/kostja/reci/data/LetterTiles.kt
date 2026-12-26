package org.kostja.reci.data

import java.text.Normalizer
import kotlin.math.abs

// The word of a card put together from tiles with its letters, without the screen: how the word is
// cut, which wrong tiles stand among the right ones, and what a tap does. The same as
// letter-tiles.js and LetterTiles.swift; tests/letter-tiles.json holds the cases all three run.
//
// Everything follows from the seed: the same seed and the same taps give the same tiles. So no
// Random and no clock here, and the order of the lists and of the draws counts.
object LetterTiles {
    data class Tile(val id: Int, val text: String)

    // What a tap was; AGAIN is a wrong tile tapped twice at the same place.
    enum class Tap { RIGHT, WRONG, AGAIN }

    // The letters of a text as they are compared and as they are shown, and what stands before each
    // of them and after the last: a space, a hyphen.
    internal class Letters(val units: List<String>, val shown: List<String>, val before: List<String>, val after: String)

    internal class Slip(val text: String, val score: Int)

    // The word in the other language: ends[i] of its letters stand for the first i of the answer.
    internal class Sister(val units: List<String>, val ends: IntArray)

    // A wrong tile taken when the first "at" letters stood.
    internal class Miss(val at: Int, val text: String)

    // A word without its spaces, where each of its letters starts and where the last one ends.
    internal class Line(word: Letters) {
        val flat = same(joined(word.units))
        val starts = word.units.runningFold(0) { at, u -> at + u.length }

        // Whether the word goes on with a piece from "at", and the piece ends with a letter of it:
        // "l" is no part of "lj".
        fun goesOn(at: Int, piece: String) = flat.startsWith(piece, at) && at + piece.length in starts
    }

    // The next letters of the word that one tile may hold.
    internal class Piece(val from: Int, val to: Int)

    // What stays the same while a word is built. also: the other right answers; single: cut letter
    // by letter.
    internal class Card(
        val lang: String, val latin: Boolean, val word: Letters, val alphabet: List<String>, val pool: List<String>,
        val rules: List<Pair<String, List<Slip>>>, val marks: Map<String, List<String>>, val also: List<Line>, val sisters: List<Sister>,
    ) {
        val line = Line(word)
        val known = alphabet.toSet()
        var ends = emptyList<Int>()
        var single = false
    }

    // A word being built; a tap gives a new one. A place of tiles is null once its tile is gone.
    class State internal constructor(internal val card: Card, internal var seed: Int, count: Int) {
        internal var at = 0
        internal var id = 1
        internal var row = arrayOfNulls<Tile>(count).toMutableList()
        internal var tried = emptySet<Int>()
        internal var misses = emptyList<Miss>()

        val tiles: List<Tile?> get() = row
        val slips: Int get() = misses.size
        val done: Boolean get() = at == card.word.units.size

        internal fun copy() = State(card, seed, 0).also {
            it.at = at
            it.id = id
            it.row = row.toMutableList()
            it.tried = tried
            it.misses = misses
        }
    }

    // Written in Latin letters, these take lj, nj and dž for one letter each.
    private val DIGRAPHS = setOf("sr", "hr", "bs", "sh", "cnr")
    private val PAIRS = listOf("lj", "nj", "dž")

    private val SERBIAN_LETTERS = "абвгдђежзијклљмнњопрстћуфхцчџш".map { it.toString() }
    private val RUSSIAN_LETTERS = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя".map { it.toString() }
    private val LATIN_LETTERS = SERBIAN_LETTERS.map(Translit::toLatin)

    // What a learner writes in place of a letter, the likelier the higher: "ч" for "ћ". A key or a
    // value of more than one letter changes the length of a piece, so it serves pieces only.
    private fun rules(table: String) = table.trim().split(Regex("""\s*,\s*""")).map { row ->
        val (key, slips) = row.split(": ")
        key to slips.split(' ').map { Slip(it.dropLast(1), it.last().digitToInt()) }
    }

    private val SERBIAN = rules(
        """
        а: о5 е3, б: п5 в2, в: ф4 б3, г: х5 к4, д: т5 ђ3, ђ: џ9 ћ5 д3 ж2, е: и5 а3 је6 ије5, ж: з6 ш5 џ3,
        з: ж6 с5, и: е5 ј2 у2, ј: и3 љ2, је: е6 ије4, к: г4 х3, л: љ8 р2, љ: л8 њ3 ј3, м: н3, н: њ8 м2,
        њ: н8 љ3 ј2, о: у5 а5, п: б5, р: л2, с: ш6 з5 ц3, т: д5 ћ3, ћ: ч9 ђ5 ц3, у: о5 и2, ф: в4,
        х: г4 к4, ц: ч5 с4 ћ3, ч: ћ9 ц4 џ3, џ: ђ9 ч4 ж4, ш: с6 ж5 ч3
        """,
    )
    private val LATIN = SERBIAN.map { (key, slips) -> Translit.toLatin(key) to slips.map { Slip(Translit.toLatin(it.text), it.score) } }
    private val RUSSIAN = rules(
        """
        а: о8 я4, б: п6 бь2, в: ф6 вь2, г: к6 х3, д: т6 дь3, е: и8 э5 я4, ё: о7 ю2, ж: ш6 з3, з: с6 зь2,
        и: е8 ы7, й: и6, к: г6 х3, л: ль5 р2, м: н2, н: нн4 нь4 м1, нн: н6, о: а8 у2, п: б6, р: л2 рь2,
        с: з6 ц2 сь3, сч: щ6, т: д6 ть4, ть: т5, тс: ц6, ль: л5, нь: н5, у: ю6 о3, ф: в6, х: к3 г3,
        ц: тс6 с3 ч3, ч: щ5 ц3 ш3, ш: щ8 ж5 с2, щ: ш8 сч5 ч4, ъ: ь8, ы: и8, ь: ъ8, э: е7, ю: у6 я2, я: е5 а5 и3
        """,
    )

    // The other languages in Latin letters, as far as their decks have the letter.
    private val OTHER = rules(
        """
        a: e4 o3 u2, b: p5 d3, c: k5 s3, d: t5 b3, e: i5 a4, f: v5 ph4, g: k4 j3, i: e5 y5, j: g3 y3 i3, k: c5 g4,
        l: r3 ll3, m: n5, n: m5 nn3, o: u5 a3, p: b5, q: k4 c3, r: l3 s1, s: z5 ss3 c3, ß: ss7 s5, t: d5 tt3,
        u: o5 i2, v: f5 w5 b3, w: v6, x: s3 z3, y: i6 j3, z: s6 c3, ie: ei7, ei: ie7, ch: sch4 k3 sh4, ss: ß6 s4
        """,
    )

    // Pieces nobody needs to read on a button, right or wrong.
    internal val RUDE = listOf("бля", "еба", "ебе", "еби", "ебу", "хуй", "хуе", "хуи", "хуя", "пизд", "јеб", "jeb", "fuck", "cunt", "shit")
    internal fun rude(text: String) = RUDE.any { it in text }

    // --- Chance ---

    private fun mixed(seed: Int): Int {
        var x = (seed xor (seed ushr 15)) * (seed or 1)
        x = x xor (x + (x xor (x ushr 7)) * (x or 61))
        return x xor (x ushr 14)
    }

    // A number below n; the state moves on.
    internal fun below(s: State, n: Int): Int {
        s.seed += 0x6d2b79f5
        return Integer.remainderUnsigned(mixed(s.seed), n)
    }

    internal fun <T> oneOf(s: State, list: List<T>) = list[below(s, list.size)]

    // The seed of one showing of a card.
    fun seedOf(text: String): Int = text.fold(0x811c9dc5.toInt()) { h, c -> (h xor c.code) * 0x01000193 }

    // --- The word ---

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    private fun mark(cp: Int) = when (Character.getType(cp).toByte()) {
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> false
    }

    private fun lower(text: String, p: String) =
        (if (p == "tr" || p == "az") text.replace('I', 'ı').replace('İ', 'i') else text).lowercase()

    // What parts the words of a phrase, where it has a cell of its own in the field of a snake.
    internal fun isGap(unit: String) = unit == " " || unit == "-"

    private fun gapOf(sign: String): String? {
        val cp = sign.codePointAt(0)
        return if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) " " else if (Character.getType(cp).toByte() == Character.DASH_PUNCTUATION) "-" else null
    }

    // A letter with its marks is one. With gaps, the first space or hyphen between two letters is a
    // unit too. Serbian in Cyrillic is cut before it goes over to Latin letters: only there "нј" of
    // конјугација differs from "њ".
    private fun letters(text: String, p: String, latin: Boolean, gaps: Boolean = false): Letters {
        val clean = nfc(if (p == "sr" || p == "ru") Accents.copied(text) else text)
        val units = mutableListOf<String>()
        val shown = mutableListOf<String>()
        val before = mutableListOf<String>()
        var gap = ""
        var i = 0
        while (i < clean.length) {
            val from = i
            val pair = p in DIGRAPHS && PAIRS.any { clean.startsWith(it, from, ignoreCase = true) }
            i += if (pair) 2 else Character.charCount(clean.codePointAt(i))
            while (i < clean.length && mark(clean.codePointAt(i))) i += Character.charCount(clean.codePointAt(i))
            val sign = clean.substring(from, i)
            if (!Character.isLetter(sign.codePointAt(0))) {
                gap += sign
                continue
            }
            val signs = if (gaps && units.isNotEmpty()) gap.codePoints().toArray().map { String(Character.toChars(it)) } else emptyList()
            val at = signs.indexOfFirst { gapOf(it) != null }
            if (at >= 0) {
                val unit = checkNotNull(gapOf(signs[at]))
                units += unit
                shown += if (unit == " ") unit else signs[at]
                before += signs.take(at).joinToString("")
                gap = signs.drop(at + 1).joinToString("")
            }
            shown += if (latin) Translit.toLatin(sign) else sign
            units += lower(shown.last(), p)
            before += gap
            gap = ""
        }
        return Letters(units, shown, before, gap)
    }

    // е passes for ё, so neither is ever a mistake for the other.
    internal fun same(text: String) = text.replace('ё', 'е')

    private fun joined(units: List<String>) = units.joinToString("")

    // --- The sister language ---

    // The translation in the letters of the language learned: the piece as it is there is the
    // likeliest slip between Serbian and Russian, "оло" in млеко.
    private val TO_SERBIAN = listOf("ться" to "ти", "й" to "ј", "ё" to "јо", "ю" to "ју", "я" to "ја", "ы" to "и", "э" to "е", "щ" to "шч", "ъ" to "", "ь" to "")
    private val TO_RUSSIAN = listOf("ја" to "я", "је" to "е", "ју" to "ю", "јо" to "ё", "ј" to "й", "љ" to "ль", "њ" to "нь", "ђ" to "дь", "ћ" to "ть", "џ" to "дж")

    private fun sisters(meanings: List<String>, p: String, native: String, latin: Boolean): List<List<String>> {
        val to = if (p == "sr" && native == "ru") TO_SERBIAN else if (p == "ru" && native == "sr") TO_RUSSIAN else emptyList()
        return meanings.flatMap(SearchCore::items).filter { item -> item.none(Char::isWhitespace) }
            .map { item -> letters(to.fold(item.lowercase()) { s, (from, new) -> s.replace(from, new) }, p, latin).units }
            .filter { it.isNotEmpty() }.take(4)
    }

    private fun vowel(unit: String) = unit[0] in "аеёиоуыэюяaeiouy"

    private fun cost(a: String, b: String) = if (same(a) == same(b)) 0 else if (vowel(a) == vowel(b)) 1 else 2

    // How far the letters of a word lead in a word close to it. None for a word of its own.
    private fun aligned(units: List<String>, other: List<String>): Sister? {
        val n = units.size
        val m = other.size
        val d = Array(n + 1) { i -> IntArray(m + 1) { j -> i + j } }
        for (i in 1..n) for (j in 1..m) {
            d[i][j] = minOf(d[i - 1][j - 1] + cost(units[i - 1], other[j - 1]), d[i - 1][j] + 1, d[i][j - 1] + 1)
        }
        if (d[n][m] == 0 || 2 * d[n][m] > maxOf(n, m)) return null
        val ends = IntArray(n + 1)
        var i = n
        var j = m
        ends[n] = m
        while (i > 0) {
            val pair = j > 0 && d[i][j] == d[i - 1][j - 1] + cost(units[i - 1], other[j - 1])
            val skip = !pair && d[i][j] == d[i - 1][j] + 1
            if (!skip) j--
            if (pair || skip) ends[--i] = j
        }
        ends[0] = 0
        return Sister(other, ends)
    }

    // --- The pieces ---

    private const val LONGEST = 4
    private const val SHORT = 4

    private val SIZES = listOf(1, 1, 2, 2, 2, 2, 3, 3, 3, 4)

    // Where the word is cut: a short word letter by letter, a longer one so at times, else in
    // pieces of one to four letters, half of the word at most. A piece never goes over a space or
    // a hyphen.
    private fun cut(s: State, longest: Int) {
        val units = s.card.word.units
        val half = (units.size + 1) / 2
        val single = units.size <= SHORT || below(s, if (units.size > 8) 5 else 3) == 0
        s.card.ends = split(s.card.word) { if (single) 1 else minOf(oneOf(s, SIZES), longest, half) }
        s.card.single = single
    }

    // Where the pieces of the word end, each as many letters as next() says or fewer.
    internal fun split(word: Letters, next: () -> Int): List<Int> {
        val (units, before) = word.units to word.before
        val ends = mutableListOf<Int>()
        var at = 0
        while (at < units.size) {
            var size = next()
            while (size > 1) {
                if (at + size <= units.size && before.subList(at + 1, at + size).all { it.isEmpty() } && units.subList(at, at + size).none(::isGap)) {
                    val text = joined(units.subList(at, at + size))
                    if (text.length <= LONGEST && !rude(text)) break
                }
                size--
            }
            at += size
            ends += at
        }
        return ends
    }

    // The next pieces as they are cut.
    private fun upcoming(s: State, count: Int): List<Piece> {
        val ends = s.card.ends.filter { it > s.at }.take(count)
        return ends.mapIndexed { i, to -> Piece(if (i > 0) ends[i - 1] else s.at, to) }
    }

    private fun textOf(s: State, p: Piece) = joined(s.card.word.units.subList(p.from, p.to))

    // Whether the word goes on with this tile.
    fun fits(s: State, text: String) = fits(s.card, s.at, text)

    internal fun fits(card: Card, at: Int, text: String) = card.line.goesOn(card.line.starts[at], same(text))

    // Whether another right answer goes on with it: the second spelling of the card, a synonym.
    // Such a tile would be a mistake only by the card, so it is not shown.
    internal fun elsewhere(card: Card, at: Int, text: String): Boolean {
        val next = card.line.flat.substring(0, card.line.starts[at]) + same(text)
        return card.also.any { it.goesOn(0, next) }
    }

    private fun elsewhere(s: State, text: String) = elsewhere(s.card, s.at, text)

    private fun onScreen(s: State, text: String) = s.row.any { it != null && same(it.text) == same(text) }

    private fun allowed(s: State, text: String) = !fits(s, text) && !elsewhere(s, text) && !onScreen(s, text) && !rude(text)

    // No Russian word starts so, and none has it inside.
    private val NO_START = setOf('ь', 'ъ', 'ы')
    private val NO_PIECE = Regex("""[ьъ][ьъыаоуэ]|(.)\1\1""")

    // The wrong tiles for a piece, text -> how likely a slip it is.
    private fun lookalikes(s: State, p: Piece): Map<String, Int> {
        val card = s.card
        val piece = card.word.units.subList(p.from, p.to)
        val own = same(joined(piece))
        val found = LinkedHashMap<String, Int>()
        fun add(list: List<String>, score: Int) {
            val text = joined(list)
            if (list.isEmpty() || text.length > LONGEST || (card.single && list.size > 1) || list.any { it !in card.known }) return
            if (card.lang == "ru" && (p.from == 0 && text[0] in NO_START || NO_PIECE.containsMatchIn(text))) return
            if (same(text) != own && score > (found[text] ?: 0)) found[text] = score
        }
        for (k in piece.indices) {
            val head = piece.subList(0, k)
            fun swapIn(n: Int, text: String, score: Int) = add(head + letters(text, card.lang, false).units + piece.drop(k + n), score)
            val two = joined(piece.drop(k).take(2))
            for ((key, list) in card.rules) {
                val n = if (piece[k] == key) 1 else if (two == key) 2 else continue
                for (slip in list) swapIn(n, slip.text, slip.score)
            }
            for (other in card.marks[piece[k]].orEmpty()) swapIn(1, other, 8)
            if (k + 1 < piece.size) add(head + piece[k + 1] + piece[k] + piece.drop(k + 2), 3)
        }
        for (sister in card.sisters) {
            // Where a letter is missing there, the next one comes in its place: "гр" for "го" of
            // город.
            val from = sister.ends[p.from]
            var end = sister.ends[p.to]
            while (end < sister.units.size && own.startsWith(same(joined(sister.units.subList(from, end))))) end++
            val there = sister.units.subList(from, end)
            add(if (card.single) there.take(1) else there, 9)
        }
        return found
    }

    // A lookalike of the piece, the likelier the oftener.
    internal fun lookalike(s: State, p: Piece, ok: (String) -> Boolean = { allowed(s, it) }): String? {
        val list = lookalikes(s, p).entries.filter { ok(it.key) }
        if (list.isEmpty()) return null
        var at = below(s, list.sumOf { it.value * it.value })
        return list.first { (_, score) ->
            at -= score * score
            at < 0
        }.key
    }

    // A piece of another word of the deck, as long as the pieces of this one; in the end any
    // letter.
    internal fun filler(s: State, size: Int, ok: (String) -> Boolean = { allowed(s, it) }): String? {
        val card = s.card
        if (card.pool.isNotEmpty()) repeat(30) {
            val other = letters(oneOf(s, card.pool), card.lang, card.latin)
            if (other.units.size < size) return@repeat
            val from = below(s, other.units.size - size + 1)
            val text = joined(other.units.subList(from, from + size))
            if (text.length <= LONGEST && other.before.subList(from + 1, from + size).all { it.isEmpty() } && ok(text)) return text
        }
        val start = below(s, card.alphabet.size)
        return (card.alphabet.drop(start) + card.alphabet.take(start)).find(ok)
    }

    private fun wrong(s: State, first: Int): String? {
        val pieces = upcoming(s, 3)
        for (i in listOf(first, 0, 1, 2)) pieces.getOrNull(i)?.let { lookalike(s, it) }?.let { return it }
        return filler(s, pieces[0].to - pieces[0].from)
    }

    // What takes an empty place. One of the next pieces is always on the screen. Most of the time
    // it was there before: were it always the tile that has just come, there would be nothing to
    // look for.
    private fun fresh(s: State): String? {
        val pieces = upcoming(s, 4).map { textOf(s, it) }
        if (s.row.none { it != null && fits(s, it.text) }) return pieces[0]
        val ahead = pieces.count { onScreen(s, it) }
        val missing = pieces.find { !onScreen(s, it) && !elsewhere(s, it) }
        if (missing != null && ahead < oneOf(s, listOf(1, 2, 2, 3))) return missing
        return wrong(s, oneOf(s, listOf(0, 0, 1, 1, 2)))
    }

    private fun put(s: State, place: Int) {
        s.row[place] = null
        fresh(s)?.let { s.row[place] = Tile(s.id++, it) }
    }

    // --- The game ---

    private val MARKS = Regex("""\p{M}""")

    // Letters of the deck with the same base: é, è and ê for e.
    private fun markings(alphabet: List<String>): Map<String, List<String>> {
        val base = alphabet.associateWith { Normalizer.normalize(it, Normalizer.Form.NFD).replace(MARKS, "") }
        return alphabet.associateWith { u -> alphabet.filter { it != u && base[it] == base[u] } }
    }

    // What is known of the word of a card before it is cut, or null where there is nothing to
    // choose from: no letters, or a deck with fewer than [least] to take other characters from.
    //   answer, lang: the word of the card and its language; meanings, native: its translation
    //   latin: Serbian in Cyrillic is to be shown in Latin letters
    //   others: the words of other cards that the translation asks for as well
    //   pool: words of the deck, for the letters of a language without a table here
    //   phrase: the answer is a phrase, and its commas part no variants
    //   gaps: the spaces and hyphens of the answers are units, as in letters
    internal fun cardOf(
        answer: String, lang: String, meanings: List<String>, native: String, latin: Boolean, others: List<String>, pool: List<String>, least: Int,
        phrase: Boolean = false, gaps: Boolean = false,
    ): Card? {
        val p = TypedAnswer.primary(lang)
        val whole = TypedAnswer.whole(answer, lang, phrase)
        val own = letters(whole.text, p, latin, gaps)
        if (own.units.isEmpty()) return null
        val word = Letters(own.units, own.shown, listOf(whole.given + own.before[0]) + own.before.drop(1), own.after)
        val latinWord = word.units[0][0].let { it in 'a'..'z' || it in 'à'..'ɏ' }
        val fixed = if (p == "sr") (if (latinWord) LATIN_LETTERS else SERBIAN_LETTERS) else if (p == "ru" && !latinWord) RUSSIAN_LETTERS else null
        val alphabet = fixed ?: (word.units.filterNot(::isGap) + pool.flatMap { letters(it, p, latin).units }).distinct().sorted()
        if (alphabet.size < least) return null
        return Card(
            p, latin, word, alphabet, pool,
            rules = if (fixed == null) OTHER else if (p == "ru") RUSSIAN else if (latinWord) LATIN else SERBIAN,
            marks = if (fixed == null) markings(alphabet) else emptyMap(),
            also = (TypedAnswer.accepted(answer, lang) + others).map { Line(letters(it, p, latin, gaps)) },
            sisters = sisters(meanings, p, TypedAnswer.primary(native), latin).mapNotNull { aligned(word.units, it) },
        )
    }

    // The word of a card as tiles, or null as above.
    //   count: how many tiles; longest: the most letters on one
    fun start(
        answer: String, lang: String, seed: Int, meanings: List<String> = emptyList(), native: String = "", latin: Boolean = false,
        others: List<String> = emptyList(), pool: List<String> = emptyList(), count: Int = 8, longest: Int = LONGEST,
    ): State? {
        val card = cardOf(answer, lang, meanings, native, latin, others, pool, count + 6) ?: return null
        val s = State(card, seed, count)
        cut(s, longest)
        // The right one, one or two more of the next, and slips for them; then the places are mixed.
        val right = upcoming(s, oneOf(s, listOf(2, 3))).map { textOf(s, it) }
        val texts = mutableListOf<String>()
        fun add(text: String) {
            s.row[texts.size] = Tile(0, text)
            texts += text
        }
        for (text in right) if (!onScreen(s, text) && (texts.isEmpty() || !elsewhere(s, text))) add(text)
        for (first in listOf(0, 0, 1, 0, 1, 2)) if (texts.size < count) wrong(s, first)?.let(::add)
        while (texts.size < count) add(filler(s, upcoming(s, 1)[0].to) ?: return null)
        for (i in count - 1 downTo 1) {
            val j = below(s, i + 1)
            texts[i] = texts[j].also { texts[j] = texts[i] }
        }
        s.row = texts.map { Tile(s.id++, it) }.toMutableList()
        return s
    }

    private fun near(a: Int, b: Int, columns: Int) = abs(a % columns - b % columns) <= 1 && abs(a / columns - b / columns) <= 1

    // A tap on a tile: the state after it and what the tap was, null for a tile that is gone.
    // columns: how the tiles stand on the screen.
    fun tap(old: State, id: Int, columns: Int): Pair<State, Tap?> {
        val place = old.row.indexOfFirst { it?.id == id }
        val text = old.row.getOrNull(place)?.text
        if (text == null || old.done) return old to null
        if (!fits(old, text) && id in old.tried) return old to Tap.AGAIN
        val s = old.copy()
        if (!fits(old, text)) {
            s.tried += id
            s.misses += Miss(s.at, text)
            return s to Tap.WRONG
        }
        s.tried = emptySet()
        s.at = s.card.line.starts.indexOf(s.card.line.starts[s.at] + text.length)
        // The tile taken is gone from the row; at the end of the word nothing comes for it.
        s.row[place] = null
        if (s.done) return s to Tap.RIGHT
        put(s, place)
        // A tile left from before may have become right for another answer of the card.
        for (i in s.row.indices) s.row[i]?.let { if (!fits(s, it.text) && elsewhere(s, it.text)) put(s, i) }
        refresh(s, place, columns)
        return s to Tap.RIGHT
    }

    // Now and then one more tile changes, away from the finger; always when no tile looks like the
    // next piece, or it would stand out.
    private fun refresh(s: State, place: Int, columns: Int) {
        val pieces = upcoming(s, 4)
        val like = pieces.take(2).map { lookalikes(s, it) }
        val bare = s.row.none { it != null && it.text in like[0] }
        if (below(s, 5) != 0 && !bare) return
        val texts = pieces.map { textOf(s, it) }
        val idle = s.row.indices.filter { i ->
            val text = s.row[i]?.text
            text != null && !near(i, place, columns) && !fits(s, text) && text !in texts && like.none { text in it }
        }
        if (idle.isEmpty()) return
        val i = oneOf(s, idle)
        val was = s.row[i]
        s.row[i] = null
        s.row[i] = wrong(s, 0)?.let { Tile(s.id++, it) } ?: was
    }

    private fun shown(w: Letters, from: Int, to: Int) = (from until to).joinToString("") { w.before[it] + w.shown[it] }

    // The word as far as it is built, with the space or the article that comes next.
    fun built(s: State): String {
        val word = s.card.word
        return shown(word, 0, s.at) + if (s.done) word.after else word.before[s.at]
    }

    // The verdict in the form of TypedAnswer: no slip is the word, one leaves the answer to the
    // user, more are «Не знаю». The runs show each wrong tile where it was taken.
    fun verdict(s: State): TypedAnswer.Verdict {
        val word = s.card.word
        val diff = mutableListOf<TypedAnswer.Run>()
        fun add(type: TypedAnswer.Type, text: String) {
            if (text.isNotEmpty()) diff += TypedAnswer.Run(type, text)
        }
        var at = 0
        for (miss in s.misses) {
            add(TypedAnswer.Type.EQUAL, shown(word, at, miss.at))
            add(TypedAnswer.Type.EXTRA, miss.text)
            at = miss.at
        }
        add(TypedAnswer.Type.EQUAL, shown(word, at, word.units.size))
        add(TypedAnswer.Type.EQUAL, word.after)
        val kind = when (s.slips) {
            0 -> TypedAnswer.Kind.RIGHT
            1 -> TypedAnswer.Kind.NEAR
            else -> TypedAnswer.Kind.WRONG
        }
        return TypedAnswer.Verdict(kind, null, diff)
    }
}
