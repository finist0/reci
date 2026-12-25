package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.LanguagePair
import org.kostja.reci.data.SchoolList
import org.kostja.reci.ui.ListDraft
import org.kostja.reci.ui.ListDrafts
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The unsaved word lists on disk: ./gradlew testDebugUnitTest --tests '*ListDraftTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ListDraftTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val ru = LanguagePair("sr", "ru")
    private val en = LanguagePair("sr", "en")

    private fun read(pair: LanguagePair) = runBlocking { ListDrafts.read(ctx, pair) }

    @Test
    fun aListIsReadBackWholeInItsOwnPairUntilItIsDeleted() {
        val made = listOf(
            SchoolList.Row("кућа", listOf("дом", "здание"), "Ово је [кућа].", "Это \"дом\".", "", "deck"),
            SchoolList.Row("pospanko", emptyList(), "", "", "", ""),
        )
        ListDrafts.write(ctx, ListDraft(ru).apply { name = "К пятнице"; text = "ђак\nмолим – пожалуйста"; rows = made })
        val kept = read(ru)
        assertEquals(ru, kept.pair)
        assertEquals("К пятнице", kept.name)
        assertEquals("ђак\nмолим – пожалуйста", kept.text)
        assertEquals(made, kept.rows)
        assertEquals(emptyList<SchoolList.Row>(), read(en).rows)

        kept.remove("pospanko")
        ListDrafts.write(ctx, kept)
        assertEquals(made.take(1), read(ru).rows)
        ListDrafts.delete(ctx, ru)
        val fresh = read(ru)
        assertEquals("", fresh.name + fresh.text)
        assertEquals(emptyList<SchoolList.Row>(), fresh.rows)
    }

    @Test
    fun theWordsForADeckAreKeptApartWhateverItsIdAndItsLanguages() {
        val decks = listOf("course", "../sr_ru", "a/b")
        ListDrafts.write(ctx, ListDraft(ru).apply { name = "К пятнице" })
        for (id in decks) ListDrafts.write(ctx, ListDraft(ru, id).apply { text = id })
        fun of(id: String) = runBlocking { ListDrafts.read(ctx, en, id) }
        for (id in decks) assertEquals(listOf(id, en, id), of(id).let { listOf(it.deck, it.pair, it.text) })
        assertEquals("К пятнице", read(ru).name)
        ListDrafts.delete(ctx, en, "course")
        assertEquals(listOf("", "a/b"), listOf(of("course").text, of("a/b").text))
    }

    // The words of a deck, its name or a message typed when My decks was left.
    @Test
    fun whatIsTypedElsewhereIsReadBackUntilItIsDeletedAndADamagedFileIsNone() {
        fun typed() = runBlocking { ListDrafts.readTyped(ctx) }?.toString()
        assertNull(typed())
        ListDrafts.write(ctx, ListDraft(ru).apply { name = "К пятнице" })
        for (name in listOf("Дорога", "Школа")) {
            val record = JSONObject().put("name", name)
            ListDrafts.writeTyped(ctx, record)
            assertEquals(record.toString(), typed())
        }
        File(ctx.noBackupFilesDir, "list-drafts/typed.json").writeText("{\"name\":\"Шко")
        assertNull(typed())
        ListDrafts.writeTyped(ctx, JSONObject())
        ListDrafts.deleteTyped(ctx)
        assertNull(typed())
        assertEquals("the draft of the list is apart", "К пятнице", read(ru).name)
    }

    @Test
    fun aDamagedFileGivesANewListWhichIsKeptAgain() {
        ListDrafts.write(ctx, ListDraft(ru).apply { name = "К пятнице" })
        assertEquals("К пятнице", read(ru).name)
        val file = File(ctx.noBackupFilesDir, "list-drafts/sr_ru.json")
        for (damaged in listOf("", "{\"name\":\"К пят", "{\"name\":\"К пятнице\",\"text\":\"\"}")) {
            file.writeText(damaged)
            val fresh = read(ru)
            assertEquals(damaged, "", fresh.name)
            fresh.name = "Снова"
            ListDrafts.write(ctx, fresh)
            assertEquals("Снова", read(ru).name)
        }
    }
}
