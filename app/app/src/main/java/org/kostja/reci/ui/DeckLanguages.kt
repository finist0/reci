package org.kostja.reci.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.kostja.reci.data.*
import java.text.Collator
import java.util.Locale

// The languages of a deck in the menus of My decks.
internal object DeckLanguages {
    // The choice of a language the list lacks, which a person then names.
    const val OTHER = "other"
    // Those met most.
    val COMMON = listOf("sr","ru","en","es","zh","de","fr","it","ja")
    val SIDES = listOf(DeckSide.LEARN to "Учу",DeckSide.FROM to "Перевод на")

    // All that the system has a name for, by that name. Kept, as naming hundreds of them takes a while.
    private var named: Pair<Locale,List<String>>? = null
    private fun all(locale: Locale): List<String> {
        named?.let { (of,tags) -> if (of == locale) return tags }
        val tags = (Locale.getISOLanguages().asSequence() + Locale.getAvailableLocales().asSequence().map { it.language })
            .filter { it.isNotEmpty() && it != "und" }.map(::languageIdentity).distinct()
            .map { it to Locale.forLanguageTag(it).getDisplayName(locale) }.filter { (tag,name) -> !tag.equals(name,true) }
            .distinctBy { it.second }.sortedWith(compareBy(Collator.getInstance(locale)) { it.second }).map { it.first }.toList()
        named = locale to tags
        return tags
    }

    // Those met most, those of one's own decks and then the others by their names.
    fun choices(own: List<String>, locale: Locale, other: Boolean = false): List<String> {
        val first = (COMMON + own).distinctBy(::languageIdentity)
        val known = first.mapTo(HashSet(),::languageIdentity)
        return first + (if (other) listOf(OTHER) else emptyList()) + all(locale).filter { it !in known }
    }

    fun label(tag: String) = when (tag) {
        "" -> t("Выберите язык")
        OTHER -> t("Языка нет в списке")
        else -> languageName(tag)
    }
}

internal fun pairText(pair: LanguagePair) = languageName(pair.learned) + " → " + languageName(pair.translation)

// The two languages of a deck in one row. An empty one is not chosen yet.
@Composable
internal fun LanguageRow(pair: LanguagePair, choices: List<String>, pick: (DeckSide,String) -> Unit) =
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for ((side,title) in DeckLanguages.SIDES) {
            val value = side.of(pair)
            // The one of the deck may be spelt otherwise than in the list.
            MenuColumn(t(title),"language:$side",choices.filter { languageIdentity(it) != languageIdentity(value) },value,
                DeckLanguages::label,Modifier.weight(1f)) { pick(side,it) }
        }
    }
