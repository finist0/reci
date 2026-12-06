package org.kostja.reci.ui

import androidx.compose.runtime.staticCompositionLocalOf
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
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

    fun primary(s: String) = Prefs.primary(s, deck)
    fun native(s: String) = Prefs.native(s, deck)
    fun headword(w: Word) = Prefs.headword(w, deck)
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
    fun forms(w: Word) = if (other != null) null else Forms.of(w)

    fun speak(text: String) = Speaker.speak(text, deck.target)
}

val LocalShown = staticCompositionLocalOf { Shown() }
