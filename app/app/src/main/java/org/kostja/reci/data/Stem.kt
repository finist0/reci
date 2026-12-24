package org.kostja.reci.data

import org.tartarus.snowball.SnowballStemmer
import org.tartarus.snowball.ext.danishStemmer
import org.tartarus.snowball.ext.dutchStemmer
import org.tartarus.snowball.ext.englishStemmer
import org.tartarus.snowball.ext.frenchStemmer
import org.tartarus.snowball.ext.germanStemmer
import org.tartarus.snowball.ext.italianStemmer
import org.tartarus.snowball.ext.norwegianStemmer
import org.tartarus.snowball.ext.portugueseStemmer
import org.tartarus.snowball.ext.russianStemmer
import org.tartarus.snowball.ext.spanishStemmer
import org.tartarus.snowball.ext.swedishStemmer
import org.tartarus.snowball.ext.turkishStemmer

// The Snowball stemmers (BSD, licenses/snowball-3.2.1.txt) of the languages an imported deck is
// searched by stems in: SearchCore.index. The same languages as web/v219/search.js STEMMERS and
// ReciCore Stem.swift; tests/search-imported.json "stems" keeps the three in step.
object Stem {
    // What makes a stemmer of the language of tag, by its primary subtag; null for a language
    // without one. A stemmer keeps the word it works on: one for each search, as two may run at
    // once.
    fun of(tag: String): (() -> (String) -> String)? {
        val make: () -> SnowballStemmer = when (tag.substringBefore('-')) {
            "da" -> ::danishStemmer
            "de" -> ::germanStemmer
            "en" -> ::englishStemmer
            "es" -> ::spanishStemmer
            "fr" -> ::frenchStemmer
            "it" -> ::italianStemmer
            "nl" -> ::dutchStemmer
            "no", "nb", "nn" -> ::norwegianStemmer
            "pt" -> ::portugueseStemmer
            "ru" -> ::russianStemmer
            "sv" -> ::swedishStemmer
            "tr" -> ::turkishStemmer
            else -> return null
        }
        return {
            val s = make()
            val stem: (String) -> String = { w ->
                s.setCurrent(w)
                s.stem()
                s.getCurrent()
            }
            stem
        }
    }
}
