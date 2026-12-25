package org.kostja.reci

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.kostja.reci.ui.SecondTap

// Which tap is the second of a double one: ./gradlew testDebugUnitTest --tests '*SecondTapTest'.
class SecondTapTest {
    private val place = Offset(100f, 200f)

    @Test
    fun onlyATapSoonAfterAStepAndNearItIsTheSecond() {
        val second = SecondTap()
        second.begins(0, place)
        assertFalse("no step yet", second.repeats(100, place, 24f))
        second.begins(1000, place)
        second.stepped()
        second.ends()
        val cases = listOf(
            Triple(1399L, place, true), Triple(1400L, place, false),
            Triple(1100L, place + Offset(16f, 16f), true), Triple(1100L, place + Offset(24f, 0f), false),
        )
        for ((at, where, dropped) in cases) assertEquals("$where at $at", dropped, second.repeats(at, where, 24f))
    }

    // Without a finger there is no place to be near.
    @Test
    fun aStepByAKeyDropsTheKeyPressedAgainButNoTouch() {
        val second = SecondTap()
        second.begins(1000)
        second.stepped()
        assertFalse(second.repeats(1100, place, 24f))
        assertEquals(listOf(true, false), listOf(1100L, 1400L).map(second::soon))
    }
}
