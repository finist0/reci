package org.kostja.reci.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

private const val AGAIN_MS = 400
private val NEAR = 24.dp

private val PRESSES = setOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar)

// The second tap of a double one, at the same place: after a step from a word still green it would
// pass a word nobody has seen, or answer the next question of an exercise. The times are those of
// the taps themselves, so a slow phone tells them apart as well.
class SecondTap {
    private var time = 0L
    // Where the finger lifts, while its tap is acted on. A key and a screen reader have no place.
    private var finger: Offset? = null
    private var stepTime: Long? = null
    private var stepPlace: Offset? = null

    fun begins(at: Long, place: Offset? = null) {
        time = at
        finger = place
    }

    fun ends() {
        finger = null
    }

    // The tap or the key acted on now has made a step.
    fun stepped() {
        stepTime = time
        stepPlace = finger
    }

    fun soon(at: Long) = stepTime?.let { at - it < AGAIN_MS } == true

    fun repeats(at: Long, place: Offset, near: Float) = soon(at) && stepPlace?.let { (place - it).getDistance() < near } == true
}

// On the root of a screen: such a tap reaches nothing in it.
fun Modifier.drops(second: SecondTap) = pointerInput(second) {
    awaitPointerEventScope {
        while (true) {
            for (c in awaitPointerEvent(PointerEventPass.Initial).changes) {
                if (c.changedToDown() && second.repeats(c.uptimeMillis, c.position, NEAR.toPx())) c.consume()
                if (c.changedToUpIgnoreConsumed()) second.begins(c.uptimeMillis, c.position)
            }
            awaitPointerEvent(PointerEventPass.Final)
            second.ends()
        }
    }
}.onPreviewKeyEvent {
    val at = it.nativeKeyEvent.eventTime
    val again = it.key in PRESSES && second.soon(at)
    if (!again) second.begins(at)
    again
}
