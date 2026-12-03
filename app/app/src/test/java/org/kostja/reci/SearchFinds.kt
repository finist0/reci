package org.kostja.reci

import org.kostja.reci.data.Deck
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Word

// Whether a search in the language dir finds the card w of the deck d.
internal fun finds(w: Word, d: Deck, query: String, dir: String) =
    SearchCore.run(listOf(SearchCore.index(d, listOf(w))), SearchCore.Settings(learn = d.target, dir = dir), query).any { "${d.id}:${w.key}" in it.hits }
