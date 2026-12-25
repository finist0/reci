package org.kostja.reci.ui

import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.reflect.KProperty
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.kostja.reci.data.*
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

// The text of a field as a property. The field and the app edit the one state: a field of a String
// keeps a copy of the text for the keyboard, which gets a pasted text only at the next frame, so an
// edit of a keyboard that attaches to the field before it takes the text away.
internal operator fun TextFieldState.getValue(owner: Any?, property: KProperty<*>): String = text.toString()
internal operator fun TextFieldState.setValue(owner: Any?, property: KProperty<*>, value: String) = setTextAndPlaceCursorAtEnd(value)

// A word list being made in My decks for one pair of languages, or the words to add to the deck of
// that id.
internal class ListDraft(val pair: LanguagePair, val deck: String? = null) {
    val nameField = TextFieldState()
    var name by nameField
    val textField = TextFieldState()
    var text by textField
    var rows by mutableStateOf(emptyList<SchoolList.Row>())

    fun retype(word: String, text: String) {
        rows = rows.map { if (it.word == word) SchoolList.retyped(it,text) else it }
    }
    fun remove(word: String) { rows = rows.filter { it.word != word } }
    fun fill(word: String, found: Wiktionary.Found) {
        rows = rows.map {
            if (it.word != word) it else it.copy(meanings = found.senses, example = found.example, exampleTr = found.exampleTr,
                note = "Wiktionary (CC BY-SA 4.0): " + found.url, origin = "wiki")
        }
    }
}

// The unsaved lists, a file for each pair and for each deck words are added to, so that a list
// outlives its screen and the process and never opens under another pair or deck. One thread reads
// and writes them in the order asked.
internal object ListDrafts {
    private val io = Executors.newSingleThreadExecutor()
    private val order = io.asCoroutineDispatcher()
    // Held while a list goes into the library and its draft is deleted: another My decks opened
    // meanwhile must not read the draft of a list about to be saved.
    val saving = Mutex()

    // The languages of a deck may change while its draft waits. A restored deck may have any id.
    private fun file(ctx: Context, pair: LanguagePair, deck: String?) =
        File(ctx.noBackupFilesDir,"list-drafts/" + (deck?.let { "deck_" + ImportLibrary.digest(it) } ?: (pair.learned + "_" + pair.translation)) + ".json")

    fun write(ctx: Context, d: ListDraft) {
        val name = d.name
        val text = d.text
        val rows = d.rows
        keep(file(ctx,d.pair,d.deck)) {
            JSONObject().put("name",name).put("text",text).put("rows",JSONArray(rows.map {
                JSONObject().put("word",it.word).put("meanings",JSONArray(it.meanings)).put("example",it.example)
                    .put("exampleTr",it.exampleTr).put("note",it.note).put("origin",it.origin)
            }))
        }
    }
    private fun keep(file: File, json: () -> JSONObject) = io.execute {
        val part = File(file.path + ".part")
        try {
            file.parentFile?.mkdirs()
            part.writeText(json().toString())
            part.renameTo(file)
        } catch (_: IOException) { part.delete() } // The disk is full: the last kept copy stays.
    }

    // The list left in this pair, or a new one: also for a file a power loss left empty or another
    // version wrote.
    suspend fun read(ctx: Context, pair: LanguagePair, deck: String? = null): ListDraft = saving.withLock {
        withContext(order) {
            try { parsed(file(ctx,pair,deck).readText(),ListDraft(pair,deck)) }
            catch (_: IOException) { ListDraft(pair,deck) }
            catch (_: JSONException) { ListDraft(pair,deck) }
        }
    }

    private fun parsed(text: String, d: ListDraft): ListDraft {
        val kept = JSONObject(text)
        val rows = kept.getJSONArray("rows")
        d.name = kept.getString("name")
        d.text = kept.getString("text")
        d.rows = List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            val meanings = r.getJSONArray("meanings")
            SchoolList.Row(r.getString("word"),List(meanings.length(),meanings::getString),r.getString("example"),
                r.getString("exampleTr"),r.getString("note"),r.getString("origin"))
        }
        return d
    }

    fun delete(ctx: Context, pair: LanguagePair, deck: String? = null) = io.execute { file(ctx,pair,deck).delete() }

    // What was typed elsewhere in My decks and not saved, one record at a time (ImportSession.typed).
    private fun typedFile(ctx: Context) = File(ctx.noBackupFilesDir,"list-drafts/typed.json")
    fun writeTyped(ctx: Context, typed: JSONObject) = keep(typedFile(ctx)) { typed }
    suspend fun readTyped(ctx: Context): JSONObject? = withContext(order) {
        try { JSONObject(typedFile(ctx).readText()) }
        catch (_: IOException) { null }
        catch (_: JSONException) { null }
    }
    fun deleteTyped(ctx: Context) = io.execute { typedFile(ctx).delete() }
}
