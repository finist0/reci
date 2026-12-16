package org.kostja.reci.data

import java.text.Normalizer

object Accents {
    private const val ACUTE = '́'
    private val stress = setOf('̏', '̑', '̀', '́')
    private const val LENGTH = '̄'
    private const val VOWELS = "аеиоурАЕИОУРяюыэёЯЮЫЭЁ"
    private const val LATIN_VOWELS = "aeiourAEIOUR"

    // The marks of full accentuation on a sample vowel, with their names for t().
    val legend = listOf(
        "а̏" to "краткое нисходящее",
        "а̀" to "краткое восходящее",
        "а̑" to "долгое нисходящее",
        "а́" to "долгое восходящее",
        "а̄" to "долгий безударный гласный",
    )

    // Keeps where the stress falls and drops its type and the length marks.
    fun placeOnly(acc: String): String {
        val sb = StringBuilder()
        for (ch in Normalizer.normalize(acc, Normalizer.Form.NFD)) {
            when (ch) {
                in stress -> sb.append(ACUTE)
                LENGTH -> {}
                else -> sb.append(ch)
            }
        }
        return Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    // Drops the marks of Cyrillic vowels and р only: the acute of ć or of Montenegrin с́ is part of the letter.
    fun strip(text: String): String = strip(text, VOWELS)

    // Text copied from a card, in either script: pasted elsewhere the marks only get in the way.
    fun copied(text: String): String = strip(text, VOWELS + LATIN_VOWELS)

    private fun strip(text: String, vowels: String): String {
        val s = Normalizer.normalize(text, Normalizer.Form.NFD)
        val sb = StringBuilder(s.length)
        var vowel = false
        for (ch in s) {
            val mark = ch in stress || ch == LENGTH
            if (!mark || !vowel) sb.append(ch)
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) vowel = ch in vowels
        }
        return if (sb.length == s.length) text else Normalizer.normalize(sb, Normalizer.Form.NFC)
    }

    // The line of forms of a card ("{ген}. човека; {мн}. људи") with the stress marks its formsAcc
    // gives: each word of the line that is an entry of formsAcc without its marks takes them. The
    // {...} parts are another language and stay as they are.
    fun withForms(forms: String, formsAcc: List<String>): String {
        if (formsAcc.isEmpty()) return forms
        val by = formsAcc.associateBy { strip(it) }
        return WORD_OR_BRACE.replace(forms) { m -> if (m.value[0] == '{') m.value else by[m.value] ?: m.value }
    }

    private val WORD_OR_BRACE = Regex("""\{[^}]*\}|[\p{L}\p{M}]+""")

    // Text with stress marks as the accent setting wants it: 0 as is, 1 the place only, 2 none.
    fun show(text: String, mode: Int) = when (mode) {
        0 -> text
        1 -> placeOnly(text)
        else -> strip(text)
    }
}
