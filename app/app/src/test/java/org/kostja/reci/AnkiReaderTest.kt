package org.kostja.reci

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnkiReaderTest {
    private val dir = File("../../tests/anki")
    private val expected = JSONObject(File(dir, "expected.json").readText())
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun read(name: String) = AnkiReader.read(File(dir, name), context.cacheDir)
    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    @Test fun mixedVocabularySkipsOnlyTheOversizedNotes() {
        val result = AnkiReader.map(read("mixed-vocabulary.apkg"))
        assertEquals(2,result.oversized)
        assertEquals(3,result.cards.size)
        val mesa = result.cards.single { it.word == "mesa" }
        assertEquals(listOf("桌子","Una [mesa].","一张桌子。"),listOf(mesa.meaning,mesa.example,mesa.exampleTranslation))
        assertEquals("桌子",result.cards.single { it.word == "table" }.meaning)
    }

    @Test fun bothExportsCarryTheSameNotes() {
        for (name in strings(expected.getJSONArray("packages"))) {
            val source = read(name)
            val type = source.types.values.single { it.name == "Vocabulary" }
            assertEquals(listOf("<b>ねこ</b>", "кошка", "ねこがいます。", ""), source.notes.single { it.guid == "recija" }.fields)
            assertTrue(source.readingFields[type.id].orEmpty().contains("Front"))
            assertEquals("ja", source.hints[type.id]?.get("Front"))
            assertEquals(listOf("Front", "Back", "Example", "Comment"), type.fields)
            val preview = AnkiReader.map(source, mapOf(type.id to AnkiMapping(example = 2)))
            val want = expected.getJSONObject("cardsByGuid")
            assertEquals(want.length(), preview.cards.size)
            for (card in preview.cards) {
                val row = want.getJSONObject(requireNotNull(card.guid))
                assertEquals(row.getString("word"), card.word)
                assertEquals(row.getString("meaning"), card.meaning)
                assertEquals(row.optString("example", ""), card.example.orEmpty())
                assertEquals(strings(row.getJSONArray("sections")), card.sections.map { it.name })
            }
            assertEquals(expected.getJSONObject("skipped").getInt("mediaReferences"), preview.mediaReferences)
            assertEquals(expected.getJSONObject("skipped").getInt("emptyRequired"), preview.emptyRequired)
            assertEquals(expected.getJSONObject("skipped").getInt("cloze"), preview.cloze)
            assertEquals(expected.getJSONObject("skipped").getInt("emptyAfterMedia"), preview.emptyAfterMedia)
        }
    }

    @Test fun stableIdsOverridesAndBudgets() {
        val source = read("stable-ids.apkg")
        val n = source.notes.single { it.guid == "recija" }
        val id = "9007199254740993"
        assertEquals(id, n.noteId)
        assertEquals(id, n.notetypeId)
        assertEquals(listOf(AnkiSection(id, "Original")), n.sections)
        assertEquals(2, source.types.values.count { it.name == "Vocabulary" })
        assertEquals("bad\uFFFD", source.notes.single { it.guid == "reciar" }.fields.first())
        assertEquals("Reader::Arabic", source.notes.single { it.guid == "reciar" }.sections.single().name)
        assertEquals("COLLATE unicase", read("interior.apkg").notes.single { it.guid == "reciar" }.fields.first())
        val text = AnkiReader.read(File(dir, "override.txt"), context.cacheDir, separator = ';', html = true)
        assertEquals("cat", AnkiReader.map(text).cards.single().word)
        assertEquals(2, text.notes.single().fields.size)
        assertTrue(AnkiReader.map(text, mapOf("Text" to null)).cards.isEmpty())
        assertEquals("invalidMapping", (runCatching { AnkiReader.map(text, mapOf("Text" to AnkiMapping(-1, 0))) }.exceptionOrNull() as? AnkiError)?.code)
        assertNull(read("empty-guid.tsv").notes.single().guid)
        for (limits in listOf(AnkiLimits(cards = 0), AnkiLimits(cleanBytes = 2))) {
            assertEquals("limit", (runCatching { AnkiReader.map(text, limits = limits) }.exceptionOrNull() as? AnkiError)?.code)
        }
        for (limits in listOf(AnkiLimits(input = 12), AnkiLimits(collection = 4096), AnkiLimits(notes = 1))) {
            assertEquals("limit", runCatching { AnkiReader.read(File(dir, "modern.apkg"), context.cacheDir, limits = limits) }.exceptionOrNull()?.message)
        }
    }

    @Test fun textAndErrors() {
        val texts = expected.getJSONObject("text")
        for (name in texts.keys()) {
            val rows = texts.getJSONArray(name)
            assertEquals((0 until rows.length()).map { strings(rows.getJSONArray(it)) }, read(name).notes.map { it.fields })
        }
        assertTrue(read("anki-notes.txt").html)
        assertEquals(listOf("<b>ねこ</b>", "кошка", "ねこがいます。", "", ""),
            read("anki-notes.txt").notes.single { it.guid == "recija" }.fields)
        val errors = expected.getJSONObject("errors")
        for (name in errors.keys()) {
            val failure = runCatching { read(name) }.exceptionOrNull() as? AnkiError
            assertEquals(name, errors.getString(name), failure?.code)
        }
    }

    @Test fun mappingAndPlainText() {
        val fixture = JSONObject(File(dir, "mapping.json").readText())
        val mapping = AnkiReader.suggest(strings(fixture.getJSONArray("fields")))
        val m = fixture.getJSONObject("mapping")
        assertEquals(AnkiMapping(m.getInt("word"), m.getInt("meaning"), m.getInt("example"),
            m.getInt("exampleTranslation"), m.getInt("note")), mapping)
        val german = JSONObject(File(dir,"german-review.json").readText())
        val senseCases = german.getJSONArray("senseCases")
        for (i in 0 until senseCases.length()) {
            val senses = strings(senseCases.getJSONArray(i))
            assertEquals(senses.drop(1),importedSenses(senses.first()).map { it.text })
        }
        val rowsByType = listOf(fixture,german).flatMap { suite ->
            val roles = suite.getJSONArray("roleCases")
            (0 until roles.length()).map { roles.getJSONObject(it) }
        }
        for (row in rowsByType) {
            val sample = row.getJSONArray("rows")
            val rows = (0 until sample.length()).map { strings(sample.getJSONArray(it)) }
            val actual = AnkiReader.suggest(strings(row.getJSONArray("fields")),rows.first(),rows)
            fun role(name: String) = if (row.has(name)) row.getInt(name) else null
            assertEquals(AnkiMapping(row.getInt("word"),row.getInt("meaning"),role("example"),role("exampleTranslation"),role("note")),actual)
        }
        val clean = fixture.getJSONArray("clean")
        for (i in 0 until clean.length()) {
            val row = clean.getJSONObject(i)
            assertEquals(row.getString("expected"), AnkiReader.clean(row.getString("input"), row.getBoolean("html")))
        }
        val samples = fixture.getJSONArray("mappingCases")
        for (i in 0 until samples.length()) {
            val row = samples.getJSONObject(i)
            val t = AnkiType("A", "A", listOf("word", "meaning"))
            val note = AnkiNote(null, t.id, listOf(row.getString("raw"), "meaning"), emptyList())
            val filters = if (row.getBoolean("filtered")) setOf("word") else emptySet()
            val counts = mutableListOf<Pair<Int,Int>>()
            val preview = AnkiReader.map(AnkiSource(listOf(note), mapOf(t.id to t), true, readingFields = mapOf(t.id to filters)), progress = { done,total ->
                counts.add(done to total)
            })
            assertEquals(listOf(1 to 1),counts)
            val want = if (row.isNull("word")) null else row.getString("word")
            assertEquals(want, preview.cards.singleOrNull()?.word)
            assertEquals(if (want == null) 1 else 0, preview.cloze)
        }
        assertEquals("limit", (runCatching { AnkiReader.clean("語".repeat(22000), false) }.exceptionOrNull() as? AnkiError)?.code)
    }

    @Test fun languageGuesses() {
        val profiles = JSONObject(context.assets.open("anki-languages.json").bufferedReader().use { it.readText() })
        val detector = AnkiLanguages(profiles.keys().asSequence().associateWith { profiles.getString(it) })
        // The review's guess: one pass feeds the sample and the field hints.
        fun guess(source: AnkiSource, mapping: AnkiMapping = AnkiReader.suggestType(source, source.types.getValue("Text")),
                  section: String? = null): AnkiLanguages.Languages {
            val sample = AnkiLanguages.Sample()
            val hints = AnkiLanguages.Hints(source, mapOf("Text" to mapping))
            AnkiReader.map(source, mapOf("Text" to mapping), sections = section?.let(::setOf)) { note, card ->
                hints.add(note)
                card?.let(sample::add)
            }
            return detector.pair(sample, hints.learned, hints.translation)
        }
        val source = AnkiText.read(File(dir, "pair.tsv").readBytes(), header = true)
        for ((word, want) in listOf(1 to listOf("en", "fr"), 0 to listOf("fr", "en"))) {
            val pair = guess(source, AnkiMapping(word, 1 - word))
            assertEquals(want, listOf(pair.learned.tag, pair.translation.tag))
        }
        assertEquals("invalidMapping", (runCatching {
            AnkiLanguages(emptyMap()).guess(source.notes.map { it.fields[0] })
        }.exceptionOrNull() as? AnkiError)?.code)
        val serbian = read("serbian-dictionary.tsv")
        assertEquals(AnkiLanguages.Guess("sr","possible"),guess(serbian).learned)
        val bilingual = read("column-hints.tsv")
        val section = bilingual.notes.first().sections.first().id
        for (fields in listOf(emptySet<String>(), setOf("Front"))) {
            val filtered = bilingual.copy(readingFields = mapOf("Text" to fields))
            val pair = guess(filtered, section = section)
            assertEquals(AnkiLanguages.Guess("zh", "possible"), pair.learned)
            assertEquals(AnkiLanguages.Guess("ru", "possible"), pair.translation)
        }
        val hinted = bilingual.copy(hints = mapOf("Text" to mapOf("Front" to "ja")))
        assertEquals(AnkiLanguages.Guess("ja", "possible"), guess(hinted).learned)
        for (file in listOf("languages.json", "held-out.json", "reviewer-vocabulary.json")) {
            val cases = JSONArray(File(dir, file).readText())
            for (i in 0 until cases.length()) {
                val row = cases.getJSONObject(i)
                val guess = detector.guess(strings(row.getJSONArray("values")), row.optString("hint", ""), row.optString("title", ""))
                if (guess.confidence == "likely") assertEquals(row.getJSONArray("values").toString(), row.getString("language"), guess.tag)
                assertEquals(if (row.isNull("tag")) null else row.getString("tag"), guess.tag)
                assertEquals(row.getString("confidence"), guess.confidence)
            }
        }
    }

    @Test fun aPossibleGuessAmongCloseLanguagesOfOneScriptGivesWayToTheCourse() {
        val profiles = JSONObject(context.assets.open("anki-languages.json").bufferedReader().use { it.readText() })
        val detector = AnkiLanguages(profiles.keys().asSequence().associateWith { profiles.getString(it) })
        val cases = JSONArray(File(dir, "course-languages.json").readText())
        for (i in 0 until cases.length()) {
            val row = cases.getJSONObject(i)
            val sample = AnkiLanguages.Sample()
            val sections = if (row.has("title")) listOf(AnkiSection("s", row.getString("title"))) else emptyList()
            for ((word, meaning) in strings(row.getJSONArray("words")).zip(strings(row.getJSONArray("meanings"))))
                sample.add(AnkiCard(null, "T", null, sections, word, meaning, null, null, null))
            fun want(key: String) = row.getJSONObject(key).let { AnkiLanguages.Guess(it.getString("tag"), it.getString("confidence")) }
            assertEquals(row.getString("name"), AnkiLanguages.Languages(want("learned"), want("translation")),
                detector.pair(sample, row.optString("learnedHint"), row.optString("translationHint"), strings(row.getJSONArray("course"))))
        }
    }

    @Test
    fun examplesMarkTheStudiedWordAsBuiltInCardsDoAndEscapeTheDecksOwnBrackets() {
        val cards = AnkiReader.map(read("example-marks.tsv")).cards
        val want = JSONObject(File(dir, "example-marks.json").readText()).getJSONObject("cards")
        assertEquals(want.keys().asSequence().toList(), cards.map { it.word })
        for (c in cards) {
            val pairs = want.getJSONObject(c.word).getJSONArray("examples").let { a -> (0 until a.length()).map { strings(a.getJSONArray(it)) } }
            assertEquals(c.word, pairs, importedExamples(c.example.orEmpty(), c.exampleTranslation.orEmpty()).map { listOf(it.text, it.tr) })
        }
        // The escaped brackets show as they are; only the mark is highlighted.
        val reka = want.getJSONObject("reka").getJSONArray("examples").getJSONArray(0).getString(0)
        assertEquals(listOf("Reka" to true, " [1] teče \\ brzo." to false), markedParts(reka))
        assertEquals("Reka [1] teče \\ brzo.", plainExample(reka))
        // Furigana in brackets stays text; the word before it is no whole word inside a Japanese line.
        val furigana = want.getJSONObject("移行").getJSONArray("examples").getJSONArray(1).getString(0)
        assertEquals(listOf("システムの移行[いこう]。" to false), markedParts(furigana))
        // Built-in examples read as before: an unclosed bracket is text.
        assertEquals(listOf("Ja" to true, " sam [tu" to false), markedParts("[Ja] sam [tu"))
        assertEquals(listOf("a]b " to false, "c[d" to true, " e" to false), markedParts("a]b [c[d] e"))
        // A text deck without HTML marks only its starred words; a translation keeps its marks as text.
        val note = AnkiText.read("molim\tplease\t<b>Hvala</b> *molim*\t*please*\n".toByteArray(), html = false)
        val text = AnkiReader.map(note, mapOf("Text" to AnkiMapping(0, 1, 2, 3))).cards.single()
        assertEquals(listOf("<b>Hvala</b> [molim]", "*please*"), listOf(text.example, text.exampleTranslation))
    }

    @Test
    fun aReportKeepsTheNoteAsTheDeckHoldsItWithoutControlCharactersItsStartAndEndWhenLong() {
        assertEquals("Front: zar\nBack: <b>surely</b>\nx", AnkiReader.rawNote(listOf("Front", "Back"), listOf("zar\u001f", "<b>surely</b>\n\u0001x")))
        assertEquals("Front: a\n2: b", AnkiReader.rawNote(listOf("Front"), listOf("a", "b")))
        val long = AnkiReader.rawNote(listOf("Back"), listOf("<pre>gloss</pre>" + "w".repeat(40000) + "<ol><li>*Zar* ne?</li></ol>"))
        assertEquals(AnkiReader.RAW_LIMIT, long.length)
        assertTrue(long.startsWith("Back: <pre>gloss</pre>") && long.endsWith("<ol><li>*Zar* ne?</li></ol>") && "w\n\u2026\nw" in long)
        // No half of a surrogate pair at either cut.
        val emoji = AnkiReader.rawNote(listOf("F"), listOf("x".repeat(12284) + "\uD83D\uDE00".repeat(4000)))
        assertTrue(emoji.length <= AnkiReader.RAW_LIMIT)
        assertFalse(Regex("[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]").containsMatchIn(emoji))
    }

    @Test
    fun aDecksOwnU0001MarksNoStructureOfAMeaning() {
        val want = JSONObject(File(dir, "control-mark.json").readText())
        val preview = AnkiReader.map(read("control-mark.tsv"))
        val cards = want.getJSONObject("cards")
        assertEquals(cards.keys().asSequence().associateWith { cards.getString(it) }, preview.cards.associate { it.word to it.meaning })
        assertEquals(want.getInt("emptyRequired"), preview.emptyRequired)
    }

    @Test
    fun aWiktionaryDictionaryExportKeepsGlossesAsSensesAndUsageLinesAsExamples() {
        // The second deck hides markup in comments and hidden elements; none of it may count. The
        // third marks its examples badly: no mark may spill into the next example.
        for (name in listOf("serbian-wiktionary", "dictionary-hidden", "dictionary-marks")) {
            val cards = AnkiReader.map(read("$name.tsv")).cards
            val want = JSONObject(File(dir, "$name.json").readText()).getJSONObject("cards")
            assertEquals(want.keys().asSequence().toList(), cards.map { it.word })
            for (c in cards) {
                val expected = want.getJSONObject(c.word)
                assertEquals(c.word, expected.getString("stored"), c.meaning)
                val senses = expected.getJSONArray("meaning").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                assertEquals(c.word, senses.map { Sense(it.getString("text"), it.optString("label"), it.optString("note")) }, importedSenses(c.meaning))
                val pairs = expected.getJSONArray("examples").let { a -> (0 until a.length()).map { strings(a.getJSONArray(it)) } }
                assertEquals(c.word, pairs, importedExamples(c.example.orEmpty(), c.exampleTranslation.orEmpty()).map { listOf(it.text, it.tr) })
            }
        }
        val vrel = AnkiReader.map(read("serbian-wiktionary.tsv")).cards.first()
        assertEquals("surely?, isn't that so; truly; lantern", senseLine(vrel.meaning))
        // The translation guess reads the glosses, not the Serbian notes.
        assertEquals(listOf("surely?, isn't that so\ntruly\nlantern"), AnkiLanguages.Sample().apply { add(vrel) }.meanings)
        // Without the reader's marks a part of speech or a Cyrillic line is a sense like any other.
        val plainDeck = AnkiReader.map(read("serbian-dictionary.tsv")).cards.first()
        assertEquals(listOf("water", "noun", "liquid", "вода").map { Sense(it) }, importedSenses(plainDeck.meaning))
        assertEquals(listOf(Example("one\ntwo", "a single translation")), importedExamples("one\ntwo", "a single translation"))
        val code = "Loop: <pre>for <b>x</b> in items</pre> runs once per item"
        val plain = AnkiReader.map(AnkiText.read("#html:true\nloop\t$code\n".toByteArray())).cards.single()
        assertEquals(listOf(AnkiReader.clean(code, true), null), listOf(plain.meaning, plain.example))
        // A rule and bold code in <pre> make no dictionary export without an underlined headword.
        val ruled = "What prints?<hr><pre>for x in xs:\n    <b>print</b>(x)</pre>"
        val quiz = AnkiReader.map(AnkiText.read("#html:true\nquiz\t\"$ruled\"\n".toByteArray())).cards.single()
        assertEquals(listOf(AnkiReader.clean(ruled, true), null), listOf(quiz.meaning, quiz.example))
    }
}
