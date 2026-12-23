package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiNoteInfo
import org.kostja.reci.data.Word
import org.kostja.reci.data.t
import org.kostja.reci.ui.ImportedParts
import org.kostja.reci.ui.importedCard
import org.kostja.reci.ui.reportSent
import org.kostja.reci.ui.typeLine
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The report of an imported card sends only the parts the form still holds, and says which.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportedReportTest {
    private val w = Word("I:1", "a" + "\uD83D\uDE00".repeat(70), "", "imported", "", "", "", "", emptyList(), -1, "", 0,
        emptyList(), emptyList(), emptyList(), emptyList(), "", importedLearned = "sr", importedTranslation = "en")
    private val all = ImportedParts("t:" + "k".repeat(200), " Deck ", "deck.apkg", "Basic", "Front: x", rawOn = true)

    @Test
    fun theCardCarriesTheNoteKeyAndEveryPartLeftIn() {
        val card = importedCard(w, "parse", all)
        assertEquals(setOf("key", "word", "problem", "imported"), card.keys().asSequence().toSet())
        assertEquals("t:" + "k".repeat(118), card.getString("key"))
        // No half of a surrogate pair at the cut.
        assertEquals("a" + "\uD83D\uDE00".repeat(59), card.getString("word"))
        assertEquals(JSONObject().put("deck", "Deck").put("source", "deck.apkg").put("type", "Basic").put("raw", "Front: x").toString(),
            card.getJSONObject("imported").toString())
    }

    @Test
    fun anEmptiedPartAndAnUncheckedNoteStayBehind() {
        val few = ImportedParts(all.key, "  ", "", "Basic", "Front: x", rawOn = false)
        assertEquals("""{"type":"Basic"}""", importedCard(w, "other", few).getJSONObject("imported").toString())
        assertEquals(t("Вместе с сообщением уйдёт: %s.", listOf("картинка", "тип записи и поля", "слово карточки и начало её текста",
            "версия приложения, устройство и настройки").joinToString(", ") { t(it) }), reportSent(picture = true, snapshot = false, parts = few))
    }

    @Test
    fun theLineNamesEachPartThatGoes() {
        val parts = listOf("снимок карточки", "название колоды", "откуда колода", "тип записи и поля", "исходная запись",
            "слово карточки и начало её текста", "версия приложения, устройство и настройки")
        assertEquals(t("Вместе с сообщением уйдёт: %s.", parts.joinToString(", ") { t(it) }), reportSent(picture = true, snapshot = true, parts = all))
        // A deck with ids keys its cards by them, and the word and the key go with every report.
        assertEquals(t("Вместе с сообщением уйдёт: %s.", t("слово карточки и её ключ в колоде") + ", " + t("версия приложения, устройство и настройки")),
            reportSent(picture = false, snapshot = false, parts = ImportedParts("g:k", "", "", "", null, rawOn = true)))
    }

    @Test
    fun theTypeLineNamesTheFieldOfEachRole() {
        assertEquals("Basic · " + t("Слово") + ": Front, " + t("Перевод") + ": Back",
            typeLine(AnkiNoteInfo("Basic", listOf("Front", "Back", null, "", null), "")))
        assertEquals("", typeLine(null))
    }
}
