package org.kostja.reci.data

import kotlin.math.pow

// The setting "Матовость стекла": how much the picture of a winter theme is blurred under the card
// and the pills, 0..100. tests/glass.json holds the same rule, which the iPhone app and the web
// version keep too.
object Glass {
    const val DEFAULT = 20
    const val MIN = 0
    const val MAX = 100

    // The blur radius, in dp, at MAX.
    const val MAX_RADIUS = 24

    // The radius grows as the value to this power: a low value frosts little, the middle gives
    // a quarter of the largest radius, and no value looks more frosted than a higher one.
    const val CURVE = 2

    // 0 is no blur at all. A value from an old backup is kept within the range of the slider.
    fun radius(value: Int): Float = MAX_RADIUS * (value.coerceIn(MIN, MAX) / MAX.toFloat()).pow(CURVE)
}
