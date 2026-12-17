package org.kostja.reci.data

// The setting "Затемнение карточки": how dark the tint of the winter card and pills is, 0..100.
// tests/glass-dim.json holds the same rule, which the iPhone app and the web version keep too.
object GlassDim {
    const val DEFAULT = 50
    const val MIN = 0
    const val MAX = 100

    // The share of its alpha a tint keeps at the middle of the range.
    const val MIDDLE = 0.61f

    // The alpha of a tint stop that has alpha a, at this value: none at MIN, so the card is clear
    // glass, MIDDLE of a at the middle, and from there straight up to opaque at MAX. A value from
    // an old backup is kept within the range.
    fun alpha(a: Float, value: Int): Float {
        val v = value.coerceIn(MIN, MAX)
        val mid = (MIN + MAX) / 2
        if (v <= mid) return a * MIDDLE * v / mid
        val t = (v - mid) / (MAX - mid).toFloat()
        return a * MIDDLE * (1 - t) + t
    }
}
