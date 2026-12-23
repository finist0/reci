package org.kostja.reci.data

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

// The five exercises over a word list, made from a seed so that the three ports give the same
// questions: the same as web/v216/school-exercises.js and ReciCore/SchoolExercises.swift;
// tests/school-exercises.json holds the questions all three must make.
internal object SchoolExercises {
    val TYPES = listOf("meaning", "word", "spelling", "snake", "blank")

    sealed interface Question {
        val key: String
        val prompt: String
    }

    // answer: the index of the right option. sentence and translation: the example of a missing
    // word in full.
    data class Choice(override val key: String, override val prompt: String, val options: List<String>, val answer: Int,
                      val sentence: String = "", val translation: String = "") : Question

    // A square of cells; path: the word as it was laid, from the marked cell start.
    data class Snake(override val key: String, override val prompt: String, val size: Int, val cells: List<String>,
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

    private fun <T> shuffle(list: List<T>, random: Random): List<T> {
        val out = list.toMutableList()
        for (i in out.lastIndex downTo 1) {
            val j = random.next(i + 1)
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

    // Three of the first six candidates, fewer when there are fewer.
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

    // 1. The word and four translations: the right one is any sense of the word, the later ones
    // too; the wrong ones are senses of the other words, near it in length, none a sense of this
    // word.
    private fun meaning(row: SchoolList.ColumnRow, rows: List<SchoolList.ColumnRow>, random: Random): Choice? {
        if (row.meanings.isEmpty()) return null
        val answer = row.meanings[random.next(row.meanings.size)]
        val seen = row.meanings.mapTo(HashSet()) { it.lowercase() }
        val candidates = rows.filter { it !== row }.flatMap { it.meanings }.filter { seen.add(it.lowercase()) }
        if (candidates.isEmpty()) return null
        return choice(row, row.word, answer, three(candidates.sortedBy { abs(length(it) - length(answer)) }, random), random)
    }

    // 2. The translation and four words of the list, those that sound nearest first; a word
    // sharing a sense with this one would be right too, so it is left out.
    private fun word(row: SchoolList.ColumnRow, rows: List<SchoolList.ColumnRow>, lang: String, random: Random): Choice? {
        val own = row.meanings.mapTo(HashSet()) { it.lowercase() }
        val key = SearchCore.fold(row.word, lang)
        val seen = hashSetOf(key)
        val candidates = rows.map { it to SearchCore.fold(it.word, lang) }
            .filter { (r, k) -> k !in seen && r.meanings.none { it.lowercase() in own } && seen.add(k) }
        if (candidates.isEmpty() || row.meanings.isEmpty()) return null
        return choice(row, row.meanings.joinToString("; "), row.word,
            three(candidates.sortedBy { levenshtein(it.second, key) }, random).map { it.first.word }, random)
    }

    // Slips a learner makes, as what is written and what is written instead, tried at every place.
    private val SLIPS = mapOf(
        "sr" to listOf("č" to "ć", "ć" to "č", "ч" to "ћ", "ћ" to "ч", "dž" to "đ", "đ" to "dž", "џ" to "ђ", "ђ" to "џ", "lj" to "l", "љ" to "л",
            "nj" to "n", "њ" to "н", "š" to "s", "ш" to "с", "ž" to "z", "ж" to "з", "h" to "", "х" to ""),
        "ru" to listOf("е" to "и", "и" to "е", "о" to "а", "а" to "о", "ь" to "", "ъ" to "ь", "щ" to "ш", "ш" to "щ", "нн" to "н", "сс" to "с", "тс" to "ц"),
    )

    // The misspellings of a word: the slips of its language, then two letters swapped, one dropped
    // or one doubled, never at the first letter.
    fun misspellings(text: String, lang: String): List<String> {
        val out = ArrayList<String>()
        for ((from, to) in SLIPS[lang.substringBefore('-')].orEmpty()) {
            var at = text.indexOf(from, 1)
            while (at >= 0) {
                out += text.replaceRange(at, at + from.length, to)
                at = text.indexOf(from, at + 1)
            }
        }
        val c = characters(text)
        fun put(from: Int, to: Int, vararg by: String) = (c.subList(0, from) + by + c.subList(to, c.size)).joinToString("")
        for (i in 1 until c.lastIndex) if (c[i] != c[i + 1]) out += put(i, i + 2, c[i + 1], c[i])
        for (i in 1..c.lastIndex) out += put(i, i + 1)
        for (i in 1..c.lastIndex) out += put(i, i, c[i])
        return out
    }

    // 3. The translation and four spellings of the word, one right. A misspelling that is a real
    // word of the list or the dictionary, or the same word in the other script, is no mistake.
    private fun spelling(row: SchoolList.ColumnRow, lang: String, random: Random, known: Set<String>): Choice? {
        if (row.meanings.isEmpty() || row.word.any(Char::isWhitespace) || length(row.word) !in 3..20) return null
        val seen = hashSetOf("", SearchCore.fold(row.word, lang))
        val candidates = misspellings(row.word, lang).filter {
            val key = SearchCore.fold(it, lang)
            key !in known && seen.add(key)
        }
        if (candidates.size < 3) return null
        return choice(row, row.meanings.joinToString("; "), row.word, three(candidates, random), random)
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
    private val CYRILLIC = Regex("[\\u0400-\\u04ff]")

    // The letters of a word as the cells of a grid hold them, or null for a word with other signs:
    // Serbian dž, lj and nj in Latin letters take one cell, as џ, љ and њ do.
    fun letters(text: String, lang: String): List<String>? {
        val s = nfc(text).lowercase()
        if (!LETTERS.matches(s)) return null
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val two = s.substring(i, minOf(i + 2, s.length))
            out += if (lang.startsWith("sr") && two in setOf("dž", "lj", "nj")) two else s.substring(i, i + 1)
            i += out.last().length
        }
        return out
    }

    private val STEPS = listOf(-1 to 0, 0 to 1, 1 to 0, 0 to -1)

    // A walk of n cells over a square, each cell once, the next one across or down.
    private fun walk(n: Int, size: Int, random: Random): List<Int> {
        var tries = 0
        fun on(trail: List<Int>): List<Int>? {
            if (trail.size == n) return trail
            if (++tries > 2000) return null
            val r = trail.last() / size
            val c = trail.last() % size
            val around = STEPS.map { (dr, dc) -> r + dr to c + dc }.filter { (y, x) -> y in 0 until size && x in 0 until size }
                .map { (y, x) -> y * size + x }.filter { it !in trail }
            return shuffle(around, random).firstNotNullOfOrNull { on(trail + it) }
        }
        // A boustrophedon from the corner always fits.
        return on(listOf(random.next(size * size))) ?: List(n) { i ->
            val r = i / size
            r * size + if (r % 2 != 0) size - 1 - i % size else i % size
        }
    }

    // 4. The translation and a square of letters: the word runs from the marked cell through
    // neighbouring cells across or down, each cell once. The other cells take letters easy to
    // mistake for the word's own.
    private fun snake(row: SchoolList.ColumnRow, lang: String, random: Random): Snake? {
        val units = letters(row.word, lang)
        if (row.meanings.isEmpty() || units == null || units.size !in 3..18) return null
        val size = ceil(sqrt(2.0 * units.size)).toInt().coerceIn(3, 6)
        val path = walk(units.size, size, random)
        val base = lang.substringBefore('-')
        val script = if (base != "sr") base else if (CYRILLIC.containsMatchIn(row.word)) "srCyrl" else "srLatn"
        val alphabet = ALPHABETS[script] ?: units.distinct()
        val laid = path.withIndex().associate { (i, cell) -> cell to units[i] }
        val cells = List(size * size) { cell ->
            laid[cell] ?: run {
                val twin = if (random.next(2) == 0) LOOKALIKES[base]?.get(units[random.next(units.size)]) else null
                twin ?: alphabet[random.next(alphabet.size)]
            }
        }
        return Snake(row.key, row.meanings.joinToString("; "), size, cells, path[0], path, units)
    }

    // Whether a tap on cell continues the word after the cells already chosen: the next letter, a
    // neighbour of the last cell (the marked cell first), not taken before. Any such path is right.
    fun snakeStep(q: Snake, chosen: List<Int>, cell: Int): Boolean {
        val k = chosen.size
        if (k >= q.letters.size || cell in chosen || q.cells[cell] != q.letters[k]) return false
        val last = chosen.lastOrNull() ?: return cell == q.start
        return abs(last / q.size - cell / q.size) + abs(last % q.size - cell % q.size) == 1
    }

    // The marked word of an example that has exactly one, else null.
    private fun gap(example: String): String? {
        val parts = markedParts(example)
        val mark = parts.singleOrNull { it.second } ?: return null
        return opening(parts.takeWhile { !it.second }.joinToString("") { it.first }, plain(mark.first)).ifEmpty { null }
    }

    // 5. An example with its marked word left out, and four words to put in: the marked forms of
    // the other words' examples, then the other words, then dictionary headwords of about its
    // length.
    private fun blank(row: SchoolList.ColumnRow, rows: List<SchoolList.ColumnRow>, lang: String, random: Random, pool: List<Pair<String, String>>): Choice? {
        val answer = gap(row.example) ?: return null
        val seen = hashSetOf("", SearchCore.fold(answer, lang))
        val others = rows.filter { it !== row }
        val candidates = (others.mapNotNull { gap(it.example) } + others.map { it.word })
            .filterTo(ArrayList()) { seen.add(SearchCore.fold(it, lang)) }
        for ((w, key) in pool) {
            if (candidates.size >= 3) break
            if (abs(length(w) - length(answer)) <= 1 && seen.add(key)) candidates += w
        }
        if (candidates.size < 3) return null
        val prompt = plain(markedParts(row.example).joinToString("") { (text, mark) -> if (mark) "…" else text })
        return choice(row, prompt, answer, three(candidates, random), random)
            .copy(sentence = plain(plainExample(row.example)), translation = row.exampleTr)
    }

    // The headwords of a dictionary with their search keys, made once for all the exercises.
    fun poolOf(words: List<String>, lang: String) = words.map { it to SearchCore.fold(it, lang) }

    // The questions of one exercise over the rows in an order of the seed, and the number of rows
    // it skipped. lang is the language learned; pool, from poolOf, gives the real words a
    // misspelling must not be and the answers a short list lacks.
    fun questions(type: String, rows: List<SchoolList.ColumnRow>, lang: String, seed: Int, pool: List<Pair<String, String>>): Pair<List<Question>, Int> {
        val random = Random(seed)
        val known = pool.mapTo(HashSet()) { it.second }
        rows.mapTo(known) { SearchCore.fold(it.word, lang) }
        val items = shuffle(rows, random).mapNotNull { row ->
            when (type) {
                "meaning" -> meaning(row, rows, random)
                "word" -> word(row, rows, lang, random)
                "spelling" -> spelling(row, lang, random, known)
                "snake" -> snake(row, lang, random)
                else -> blank(row, rows, lang, random, pool)
            }
        }
        return items to rows.size - items.size
    }
}
