package org.kostja.reci.data

// The setting "Затемнение карточки": how dark the tint of the winter card and pills is, 0..100.
// tests/glass-dim.json holds the same rule, which the iPhone app and the web version keep too.
object GlassDim {
    const val DEFAULT = 50
    const val MIN = 0
    const val MAX = 100

    // The share of its alpha a tint keeps at MIN.
    const val FLOOR = 0.35f

    // The alpha of a tint stop that has alpha a, at this value: below DEFAULT it is scaled
    // between FLOOR and 1, above it is pulled toward 1. At DEFAULT it is a itself, so the card
    // is as drawn before the setting. A value from an old backup is kept within the range.
    fun alpha(a: Float, value: Int): Float {
        val v = value.coerceIn(MIN, MAX)
        return if (v <= DEFAULT) a * (FLOOR + (1 - FLOOR) * v / DEFAULT) else a + (1 - a) * (v - DEFAULT) / (MAX - DEFAULT)
    }
}
