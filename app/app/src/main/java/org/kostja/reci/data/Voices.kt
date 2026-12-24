package org.kostja.reci.data

import java.util.Locale

// A voice of the speech engine as the choice of a voice for an imported deck sees it: its name,
// its language tag and whether it speaks on the device.
internal data class SystemVoice(val name: String, val tag: String, val local: Boolean)

// The voice for the words of an imported deck (tests/speech-voices.json): only one that speaks on
// the device, so that the text of the deck never goes to a speech server; the counterpart of
// web/v219/voices.js and ReciCore's Voices.swift.
internal object Voices {
    private data class Tag(val lang: String, val script: String?, val region: String?)

    private val cantonese = setOf("HK", "MO")

    // Croatian and Bosnian voices read Serbian in Latin letters.
    private val fallbacks = mapOf("sr" to listOf("hr", "bs"))

    // The region of a deck that names none, for the languages whose voices come in several accents.
    private val regions = mapOf("bn" to "BD", "de" to "DE", "en" to "US", "es" to "ES", "fr" to "FR", "nl" to "NL", "pt" to "BR")
    private val language = Regex("[a-z]{2,3}|[a-z]{5,8}")

    private fun parse(tag: String, wanted: Boolean): Tag {
        val parts = tag.replace('_', '-').split('-')
        val first = parts[0].lowercase(Locale.ROOT)
        var lang = if (first == "no") "nb" else languageIdentity(first)
        val rest = parts.drop(1)
        var script = rest.firstOrNull { it.length == 4 && it.all(Char::isLetter) }
            ?.lowercase(Locale.ROOT)?.replaceFirstChar { it.uppercaseChar() }
        var region = rest.firstOrNull { it.length == 2 && it.all(Char::isLetter) || it.length == 3 && it.all(Char::isDigit) }
            ?.uppercase(Locale.ROOT)
        // The Chinese of Hong Kong and Macau, and their voices, are Cantonese.
        if (lang == "zh" && region in cantonese) lang = "yue"
        // Chinese voices name a region, which tells their script; a deck of Chinese alone is simplified.
        if (lang == "zh") {
            script = script ?: if (region != null) (if (region == "TW") "Hant" else "Hans") else if (wanted) "Hans" else null
            if (wanted) region = region ?: if (script == "Hant") "TW" else "CN"
        }
        if (wanted) region = region ?: regions[lang]
        return Tag(lang, script, region)
    }

    // The voice picked and whether it reads Latin only, else null.
    fun pick(tag: String, voices: List<SystemVoice>): Pair<SystemVoice, Boolean>? {
        val want = parse(tag, true)
        if (!language.matches(want.lang) || want.lang == "und") return null
        val local = voices.filter { it.local }.map { it to parse(it.tag, false) }
        (listOf(want.lang) + fallbacks[want.lang].orEmpty()).forEachIndexed { i, lang ->
            // maxByOrNull keeps the first of equal ones.
            val best = local.filter { it.second.lang == lang }.maxByOrNull { (_, t) ->
                (if (want.script != null && t.script == want.script) 2 else 0) + (if (want.region != null && t.region == want.region) 1 else 0)
            }
            if (best != null) return best.first to (i > 0)
        }
        return null
    }
}

private val markup = Regex("\\u0006[^\\u001f]*\\u001f|[\\u0000-\\u0008\\u000e-\\u001f\\u007f]")
private val tagInText = Regex("<[^>]*>")
private val spaces = Regex("[\\s\\p{Z}]+")

// What is said of the headword of an imported card: up to the sense mark, without the
// other control characters and the target of a link they mark, a leftover tag as a space.
internal fun spokenHeadword(text: String) =
    text.substringBefore(SENSE_MARK).replace(markup, "").replace(tagInText, " ").replace(spaces, " ").trim()
