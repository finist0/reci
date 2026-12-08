package org.kostja.reci

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.ui.wordAt

// Which word of a card's text a finger is on, as the text lays it out on the device. A word broken
// over two lines at its hyphen (что-то, по-русски in the Russian decks) is no box over both lines.
// On a device or an emulator: ./gradlew connectedDebugAndroidTest.
@RunWith(AndroidJUnit4::class)
class WordHitTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val measurer = TextMeasurer(createFontFamilyResolver(ctx), Density(ctx), LayoutDirection.Ltr)

    private val text = "Мы долго говорили про что-то дом и сад, а потом ушли домой."
    private fun range(word: String) = text.indexOf(word).let { it until it + word.length }
    private val hyphened = range("что-то")
    private val words = listOf(hyphened to listOf("что-то"), range("дом") to listOf("дом"))

    // The text as wide as puts «что-» at the end of a line and «то» at the start of the next. A
    // word that fits on a line is moved whole, so this is a width where «что-» fills its line:
    // a long word with a hyphen at a large font on a card.
    private fun brokenAtTheHyphen(): TextLayoutResult {
        val hyphen = hyphened.first + 3
        // In pixels, from wide to as narrow as a word: a tablet of a lower density draws the word in
        // fewer of them than any phone.
        for (width in 1200 downTo 20) {
            val l = measurer.measure(text, TextStyle(fontSize = 17.sp), constraints = Constraints(maxWidth = width))
            val line = l.getLineForOffset(hyphened.first)
            if (l.getLineForOffset(hyphen) == line && l.getLineForOffset(hyphen + 1) == line + 1) return l
        }
        throw AssertionError("no width breaks «что-то» at its hyphen")
    }

    private fun middle(l: TextLayoutResult, i: Int) = l.getBoundingBox(i).center

    @Test
    fun aWordBrokenAtItsHyphenIsUnderTheFingerOnlyOnItsOwnLetters() {
        val l = brokenAtTheHyphen()
        for (i in hyphened) assertEquals("letter ${text[i]} of «что-то»", listOf("что-то"), wordAt(l, words, middle(l, i))?.first)
        val next = l.getLineForOffset(hyphened.last)
        // Every other letter of the line «то» starts and of the line before: none is «что-то». At
        // the width found the two lines may hold no other word; the test after the next is the
        // one that catches a box over both lines there.
        for (i in text.indices) {
            if (i in hyphened || text[i] == ' ' || l.getLineForOffset(i) !in next - 1..next) continue
            val hit = wordAt(l, words, middle(l, i))?.first
            assertTrue("a finger on «${text[i]}» at $i opens $hit", hit != listOf("что-то"))
        }
        // A word that opens a card of its own after it opens that card.
        assertEquals(listOf("дом"), wordAt(l, words, middle(l, range("дом").first + 1))?.first)
    }

    @Test
    fun theCardsOfAWordBrokenAtItsHyphenAreOfferedUnderItsPartOnTheLineTapped() {
        val l = brokenAtTheHyphen()
        val next = l.getLineForOffset(hyphened.last)
        val under = wordAt(l, words, middle(l, hyphened.last))?.second
        assertNotNull(under)
        assertEquals("under the line of «то»", l.getLineBottom(next), under!!.bottom, 1f)
        assertTrue("from «то», not the start of the line before", under.left <= l.getBoundingBox(hyphened.last - 1).left + 1f)
        assertTrue("no wider than «то»", under.right <= l.getBoundingBox(hyphened.last).right + 1f)
    }

    // Past the end of the line «что-» ends: no word there either.
    @Test
    fun aFingerPastTheEndOfALineIsOnNoWord() {
        val l = brokenAtTheHyphen()
        val line = l.getLineForOffset(hyphened.first)
        val end = l.getLineRight(line)
        val y = (l.getLineTop(line) + l.getLineBottom(line)) / 2
        if (end + 4f < l.size.width) assertEquals(null, wordAt(l, words, Offset(end + 4f, y)))
    }
}
