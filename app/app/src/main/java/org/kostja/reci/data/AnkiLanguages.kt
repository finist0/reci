package org.kostja.reci.data

import java.text.Normalizer
import java.util.Locale

internal class AnkiLanguages(profiles: Map<String, String>) {
    data class Guess(val tag: String? = null, val confidence: String = "unknown")
    // Close languages of one script that a short list mixes up: a few Serbian verbs read as
    // Ukrainian more often than as Serbian. Each has the letters of the others that it lacks: a
    // sample with them is not in that language. Serbian is written in both scripts.
    private val confusable = mapOf(
        "cy" to mapOf("ru" to "ъіїєґђјљњћџ", "uk" to "ыэёъђјљњћџ", "bg" to "ыэёіїєґђјљњћџ", "sr" to "ыэёъьйщюяіїєґ"),
        "la" to mapOf("sr" to "ąęłńśźżwy", "hr" to "ąęłńśźżwy", "bs" to "ąęłńśźżwy", "pl" to "čđšžv"),
    )
    // Russian writes a hard sign only before these vowels, Bulgarian mostly elsewhere.
    private val russianHardSign = Regex("ъ(?=[еёюя])")
    private fun foreign(word: String, tag: String, missing: String) =
        (if (tag == "ru") word.replace(russianHardSign, "") else word).filter { it in missing }
    private fun named(tag: String, labels: List<String>) = tag in labels || aliases[tag]?.split(" ")?.any { it in labels } == true
    private val word = Regex("""\p{L}[\p{L}\p{M}]*""")
    private val url = Regex("""https?://[^\s\p{Z}\u0085]+""", RegexOption.IGNORE_CASE)
    private val cyrillicStress = Regex("""([\u0400-\u052f])[\u0300\u0301]+""")
    private fun tokens(text: String): List<String> {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            .replace('ς', 'σ').replace('ѐ', 'е').replace('ѝ', 'и').replace(cyrillicStress, "$1")
        return word.findAll(normalized).map { it.value }.toList()
    }

    private fun grams(tokens: List<String>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (token in tokens) {
            val chars = ("^" + token + "$").codePoints().toArray()
            for (i in 2 until chars.size) {
                val g = String(chars, i - 2, 3)
                counts[g] = (counts[g] ?: 0) + 1
            }
        }
        return counts
    }

    private data class Profile(val words: Set<String>, val grams: Map<String, Int>)
    private val indexed = profiles.mapValues { (_, text) ->
        val words = tokens(text)
        val counts = grams(words)
        Profile(words.toSet(), counts)
    }

    private fun script(cp: Int): String? = when (cp) {
        in 0xac00..0xd7a3, in 0x1100..0x11ff -> "ko"
        in 0x3041..0x30ff -> "ja"
        in 0x3400..0x9fff -> "zh"
        in 0x370..0x3ff, in 0x1f00..0x1fff -> "el"
        in 0x5d0..0x5ea -> "he"
        in 0x600..0x6ff -> "ar"
        in 0x900..0x97f -> "hi"
        in 0xe01..0xe5b -> "th"
        in 0x10d0..0x10ff -> "ka"
        in 0x531..0x587 -> "hy"
        in 0x400..0x4ff -> "cy"
        in 0x61..0x7a, in 0xc0..0x24f -> "la"
        else -> null
    }
    private val distinctive = listOf("ur" to "ٹڈڑںے", "fa" to "پچژگ", "sr" to "ђћ", "uk" to "їєґ", "ru" to "ыэё")
    private val endings = mapOf("und-sl" to listOf("ški", "ška", "ško"),
        "und-nl" to listOf("en", "lijk", "heid", "tje", "baar"),
        "und-sv" to listOf("ning", "het", "ande", "igt"), "fr" to listOf("er", "oir", "eux", "euse", "ement", "ique"),
        "it" to listOf("are", "ere", "ire", "zione", "zioni", "ando", "endo"),
        "es" to listOf("ar", "er", "ir", "ción", "iendo", "ado"),
        "pt" to listOf("ar", "er", "ir", "ção", "ções", "ando", "ado"),
        "de" to listOf("ung", "ungen", "chen", "lich", "keit", "heit", "ieren"),
        "en" to listOf("ing", "ness", "less", "ful", "ly", "tion"),
        "pl" to listOf("ać", "ić", "ość", "owy"),
        "tr" to listOf("mak", "mek", "lar", "ler", "lık", "lik"))
    private val latin = listOf("de" to "ßäöü", "es" to "ñ¿¡", "pt" to "ãõ", "fr" to "œèêë", "it" to "ìò", "pl" to "łśźżęą", "tr" to "ğşı", "bs hr sr" to "đčć")
    // Cyrillic stems would give Serbian a bonus unavailable to its neighbours.
    private val stems = buildMap<String, MutableSet<String>> {
        for (tag in listOf("bs", "hr", "sr")) for (word in indexed[tag]?.words.orEmpty()) {
            if (word.length >= 4 && word.all { script(it.code) == "la" }) getOrPut(word.take(4)) { mutableSetOf() }.add(tag)
        }
    }
    private val weights = buildMap<String, Int> {
        for (p in indexed.values) for (g in p.grams.keys) put(g, (get(g) ?: 0) + 1)
    }.mapValues { 100 / it.value }

    private fun scriptOf(text: String): String {
        val histogram = HashMap<String, Int>()
        var total = 0
        text.codePoints().forEach { cp ->
            if (Character.isLetter(cp)) {
                total++
                script(cp)?.let { histogram[it] = (histogram[it] ?: 0) + 1 }
            }
        }
        val kana = histogram["ja"] ?: 0
        if (kana > 0 && (kana + (histogram["zh"] ?: 0)) * 4 >= total * 3) return "ja"
        val cy = histogram["cy"] ?: 0
        val la = histogram["la"] ?: 0
        if (cy > 0 && la > 0 && (cy + la) * 4 >= total * 3 && cy * 4 < total * 3 && la * 4 < total * 3 && text.any { it in "ђћ" }) return "sr"
        return histogram.entries.firstOrNull { it.value * 4 >= total * 3 }?.key.orEmpty()
    }

    data class Languages(val learned: Guess, val translation: Guess)

    // Evenly spaced cards of a pass whose length is known only at its end: every
    // stride-th card, and the stride doubles whenever the sample fills up.
    class Sample {
        private var seen = 0
        private var stride = 1
        val words = ArrayList<String>()
        val meanings = ArrayList<String>()
        private var title: String? = null
        private var shared = true
        val sharedTitle get() = title?.takeIf { shared && it.isNotEmpty() }.orEmpty()

        fun add(card: AnkiCard) {
            val first = title ?: card.sections.firstOrNull()?.name.orEmpty().substringBefore("::").also { title = it }
            shared = shared && card.sections.all { it.name == first || it.name.startsWith("$first::") }
            if (seen++ % stride != 0) return
            words += card.word
            // The notes of a dictionary entry are in the learned language.
            meanings += importedSenses(card.meaning).joinToString("\n") { AnkiMarkup.plain(it.text) }
            if (words.size < 400) return
            for (list in listOf(words, meanings)) {
                val kept = list.filterIndexed { i, _ -> i % 2 == 0 }
                list.clear()
                list.addAll(kept)
            }
            stride *= 2
        }
    }

    // The field names, speech hints and lang attributes of the word and meaning
    // fields, from the first notes of each note type.
    class Hints(private val source: AnkiSource, private val mappings: Map<String, AnkiMapping?>) {
        private val tags = LinkedHashMap<String, Pair<LinkedHashSet<String>, LinkedHashSet<String>>>()
        private val seen = HashMap<String, Int>()
        private val htmlLanguage = Regex("""<[a-z][^<>]*?\s(?:xml:)?lang\s*=\s*["']?([a-z]{2,8})\b""", RegexOption.IGNORE_CASE)

        fun add(note: AnkiNote) {
            val mapping = mappings[note.notetypeId] ?: return
            val type = note.notetypeId
            val (word, meaning) = tags.getOrPut(type) { start(type, mapping.word) to start(type, mapping.meaning) }
            val n = seen[type] ?: 0
            if (!source.html || n >= 200) return
            seen[type] = n + 1
            htmlLanguage.find(note.fields.getOrNull(mapping.word).orEmpty())?.let { word.add(it.groupValues[1]) }
            htmlLanguage.find(note.fields.getOrNull(mapping.meaning).orEmpty())?.let { meaning.add(it.groupValues[1]) }
        }

        private fun start(type: String, index: Int): LinkedHashSet<String> {
            val field = source.types[type]?.fields?.getOrNull(index).orEmpty()
            return linkedSetOf(field, source.hints[type]?.get(field).orEmpty())
        }

        val learned get() = tags.values.map { it.first.joinToString(" ") }.distinct().joinToString(" ")
        val translation get() = tags.values.map { it.second.joinToString(" ") }.distinct().joinToString(" ")
    }

    // course is the pair learned now, [learned, translation]: within a confusable group a
    // "possible" guess gives way to its language of the same role, else to the other one, but
    // never to the language of the other column or one the letters rule out. A guess that a
    // field or the deck names stays: many right guesses are only "possible".
    fun pair(sample: Sample, learnedHint: String = "", translationHint: String = "", course: List<String> = emptyList()): Languages {
        val word = guess(sample.words, learnedHint, sample.sharedTitle)
        val meaning = guess(sample.meanings, translationHint)
        val learned = preferCourse(word, sample.words, learnedHint + " " + sample.sharedTitle, course, meaning.tag)
        return Languages(learned, preferCourse(meaning, sample.meanings, translationHint, course.reversed(), learned.tag))
    }

    private fun preferCourse(guess: Guess, values: List<String>, hint: String, order: List<String>, other: String?): Guess {
        if (guess.confidence != "possible" || guess.tag == null || named(guess.tag, tokens(hint))) return guess
        val sample = sampled(values) ?: return guess
        val lacks = confusable[sample.script].orEmpty()
        val own = lacks[guess.tag] ?: return guess
        // One word speaks for the guess when its language has the letter. A letter that it lacks as
        // well may come with a loan word, as in "hobby", so only the second such word counts.
        fun fits(tag: String, missing: String): Boolean {
            val strange = sample.words.map { foreign(it, tag, missing) }.filter { it.isNotEmpty() }
            return strange.size < 2 && strange.all { letters -> letters.all { it in own } }
        }
        val tag = order.firstOrNull { c -> c != other && lacks[c]?.let { fits(c, it) } == true } ?: return guess
        return Guess(tag, "possible")
    }

    private data class Sampled(val unique: List<String>, val words: List<String>, val script: String)

    // Up to 200 evenly spaced distinct values with letters, their words and their script; null
    // for fewer than three.
    private fun sampled(values: List<String>): Sampled? {
        val n = minOf(values.size, 200)
        val unique = (0 until n).map {
            val sample = values[(it.toLong() * values.size / n).toInt()]
            url.replace(Normalizer.normalize(sample, Normalizer.Form.NFC), "")
        }.filter { word.containsMatchIn(it) }.distinct()
        if (unique.size < 3) return null
        val words = tokens(unique.joinToString(" ").take(16000))
        return Sampled(unique, words, scriptOf(words.joinToString("")))
    }

    fun guess(values: List<String>, hint: String = "", title: String = ""): Guess {
        val (unique, words, script) = sampled(values) ?: return Guess()
        val counts = grams(words)
        if (counts.isEmpty()) return Guess()
        val joined = words.joinToString("")
        fun direct(tag: String) = Guess(tag, if (tag == "zh" || unique.size < 5) "possible" else "likely")
        val labels = tokens(hint)
        if (('і' in joined && joined.any { it in "ыэ" }) || joined.any { it in "ѓќѕўәқңөұүһғĉĝĥĵŝŭ" }) return Guess()
        if (script == "zh" && labels.any { it in listOf("ja","japanese","日本語","японский") }) return Guess("ja", "possible")
        for ((tag, chars) in distinctive) {
            val arabic = tag == "ur" || tag == "fa"
            if (script != (if (arabic) "ar" else "cy")) continue
            if (words.count { w -> w.any { it in chars } } >= (if (arabic) 1 else 2)) return direct(tag)
        }
        if (script.isEmpty()) return Guess()
        if (script != "cy" && script != "la") return direct(script)
        val candidates = if (script == "cy") listOf("ru","bg","sr","uk","und-be","und-mk") else listOf("en","de","fr","it","es","pt","tr","pl","bs","hr","sr","und-nl","und-sv","und-sl","und-cs","und-sk","und-eo")
        data class Rank(val tag: String, val score: Int, val matches: Int, val hinted: Boolean)
        val ranks = candidates.map { tag ->
            val p = indexed[tag] ?: throw AnkiError("invalidMapping")
            var weighted = 0L
            var evidence = 0L
            for ((g, n) in counts) {
                val w = n * (weights[g] ?: 100)
                evidence += w
                if (g in p.grams) weighted += w
            }
            val bonus = latin.any { (tags, chars) -> tag in tags.split(' ') && chars.any { it in joined } }
            val matches = words.count { it in p.words }
            val morphology = words.count { w -> endings[tag].orEmpty().any { w.endsWith(it) } }
            val distinctiveRoots = words.count { stems[it.take(4)]?.singleOrNull() == tag }
            val hinted = named(tag, labels)
            val score = 180 * distinctiveRoots / words.size + 90 * morphology / words.size +
                (100 * weighted / evidence).toInt() + 180 * matches / words.size + (if (bonus) 16 else 0)
            Rank(tag, score, matches, hinted)
        }.sortedByDescending { it.score }
        val best = ranks[0]
        val (tag, score) = best
        val margin = score - ranks[1].score
        // Field metadata can corroborate the text leader. Shared vocabulary alone
        // needs both a clear lead and broad lexical coverage for high confidence.
        val regional = tag in listOf("bs","hr","sr")
        val sr = ranks.first { it.tag == "sr" }
        if (regional && margin < 12 && script == "la" && unique.size >= 5 && sr.matches >= 2 && score - sr.score < 12 &&
            ranks.filter { score - it.score < 18 }.all { it.tag in listOf("sr","bs","hr") } &&
            tokens(title.substringBefore("::")).any { it in aliases.getValue("sr").split(" ") }) return Guess("sr","possible")
        // A deck title that names one language outweighs a close language we do not
        // support: a list of German infinitives reads almost as well as Dutch.
        val titleWords = tokens(title.substringBefore("::"))
        val titled = ranks.filter { r -> aliases[r.tag]?.split(" ").orEmpty().any { it in titleWords } }
        if (titled.size == 1 && titled[0].score >= 15 && score - titled[0].score < 18 &&
            ranks.any { it.tag.startsWith("und-") && score - it.score < 18 } &&
            ranks.filter { score - it.score < 18 }.all { it.tag == titled[0].tag || it.tag.startsWith("und-") }) return Guess(titled[0].tag, "possible")
        val minimum = if (regional) 12 else if (best.hinted) 2 else 4
        if (ranks.any { it.tag.startsWith("und-") && score - it.score < 18 } || score < 15 || margin < minimum ||
            (unique.size < 5 && regional)) return Guess()
        val likely = unique.size >= 5 && margin >= 60 && best.matches * 3 >= words.size * 2
        return Guess(tag, if (likely) "likely" else "possible")
    }

    companion object {
        // Language names by tag, in English, German, Serbian, Russian and the language
        // itself: they name a field, a deck or a text-to-speech hint.
        val aliases = mapOf(
            "en" to "english englisch engleski английский",
            "fr" to "french français francuski французский",
            "de" to "german deutsch nemački немецкий",
            "ru" to "russian russisch русский ruski",
            "sr" to "serbian српски srpski сербский",
            "bs" to "bosnian bosanski боснийский",
            "hr" to "croatian hrvatski хорватский",
            "bg" to "bulgarian български болгарский",
            "uk" to "ukrainian українська украинский",
            "es" to "spanish español španski испанский",
            "it" to "italian italiano итальянский",
            "pt" to "portuguese português португальский",
            "pl" to "polish polski польский",
            "tr" to "turkish türkçe турецкий",
        )
    }
}
