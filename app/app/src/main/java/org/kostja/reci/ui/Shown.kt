package org.kostja.reci.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.Word

// The deck of the cards a screen shows: the current one, or another deck held in OtherDecks for
// a card only looked at, one the search found in the deck searched along. Its texts, the cards
// its words link to and its voice go by that deck; the progress, the answers and the storage
// stay those of the current deck, which only a card of it may touch. A card of another deck has
// no reference and no table of forms: it links to neither.
class Shown(private val fixed: Deck? = null, val other: OtherDecks.Held? = null) {
    val deck: Deck get() = fixed ?: Decks.current

    // A card of another deck, only looked at.
    val looking: Boolean get() = other != null

    // braced: the parts in the other language kept in { }, for the marks of the search.
    fun primary(s: String, braced: Boolean = false) = Prefs.primary(s, deck, braced)
    fun native(s: String, braced: Boolean = false) = Prefs.native(s, deck, braced)
    fun headword(w: Word, braced: Boolean = false) = Prefs.headword(w, deck, braced)
    fun secondary(cyr: String) = Prefs.secondary(cyr, deck)
    fun linked(word: String, acc: String = "") = Prefs.linked(word, acc, deck, wordByCyr(word))

    fun word(key: String): Word? = if (other != null) other.byKey[key] else Repo.word(key)
    fun wordByCyr(cyr: String): Word? = if (other != null) other.byCyr[cyr] else Repo.wordByCyr(cyr)
    fun comparesFor(w: Word): List<Word> =
        if (other == null) Repo.comparesFor(w) else if (w.pos == "compare") emptyList() else other.compares[w.cyr].orEmpty().take(2)

    fun topic(id: String) = if (other != null) null else Grammar.topic(id)
    fun inlineLinkFor(w: Word): String? = if (other != null) null else Grammar.inlineLinkFor(w)
    fun formsLinksFor(w: Word): List<String> = if (other != null) emptyList() else Grammar.formsLinksFor(w)
    fun linksFor(w: Word): List<String> = if (other != null) emptyList() else Grammar.linksFor(w)
    // The table of forms is a screen of the current deck.
    fun hasTable(w: Word) = other == null && Forms.hasTable(w)

    fun speak(text: String) = Speaker.speak(text, deck.target)
}

val LocalShown = staticCompositionLocalOf { Shown() }

// What the search that opened a card or a topic looked for (Screen.Detail.found), marked on it;
// null elsewhere.
val LocalFound = staticCompositionLocalOf<String?> { null }

// The tag of a stretch of text marked as found, for the tests.
const val FOUND = "found"

// The languages of a text of a deck for SearchCore.marks: its own (own) first, then the other one
// of the deck, that of its parts in { }.
fun Deck.langsOf(own: String) = listOf(own, if (own == target) native else target)

// The language the search looked in, "" for both: the direction chosen for the pair searched,
// which a card of the deck searched along goes by too.
fun foundDir(): String = Decks.searched.let { SearchCore.effectiveDir(Prefs.searchDir, Prefs.searchByMeaning, it.target, it.native) }

// Marks in text what the search would find there (SearchCore.marks): folded as the search folds,
// at the start of a word, in the language and the direction the search looked in; a headword or
// a title (head) by any number of letters. langs: the language of the text, then that of its
// parts in the other one (Deck.langsOf); braced: the text with those parts in { }, as
// Prefs.native(braced) gives it, when it has any. The highlight colour behind it, and the tag
// FOUND.
fun AnnotatedString.Builder.markFound(found: String?, langs: List<String>, color: Color, head: Boolean = false, braced: String? = null) {
    if (found.isNullOrEmpty()) return
    for (r in SearchCore.marks(braced ?: toAnnotatedString().text, found, langs, head, foundDir(), Decks.searched.target)) {
        addStyle(SpanStyle(background = color), r.first, r.last + 1)
        addStringAnnotation(FOUND, "", r.first, r.last + 1)
    }
}

// A text of a card with what was searched marked, if it was opened from the search: shown in the
// language own, braced as markFound takes it.
@Composable
fun found(text: String, own: String, head: Boolean = false, braced: (() -> String)? = null): AnnotatedString {
    val q = LocalFound.current
    if (q.isNullOrEmpty()) return AnnotatedString(text)
    val langs = LocalShown.current.deck.langsOf(own)
    val color = LocalPalette.current.highlight
    val dir = foundDir()
    return remember(text, q, langs, color, head, dir) {
        buildAnnotatedString { append(text); markFound(q, langs, color, head, braced?.invoke()) }
    }
}

// A text of a card in the language learned (an example, a word), or in the user's (a
// translation, a note), from the card's text with its parts in { }: shown as the settings show it,
// with what was searched marked.
@Composable
fun foundPrimary(raw: String, head: Boolean = false): AnnotatedString {
    val sh = LocalShown.current
    return found(sh.primary(raw), sh.deck.target, head) { sh.primary(raw, true) }
}

@Composable
fun foundNative(raw: String, head: Boolean = false): AnnotatedString {
    val sh = LocalShown.current
    return found(sh.native(raw), sh.deck.native, head) { sh.native(raw, true) }
}
