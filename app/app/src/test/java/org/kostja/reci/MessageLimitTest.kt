package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Test
import org.kostja.reci.ui.fitToLimit

// A message field over the server's limit keeps what fits of the inserted text, like maxlength,
// with the cursor after it.
class MessageLimitTest {
    @Test
    fun aShortEditPassesAsItIs() = assertEquals("abc" to 3, fitToLimit("ab", "abc", 4))

    @Test
    fun aLongPasteIntoAnEmptyFieldIsCutToTheLimit() = assertEquals("xxxx" to 4, fitToLimit("", "xxxxxx", 4))

    @Test
    fun typingIntoAFullFieldChangesNothing() {
        assertEquals("abcd" to 4, fitToLimit("abcd", "abcde", 4))
        assertEquals("abcd" to 2, fitToLimit("abcd", "abXcd", 4))
    }

    @Test
    fun aPasteInTheMiddleKeepsTheEndOfTheMessage() = assertEquals("abXYcd" to 4, fitToLimit("abcd", "abXYZcd", 6))

    @Test
    fun anEmojiIsNeverCutInHalf() = assertEquals("abc" to 3, fitToLimit("abc", "abc😀", 4))

    @Test
    fun aPasteOverASelectionReplacesIt() = assertEquals("aXYd" to 3, fitToLimit("abcd", "aXYZWd", 4))
}
