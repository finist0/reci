package org.kostja.reci

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.WordJson
import org.kostja.reci.data.plural
import org.kostja.reci.data.t
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeckTest {
    // A switch of the deck looks for the patch of the new one: never on the real site.
    @Before
    fun noNetwork() {
        DictUpdate.get = { null }
    }

    private fun waitIo() = awaitLoad()

    private fun switchTo(id: String) {
        Repo.switchDeck(id)
        waitIo()
        assertEquals(id, Decks.current.id)
    }

    @Test
    fun aRussianPhoneStartsWithSerbianForRussians() {
        assertEquals("sr-ru", Prefs.deck)
        assertEquals("Настройки", t("Настройки"))
    }

    @Test
    fun aSerbianPhoneStartsWithRussianAndKeepsTheChoice() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val sp = ctx.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
        val was = java.util.Locale.getDefault()
        try {
            sp.edit().remove("deck").remove("current_key").commit()
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("sr-RS"))
            assertEquals("ru-sr", Prefs.deck)
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ru-RU"))
            assertEquals("ru-sr", Prefs.deck)

            sp.edit().remove("deck").putString("current_key", "кућа").commit()
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("sr-RS"))
            assertEquals("an earlier user stays", "sr-ru", Prefs.deck)
        } finally {
            java.util.Locale.setDefault(was)
        }
    }

    @Test
    fun aFirstStartTakesTheInterfaceAndTheScriptFromThePhone() {
        assertEquals("ru", Decks.guessUi("ru"))
        assertEquals("Russian translations, Russian interface", "ru", Decks.guessUi("uk"))
        assertEquals("ru", Decks.guessUi("be"))
        assertEquals("sr", Decks.guessUi("hr"))
        assertEquals("en", Decks.guessUi("de"))
        listOf("hr", "bs-BA", "sl", "sr-Latn-RS", "cnr").forEach { assertTrue(it, Decks.guessLatin(Locale.forLanguageTag(it))) }
        listOf("sr-RS", "sr-Cyrl-RS", "mk", "ru", "en").forEach { assertFalse(it, Decks.guessLatin(Locale.forLanguageTag(it))) }

        val sp = RuntimeEnvironment.getApplication().getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val was = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("hr-HR"))
            sp.edit().clear().commit()
            Prefs.beginIntro()
            assertTrue(Prefs.latinFirst)

            sp.edit().clear().putString("current_key", "кућа").commit()
            Prefs.beginIntro()
            assertFalse("an earlier user keeps the script", Prefs.latinFirst)
        } finally {
            Locale.setDefault(was)
        }
    }

    @Test
    fun theRussianDeckKeepsItsOwnProgress() {
        waitIo()
        val sr = Repo.words.first { it.key == "кућа" }
        Repo.answer(sr, State.KNOWN, learned = true)
        waitIo()

        switchTo("ru-sr")
        assertEquals("the interface is not the deck's", "Настройки", t("Настройки"))
        val ru = Repo.words.first { it.key == "дом" }
        assertTrue("Russian examples carry the headword", ru.examples.all { it.text.contains("[") })
        assertTrue(ru.examples.all { it.tr.isNotBlank() })
        assertEquals(State.NEW, Repo.progress(ru).state)
        assertTrue("Serbian cards are not in the Russian deck", Repo.word("кућа") == null)

        switchTo("sr-ru")
        assertEquals(State.KNOWN, Repo.progress(Repo.word("кућа")!!).state)
    }

    // What the settings do on a tap of the language learned.
    private fun learn(target: String) {
        Repo.switchDeck(Decks.pick(target, Decks.current.native).id)
        waitIo()
        assertEquals(target, Decks.current.target)
    }

    @Test
    fun theLanguageLearnedSwitchesTheDeckAndEachKeepsItsProgress() {
        waitIo()
        assertEquals(listOf("sr", "ru"), Decks.targets)
        assertEquals("ru", Decks.natives("sr").first())
        assertEquals("sr", Decks.natives("ru").first())
        val sr = Repo.words.first { it.key == "кућа" }
        Repo.answer(sr, State.KNOWN, learned = true)
        waitIo()

        learn("ru")
        assertEquals("ru-sr", Decks.current.id)
        val ru = Repo.words.first { it.key == "дом" }
        assertEquals(State.NEW, Repo.progress(ru).state)
        Repo.answer(ru, State.DONT_KNOW)
        waitIo()

        learn("sr")
        assertEquals("sr-ru", Decks.current.id)
        assertEquals(State.KNOWN, Repo.progress(Repo.word("кућа")!!).state)
        assertTrue("Russian cards are not in the Serbian deck", Repo.word("хотеть") == null)
        learn("ru")
        assertEquals(State.DONT_KNOW, Repo.progress(Repo.word("дом")!!).state)
        learn("sr")
    }

    @Test
    fun theTranslationsFollowTheLanguageLearnedAndStayWhereTheyCan() {
        val srRu = Decks.all.first { it.id == "sr-ru" }
        val ruSr = Decks.all.first { it.id == "ru-sr" }
        val srEn = Deck("sr-en", "sr", "en", "words.json", "")
        Decks.allOverride = listOf(srRu, ruSr, srEn)
        try {
            assertEquals(listOf("sr", "ru"), Decks.targets)
            assertEquals(listOf("ru", "en"), Decks.natives("sr"))
            assertEquals(listOf("sr"), Decks.natives("ru"))
            assertEquals("English translations stay", srEn, Decks.pick("sr", "en"))
            assertEquals(srRu, Decks.pick("sr", "ru"))
            assertEquals("no Serbian deck translates into Serbian", srRu, Decks.pick("sr", "sr"))
            assertEquals("no Russian deck translates into English", ruSr, Decks.pick("ru", "en"))

            assertEquals("Сербский", Decks.name("sr"))
            I18n.langOverride = "en"
            assertEquals("English", Decks.name("en"))
            I18n.langOverride = "sr"
            assertEquals("Руски", Decks.name("ru"))
        } finally {
            Decks.allOverride = null
            I18n.langOverride = null
        }
    }

    @Test
    fun aCardSurvivesItsSnapshotInEachDeck() {
        switchTo("ru-sr")
        val w = Repo.words.first { it.related.isNotEmpty() }
        val back = WordJson.parse(WordJson.write(w))
        assertNotNull(back)
        assertEquals(w, back)
        switchTo("sr-ru")
    }

    @Test
    fun serbianInterfaceFollowsTheScriptSetting() {
        I18n.langOverride = "sr"
        try {
            Prefs.latinFirst = true
            assertEquals("Podešavanja", t("Настройки"))
            assertEquals("kartica", plural(5, "карточку", "карточки", "карточек"))
        } finally {
            Prefs.latinFirst = false
            I18n.langOverride = null
        }
    }

    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("prefs", Context.MODE_PRIVATE)

    // A start with no interface language stored, on a phone set to the locale; `card` is the
    // key of the place in the cards an earlier user has.
    private fun start(locale: String, stored: String? = null, card: String? = null): String {
        val e = prefs.edit()
        prefs.all.keys.filter { it.endsWith("current_key") }.forEach { e.remove(it) }
        if (stored == null) e.remove("ui_lang") else e.putString("ui_lang", stored)
        if (card != null) e.putString(card, "кућа")
        e.commit()
        Locale.setDefault(Locale.forLanguageTag(locale))
        return Prefs.uiLang
    }

    @Test
    fun aFirstStartTakesTheInterfaceLanguageFromThePhoneAndKeepsIt() {
        waitIo()
        val was = Locale.getDefault()
        try {
            assertEquals("ru", start("ru-RU"))
            assertEquals("sr", start("sr-RS"))
            assertEquals("sr", start("hr-HR"))
            assertEquals("en", start("de-DE"))
            assertEquals("Settings", t("Настройки"))

            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
            assertEquals("the stored language stays", "en", Prefs.uiLang)
            switchTo("ru-sr")
            assertEquals("en", Prefs.uiLang)
            switchTo("sr-ru")
            assertEquals("Settings", t("Настройки"))

            assertEquals("an empty value of an early build counts as none", "sr", start("sr-RS", stored = ""))
            assertEquals("an earlier user keeps the interface of the deck", "ru", start("en-US", card = "current_key"))
            assertEquals("ru", start("sr-RS", stored = "ru"))
            prefs.edit().putString("deck", "ru-sr").commit()
            assertEquals("sr", start("en-US", card = "ru-sr.current_key"))
            prefs.edit().putString("deck", "sr-ru").commit()
        } finally {
            Locale.setDefault(was)
            Prefs.uiLang = "ru"
        }
    }

    @Test
    fun theInterfaceLanguageIsChosenApartFromTheDeck() {
        assertEquals("ru", Prefs.uiLang)
        Prefs.uiLang = "en"
        assertEquals("Settings", t("Настройки"))
        assertEquals("cards", plural(5, "карточку", "карточки", "карточек"))
        // The cards stay in the language of the deck: the search of translations asks for Russian.
        assertEquals("word in Russian", Decks.meaningHint)

        switchTo("ru-sr")
        assertEquals("the choice is not the deck's", "Settings", t("Настройки"))
        assertEquals("word in Serbian", Decks.meaningHint)

        switchTo("sr-ru")
        Prefs.uiLang = "sr"
        I18n.langOverride = "en"
        try {
            assertEquals("Settings", t("Настройки"))
        } finally {
            I18n.langOverride = null
        }
        assertEquals("Подешавања", t("Настройки"))
        assertTrue("Serbian on screen needs the script setting", Decks.hasSerbian)
        Prefs.uiLang = "ru"
    }

    private val srRu get() = Decks.all.first { it.id == "sr-ru" }
    private val ruSr get() = Decks.all.first { it.id == "ru-sr" }

    // Decks with English translations over the cards the app carries in any case: their own
    // assets may not be built yet.
    private val srEn = Deck("sr-en", "sr", "en", "words.json", "")
    private val ruEn = Deck("ru-en", "ru", "en", "words-ru-sr.json", "")

    private fun withEnglish(f: () -> Unit) {
        Decks.allOverride = listOf(srRu, ruSr, srEn, ruEn)
        try {
            f()
        } finally {
            Repo.switchDeck("sr-ru")
            waitIo()
            Decks.allOverride = null
            Prefs.latinFirst = false
            I18n.langOverride = null
        }
    }

    @Test
    fun theDecksOfOneLanguageLearnedShareTheProgressAndThePlaceInTheCards() = withEnglish {
        waitIo()
        assertEquals("sr-ru", srEn.store)
        assertEquals("ru-sr", ruEn.store)
        assertEquals("current_key", Decks.scoped("current_key", srEn))
        assertEquals("ru-sr.current_key", Decks.scoped("current_key", ruEn))
        Repo.answer(Repo.word("кућа")!!, State.KNOWN, learned = true)
        Repo.step(1)
        val card = Prefs.currentKey
        val count = Prefs.cardCount
        Prefs.categories = setOf("L1", "L2")
        waitIo()

        switchTo("sr-en")
        assertEquals(State.KNOWN, Repo.progress(Repo.word("кућа")!!).state)
        assertEquals(card, Prefs.currentKey)
        assertEquals(count, Prefs.cardCount)
        assertEquals(setOf("L1", "L2"), Prefs.categories)
        Repo.answer(Repo.word("вода")!!, State.DONT_KNOW)
        waitIo()

        learn("ru")
        assertEquals("ru-en", Decks.current.id)
        assertEquals(State.NEW, Repo.progress(Repo.word("дом")!!).state)
        Repo.answer(Repo.word("дом")!!, State.KNOWN, learned = true)
        waitIo()
        switchTo("ru-sr")
        assertEquals("Russian with Serbian shares it too", State.KNOWN, Repo.progress(Repo.word("дом")!!).state)

        switchTo("sr-ru")
        assertEquals(State.DONT_KNOW, Repo.progress(Repo.word("вода")!!).state)
    }

    @Test
    fun aFirstStartOnAPhoneInAnotherLanguageLearnsSerbianWithEnglish() {
        withEnglish {
            assertEquals("sr-ru", Decks.guess("ru"))
            assertEquals("ru-sr", Decks.guess("sr"))
            assertEquals("ru-sr", Decks.guess("hr"))
            assertEquals("sr-ru", Decks.guess("uk"))
            assertEquals("sr-ru", Decks.guess("be"))
            assertEquals("sr-en", Decks.guess("en"))
            assertEquals("sr-en", Decks.guess("de"))
            assertEquals("sr-en", Decks.guess(""))

            val was = Locale.getDefault()
            try {
                Locale.setDefault(Locale.forLanguageTag("en-US"))
                prefs.edit().remove("deck").remove("current_key").commit()
                assertEquals("sr-en", Prefs.deck)
                Locale.setDefault(Locale.forLanguageTag("ru-RU"))
                assertEquals("the choice stays", "sr-en", Prefs.deck)

                Locale.setDefault(Locale.forLanguageTag("en-US"))
                prefs.edit().remove("deck").putString("current_key", "кућа").commit()
                assertEquals("an earlier user stays", "sr-ru", Prefs.deck)
            } finally {
                Locale.setDefault(was)
                prefs.edit().putString("deck", "sr-ru").commit()
            }
        }
        Decks.allOverride = listOf(srRu, ruSr)
        try {
            assertEquals("without English translations the first deck", "sr-ru", Decks.guess("en"))
        } finally {
            Decks.allOverride = null
        }
    }

    @Test
    fun serbianInEnglishTextFollowsTheScriptSetting() = withEnglish {
        val note = "«да» + present tense: хоћу да идем"
        Prefs.latinFirst = true
        assertEquals("Russian translations stay in Cyrillic", note, Prefs.native(note))
        switchTo("sr-en")
        assertTrue("the script setting is shown", Decks.hasSerbian)
        assertEquals("«da» + present tense: hoću da idem", Prefs.native(note))
        assertEquals("kuća", Prefs.primary("кућа"))
        Prefs.latinFirst = false
        assertEquals(note, Prefs.native(note))

        Prefs.latinFirst = true
        switchTo("ru-en")
        assertEquals("Russian learned: nothing is Serbian", "«дом» is a house", Prefs.native("«дом» is a house"))
        assertEquals("дом", Prefs.primary("дом"))
    }

    @Test
    fun aHiddenWordHasItsOwnMeaningsThatDoNotGiveItAway() {
        waitIo()
        val w = Repo.word("пробудити")!!
        assertEquals(listOf("разбудить", "проснуться (…)"), w.recall)
        assertEquals(w.recall, WordJson.parse(WordJson.write(w))!!.recall)
        assertTrue(Repo.word("мама")!!.recall.isEmpty())
    }

    @Test
    fun aVerbLinksItsAspectFromTheGrammarLineAndNoLongerThePresentTense() {
        waitIo()
        val verb = Repo.word("погинути")!!
        assertEquals("aspect", Grammar.inlineLinkFor(verb))
        assertTrue(Grammar.linksFor(verb).isEmpty())
        val biti = Repo.word("бити")!!
        assertEquals(null, Grammar.inlineLinkFor(biti))
        // бити has a table of forms, which links its topics.
        assertEquals(emptyList<String>(), Grammar.linksFor(biti))
        assertEquals(null, Grammar.inlineLinkFor(Repo.word("кућа")!!))
    }

    @Test
    fun searchOffersTheLettersOfTheLanguageLearnedThatTheKeyboardLacks() = withEnglish {
        assertEquals(listOf("ћирилица" to "ђјљњћџ", "latinica" to "čćđšž"), Decks.searchLetters.map { it.first to it.second.joinToString("") })
        Prefs.latinFirst = true
        assertEquals(listOf("latinica", "ћирилица"), Decks.searchLetters.map { it.first })
        Prefs.latinFirst = false
        switchTo("ru-sr")
        assertEquals(listOf("кириллица" to "ёйщъыьэюя"), Decks.searchLetters.map { it.first to it.second.joinToString("") })
    }

    @Test
    fun aDeckWithoutGrammarLinksToNoTopicAndHidesTheRussianGender() = withEnglish {
        val kuca = Repo.word("кућа")!!
        assertEquals(listOf("noun-f-a", "cases", "prepositions"), Grammar.formsLinksFor(kuca))
        assertEquals("a noun with a table links the topics from it", emptyList<String>(), Grammar.linksFor(kuca))
        assertEquals(listOf("noun-m", "prepositions"), Grammar.linksFor(Repo.word("сафари")!!))
        switchTo("sr-en")
        Grammar.preload()
        assertTrue(Grammar.topics.isEmpty())
        assertTrue(Forms.of(Repo.word("кућа")!!) != null)
        assertTrue(Grammar.formsLinksFor(Repo.word("кућа")!!).isEmpty())
        assertTrue(Grammar.linksFor(Repo.word("сафари")!!).isEmpty())
    }

    @Test
    fun aRussianCardKnowsItsTableBeforeTheTablesAreIn() = withEnglish {
        val gate = CountDownLatch(1)
        Forms.dropTables()
        Forms.readTables = { gate.await(); Forms.tablesAsset() }
        try {
            switchTo("ru-sr")
            val house = Repo.word("дом")!!
            assertTrue(Forms.hasTable(house))
            assertFalse("a word not declined", Forms.hasTable(Repo.word("кофе")!!))
            assertNull(Forms.storedOf(house))
            gate.countDown()
            val end = System.nanoTime() + 30_000_000_000
            while (Forms.storedOf(house) == null && System.nanoTime() < end) Thread.sleep(10)
            assertNotNull(Forms.storedOf(house))
        } finally {
            gate.countDown()
            Forms.readTables = Forms::tablesAsset
        }
    }

    @Test
    fun theTextsOfTheEnglishDecks() = withEnglish {
        I18n.langOverride = "en"
        assertEquals("NERodnaya rech: Serbian words for Russian speakers, cards with stress marks, examples and grammar. Free.", Decks.shareText)
        switchTo("sr-en")
        assertEquals("NERodnaya rech: Serbian words for English speakers, cards with stress marks and examples. Free.", Decks.shareText)
        assertEquals("word in English", Decks.meaningHint)
        assertEquals("How to say it in Serbian", Decks.howToSay())
        assertEquals(3, Decks.accentSamples.size)
        switchTo("ru-en")
        assertEquals("NERodnaya rech: Russian words for English speakers, cards with stress marks and examples. Free.", Decks.shareText)
        assertEquals(2, Decks.accentSamples.size)
        I18n.langOverride = "sr"
        assertEquals("реч на енглеском", Decks.meaningHint)
    }

    @Test
    fun englishTranslationsAreFoundInLatinLettersAsSerbianLatinIs() {
        val srEn = Decks.all.first { it.id == "sr-en" }
        val w = WordJson.parse("""{"key": "реч", "cyr": "реч", "meanings": ["word", "speech"]}""", srEn)!!
        assertTrue(finds(w, srEn, "speech", "en"))
        assertTrue(finds(w, srEn, "wor", "en"))
        assertTrue("Serbian Latin", finds(w, srEn, "reč", "sr"))
        assertTrue(finds(w, srEn, "ре", "sr"))
        assertFalse("an English word is not a Serbian one", finds(w, srEn, "word", "sr"))
        assertFalse(finds(w, srEn, "reč", "en"))
    }

    @Test
    fun bracesKeepTheWordsOfTheOtherLanguageInTheirOwnScript() {
        Prefs.latinFirst = true
        try {
            assertEquals("мн. pare (деньги)", Prefs.primary("{мн.} паре ({деньги})"))
            assertEquals("сказать — то же, что reći", Prefs.native("сказать — то же, что {рећи}"))
            switchTo("ru-sr")
            assertEquals("на мой взгляд = po mom mišljenju", Prefs.native("{на мой взгляд} = по мом мишљењу"))
            assertEquals("живот ili жизнь?", Prefs.native("{живот} или {жизнь}?"))
            assertEquals("gen. взгля́да", Prefs.primary("{ген}. взгля́да"))
            assertEquals("an unclosed brace is text", "{ničego", Prefs.native("{ничего"))
            Prefs.latinFirst = false
            assertEquals("на мой взгляд = по мом мишљењу", Prefs.native("{на мой взгляд} = по мом мишљењу"))
            assertEquals("ген. взгля́да", Prefs.primary("{ген}. взгля́да"))
            val w = WordJson.parse("""{"key": "cmp:живот-жизнь", "cyr": "живот · жизнь", "pos": "compare", "meanings": ["{живот} или {жизнь}?"]}""")!!
            assertTrue(finds(w, Decks.current, "жизнь", "ru"))
        } finally {
            Prefs.latinFirst = false
            switchTo("sr-ru")
        }
    }

    // A Latin letter next to a Cyrillic one, or fewer letters Serbian lacks than the text had (й
    // and ё come out as ĭ and ë): a Russian word turned into Latin.
    private val mixedScripts = Regex("""\p{IsLatin}\p{M}*\p{IsCyrillic}|\p{IsCyrillic}\p{M}*\p{IsLatin}""")
    private val russianOnly = Regex("[ыэъьяюёйщЫЭЪЬЯЮЁЙЩ]")

    private fun latinProblems(): List<String> = Repo.words.flatMap { w ->
        val native = w.meanings + w.examples.map { it.tr } + w.related.map { it.tr } + w.note + w.tips +
            listOfNotNull(w.cyr.takeIf { w.pos == "note" })
        val primary = listOf(w.forms) + w.examples.map { it.text } + listOfNotNull(w.cyr.takeIf { w.pos != "note" })
        (native.map { it to Prefs.native(it) } + primary.map { it to Prefs.primary(it) }).filter { (text, shown) ->
            mixedScripts.containsMatchIn(shown) || russianOnly.findAll(shown).count() != russianOnly.findAll(text).count()
        }.map { "${w.key}: ${it.second}" }
    }

    @Test
    fun theLatinSettingTurnsNoRussianWordIntoLatin() {
        Prefs.latinFirst = true
        try {
            assertEquals(emptyList<String>(), latinProblems())
            switchTo("ru-sr")
            assertEquals(emptyList<String>(), latinProblems())
        } finally {
            Prefs.latinFirst = false
            switchTo("sr-ru")
        }
    }

    @Test
    fun englishHasTwoPluralForms() {
        I18n.langOverride = "en"
        try {
            assertEquals("card", plural(1, "карточку", "карточки", "карточек"))
            assertEquals("cards", plural(3, "карточку", "карточки", "карточек"))
            assertEquals("Learn 5 cards", t("Учить %d %s", 5, plural(5, "карточку", "карточки", "карточек")))
        } finally {
            I18n.langOverride = null
        }
    }
}
