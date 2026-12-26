package org.kostja.reci.data

import java.text.Normalizer
import kotlin.math.abs

// The five exercises over a word list, made from a seed so that the three ports give the same
// questions: the same as web/v226/school-exercises.js and ReciCore/SchoolExercises.swift;
// tests/school-exercises.json holds the questions all three must make.
//
// A private deck may hold tens of thousands of cards, so the rows are read once, into a Deck, and
// a question is made only when it is asked.
internal object SchoolExercises {
    val TYPES = listOf("meaning", "word", "spelling", "snake", "blank")

    sealed interface Question {
        val key: String
        val prompt: String
    }

    // answer: the index of the right option. sentence: the example of a missing word in full;
    // translation: that of the sentence, or the senses of the word when the example has none.
    data class Choice(override val key: String, override val prompt: String, val options: List<String>, val answer: Int,
                      val sentence: String = "", val translation: String = "") : Question

    // A field of cells; path: the word as it was laid, from the marked cell start.
    data class Snake(override val key: String, override val prompt: String, val cols: Int, val rows: Int, val cells: List<String>,
                     val start: Int, val path: List<Int>, val letters: List<String>) : Question

    // xorshift32: the same numbers on every platform. A zero seed would stay zero.
    class Random(seed: Int) {
        private var x = if (seed == 0) 1 else seed
        fun next(n: Int): Int {
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            return (x.toUInt() % n.toUInt()).toInt()
        }
    }

    private fun <T> shuffle(list: List<T>, random: Random) = shuffle(list, random::next)

    private fun <T> shuffle(list: List<T>, next: (Int) -> Int): List<T> {
        val out = list.toMutableList()
        for (i in out.lastIndex downTo 1) {
            val j = next(i + 1)
            out[i] = out[j].also { out[j] = out[i] }
        }
        return out
    }

    private fun characters(text: String) = text.codePoints().toArray().map { String(Character.toChars(it)) }
    private fun length(text: String) = text.codePointCount(0, text.length)
    private fun nfc(text: String) = Normalizer.normalize(text, Normalizer.Form.NFC)
    private fun plain(text: String) = nfc(Accents.copied(text))

    private val SENTENCE_START = Regex("(?:^|[.!?…])[^\\p{L}\\p{N}]*\\z")

    // A word that starts a sentence is shown as the other options are, in small letters.
    private fun opening(before: String, text: String) =
        if (SENTENCE_START.containsMatchIn(before)) text.take(1).lowercase() + text.drop(1) else text

    // Three of the six candidates nearest, or all of fewer.
    private fun <T> three(candidates: List<T>, random: Random): List<T> {
        val near = candidates.take(6).toMutableList()
        val out = ArrayList<T>()
        while (out.size < 3 && near.isNotEmpty()) out += near.removeAt(random.next(near.size))
        return out
    }

    private fun choice(row: SchoolList.ColumnRow, prompt: String, answer: String, wrong: List<String>, random: Random): Choice {
        val options = shuffle(listOf(answer) + wrong, random)
        return Choice(row.key, prompt, options, options.indexOf(answer))
    }

    private fun levenshtein(a: String, b: String): Int {
        val x = a.codePoints().toArray()
        val y = b.codePoints().toArray()
        var prev = IntArray(y.size + 1) { it }
        for (i in 1..x.size) {
            val cur = IntArray(y.size + 1)
            cur[0] = i
            for (j in 1..y.size) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[y.size]
    }

    // What a sense says, for telling two senses apart: its parts between commas without the remarks
    // in brackets, so that "что" and "что (союз)" are one sense, and "около, примерно" shares one
    // with "около". lang is the language of the sense: a Serbian one may be in either script.
    fun senseParts(text: String, lang: String): List<String> {
        val parts = text.replace(REMARK, " ").split(',', ';', '/').map { SearchCore.fold(it, lang) }.filter { it.isNotEmpty() }
        return parts.ifEmpty { listOf(SearchCore.fold(text, lang)).filter { it.isNotEmpty() } }
    }
    private val REMARK = Regex("\\([^()]*\\)")

    // An entry of a list looked through by length, at its place in it.
    interface Sized {
        val at: Int
        val length: Int
    }

    class Sense(override val at: Int, override val length: Int, val text: String, val parts: List<String>) : Sized

    // A headword with the senses of all its cards; forms: the marked words of their examples.
    class Headword(val key: String, override val at: Int, val word: String, override val length: Int) : Sized {
        val parts = LinkedHashSet<String>()
        val forms = ArrayList<String>()
    }

    private class ByLength<T : Sized>(entries: Collection<T>) {
        val buckets = entries.groupBy { it.length }
        val longest = entries.maxOfOrNull { it.length } ?: 0

        // Up to limit entries that fit, no further than reach from the length: the same length
        // first, then one shorter, one longer and so on; those of one length from the place at
        // round to it again, so that a large list does not offer its first words every time.
        fun nearby(length: Int, reach: Int, at: Int, limit: Int, fits: (T) -> Boolean): List<T> {
            val out = ArrayList<T>()
            for (d in 0..minOf(reach, maxOf(length, longest))) for (size in if (d == 0) listOf(length) else listOf(length - d, length + d)) {
                val bucket = buckets[size] ?: continue
                val start = maxOf(0, bucket.indexOfFirst { it.at > at })
                for (i in bucket.indices) {
                    if (out.size == limit) return out
                    val e = bucket[(start + i) % bucket.size]
                    if (fits(e)) out += e
                }
            }
            return out
        }
    }

    // The headwords of a dictionary, for real words a misspelling must not be and for answers a
    // short list lacks. Made once for all the lists of a pair, lang the language learned and
    // translation that of the senses.
    class Pool(words: List<Pair<String, List<String>>>, lang: String, val translation: String) {
        val byKey = LinkedHashMap<String, Headword>()
        private val sizes: ByLength<Headword>

        init {
            for ((word, meanings) in words) {
                val key = SearchCore.fold(word, lang)
                if (key.isEmpty()) continue
                val e = byKey.getOrPut(key) { Headword(key, byKey.size, word, length(word)) }
                for (m in meanings) e.parts += senseParts(m, translation)
            }
            sizes = ByLength(byKey.values)
        }

        fun nearby(length: Int, reach: Int, at: Int, limit: Int, fits: (Headword) -> Boolean) = sizes.nearby(length, reach, at, limit, fits)
    }

    // A row of a deck: the marked word of its example, if it has exactly one, and its headword.
    class Asked(val row: SchoolList.ColumnRow, val form: String?, val of: Headword)

    // A private deck as the exercises read it; lang is the language learned. Rows of one headword
    // make one word, with the senses of all of them.
    class Deck(rows: List<SchoolList.ColumnRow>, val lang: String, val pool: Pool) {
        val words = LinkedHashMap<String, Headword>()
        val rows: List<Asked>
        // A word without a sense cannot be told from the right one.
        private val told: List<Headword>
        private val bySense = HashMap<String, MutableList<Headword>>()
        private val senses: ByLength<Sense>
        private val sizes: ByLength<Headword>
        private val asked = HashMap<String, List<Asked>>()

        init {
            val distinct = LinkedHashMap<String, Sense>()
            this.rows = rows.map { row ->
                val key = SearchCore.fold(row.word, lang)
                val of = words.getOrPut(key) { Headword(key, words.size, row.word, length(key)) }
                val form = gap(row.example)
                if (form != null) of.forms += form
                for (m in row.meanings) {
                    val parts = senseParts(m, pool.translation)
                    of.parts += parts
                    if (parts.isNotEmpty()) distinct.getOrPut(parts.joinToString(",")) { Sense(of.at, length(m), m, parts) }
                }
                Asked(row, form, of)
            }
            told = words.values.filter { it.parts.isNotEmpty() }
            for (w in told) for (p in w.parts) bySense.getOrPut(p) { ArrayList() } += w
            senses = ByLength(distinct.values)
            sizes = ByLength(told)
        }

        private fun sharing(word: Headword) = word.parts.map { bySense.getValue(it) }

        // The words that would be right answers too: those sharing a sense with this one, itself
        // included.
        private fun related(word: Headword) = sharing(word).flatMapTo(hashSetOf(word)) { it }

        private fun shares(a: Headword?, b: Headword) = a != null && a.parts.any { it in b.parts }

        // Words found to share no sense with some row.
        private val strangers = LinkedHashSet<Headword>()

        // Whether the deck has so many words that are not. The words found so for other rows are
        // tried first: the ones that suit one row mostly suit the next, whatever senses most of
        // the deck shares.
        private fun unrelated(word: Headword, count: Int): Boolean {
            var found = 0
            for (w in strangers) if (!shares(w, word) && ++found >= count) return true
            if (sharing(word).any { it.size == told.size }) return false
            for (w in told) {
                if (w in strangers || shares(w, word)) continue
                strangers += w
                if (++found >= count) return true
            }
            return false
        }

        // The rows an exercise can ask, found once.
        @Synchronized
        fun asked(type: String): List<Asked> = asked.getOrPut(type) {
            rows.filter { a ->
                val translated = a.row.meanings.isNotEmpty()
                when (type) {
                    "meaning", "word" -> translated && a.of.parts.isNotEmpty() && unrelated(a.of, 1)
                    "spelling" -> translated && mistakes(a.row.word).size >= 3
                    "snake" -> translated && letters(a.row.word, lang)?.let(::walkable) == true
                    // Of four other words one may be spelt as the answer.
                    else -> a.form != null && (translated || a.row.exampleTr.isNotEmpty()) && (unrelated(a.of, 4) || fillers(a, a.form).size >= 3)
                }
            }
        }

        // The question of a row that asked gives; high: how many rows of a snake there is room for.
        fun question(type: String, a: Asked, random: Random, high: Int): Question = when (type) {
            "meaning" -> meaning(a, random)
            "word" -> word(a, random)
            // 3. The translation and four spellings of the word, one right.
            "spelling" -> choice(a.row, a.row.meanings.joinToString("; "), a.row.word, three(mistakes(a.row.word), random), random)
            "snake" -> snake(a.row, lang, random, high)
            else -> blank(a, checkNotNull(a.form), random)
        }

        // 1. The word and four translations: the right one is any sense of the word, the later
        // ones too; the wrong ones are senses of the other words, near it in length, none a sense
        // of this word.
        private fun meaning(a: Asked, random: Random): Choice {
            val answer = a.row.meanings[random.next(a.row.meanings.size)]
            val wrong = senses.nearby(length(answer), Int.MAX_VALUE, a.of.at, 6) { s -> s.parts.none { it in a.of.parts } }
            return choice(a.row, a.row.word, answer, three(wrong.map { it.text }, random), random)
        }

        // 2. The translation and four words of the list, those that sound nearest first.
        private fun word(a: Asked, random: Random): Choice {
            val right = related(a.of)
            val wrong = sizes.nearby(a.of.length, Int.MAX_VALUE, a.of.at, COMPARED) { it !in right }.sortedBy { levenshtein(it.key, a.of.key) }
            return choice(a.row, a.row.meanings.joinToString("; "), a.row.word, three(wrong.map { it.word }, random), random)
        }

        // The first six misspellings that are mistakes: one that is a real word of the list or the
        // dictionary, or the same word in the other script, is none.
        private fun mistakes(text: String): List<String> {
            if (text.any(Char::isWhitespace) || length(text) !in 3..20) return emptyList()
            val seen = hashSetOf("")
            return misspellings(text, lang).filter {
                val key = SearchCore.fold(it, lang)
                key !in words && key !in pool.byKey && seen.add(key)
            }.take(6).toList()
        }

        // The wrong words for a gap: the marked forms of the other words' examples, then the other
        // words, then dictionary headwords of about its length. A word sharing a sense with the
        // right one could fill the gap too, so it is left out.
        private fun fillers(a: Asked, form: String): List<String> {
            val of = a.of
            val seen = hashSetOf("", of.key, SearchCore.fold(form, lang))
            val out = ArrayList<String>()
            // A sense that all the words share leaves none of them.
            if (sharing(of).none { it.size == told.size }) {
                val right = related(of)
                val start = maxOf(0, told.indexOfFirst { it.at > of.at })
                val others = told.indices.asSequence().map { told[(start + it) % told.size] }.filter { it !in right }
                for (texts in listOf<(Headword) -> List<String>>({ it.forms }, { listOf(plain(it.word)) })) for (w in others) {
                    if (out.size >= 6) break
                    texts(w).filterTo(out) { seen.add(SearchCore.fold(it, lang)) }
                }
            }
            if (out.size < 3) pool.nearby(length(form), 1, of.at, 3 - out.size) { it.key !in seen && !shares(it, of) && !shares(words[it.key], of) }
                .mapTo(out) { it.word }
            return out
        }

        // 5. An example with its marked word left out, its translation, and four words to put in.
        // Without the translation several words of one topic would fit; an example that has none
        // shows the senses.
        private fun blank(a: Asked, form: String, random: Random): Choice {
            val prompt = plain(markedParts(a.row.example).joinToString("") { (text, mark) -> if (mark) "…" else text })
            return choice(a.row, prompt, form, three(fillers(a, form), random), random)
                .copy(sentence = plain(plainExample(a.row.example)), translation = a.row.exampleTr.ifEmpty { a.row.meanings.joinToString("; ") })
        }
    }

    // How many words near in length are compared by sound.
    private const val COMPARED = 200

    // Slips a learner makes, as what is written and what is written instead, tried at every place.
    private val SLIPS = mapOf(
        "sr" to listOf("č" to "ć", "ć" to "č", "ч" to "ћ", "ћ" to "ч", "dž" to "đ", "đ" to "dž", "џ" to "ђ", "ђ" to "џ", "lj" to "l", "љ" to "л",
            "nj" to "n", "њ" to "н", "š" to "s", "ш" to "с", "ž" to "z", "ж" to "з", "h" to "", "х" to ""),
        "ru" to listOf("е" to "и", "и" to "е", "о" to "а", "а" to "о", "ь" to "", "ъ" to "ь", "щ" to "ш", "ш" to "щ", "нн" to "н", "сс" to "с", "тс" to "ц"),
    )

    // The misspellings of a word: the slips of its language, then two letters swapped, one dropped
    // or one doubled, never at the first letter.
    fun misspellings(text: String, lang: String): Sequence<String> = sequence {
        for ((from, to) in SLIPS[lang.substringBefore('-')].orEmpty()) {
            var at = text.indexOf(from, 1)
            while (at >= 0) {
                yield(text.replaceRange(at, at + from.length, to))
                at = text.indexOf(from, at + 1)
            }
        }
        val c = characters(text)
        fun put(from: Int, to: Int, vararg by: String) = (c.subList(0, from) + by + c.subList(to, c.size)).joinToString("")
        for (i in 1 until c.lastIndex) if (c[i] != c[i + 1]) yield(put(i, i + 2, c[i + 1], c[i]))
        for (i in 1..c.lastIndex) yield(put(i, i + 1))
        for (i in 1..c.lastIndex) yield(put(i, i, c[i]))
    }

    private val ALPHABETS = mapOf(
        "srCyrl" to characters("абвгдђежзијклљмнњопрстћуфхцчџш"),
        "srLatn" to "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž".split(' '),
        "ru" to characters("абвгдежзийклмнопрстуфхцчшщъыьэюя"),
    )
    private fun twins(vararg pairs: String) = pairs.flatMap { it.split(' ').let { (a, b) -> listOf(a to b, b to a) } }.toMap()
    private val LOOKALIKES = mapOf(
        "sr" to twins("č ć", "ч ћ", "đ dž", "ђ џ", "lj l", "nj n", "љ л", "њ н", "š s", "ш с", "ž z", "ж з", "e a", "е а"),
        "ru" to twins("е и", "о а", "ш щ", "ь ъ", "з с"),
    )
    private val LETTERS = Regex("\\p{L}+")
    private val END = Regex("[.!?…]+\\z")
    private val SPACES = Regex("[\\s\\p{Z}]+")
    private val CYRILLIC = Regex("[\\u0400-\\u04ff]")

    // The letters of a word or a phrase as the cells of a grid hold them, or null for one with other
    // signs: Serbian dž, lj and nj in Latin letters take one cell, as џ, љ and њ do, and so do a
    // space and a hyphen. The sign at the end of a phrase is left out.
    fun letters(text: String, lang: String): List<String>? {
        val s = nfc(text).lowercase().trim().replace(END, "").replace(SPACES, " ")
        if (!s.split(' ', '-').all { LETTERS.matches(it) }) return null
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val two = s.substring(i, minOf(i + 2, s.length))
            out += if (lang.startsWith("sr") && two in setOf("dž", "lj", "nj")) two else s.substring(i, i + 1)
            i += out.last().length
        }
        return out
    }

    // The fields a word is drawn in: columns, rows and the most cells of a word. The others are there
    // to be mistaken for them, fewer in a large field. Without height for five rows the fields lie.
    private val STANDING = listOf(Triple(3, 3, 5), Triple(3, 5, 9), Triple(4, 5, 14), Triple(5, 5, 18))
    private val LYING = listOf(Triple(3, 3, 5), Triple(5, 3, 9), Triple(5, 4, 14))
    private const val HIGH = 5
    private fun fieldsOf(rows: Int) = (if (rows < HIGH) LYING else STANDING).filter { it.second <= rows }

    // The longest word a screen with room for so many rows takes letter by letter.
    fun longestWord(rows: Int) = fieldsOf(rows).last().third

    // The columns and rows of the smallest field for a word of n cells, null for one too long.
    fun fieldFor(n: Int, rows: Int): Pair<Int, Int>? = fieldsOf(rows).find { n <= it.third }?.let { it.first to it.second }

    private fun walkable(units: List<String>) = units.count { !LetterTiles.isGap(it) } >= 3 && units.size <= longestWord(HIGH)

    private val STEPS = listOf(-1 to 0, 0 to 1, 1 to 0, 0 to -1)

    // A way of n cells through a grid, across or down, each cell once. next(m) gives a number
    // below m.
    internal fun trail(n: Int, cols: Int, rows: Int, next: (Int) -> Int): List<Int> {
        var tries = 0
        fun on(trail: List<Int>): List<Int>? {
            if (trail.size == n) return trail
            if (++tries > 2000) return null
            val r = trail.last() / cols
            val c = trail.last() % cols
            val around = STEPS.map { (dr, dc) -> r + dr to c + dc }.filter { (y, x) -> y in 0 until rows && x in 0 until cols }
                .map { (y, x) -> y * cols + x }.filter { it !in trail }
            return shuffle(around, next).firstNotNullOfOrNull { on(trail + it) }
        }
        // A boustrophedon from the corner always fits.
        return on(listOf(next(cols * rows))) ?: List(n) { i ->
            val r = i / cols
            r * cols + if (r % 2 != 0) cols - 1 - i % cols else i % cols
        }
    }

    internal fun neighbours(a: Int, b: Int, cols: Int) = abs(a / cols - b / cols) + abs(a % cols - b % cols) == 1

    // 4. The translation and a field of letters: the word runs from the marked cell through
    // neighbouring cells across or down, each cell once. The other cells take letters easy to
    // mistake for the word's own, never a space. A word too long for the height of the screen takes
    // the field of a higher one, which scrolls.
    private fun snake(row: SchoolList.ColumnRow, lang: String, random: Random, high: Int): Snake {
        val units = checkNotNull(letters(row.word, lang))
        val (cols, rows) = fieldFor(units.size, high) ?: checkNotNull(fieldFor(units.size, HIGH))
        val path = trail(units.size, cols, rows, random::next)
        val base = lang.substringBefore('-')
        val script = if (base != "sr") base else if (CYRILLIC.containsMatchIn(row.word)) "srCyrl" else "srLatn"
        val alphabet = ALPHABETS[script] ?: units.distinct().filterNot(LetterTiles::isGap)
        val laid = path.withIndex().associate { (i, cell) -> cell to units[i] }
        val cells = List(cols * rows) { cell ->
            laid[cell] ?: run {
                val twin = if (random.next(2) == 0) LOOKALIKES[base]?.get(units[random.next(units.size)]) else null
                twin ?: alphabet[random.next(alphabet.size)]
            }
        }
        return Snake(row.key, row.meanings.joinToString("; "), cols, rows, cells, path[0], path, units)
    }

    // The marked word of an example that has exactly one, else null.
    private fun gap(example: String): String? {
        val parts = markedParts(example)
        val mark = parts.singleOrNull { it.second } ?: return null
        return opening(parts.takeWhile { !it.second }.joinToString("") { it.first }, plain(mark.first)).ifEmpty { null }
    }

    // One pass over an exercise in an order of the seed. only, if given, holds the keys of the rows
    // to ask. A question is made when it is first asked for, with those before it: the numbers of
    // the seed go through them in turn. high: how many rows of a snake there is room for.
    class Pass(private val deck: Deck, private val type: String, seed: Int, only: Collection<String>? = null, private val high: Int = HIGH) {
        private val random = Random(seed)
        private val rows = only?.toSet().let { keys -> shuffle(deck.asked(type).filter { keys == null || it.row.key in keys }, random) }
        private val made = ArrayList<Question>()
        val total = rows.size

        operator fun get(i: Int): Question {
            while (made.size <= i) made += deck.question(type, rows[made.size], random, high)
            return made[i]
        }
    }
}
