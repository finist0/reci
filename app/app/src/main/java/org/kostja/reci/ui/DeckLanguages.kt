package org.kostja.reci.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.kostja.reci.data.*
import java.text.Collator
import java.text.Normalizer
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
    fun choices(own: List<String>, locale: Locale): List<String> {
        val first = (COMMON + own).distinctBy(::languageIdentity)
        val known = first.mapTo(HashSet(),::languageIdentity)
        return first + all(locale).filter { it !in known }
    }

    fun label(tag: String) = when (tag) {
        "" -> t("Выберите язык")
        OTHER -> t("Языка нет в списке")
        else -> languageName(tag)
    }
}

// The search in the menus of languages, as web/v225/languages.js; tests/languages.json holds the
// cases. [names] are the tags with their names in the language of the interface, [ui].
internal class LanguageSearch(names: () -> List<Pair<String,String>>, private val ui: Locale) {
    // Of each tag its name, the language's own name and the code. Gathered once, by the first search.
    private val keys by lazy { names().map { (tag,name) -> Triple(tag,listOf(key(name),key(ownName(tag))),tag.lowercase(Locale.ROOT)) } }

    // Marks over letters do not count, and with the interface in Serbian neither does its script.
    private fun key(s: String) =
        Normalizer.normalize(if (ui.language == "sr") Translit.toLatin(s) else s,Normalizer.Form.NFD).replace(MARKS,"").lowercase(Locale.ROOT)

    // First the code itself, then the names that start with the text, then the rest.
    fun find(text: String): List<String> {
        val wanted = key(text.trim())
        val ranks = keys.groupBy({ (_,names,code) ->
            when {
                code == wanted -> 0
                names.any { it.startsWith(wanted) } -> 1
                names.any { wanted in it } || code.startsWith(wanted) -> 2
                else -> 3
            }
        },{ it.first })
        return (0..2).flatMap { ranks[it].orEmpty() }
    }

    private companion object {
        val MARKS = Regex("\\p{M}+")
        // The system names a language it does not speak in another one.
        val SPOKEN by lazy { Locale.getAvailableLocales().mapTo(HashSet()) { it.language } }
        fun ownName(tag: String) = Locale.forLanguageTag(tag).let { if (it.language in SPOKEN) it.getDisplayLanguage(it) else "" }
    }
}

internal fun pairText(pair: LanguagePair) = languageName(pair.learned) + " → " + languageName(pair.translation)

// The two languages of a deck in one row. An empty one is not chosen yet; `other` adds the entry for
// a language that the list lacks.
@Composable
internal fun LanguageRow(pair: LanguagePair, choices: List<String>, other: Boolean = false, pick: (DeckSide,String) -> Unit) {
    val ui = I18n.locale
    val search = remember(choices,ui,other) {
        MenuSearch(t("Найти язык"),t("Ничего не найдено"),if (other) DeckLanguages.OTHER else null,
            LanguageSearch({ choices.map { it to Locale.forLanguageTag(it).getDisplayName(ui) } },ui)::find)
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for ((side,title) in DeckLanguages.SIDES) {
            val value = side.of(pair)
            // The one of the deck may be spelt otherwise than in the list.
            MenuColumn(t(title),"language:$side",choices.filter { languageIdentity(it) != languageIdentity(value) },value,
                DeckLanguages::label,Modifier.weight(1f),search) { pick(side,it) }
        }
    }
}
