package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Test
import org.kostja.reci.ui.fitToLimit

// A message field over the server's limit keeps what fits of the inserted text, like maxlength.
class MessageLimitTest {
    @Test
    fun aShortEditPassesAsItIs() = assertEquals("abc", fitToLimit("ab", "abc", 4))

    @Test
    fun aLongPasteIntoAnEmptyFieldIsCutToTheLimit() = assertEquals("xxxx", fitToLimit("", "xxxxxx", 4))

    @Test
    fun typingIntoAFullFieldChangesNothing() {
        assertEquals("abcd", fitToLimit("abcd", "abcde", 4))
        assertEquals("abcd", fitToLimit("abcd", "abXcd", 4))
    }

    @Test
    fun aPasteInTheMiddleKeepsTheEndOfTheMessage() = assertEquals("abXYcd", fitToLimit("abcd", "abXYZcd", 6))

    @Test
    fun anEmojiIsNeverCutInHalf() = assertEquals("abc", fitToLimit("abc", "abc😀", 4))

    @Test
    fun aPasteOverASelectionReplacesIt() = assertEquals("aXYd", fitToLimit("abcd", "aXYZWd", 4))
}
