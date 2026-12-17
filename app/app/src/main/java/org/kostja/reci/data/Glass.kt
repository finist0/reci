package org.kostja.reci.data

import kotlin.math.pow

// The setting "Матовость стекла": how much the picture of a winter theme is blurred under the card
// and the pills, 0..100. tests/glass.json holds the same rule, which the iPhone app and the web
// version keep too.
object Glass {
    const val DEFAULT = 50
    const val MIN = 0
    const val MAX = 100

    // The blur radius, in dp, at MAX.
    const val MAX_RADIUS = 24

    // The radius, in dp, at the middle of the slider: a light frost, which most like; the halves
    // on either side of it each have the whole travel of their half of the slider.
    const val MIDDLE_RADIUS = 0.96f

    // Each half grows as the share of its travel to this power: the steps next to the middle and
    // to 0 are fine, and no value looks more frosted than a higher one.
    const val CURVE = 2

    // 0 is no blur at all. A value from an old backup is kept within the range of the slider.
    fun radius(value: Int): Float {
        val v = value.coerceIn(MIN, MAX)
        val mid = (MIN + MAX) / 2
        if (v <= mid) return MIDDLE_RADIUS * (v / mid.toFloat()).pow(CURVE)
        return MIDDLE_RADIUS + (MAX_RADIUS - MIDDLE_RADIUS) * ((v - mid) / (MAX - mid).toFloat()).pow(CURVE)
    }
}
