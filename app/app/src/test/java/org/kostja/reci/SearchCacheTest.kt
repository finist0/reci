package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.WordJson
import org.kostja.reci.ui.SearchCache
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The index of the search is made again for a patch of the dictionary and for another deck.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchCacheTest {
    private val fx = JSONObject(File("../../tests/search-decks.json").readText())

    private fun deck(id: String) = fx.getJSONArray("decks").let { a -> List(a.length()) { a.getJSONObject(it) } }
        .first { it.getString("id") == id }.let { Deck(id, it.getString("target"), it.getString("native"), "", "") }

    private fun words(d: Deck) = fx.getJSONObject("words").getJSONArray(d.id).let { a ->
        List(a.length()) { WordJson.parse(a.getJSONObject(it).toString(), d)!! }
    }

    @Test
    fun aPatchOfTheDictionaryOrAnotherDeckMakesANewIndex() {
        val sr = deck("sr-ru")
        val cards = words(sr)
        val ix = SearchCache.of(sr, cards, emptyList())
        assertSame("a search opened again searches at once", ix, SearchCache.peek(sr, cards, emptyList()))
        assertSame(ix, SearchCache.of(sr, cards, emptyList()))

        // A patch brings a new list of cards, equal or not.
        val patched = cards.toList()
        assertNull(SearchCache.peek(sr, patched, emptyList()))
        val again = SearchCache.of(sr, patched, emptyList())
        assertNotSame(ix, again)
        assertNull("the older index is gone", SearchCache.peek(sr, cards, emptyList()))

        val ru = deck("ru-sr")
        assertNull(SearchCache.peek(ru, patched, emptyList()))
        assertEquals(ru, SearchCache.of(ru, words(ru), emptyList()).deck)
    }
}
