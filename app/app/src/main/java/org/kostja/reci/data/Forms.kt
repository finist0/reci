package org.kostja.reci.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

// A row of the seven cases in Forms.CASES order, each with its variants.
typealias FormRow = Map<String, List<String>>

// The forms of a Serbian noun, made from its card when they are shown: the gender, the word and
// the stems its "forms" gives (gen. посла, pl. послови). Words the rules get wrong come ready
// from assets/forms.json. The counterpart of web/js/forms.js and ReciCore's Forms.swift;
// tests/forms.json keeps the three in step.
object Forms {
    val CASES = listOf("nom", "gen", "dat", "acc", "voc", "ins", "loc")

    // collective: men named by a masculine in -а, counted with двојица, тројица, четворица.
    data class Count(val one: String, val few: String, val many: String, val collective: Boolean)

    data class Paradigm(
        val gender: String,
        val animate: Boolean,
        val irregular: Boolean,
        // The cell that shows what is irregular, as nom.pl (браћа of брат).
        val special: String?,
        // The plural is a collective noun (телад of теле).
        val pluralCollective: Boolean,
        val sg: FormRow?,
        val pl: FormRow?,
        // нов agreeing with the noun in each cell.
        val sgAdj: FormRow?,
        val plAdj: FormRow?,
        val count: Count?,
    )

    class Ready(val gender: String, val mark: Boolean, val special: String?, val sg: String?, val pl: String?, val agree: Map<String, String>)

    // The question of a case and the word that typically governs it, and both for a living being
    // where they differ: у новој кући but о новом брату, новом оловком but са новим братом.
    class Case(val q: String, val with: String, val qLiving: String?, val living: String?)

    // The words of a number in a row of the table: the word that governs the case, нов and the noun.
    data class Phrase(val before: String, val adj: String, val noun: String)

    // A row of the table of forms: a case, its question and the phrase in each number.
    data class TableRow(val case: String, val question: String, val sg: Phrase?, val pl: Phrase?)

    // The choices the norm leaves open, from "rules" of forms.json.
    class Rules(val aPluralAgree: String, val vocIca: String)

    class Data(
        val agree: Map<String, String>,
        val cases: Map<String, Case>,
        val rules: Rules,
        val irregular: Map<String, Ready>,
        val cells: Map<String, Map<String, String>>,
        val fleeting: Set<String>,
        val noOv: Set<String>,
        val ov: Set<String>,
        val sgOnly: Set<String>,
        val vocIco: Set<String>,
        val sibAnimate: Set<String>,
        val notPersons: Set<String>,
        val vocAlways: Set<String>,
        val hardC: Set<String>,
    ) {
        companion object {
            // The "nouns" of assets/forms.json.
            fun parse(json: String): Data {
                val o = JSONObject(json).getJSONObject("nouns")
                fun strings(name: String) = o.getJSONObject(name).let { m -> m.keys().asSequence().associateWith { m.getString(it) } }
                fun set(name: String) = o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                val irregular = o.getJSONObject("irregular").let { m ->
                    m.keys().asSequence().associateWith { k ->
                        val r = m.getJSONObject(k)
                        val agree = r.optJSONObject("agree")?.let { a -> a.keys().asSequence().associateWith { a.getString(it) } }
                        Ready(r.getString("gender"), r.optBoolean("mark", true), r.optString("special").ifEmpty { null }, r.optString("sg").ifEmpty { null },
                            r.optString("pl").ifEmpty { null }, agree ?: emptyMap())
                    }
                }
                val cells = o.getJSONObject("cells").let { m ->
                    m.keys().asSequence().associateWith { k -> m.getJSONObject(k).let { c -> c.keys().asSequence().associateWith { c.getString(it) } } }
                }
                val rules = strings("rules").let { Rules(it.getValue("aPluralAgree"), it.getValue("vocIca")) }
                val cases = o.getJSONObject("cases").let { m ->
                    m.keys().asSequence().associateWith { k ->
                        m.getJSONObject(k).let { c ->
                            Case(c.getString("q"), c.getString("with"), c.optString("qLiving").ifEmpty { null }, c.optString("living").ifEmpty { null })
                        }
                    }
                }
                return Data(strings("agree"), cases, rules, irregular, cells, set("fleeting"), set("noOv"), set("ov"),
                    set("sgOnly"), set("vocIco"), set("sibAnimate"), set("notPersons"), set("vocAlways"), set("hardC"))
            }
        }
    }

    // The stems of a card's "forms": words by tag (gen, pl, genPl, sg, dat, acc, ins, voc) and
    // what the bare labels say.
    class Hints {
        val words = mutableMapOf<String, List<String>>()
        var indecl = false
        var bare = false
        var sgOnly = false
        var gender: String? = null
        operator fun get(key: String) = words[key]
    }

    private const val VOWELS = "аеиоуАЕИОУ"
    private const val SOFT = "јљњћђчџшжц"
    private val VELAR = mapOf('к' to 'ц', 'г' to 'з', 'х' to 'с')
    private val PALATAL = mapOf('к' to 'ч', 'г' to 'ж', 'х' to 'ш', 'ц' to 'ч')
    private val VOICELESS = mapOf('б' to 'п', 'з' to 'с')
    // The instrumental of ствар, ноћ, смрт, мисао: стварју, ноћу, смрћу, мишљу.
    private val JOTATED = listOf("ст" to "шћ", "сл" to "шљ", "сн" to "шњ", "т" to "ћ", "д" to "ђ", "л" to "љ", "н" to "њ")
    private val TAGS = mapOf(
        "ген" to "gen", "gen" to "gen", "мн" to "pl", "pl" to "pl", "ед" to "sg", "sg" to "sg", "дат" to "dat", "dat" to "dat",
        "вин" to "acc", "acc" to "acc", "твор" to "ins", "instr" to "ins", "зв" to "voc", "вок" to "voc",
        "зват" to "voc", "voc" to "voc", "нескл" to "indecl", "неизм" to "indecl", "не склоняется" to "indecl", "не мења се" to "indecl",
        "indecl" to "indecl", "зб" to "coll", "собир" to "coll", "coll" to "coll", "collective" to "coll",
        "м" to "m", "m" to "m", "ж" to "f", "f" to "f", "ср" to "n", "n" to "n", "р" to "gender",
    )
    // Clusters that take no а between them in the gen. pl.: звезда, пошта, гошћа, грожђе.
    private val SPIRANT = Regex("(ст|зд|шт|жд|шћ|жђ|шц)$")
    private val INSERTED = Regex("(гњ|шњ|см|чм|[^р]в)$")
    private val BRACES = Regex("""\{[^}]*\}""")
    private val GRAM = Regex("""мн|pl|[.\s]""")
    private val FLEETING_AC = Regex("[^аеиоу]ац$")
    private val FLEETING_IZAM = Regex("[аи]зам$")
    private val ER = Regex("[еи]р$")
    private val LOAN_O = Regex("[^аеи]о$")
    private val FINAL_C = Regex("ц$")
    private val CLUSTER = Regex("(нт|кт|пт|ерт)$")
    private val DB = Regex("[дџ]б$")
    private val UNSIBILARIZED = Regex("([чћцт]к|зг|сх)$")
    private val FLEETING_VELAR = Regex("([^аеиоу])а([кгх])$")
    private val PLURAL_GRAM = Regex("(мн|pl)\\.?$")
    private val COLLECTIVE_E = Regex("[^аеиоу]е$")
    private val TAG = Regex("""^(?:\{([^}]+)\}|([a-z]+|не мења се))\.?\s*(?:/\s*)?""")
    private val PIECE = Regex(""",(?=\s*(?:\{|[a-z]+\.))""")
    private val BRACKET = Regex("""\(([^)]*)\)""")
    private val WORD = Regex("""^\p{L}+$""")
    private val EXTENDED = listOf("време", "име", "раме", "семе", "племе", "виме", "бреме", "теме")

    private fun isVowel(ch: Char?) = ch != null && ch in VOWELS
    // Vowels and the р that makes a syllable of its own (прст, врба).
    private fun vocalic(s: String, i: Int) =
        isVowel(s[i]) || (s[i] == 'р' && !isVowel(s.getOrElse(i - 1) { 'а' }) && !isVowel(s.getOrElse(i + 1) { 'а' }))
    private fun syllables(s: String) = s.indices.count { vocalic(s, it) }

    // к, г, х before -и: јунак -> јунаци; т and д go before the ц: тренутак -> тренуци.
    private fun sibilarized(stem: String): String {
        val to = VELAR[stem.last()] ?: return stem
        val s = stem.dropLast(1)
        return (if (stem.last() == 'к' && s.lastOrNull()?.let { it == 'т' || it == 'д' } == true) s.dropLast(1) else s) + to
    }

    // Two consonants close the stem and a vowel stands before them: девојк, but not дн or брд.
    private fun cluster(stem: String): Boolean {
        val n = stem.length
        return n > 2 && !isVowel(stem[n - 1]) && !isVowel(stem[n - 2]) && !vocalic(stem, n - 2) && (0 until n - 2).any { vocalic(stem, it) }
    }

    private fun inserted(stem: String) = stem.dropLast(1) + "а" + stem.last() + "а"

    // The stems a card's "forms" gives, by the tags before each: "{ген}. посла; {мн}. послови" or, in
    // the English deck, "gen. посла; pl. послови". A gen. after a pl. in the same part is the gen. pl.
    // A bracket with a word is a part of its own, (gen. чварака); one with labels only, (f.) or
    // ({собир}.), tells about the word before it and is dropped.
    fun hints(forms: String): Hints {
        val out = Hints()
        val parts = BRACKET.replace(Accents.strip(forms)) { m ->
            val inner = m.groupValues[1]
            if (inner.replace(BRACES, "").any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.CYRILLIC }) ";$inner;" else ""
        }
        for (part in parts.split(";")) {
            var plural = false
            for (piece in part.split(PIECE)) {
                val tags = mutableListOf<String>()
                var rest = piece.trim()
                while (true) {
                    val m = TAG.find(rest) ?: break
                    val tag = TAGS[m.groupValues[1].ifEmpty { m.groupValues[2] }] ?: break
                    tags += tag
                    rest = rest.substring(m.value.length)
                }
                if (tags.isEmpty()) continue
                if ("indecl" in tags) out.indecl = true
                if ("pl" in tags) plural = true
                val words = rest.split(',', '/').map { it.trim() }.filter { WORD.matches(it) && it != "only" }
                val key = if ("gen" in tags && plural) "genPl" else if ("pl" in tags) "pl" else tags[0]
                if (words.isEmpty()) {
                    // {мн}. alone: a plural word, {ж}. {р}. {мн}. with its gender; {зб}. or {ед}. {ч}.
                    // (sg. only): no plural.
                    if (key == "pl") out.bare = true
                    if (key == "coll" || key == "sg") out.sgOnly = true
                    tags.firstOrNull { it == "m" || it == "f" || it == "n" }?.let { if (out.gender == null) out.gender = it }
                    continue
                }
                if (key in listOf("coll", "m", "f", "n", "gender", "indecl")) continue
                for (t in if ("acc" in tags && key != "acc") listOf(key, "acc") else listOf(key)) out.words.putIfAbsent(t, words)
            }
        }
        return out
    }

    // A row of the ready tables: the seven cases in CASES order, variants joined by "/".
    private fun row(s: String): FormRow = s.split(" ").mapIndexed { i, f -> CASES[i] to f.split("/") }.toMap()

    private fun rowOf(vararg forms: List<String>): FormRow = CASES.zip(forms).toMap()

    private fun gender(gram: String): String? {
        val g = gram.replace(GRAM, "")
        return when {
            g.startsWith("м") || g.startsWith("m") -> "m"
            g.startsWith("ж") || g.startsWith("f") -> "f"
            g.startsWith("ср") || g.startsWith("n") -> "n"
            else -> null
        }
    }

    // A masculine without a gen. on its card: посао -> посл, пепео -> пепел, радио -> радиј, and the
    // fleeting а of -ац and -изам (странац -> странц, врабац -> врапц, читалац -> читаоц).
    private fun masculineStem(nom: String, data: Data): String? {
        if (nom.endsWith("ао")) return nom.dropLast(2) + "л"
        if (nom.endsWith("ео")) return nom.dropLast(1) + "л"
        if (nom.endsWith("ио")) return nom.dropLast(1) + "ј"
        if (isVowel(nom.last())) return null
        val fleeting = nom in data.fleeting || (FLEETING_AC.containsMatchIn(nom) && syllables(nom) > 1) ||
            FLEETING_IZAM.containsMatchIn(nom)
        if (!fleeting) return nom
        val before = nom[nom.length - 3]
        val end = nom.last()
        val moved = if (before == 'л') 'о' else if (end in "кцчћтпсшфх") VOICELESS[before] ?: before else before
        return nom.dropLast(3) + moved + end
    }

    // бог -> боже, писац -> пишче; посао -> после, but ауто stays; Енглезу; лекару and лекаре. Where
    // the change would lose a т or ч of the stem, the vocative is the nominative: патак, хрчак.
    private fun masculineVocative(stem: String, nom: String): List<String> {
        val ch = stem.last()
        if (isVowel(nom.last())) return listOf(if (ch == 'л' && stem != nom.dropLast(1)) stem + "е" else nom)
        PALATAL[ch]?.let { to ->
            val s = stem.dropLast(1)
            if (s.lastOrNull()?.let { it in "тч" } == true) return listOf(nom)
            return listOf((if (s.endsWith("с")) s.dropLast(1) + "ш" else s) + to + "е")
        }
        if (ch in SOFT || (nom[0].isUpperCase() && (nom.endsWith("ез") || nom.endsWith("уз")))) return listOf(stem + "у")
        if (stem.endsWith("ар") && syllables(stem) > 1) return listOf(stem + "у", stem + "е")
        if (ER.containsMatchIn(stem) && syllables(stem) > 1) return listOf(stem + "у")
        return listOf(stem + "е")
    }

    // -ом after a hard consonant, -ем after a soft one but -ом again after е (месецом, јежом) and on
    // a ц that keeps no fleeting а (блицом, плацом, but мудрацем); радио -> радиом.
    private fun masculineInstrumental(stem: String, nom: String, data: Data): String {
        if (nom.endsWith("ио")) return nom + "м"
        if (stem.last() !in SOFT) return stem + "ом"
        val dissimilated = stem.length > 1 && stem[stem.length - 2] == 'е' && !stem.endsWith("тељ")
        val c = stem.last() == 'ц' && (!stem.endsWith("ац") || nom in data.hardC)
        if (stem == nom && (dissimilated || c)) return stem + "ом"
        return stem + "ем"
    }

    private class Numbers(val sg: FormRow?, val pl: FormRow?, val agree: Map<String, String> = emptyMap(), val collective: Boolean = false)

    private fun masculine(nom: String, h: Hints, animate: Boolean, data: Data): Numbers? {
        val gen = h["gen"]?.first()
        if (gen != null && !gen.endsWith("а")) return null
        val stem = if (gen != null) gen.dropLast(1) else masculineStem(nom, data) ?: return null
        val sg = rowOf(
            listOf(nom), listOf(stem + "а"), listOf(stem + "у"), listOf(if (animate) stem + "а" else nom),
            h["voc"] ?: masculineVocative(stem, nom), h["ins"] ?: listOf(masculineInstrumental(stem, nom, data)),
            listOf(stem + "у"),
        )
        val pl = h["pl"]?.first()
        if (pl != null && pl.endsWith("а") && isVowel(nom.last())) {
            // евро, евра: the plural of a loanword in -о, declined and agreeing as a neuter one.
            val p = pl.dropLast(1)
            val plural = rowOf(listOf(pl), h["genPl"] ?: listOf(pl), listOf(p + "има"), listOf(pl), listOf(pl), listOf(p + "има"), listOf(p + "има"))
            return Numbers(sg, plural, mapOf("pl" to "n.pl"))
        }
        val base = when {
            pl != null -> {
                if (!pl.endsWith("и")) return otherPlural(pl)?.let { Numbers(sg, it.pl, mapOf("pl" to it.agree), it.collective) } ?: Numbers(sg, null)
                val p = pl.dropLast(1)
                if (p == sibilarized(stem)) stem else p
            }
            // авокадо, танго: some loanwords in -о make the plural in -а, others in -и.
            LOAN_O.containsMatchIn(nom) -> return Numbers(sg, null)
            nom.endsWith("анин") -> stem.dropLast(2)
            if (syllables(nom) == 1 || nom.endsWith("ао")) nom !in data.noOv else nom in data.ov ->
                if (stem.last() in SOFT) (if (nom in data.hardC) stem else stem.replace(FINAL_C, "ч")) + "ев" else stem + "ов"
            else -> stem
        }
        // момак, момка: the gen. pl. brings the а back, момака; агент -> агената.
        val fleeting = base == stem && stem != nom && !isVowel(nom.last())
        val genPl = when {
            fleeting -> nom + "а"
            base == stem && CLUSTER.containsMatchIn(base) -> inserted(base)
            else -> base + "а"
        }
        val many = sibilarized(base)
        return Numbers(sg, rowOf(
            listOf(many + "и"), h["genPl"] ?: listOf(genPl), listOf(many + "има"), listOf(base + "е"), listOf(many + "и"),
            listOf(many + "има"), listOf(many + "има"),
        ))
    }

    // Gen. pl. of a feminine in -а: кућа; after two consonants an а goes between them before к
    // (тачака, but наркоманки of a woman), in гњ, шњ, зм, см, чм, сн and before в (молитава, but
    // конзерви), elsewhere -и (вожњи, лампи); after -дб- both примедаба and примедби. The words
    // against it (сестара, оставки) are in "cells" of forms.json.
    private fun feminineGenPl(stem: String, person: Boolean = false): List<String> {
        if (DB.containsMatchIn(stem)) return listOf(inserted(stem), stem + "и")
        if (!cluster(stem) || SPIRANT.containsMatchIn(stem)) return listOf(stem + "а")
        val a = (stem.endsWith("к") && !person) || INSERTED.containsMatchIn(stem)
        return listOf(if (a) inserted(stem) else stem + "и")
    }

    // Dat. and loc. sg.: девојци, књизи; but мачки, тезги, психи, тетки, and a living being in -ка
    // (новинарки, баки) unless it is in sibAnimate (мајци); приповеци and приповетки.
    private fun aDative(nom: String, stem: String, animate: Boolean, data: Data): List<String> {
        val living = animate && stem.endsWith("к") && nom !in data.sibAnimate
        if (stem.endsWith("тк") && syllables(nom) > 2 && !living) return listOf(sibilarized(stem) + "и", stem + "и")
        val keep = UNSIBILARIZED.containsMatchIn(stem) || living
        return listOf((if (keep) stem else sibilarized(stem)) + "и")
    }

    private fun aDeclension(nom: String, h: Hints, masc: Boolean, animate: Boolean, data: Data): Numbers {
        val stem = nom.dropLast(1)
        val dat = h["dat"] ?: aDative(nom, stem, animate, data)
        // -ице for a woman (учитељице), -ицо for one said of men and women alike (кукавицо).
        val ica = nom.endsWith("ица") && syllables(nom) > 2 && nom !in data.vocIco
        val voc = stem + if (!masc && ica) data.rules.vocIca else "о"
        return Numbers(
            rowOf(
                listOf(nom), listOf(stem + "е"), dat, h["acc"] ?: listOf(stem + "у"),
                h["voc"] ?: listOf(voc), h["ins"] ?: listOf(stem + "ом"), dat,
            ),
            rowOf(
                listOf(stem + "е"), h["genPl"] ?: feminineGenPl(stem, animate), listOf(stem + "ама"), listOf(stem + "е"),
                listOf(stem + "е"), listOf(stem + "ама"), listOf(stem + "ама"),
            ),
        )
    }

    private fun jotated(stem: String): String {
        JOTATED.firstOrNull { stem.endsWith(it.first) }?.let { (from, to) -> return stem.dropLast(from.length) + to + "у" }
        if (stem.last() in "пбвмф") return stem + "љу"
        if (stem.last() in "ћђљњ") return stem + "у"
        return stem + "ју"
    }

    // ствар, мисао (мисли), со (соли): the i-declension.
    private fun iDeclension(nom: String, h: Hints): Numbers {
        val stem = h["gen"]?.first()?.dropLast(1) ?: if (nom.endsWith("ао")) nom.dropLast(2) + "л" else nom
        return Numbers(
            rowOf(
                listOf(nom), listOf(stem + "и"), listOf(stem + "и"), listOf(nom), listOf(stem + "и"),
                h["ins"] ?: listOf(jotated(stem)), listOf(stem + "и"),
            ),
            rowOf(
                listOf(stem + "и"), h["genPl"] ?: listOf(stem + "и"), listOf(stem + "има"), listOf(stem + "и"),
                listOf(stem + "и"), listOf(stem + "има"), listOf(stem + "има"),
            ),
        )
    }

    private class Other(val pl: FormRow, val agree: String, val collective: Boolean)

    // The plural a card gives that is another word, declined as itself: телад as a feminine on a
    // consonant, камење and дрвеће as a neuter in the singular, мачићи as a masculine plural. The first
    // two are collective nouns; collective says so.
    private fun otherPlural(pl: String): Other? {
        val s = pl.dropLast(1)
        return when {
            pl.endsWith("ад") -> Other(iDeclension(pl, Hints()).sg!!, "f", true)
            COLLECTIVE_E.containsMatchIn(pl) ->
                Other(rowOf(listOf(pl), listOf(s + "а"), listOf(s + "у"), listOf(pl), listOf(pl), listOf(s + "ем"), listOf(s + "у")), "n", true)
            pl.endsWith("ићи") ->
                Other(rowOf(listOf(pl), listOf(s + "а"), listOf(s + "има"), listOf(s + "е"), listOf(pl), listOf(s + "има"), listOf(s + "има")), "m.pl", false)
            else -> null
        }
    }

    // писмо -> писама, друштво -> друштава, but место -> места, поље -> поља.
    private fun neuterGenPl(stem: String) =
        listOf(if (cluster(stem) && !SPIRANT.containsMatchIn(stem) && stem.last() !in "јљњ") inserted(stem) else stem + "а")

    // село, поље, време (времена); теле (телета) and маче with the plural of another word, телад,
    // мачићи.
    private fun neuter(nom: String, h: Hints): Numbers? {
        val gen = h["gen"]?.first()
        if (gen != null && !gen.endsWith("а")) return null
        if (!nom.endsWith("о") && !nom.endsWith("е")) return null
        val pl = h["pl"]?.first()
        val other = if (pl != null && !pl.endsWith("а")) otherPlural(pl) else null
        val stem = gen?.dropLast(1) ?: when {
            EXTENDED.any { nom.endsWith(it) } -> nom.dropLast(1) + "ен"
            other != null -> nom.dropLast(1) + "ет"
            else -> nom.dropLast(1)
        }
        val extended = stem.length > nom.length - 1
        val sg = rowOf(
            listOf(nom), listOf(stem + "а"), listOf(stem + "у"), listOf(nom), listOf(nom),
            listOf(stem + if (!extended && nom.endsWith("е")) "ем" else "ом"), listOf(stem + "у"),
        )
        if (other != null) return Numbers(sg, other.pl, mapOf("pl" to other.agree), other.collective)
        if (if (pl != null) !pl.endsWith("а") else stem.endsWith("ет") && extended) return Numbers(sg, null)
        val many = pl?.dropLast(1) ?: stem
        return Numbers(sg, rowOf(
            listOf(many + "а"), h["genPl"] ?: neuterGenPl(many), listOf(many + "има"), listOf(many + "а"), listOf(many + "а"),
            listOf(many + "има"), listOf(many + "има"),
        ))
    }

    private class Plural(val gender: String, val pl: FormRow)

    // Pluralia tantum: новине, врата, сватови, груди. The gender comes from the card or, failing
    // that, from the ending; a plural in -и with the same gen. is a feminine one (чини).
    private fun pluralOnly(nom: String, h: Hints, g: String?): Plural? {
        val genPl = h["genPl"] ?: h["gen"]
        val stem = nom.dropLast(1)
        val gender = g ?: h.gender ?: if (nom.endsWith("и") && genPl?.first() == nom) "f" else mapOf('и' to "m", 'е' to "f", 'а' to "n")[nom.last()]
        fun pl(gen: List<String>, obl: String, acc: String) =
            Plural(gender!!, rowOf(listOf(nom), gen, listOf(obl), listOf(acc), listOf(nom), listOf(obl), listOf(obl)))
        if (gender == "f" && nom.endsWith("е")) return pl(genPl ?: feminineGenPl(stem), stem + "ама", nom)
        if (gender == "f" && nom.endsWith("и")) return pl(genPl ?: listOf(nom), stem + "има", nom)
        if (gender == "n" && nom.endsWith("а")) return pl(genPl ?: neuterGenPl(stem), stem + "има", nom)
        if (gender != "m" || !nom.endsWith("и") || (genPl == null && stem.last() in "цзс")) return null
        if (genPl == null) return pl(listOf(stem + "а"), stem + "има", stem + "е")
        // The gen. shows the stem the nominative sibilarized: чварци, чварака -> чварке; подаци,
        // података -> податке.
        val back = genPl.first().dropLast(1).replace(FLEETING_VELAR, "$1$2")
        return pl(genPl, stem + "има", (if (VELAR[back.last()] == stem.last()) back else stem) + "е")
    }

    private class Made(
        val gender: String, val sg: FormRow?, val pl: FormRow?,
        val agree: Map<String, String> = emptyMap(), val irregular: Boolean = false, val collective: Boolean = false,
        val special: String? = null, val pluralCollective: Boolean = false,
    )

    // нов agreeing with the noun in each cell: новог брата but нови град.
    private fun adjective(data: Data, key: String, anim: Boolean): FormRow {
        val r = row(data.agree.getValue(key))
        return if (anim) r + ("acc" to r.getValue("gen")) else r
    }

    private fun generated(gram: String, forms: String, nom: String, animate: Boolean, data: Data): Made? {
        val h = hints(forms)
        // божић, gen. Божића: the forms follow the case of the word.
        if (nom[0].isLowerCase()) h.words.replaceAll { _, v -> v.map { it.replaceFirstChar(Char::lowercaseChar) } }
        if (h.indecl) return null
        val g = gender(gram)
        val plural = PLURAL_GRAM.containsMatchIn(gram.trim()) || g == null || (!h.sgOnly && (h["sg"] != null ||
            (g == "f" && nom.endsWith("е")) || (g == "m" && nom.endsWith("и") && (h.bare || (h["genPl"] != null && h["pl"] == null)))))
        if (plural) {
            // близанци, sg. близанац: the plural of the singular, when it gives this word.
            val one = h["sg"]?.let { sg -> generated(mapOf('и' to "m", 'е' to "f", 'а' to "n")[nom.last()] ?: "", "", sg.first(), animate, data) }
            if (one?.pl?.get("nom")?.first() == nom) return Made(one.gender, null, one.pl, one.agree, collective = one.collective)
            val q = pluralOnly(nom, h, g) ?: return null
            return Made(q.gender, null, q.pl)
        }
        if (g == "m" && (nom.endsWith("а") || h["gen"]?.first()?.endsWith("е") == true)) {
            // тата, судија: declined as a feminine, agreeing as a masculine in the singular; туриста
            // has the plural of a masculine, туристи.
            val r = aDeclension(nom, h, true, animate, data)
            val p = h["pl"]?.first()?.takeIf { it.endsWith("и") }?.dropLast(1)
            val pl = if (p == null) r.pl else
                rowOf(listOf(p + "и"), listOf(p + "а"), listOf(p + "има"), listOf(p + "е"), listOf(p + "и"), listOf(p + "има"), listOf(p + "има"))
            val agree = mapOf("sg" to "m", "pl" to if (p == null) data.rules.aPluralAgree else "m.pl")
            return Made("m", r.sg, pl, agree, collective = animate && nom !in data.notPersons)
        }
        val r = when (g) {
            "m" -> masculine(nom, h, animate, data)
            "f" -> if (nom.endsWith("а")) aDeclension(nom, h, false, animate, data) else iDeclension(nom, h)
            else -> neuter(nom, h)
        } ?: return null
        val pl = if (h.sgOnly || nom in data.sgOnly) null else r.pl
        return Made(g, r.sg, pl, r.agree, pluralCollective = pl != null && r.collective)
    }

    // The paradigm of a noun card, or null where the rules cannot be trusted: an indeclinable, a
    // noun declined as an adjective (дежурни), a word of two, an ending the rules do not know. An
    // irregular word names its special cell (nom.pl of брат: браћа).
    // The card says whether the noun names a living being: only such a noun is called, so only it
    // gets a vocative, and the few others people are called by (душо, народе) in vocAlways.
    fun noun(pos: String, cyr: String, gram: String, forms: String, anim: Boolean, data: Data): Paradigm? {
        if (pos != "noun") return null
        val nom = Accents.strip(cyr)
        if (!WORD.matches(nom)) return null
        val ready = data.irregular[nom]
        val p = if (ready != null) {
            Made(ready.gender, ready.sg?.let(::row), ready.pl?.let(::row), ready.agree, irregular = ready.mark, special = ready.special)
        } else {
            generated(gram, forms, nom, anim, data) ?: return null
        }
        var sg = p.sg
        var pl = p.pl
        for ((cell, f) in data.cells[nom].orEmpty()) {
            val (c, num) = cell.split(".")
            if (num == "sg") sg = sg?.plus(c to f.split("/")) else pl = pl?.plus(c to f.split("/"))
        }
        // 1 кућа, 2-4 куће, 5 кућа: after 2-4 the form of the gen. sg. (града, куће, the nom. pl. of a
        // feminine too); men named by a masculine in -а take двојица, тројица, четворица and the gen. pl.
        // (двојица судија). A collective plural is counted with двоје, петоро: no forms here.
        val count = if (sg == null || pl == null || p.pluralCollective) null else
            Count(sg.getValue("nom")[0], (if (p.collective) pl else sg).getValue("gen")[0], pl.getValue("gen")[0], p.collective)
        val called = { r: FormRow? -> if (r == null || anim || nom in data.vocAlways) r else r + ("voc" to emptyList()) }
        return Paradigm(
            p.gender, anim, p.irregular, p.special, p.pluralCollective, called(sg), called(pl),
            called(sg?.let { adjective(data, p.agree["sg"] ?: p.gender, p.gender == "m" && anim) }),
            called(pl?.let { adjective(data, p.agree["pl"] ?: (p.gender + ".pl"), false) }),
            count,
        )
    }

    // The rows of the table a card shows: each case with its question and, in each number, the word
    // that typically governs the case, нов and the noun (без нове куће, у новој кући, о новом брату,
    // новом оловком but са новим братом); a living being has its own question and word where the
    // case gives them. No vocative row where the noun has none. A number the noun lacks is null.
    fun table(p: Paradigm, data: Data): List<TableRow> = CASES.mapNotNull { c ->
        val meta = data.cases.getValue(c)
        val before = if (p.animate) meta.living ?: meta.with else meta.with
        fun phrase(forms: FormRow?, adj: FormRow?): Phrase? {
            val f = forms?.get(c)?.takeIf { it.isNotEmpty() } ?: return null
            return Phrase(before, adj!!.getValue(c)[0], f.joinToString(" / "))
        }
        val sg = phrase(p.sg, p.sgAdj)
        val pl = phrase(p.pl, p.plAdj)
        if (sg == null && pl == null) null else TableRow(c, if (p.animate) meta.qLiving ?: meta.q else meta.q, sg, pl)
    }

    // The "adjectives" of assets/forms.json: the comparatives the rule of stem + -ији does not give
    // (variants joined by "/") with their sources, adjectives not compared, the adjectives in -и
    // with an adverb and those with a short form without one, possessives, the indefinite
    // nominative of an adjective in -и and the words the rules cannot decline.
    class AdjData(
        val comp: Map<String, List<String>>,
        val noComp: Set<String>,
        val adverb: Set<String>,
        val noAdverb: Set<String>,
        val possessive: Set<String>,
        val short: Map<String, String>,
        val noTable: Set<String>,
        // The nouns of the table: m, n, f -> singular and plural, and living, a living being.
        val table: Map<String, List<String>> = emptyMap(),
        val living: String = "",
    ) {
        companion object {
            fun parse(json: String): AdjData {
                val o = JSONObject(json).getJSONObject("adjectives")
                fun set(name: String) = o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                val comp = o.getJSONObject("comp").let { m -> m.keys().asSequence().associateWith { m.getJSONArray(it).getString(0).split("/") } }
                val short = o.getJSONObject("short").let { m -> m.keys().asSequence().associateWith { m.getString(it) } }
                val t = o.getJSONObject("table")
                val table = listOf("m", "n", "f").associateWith { g -> t.getJSONArray(g).let { a -> (0 until a.length()).map { a.getString(it) } } }
                return AdjData(comp, set("noComp"), set("adverb"), set("noAdverb"), set("possessive"), short, set("noTable"), table, t.getString("living"))
            }
        }
    }

    // What an adjective's "forms" gives first: the feminine and the neuter, "нова, ново"; labelled
    // forms may follow ("{сравн}. бољи", "{одр}. нови"), and an indeclinable has a label alone
    // ("{неизм}."), so it has none.
    data class AdjHints(val fem: String, val neut: String)

    // The forms of an adjective: the indefinite and the definite nom. sg. m. (short, long), the
    // definite cases of each gender in each number (sg.m.acc for a lifeless noun, accLiving for a
    // living being), the comparison and the adverb.
    data class Adjective(
        val short: String?,
        val long: String?,
        val possessive: Boolean,
        val sg: Map<String, FormRow>,
        val accLiving: List<String>,
        val pl: Map<String, FormRow>,
        val comp: List<String>?,
        val sup: List<String>?,
        val adverb: List<String>?,
        val adverbComp: List<String>?,
    )

    private val ADJ_PAIR = Regex("""^(\p{L}+), (\p{L}+)$""")
    private val SKI = Regex("(ски|чки|шки)$")

    fun adjHints(forms: String): AdjHints? {
        val first = Accents.strip(forms).replace("{", "").replace("}", "").split(";")[0].trim()
        return ADJ_PAIR.find(first)?.let { AdjHints(it.groupValues[1], it.groupValues[2]) }
    }

    // The endings of the definite declension after the stem (Klajn 6.3, table 9), in CASES order,
    // variants joined by "/": новог/новога, новом/новоме; after a soft consonant врућег/врућега,
    // врућем/врућему. The plural dat., ins. and loc. -има is said only without a noun: not shown.
    private val ADJ_HARD = mapOf("m" to "и ог/ога ом/оме и и им ом/оме", "n" to "о ог/ога ом/оме о о им ом/оме")
    private val ADJ_SOFT = mapOf("m" to "и ег/ега ем/ему и и им ем/ему", "n" to "е ег/ега ем/ему е е им ем/ему")
    private const val ADJ_F = "а е ој у а ом ој"
    private val ADJ_PL = mapOf("m" to "и их им е и им им", "n" to "а их им а а им им", "f" to "е их им е е им им")

    private fun declined(stem: String, endings: String): FormRow =
        endings.split(" ").mapIndexed { i, e -> CASES[i] to e.split("/").map { stem + it } }.toMap()

    // The forms of an adjective card, or null where the rules cannot be trusted: a card without its
    // feminine and neuter (an indeclinable, a word only of the feminine as трудна), a word in noTable.
    // The cases are those of the definite aspect, which alone is declined today; the indefinite one
    // is left only in the nom. sg. m. (and the acc. of a lifeless noun): short, "град је нов"
    // (Klajn 6.3.2). An adjective in -и has only the definite aspect (енглески, мали), a possessive
    // one only the indefinite nominative (мамин, but маминог).
    // Comparison: the comp list or the stem + -ији, the superlative with нај-; none for a possessive,
    // an adjective in noComp or one only definite unless comp names it. The adverb (Klajn 10.3) does
    // not follow the comparison: it is the neuter of an adjective with a short form (брзо, јавно)
    // unless noAdverb names it (златан); of one only definite, it is there only where the adverb list
    // names it, the masculine of one in -ски, -чки, -шки (енглески), else the neuter (лево, мало).
    // The adverb is compared where both it and the adjective are, with the comparative's neuter
    // (брже, мање; Klajn 10.6).
    fun adjective(pos: String, cyr: String, forms: String, data: AdjData): Adjective? {
        if (pos != "adj") return null
        val lemma = Accents.strip(cyr)
        val h = adjHints(forms)
        if (!WORD.matches(lemma) || h == null || !h.fem.endsWith("а") || lemma in data.noTable) return null
        val stem = h.fem.dropLast(1)
        val soft = h.neut.endsWith("е")
        if (h.neut != stem + if (soft) "е" else "о") return null
        val definiteOnly = lemma.endsWith("и")
        if (definiteOnly && lemma != stem + "и") return null
        val possessive = lemma in data.possessive
        val e = if (soft) ADJ_SOFT else ADJ_HARD
        var m = declined(stem, e.getValue("m"))
        if (possessive) m = m + listOf("nom" to listOf(lemma), "acc" to listOf(lemma), "voc" to listOf(lemma))
        val sg = mapOf("m" to m, "n" to declined(stem, e.getValue("n")), "f" to declined(stem, ADJ_F))
        val pl = listOf("m", "n", "f").associateWith { declined(stem, ADJ_PL.getValue(it)) }
        val comp = data.comp[lemma] ?: if (possessive || definiteOnly || lemma in data.noComp) null else listOf(stem + "ији")
        val adverb = when {
            possessive -> null
            definiteOnly -> if (lemma in data.adverb) listOf(if (SKI.containsMatchIn(lemma)) lemma else h.neut) else null
            else -> if (lemma in data.noAdverb) null else listOf(h.neut)
        }
        return Adjective(
            short = if (definiteOnly) data.short[lemma] else lemma,
            long = if (possessive) null else stem + "и",
            possessive = possessive, sg = sg, accLiving = m.getValue("gen"), pl = pl,
            comp = comp, sup = comp?.map { "нај$it" },
            adverb = adverb,
            adverbComp = if (adverb == null) null else comp?.map { it.dropLast(1) + "е" },
        )
    }

    // The "verbs" of assets/forms.json: the auxiliaries, the ready tables (each row the cells joined
    // by ", ", variants by "/", "-" for none), the verbs made of a ready one with a prefix, the
    // negated presents, and the lists of the imperatives, of the stems of the l-participle and of
    // the aorist the rules do not give, with their sources, and of the verbs with no imperative.
    class VerbData(
        val aux: Map<String, List<String>>,
        val irregular: Map<String, Map<String, Any>>,
        val prefixed: Map<String, String>,
        val neg: Map<String, String>,
        val imperative: Map<String, List<String>>,
        val noImperative: Set<String>,
        val lp: Map<String, List<String>>,
        val aor: Map<String, List<String>>,
        // The pronoun of each person, and the words a perfective present is said after.
        val persons: List<String> = emptyList(),
        val after: List<String> = emptyList(),
    ) {
        companion object {
            fun parse(json: String): VerbData {
                val o = JSONObject(json).getJSONObject("verbs")
                fun set(name: String) = o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                fun strings(name: String) = o.getJSONObject(name).let { m -> m.keys().asSequence().associateWith { m.getString(it) } }
                fun listed(name: String) = o.getJSONObject(name).let { m -> m.keys().asSequence().associateWith { m.getJSONArray(it).getString(0).split("/") } }
                val irregular = o.getJSONObject("irregular").let { m ->
                    m.keys().asSequence().associateWith { k -> m.getJSONObject(k).let { t -> t.keys().asSequence().associateWith { t.get(it) } } }
                }
                return VerbData(strings("aux").mapValues { it.value.split(", ") }, irregular, strings("prefixed"), strings("neg"),
                    listed("imperative"), set("noImperative"), listed("lp"), listed("aor"),
                    o.getString("persons").split(", "), o.getString("after").split(", "))
            }
        }
    }

    // What a verb's "forms" gives first: the 1st sg. and the 3rd pl. of the present ("радим, раде"),
    // or for a verb only of the 3rd person its 3rd sg. (sg3) and the 3rd pl. where given; lp: the
    // l-participle a label gives ("{прош}. рекао", "past рекао").
    data class VerbHints(val sg1: String?, val pl3: String?, val sg3: String?, val lp: String?)

    // The forms of a verb, each a list of variants: the persons 1sg 2sg 3sg 1pl 2pl 3pl; lp the
    // l-participle m. f. n. sg., m. f. n. pl.; imp 2sg 1pl 2pl. A verb only of the 3rd person
    // (third) has empty lists in the other persons.
    data class Verb(
        val aspect: String,
        val reflexive: Boolean,
        val third: Boolean,
        val irregular: Boolean,
        val pres: List<List<String>>,
        val lp: List<List<String>>,
        val fut: List<List<String>>,
        val imp: List<List<String>>?,
        val impNeg: List<String>?,
        val adv: List<String>?,
        val aor: List<List<String>>?,
        val presPf: List<List<String>>?,
        val neg: List<List<String>>?,
    )

    private val THIRD_BEFORE = Regex("""^(3 л\.|3rd pers\.|безл\.:|impers\.:)\s*""")
    private val ANY_BRACKET = Regex("""\s*\([^)]*\)""")
    private val SE_END = Regex("""\s+се$""")
    private val PAST = Regex("""^(?:прош\.|past)\s+(\p{L}+)(?:\s+се)?$""")
    private val VOWEL_TI = Regex("[аеиоу]ти$")
    private val CONSONANT_TI = Regex("(сти|ћи)$")
    private val J_AFTER_VOWEL = Regex("ј[уе]$")
    private val SYLLABIC_R = Regex("[^аеиоу]р$")
    private val PALATAL_AOR = mapOf('к' to 'ч', 'г' to 'ж', 'х' to 'ш')

    fun verbHints(forms: String): VerbHints? {
        val parts = Accents.strip(forms).replace("{", "").replace("}", "").split(";").map { it.trim() }
        val first = ANY_BRACKET.replace(THIRD_BEFORE.replace(parts[0], ""), "").trim()
        val words = first.split(",").map { SE_END.replace(it.trim(), "") }
        val lp = parts.drop(1).firstNotNullOfOrNull { PAST.find(it)?.groupValues?.get(1) }
        fun one(s: String?) = s?.takeIf { WORD.matches(it) }
        if (words.size == 2 && words[0].endsWith("м")) return if (one(words[0]) != null && one(words[1]) != null) VerbHints(words[0], words[1], null, lp) else null
        // деси се; боли, боле; захладни, захладнело је: the 3rd sg. ends in a vowel (могу, хоћу and
        // свиђа ми are none), and a second form is the 3rd pl. only as one word of the present, not the
        // past.
        val pl3 = one(words.getOrNull(1))?.takeIf { !it.endsWith("о") }
        return one(words[0])?.takeIf { it.last() in "аеи" }?.let { VerbHints(null, pl3, it, lp) }
    }

    private fun cells(s: String) = s.split(",").map { c -> c.trim().let { if (it == "-") emptyList() else it.split("/") } }

    // The stem of the past and the aorist of a verb in -сти or -ћи: the 3rd pl. without -у, and
    // without the н of -нем (падну -> пад, стигну -> стиг; Klajn 9.6.2.1, 9.8.1).
    private fun consonantStem(pl3: String, sg1: String): String {
        val b = pl3.dropLast(1)
        return if (b.endsWith("н") && sg1.endsWith("нем")) b.dropLast(1) else b
    }

    // The l-participle from its stem: -о after a vowel or the р that makes a syllable (умр-о), -ао
    // after a consonant, and бо of бости (*бо-о); the other genders and numbers with -ла, -ло, -ли,
    // -ле, -ла (Klajn 9.8.1, 9.11.2.1).
    private fun participle(stem: String): List<String> {
        val m = if (isVowel(stem.last())) (if (stem.last() == 'о') stem else stem + "о") else if (SYLLABIC_R.containsMatchIn(stem)) stem + "о" else stem + "ао"
        return listOf(m, stem + "ла", stem + "ло", stem + "ли", stem + "ле", stem + "ла")
    }

    // The stems of the l-participle (Klajn 9.8.1), the masculine's and the others': the infinitive
    // without -ти where a vowel ends it (писа-о, виде-о, but умре -> умр-о where the present has
    // -рем); otherwise the 3rd pl. without -у and without the т or д before it (плет-у -> пле-о,
    // пад-ну -> па-о), but -раст-ао, -рас-ла.
    private fun lpStems(inf: String, sg1: String, pl3: String?, data: VerbData): List<Pair<String, String>>? {
        data.lp[inf]?.let { l -> return l.map { it to it } }
        if (VOWEL_TI.containsMatchIn(inf)) {
            val b = inf.dropLast(2)
            val s = if (sg1.endsWith("рем") && b.endsWith("ре")) b.dropLast(1) else b
            return listOf(s to s)
        }
        if (!CONSONANT_TI.containsMatchIn(inf) || pl3 == null) return null
        if (pl3.dropLast(1).endsWith("раст")) return listOf(pl3.dropLast(1) to pl3.dropLast(2))
        val b = consonantStem(pl3, sg1)
        val s = if (b.endsWith("д") || b.endsWith("т")) b.dropLast(1) else b
        return listOf(s to s)
    }

    // The aorist (Klajn 9.6.2): a stem on a vowel takes -х, -, -, -смо, -сте, -ше (урадих, уради);
    // one on a consonant, of a verb in -сти or -ћи, -ох, -е, -е, -осмо, -осте, -оше with к, г, х
    // turned to ч, ж, ш before -е (рекох, рече; стигох, стиже).
    private fun aorist(stem: String): List<String> {
        if (isVowel(stem.last())) return listOf("х", "", "", "смо", "сте", "ше").map { stem + it }
        val pal = stem.dropLast(1) + (PALATAL_AOR[stem.last()] ?: stem.last()) + "е"
        return listOf(stem + "ох", pal, pal, stem + "осмо", stem + "осте", stem + "оше")
    }

    private fun aoristStems(inf: String, sg1: String, pl3: String?, data: VerbData): List<String>? {
        data.aor[inf]?.let { return it }
        if (VOWEL_TI.containsMatchIn(inf)) return listOf(inf.dropLast(2))
        if (CONSONANT_TI.containsMatchIn(inf) && pl3 != null) return listOf(consonantStem(pl3, sg1))
        return null
    }

    // The imperative from the 3rd pl. (Klajn 9.5.1): -ју or -је (always after a vowel) give -ј (чекају ->
    // чекај, броје -> број), all others the stem with -и (пишу -> пиши, мисле -> мисли), and a 3rd pl.
    // in -у turns к, г, х to ц, з, с (пеку -> пеци; Klajn 9.5.1.1), but пишке -> пишки. The list gives the ones the length of a vowel decides (гаје -> гаји) and the
    // double ones (седи, седни).
    private fun imperative(inf: String, pl3: String, data: VerbData): List<List<String>> {
        val two = data.imperative[inf]
            ?: if (J_AFTER_VOWEL.containsMatchIn(pl3)) listOf(pl3.dropLast(1))
            else listOf(pl3.dropLast(2) + pl3[pl3.length - 2].let { c -> if (pl3.endsWith("у")) VELAR[c] ?: c else c } + "и")
        return listOf(two, two.map { it + "мо" }, two.map { it + "те" })
    }

    private fun aspectOf(gram: String) = when (gram.replace(Regex("\\s"), "")) {
        "двувид.", "impf./pf." -> "both"
        "сов.", "pf." -> "pf"
        "несов.", "impf." -> "impf"
        else -> null
    }

    private class ReadyVerb(
        val mark: Boolean, val pres: List<List<String>>?, val presPf: List<List<String>>?, val lp: List<List<String>>?,
        val fut: List<List<String>>?, val imp: List<List<String>>?, val adv: List<String>?, val aor: List<List<String>>?,
    )

    // The ready table of an irregular verb, or of one made from it with a prefix (продати from дати,
    // појести from јести): the prefix goes before each form.
    private fun readyTable(inf: String, data: VerbData): ReadyVerb? {
        val base = if (inf in data.irregular) inf else data.prefixed[inf] ?: return null
        val t = data.irregular[base] ?: return null
        val pre = inf.dropLast(base.length)
        // A row of dashes is none: no imperative of моћи.
        fun rows(k: String) = (t[k] as? String)?.takeIf { s -> s.any { it != '-' && it != ',' && !it.isWhitespace() } }
            ?.let { s -> cells(s).map { c -> c.map { pre + it } } }
        return ReadyVerb(t["mark"] != false, rows("pres"), rows("presPf"), rows("lp"), rows("fut"), rows("imp"), rows("adv")?.get(0), rows("aor"))
    }

    private fun only3(cells: List<List<String>>) = cells.mapIndexed { i, c -> if (i == 2 || i == 5) c else emptyList() }

    // The forms of a verb card, or null where the rules cannot be trusted: no present on the card
    // (могу needs a table), a verb said with a dative pronoun (свиђа ми се), a word of two. A reflexive verb's forms come without се (reflexive says where it goes). pres: the
    // present from the stems of the card; fut: the future, fused (радићу, пашћу with с -> ш, Klajn
    // 9.6.6.1) or of two words after -ћи (доћи ћу); imp: none in noImperative nor of -авати, -ајем
    // (Klajn 9.11.1.6, n. 46); impNeg: "не ради, немој радити" for an imperfective, "немој урадити"
    // for a perfective (Klajn 9.5.1.3); adv: the present adverb, of an imperfective only (Klajn
    // 9.8.3); aor: the aorist, of a perfective only (Klajn 9.6.2). A verb only of the 3rd person
    // has those persons and no imperative nor adverb; its 3rd pl. only where the card gives it.
    fun verb(pos: String, cyr: String, gram: String, forms: String, data: VerbData): Verb? {
        if (pos != "verb") return null
        val word = Accents.strip(cyr)
        val reflexive = word.endsWith(" се")
        val inf = word.removeSuffix(" се")
        val aspect = aspectOf(gram)
        if (!WORD.matches(inf) || aspect == null) return null
        val ready = readyTable(inf, data)
        val h = verbHints(forms)
        var pres: List<List<String>>
        val lp: List<List<String>>
        var fut: List<List<String>>
        val imp: List<List<String>>?
        var aor: List<List<String>>?
        var adv: List<String>?
        val third: Boolean
        if (ready != null) {
            third = false
            pres = ready.pres!!
            lp = ready.lp!!
            fut = ready.fut!!
            imp = ready.imp
            aor = ready.aor
            adv = ready.adv
        } else {
            h ?: return null
            third = h.sg1 == null
            val sg1 = h.sg1 ?: (h.sg3 + "м")
            // A verb only of the 3rd person in -ем without its 3rd pl. on the card has it from the 3rd
            // sg. (преде -> преду, Klajn 9.6.1); a stem of the past or the aorist may need it.
            val pl3 = h.pl3 ?: if (sg1.endsWith("ем")) sg1.dropLast(2) + "у" else null
            val st = sg1.dropLast(1)
            pres = listOf(listOf(sg1), listOf(st + "ш"), listOf(st), listOf(st + "мо"), listOf(st + "те"), listOfNotNull(pl3))
            val stems = lpStems(inf, sg1, pl3, data) ?: return null
            lp = (0 until 6).map { i -> stems.map { (m, rest) -> participle(if (i == 0) m else rest)[i] } }
            val fb = if (inf.endsWith("ћи")) null else inf.dropLast(2).let { if (it.endsWith("с")) it.dropLast(1) + "ш" else it }
            fut = data.aux.getValue("future").map { a -> listOf(if (fb != null) fb + a else "$inf $a") }
            val noImp = third || inf in data.noImperative || (inf.endsWith("авати") && sg1.endsWith("ајем"))
            imp = if (noImp || pl3 == null) null else imperative(inf, pl3, data)
            adv = pl3?.let { listOf(it + "ћи") }
            aor = aoristStems(inf, sg1, pl3, data)?.let { st2 -> (0 until 6).map { i -> st2.map { aorist(it)[i] } } }
            if (third) {
                pres = only3(pres)
                fut = only3(fut)
                aor = aor?.let(::only3)
                if (h.pl3 == null) {
                    pres = pres.mapIndexed { i, c -> if (i == 5) emptyList() else c }
                    fut = fut.mapIndexed { i, c -> if (i == 5) emptyList() else c }
                    aor = aor?.mapIndexed { i, c -> if (i == 5) emptyList() else c }
                }
            }
        }
        if (aspect == "pf" || third) adv = null
        if (aspect == "impf") aor = null
        val se = if (reflexive) " се" else ""
        // немати, the negation of имати itself (its present heads the neg row of имати), is not negated.
        val negative = ready == null && data.neg.values.any { it.split(",")[0] == h?.sg1 }
        // имати is negated by немати: немај, not не имај, made from the 3rd pl. of its negated present.
        val not = data.neg[inf]?.takeIf { ready == null }?.let { imperative(inf, cells(it)[5][0], data)[0][0] }
        val impNeg = imp?.takeIf { !negative }?.let { if (aspect == "pf") listOf("немој$se $inf") else listOf("${not ?: "не ${it[0][0]}"}$se", "немој$se $inf") }
        return Verb(aspect, reflexive, third, ready?.mark == true, pres, lp, fut, imp, impNeg, adv, aor, ready?.presPf, data.neg[inf]?.let(::cells))
    }

    // The perfect or the conditional of a verb (kind "perfect" or "conditional" of aux in forms.json):
    // in each person the l-participle of each gender with the auxiliary, two genders in the 1st person
    // and three in the others (Klajn 9.5.2, 9.6.4): радио сам, радила сам; радио би, радила би, радило би.
    // A reflexive verb has се after the auxiliary, and in the 3rd sg. of the perfect instead of it:
    // смејао сам се, but смејао се (Klajn 9.6.4). Variants of the participle follow one another
    // within a gender. A verb only of the 3rd person has those persons.
    fun compound(v: Verb, kind: String, data: VerbData): List<List<String>> {
        val se = if (v.reflexive) " се" else ""
        return data.aux.getValue(kind).mapIndexed { i, a ->
            val at = if (i < 3) 0 else 3
            val genders = if (i == 0 || i == 3) listOf(0, 1) else listOf(0, 1, 2)
            if (v.third && (i % 3 != 2 || v.pres[i].isEmpty())) emptyList()
            else genders.flatMap { g -> v.lp[at + g].map { p -> if (kind == "perfect" && v.reflexive && i == 2) "$p се" else "$p $a$se" } }
        }
    }

    // --- Tables of an adjective and a verb, the rows the screens show ---

    private val TABLE_CASES = listOf("nom", "gen", "dat", "acc", "ins", "loc")
    private val GENDERS = listOf("m", "n", "f")

    // A cell of the table of an adjective: the genders side by side with the same forms; living is
    // the masculine accusative for a living being (новог брата), beside forms for a thing.
    data class AdjCell(val genders: List<String>, val forms: List<String>, val living: List<String>?)

    // A row of the table of an adjective: the cases whose forms are all the same, and their cells.
    data class AdjRow(val cases: List<String>, val cells: List<AdjCell>)

    // agreeSg, agreePl: the nominative with a noun of each gender, m, n, f (нови, град); living: the
    // noun after the accusative of a living being (новог брата).
    data class AdjTable(
        val sg: List<AdjRow>,
        val pl: List<AdjRow>,
        val agreeSg: List<Pair<String, String>>,
        val agreePl: List<Pair<String, String>>,
        val living: String,
    )

    // The rows of one number: a row a case, but cases whose forms are all the same share one (the
    // dat. and loc. of the singular, the dat., ins. and loc. of the plural), placed at the first of
    // them. The cells go m, n, f, and genders side by side with the same forms share one (новог/новога
    // of m and n). The vocative is the nominative and has no row. The masculine accusative has, beside
    // the form for a thing (нови град), living: the one for a living being (новог брата).
    private fun adjRows(num: Map<String, FormRow>, accLiving: List<String>?): List<AdjRow> {
        val rows = mutableListOf<AdjRow>()
        for (c in TABLE_CASES) {
            val cells = mutableListOf<AdjCell>()
            for (g in GENDERS) {
                val cell = AdjCell(listOf(g), num.getValue(g).getValue(c), if (c == "acc" && g == "m") accLiving else null)
                val prev = cells.lastOrNull()
                if (prev != null && prev.forms == cell.forms && prev.living == cell.living) cells[cells.size - 1] = prev.copy(genders = prev.genders + g)
                else cells.add(cell)
            }
            val i = rows.indexOfFirst { it.cells == cells }
            if (i >= 0) rows[i] = rows[i].copy(cases = rows[i].cases + c) else rows.add(AdjRow(listOf(c), cells))
        }
        return rows
    }

    // The table of an adjective's forms (adjTable in web/js/forms.js, ReciCore Forms.swift): the rows
    // of the singular and of the plural, and the nominative with a noun of each gender.
    fun adjTable(a: Adjective, data: AdjData): AdjTable {
        fun agree(num: Map<String, FormRow>, i: Int) = GENDERS.map { g -> num.getValue(g).getValue("nom")[0] to data.table.getValue(g)[i] }
        return AdjTable(adjRows(a.sg, a.accLiving), adjRows(a.pl, null), agree(a.sg, 0), agree(a.pl, 1), data.living)
    }

    // A person of a section of the table of a verb: its pronoun and its forms.
    data class VerbRow(val label: String, val text: String)

    // A section of the table of a verb: its id, the reference topic that explains it or null, whether
    // it pairs a person of the singular with the same of the plural (grid), its rows (null where the
    // verb lacks the person) and a line under them.
    data class VerbSection(val id: String, val topic: String?, val grid: Boolean, val rows: List<VerbRow?>, val note: String?)

    // The forms of one person, its variants joined by " / ": радио / радила сам where the auxiliary is
    // the same after each.
    private fun joined(forms: List<String>): String {
        val tails = forms.map { it.substringAfter(" ") }
        if (forms.size > 1 && forms.all { " " in it } && tails.all { it == tails[0] }) {
            return forms.joinToString(" / ") { it.substringBefore(" ") } + " " + tails[0]
        }
        return forms.joinToString(" / ")
    }

    // The table of a verb's forms (verbTable in web/js/forms.js, ReciCore Forms.swift), its sections
    // in the order shown: the present (with a perfective one after да, ако: да урадим, ако урадим), the
    // perfective present and the negated one of бити and the like, the perfect, the future (ја ћу
    // радити = радићу), the conditional, the imperative (with its negation: не ради, немој радити),
    // the adverb and the aorist. A section the verb lacks is left out. inf is the infinitive without
    // се. A clitic stands second in its clause, after a pronoun where there is one: ја се смејем, ја
    // сам радио, but смејаћу се. So the present, the aorist and the compound tenses have the pronoun
    // of each person (label), with се and the auxiliary right after it; the future and the
    // imperative, whose forms carry a clitic or are said without a pronoun, have none and се after
    // the form. The imperative has only three persons, which its rows alone would not tell apart:
    // each is labelled with its pronoun in brackets, (ти) ради, as a pronoun it is said without.
    fun verbTable(v: Verb, data: VerbData, inf: String): List<VerbSection> {
        val se = if (v.reflexive) " се" else ""
        val p = data.persons
        val seFirst = if (v.reflexive) "се " else ""
        fun said(cells: List<List<String>>) = cells.mapIndexed { i, c -> if (c.isEmpty()) null else VerbRow(p[i], seFirst + joined(c)) }
        fun bare(cells: List<List<String>>) = cells.map { c -> if (c.isEmpty()) null else VerbRow("", joined(c.map { it + se })) }
        // ја сам радио / радила, он се смејао: the auxiliary (and се) the compound form ends in, then
        // the l-participles.
        fun compound(kind: String) = compound(v, kind, data).mapIndexed { i, c ->
            if (c.isEmpty()) null else VerbRow(p[i], c[0].substringAfter(" ") + " " + c.joinToString(" / ") { it.substringBefore(" ") })
        }
        val first = v.pres.firstOrNull { it.isNotEmpty() }?.get(0)
        val out = mutableListOf<VerbSection>()
        val present = if (inf == "бити") "biti" else "present"
        val after = if (v.aspect == "pf" && first != null) data.after.joinToString(", ") { "$it$se $first" } else null
        out += VerbSection("present", present, true, said(v.pres), after)
        v.presPf?.let { out += VerbSection("presPf", present, true, said(it), null) }
        v.neg?.let { out += VerbSection("neg", "negation", true, said(it), null) }
        out += VerbSection("perfect", "perfect", false, compound("perfect"), null)
        val fut = if (v.third || v.fut[0].isEmpty()) null
            else "${p[0]} ${data.aux.getValue("future")[0]}$se $inf = ${joined(v.fut[0].map { it + se })}"
        out += VerbSection("future", "future", true, bare(v.fut), fut)
        out += VerbSection("conditional", "conditional", false, compound("conditional"), null)
        // The persons of its rows: 2sg, 1pl, 2pl.
        val told = bare(v.imp ?: emptyList()).mapIndexed { i, r -> r?.let { VerbRow(listOf(1, 3, 4).getOrNull(i)?.let { n -> "(${p[n]})" } ?: "", it.text) } }
        v.imp?.let { out += VerbSection("imperative", "imperative", false, told, v.impNeg?.joinToString(", ")) }
        v.adv?.let { out += VerbSection("adverb", null, false, bare(listOf(it)), null) }
        v.aor?.let { out += VerbSection("aorist", null, true, said(it), null) }
        return out
    }

    // --- Stored tables: pronouns, numerals and the words of a Russian deck ---

    // A table of a word stored whole (storedTable in web/v221/forms.js): its sections and the remark
    // under them. A section: id, title (a UI string, or null for the only one), the heads of its
    // columns (UI strings, none for a single one), what the labels of its rows are ("cases", "ui"
    // for UI strings, "words" for words of the language) and its rows; a row: its label, which may
    // be empty, and its cells; a cell: its lines, each the forms and the note after them, and the
    // columns it spans.
    data class StoredLine(val text: String, val note: String = "")
    data class StoredCell(val lines: List<StoredLine>, val span: Int = 1)
    data class StoredRow(val label: String, val cells: List<StoredCell>)
    data class StoredSection(val id: String, val title: String?, val head: List<String>, val rows: List<StoredRow>, val labels: String = "cases")
    data class StoredNote(val id: String, val example: String)
    data class StoredTable(val sections: List<StoredSection>, val note: StoredNote?)

    // The cases of a language in the order of its rows, the nouns after the accusative of a thing
    // and of a living being ("град", "брата") by number, the examples of the remarks and, for
    // Russian, the labels of the rows of a verb (persons, past, imperative) and its auxiliary
    // (future).
    class StoredLang(
        val cases: List<String>, val nouns: Map<String, List<String>>, val notes: Map<String, String>,
        val verb: Map<String, List<String>> = emptyMap(),
    )

    // assets/forms-ru.json: the tables of the words of the decks that teach Russian. It is large, so
    // an entry, which stands on a line of its own, is parsed only when its card asks for it.
    class RussianData(private val entries: Map<String, String>, val lang: StoredLang) {
        val keys get() = entries.keys

        operator fun get(key: String): Map<String, String>? =
            entries[key]?.let { line -> JSONObject(line).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }

        companion object {
            private const val ENTRY = "  \""
            private const val LANG = " \"lang\": "

            fun parse(json: String): RussianData {
                // An entry is parsed only when it is asked for, too late to tell a file cut short.
                require(json.trimEnd().endsWith("\n}"))
                val entries = HashMap<String, String>()
                var lang = JSONObject()
                for (l in json.lineSequence()) {
                    if (l.startsWith(ENTRY)) entries[l.substring(ENTRY.length, l.indexOf('"', ENTRY.length))] = l.substring(l.indexOf('{')).removeSuffix(",")
                    else if (l.startsWith(LANG)) lang = JSONObject(l.removePrefix(LANG).removeSuffix(","))
                }
                fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
                fun lists(o: JSONObject, names: List<String>) = names.associateWith { strings(o.getJSONArray(it)) }
                val notes = lang.getJSONObject("notes")
                return RussianData(
                    entries,
                    StoredLang(
                        strings(lang.getJSONArray("cases")), lists(lang.getJSONObject("nouns"), listOf("sg", "pl")),
                        notes.keys().asSequence().associateWith { notes.getString(it) }, lists(lang, listOf("persons", "past", "imperative", "future")),
                    ),
                )
            }
        }
    }

    // The "stored" of assets/forms.json, an entry a word: its rows by name (sg, pl, m, n, f, mPl,
    // nPl, fPl, living, note), and the lang of Serbian.
    class StoredData(val pronouns: Map<String, Map<String, String>>, val numerals: Map<String, Map<String, String>>, val lang: StoredLang) {
        companion object {
            fun parse(json: String): StoredData {
                val all = JSONObject(json)
                val o = all.getJSONObject("stored")
                fun strings(m: JSONObject) = m.keys().asSequence().associateWith { m.getString(it) }
                fun entries(name: String) = o.getJSONObject(name).let { m -> m.keys().asSequence().associateWith { strings(m.getJSONObject(it)) } }
                val t = all.getJSONObject("adjectives").getJSONObject("table")
                val lang = StoredLang(CASES, mapOf("sg" to listOf(t.getJSONArray("m").getString(0), t.getString("living"))), strings(o.getJSONObject("notes")))
                return StoredData(entries("pronouns"), entries("numerals"), lang)
            }
        }
    }

    private val GENDER_HEADS = listOf("м. р.", "ср. р.", "ж. р.")
    private val NUMBER_HEADS = mapOf("sg" to "ед. ч.", "pl" to "мн. ч.")

    // A row of a stored table: a cell for each case of the language, "-" for none, variants joined
    // by "/".
    private fun storedRow(s: String) = s.split(" ").map { if (it == "-") emptyList() else it.split("/") }

    // The forms of a living being in the accusative, with the notes after those of a thing and
    // after them.
    private class Living(val forms: List<String>, val notes: List<String>)

    // A column of the rows of the cases, and the forms of a living being where it tells them apart.
    private class Column(val row: String, val living: Living? = null)

    // The rows of the cases: a row for each case some column has a form in.
    private fun caseRows(columns: List<Column>, cases: List<String>): List<StoredRow> {
        val cells = columns.map { storedRow(it.row) }
        return cases.mapIndexedNotNull { i, c ->
            val row = cells.mapIndexed { k, col ->
                val forms = col.getOrElse(i) { emptyList() }
                // An accusative that tells a thing from a living being shows both.
                val living = columns[k].living?.takeIf { c == "acc" }
                val lines = when {
                    forms.isEmpty() -> emptyList()
                    living != null -> listOf(StoredLine(forms.joinToString(" / "), living.notes[0]), StoredLine(living.forms.joinToString(" / "), living.notes[1]))
                    else -> listOf(StoredLine(forms.joinToString(" / ")))
                }
                StoredCell(lines)
            }
            if (row.any { it.lines.isNotEmpty() }) StoredRow(c, row) else null
        }
    }

    // Neighbouring cells with the same forms become one, as the genders an adjective's form is the
    // same in.
    private fun merged(rows: List<StoredRow>) = rows.map { r ->
        val out = mutableListOf<StoredCell>()
        for (c in r.cells) {
            val prev = out.lastOrNull()
            if (prev != null && prev.lines == c.lines) out[out.size - 1] = prev.copy(span = prev.span + 1) else out += c
        }
        r.copy(cells = out)
    }

    // The sections of a Russian word beside its cases: the rows of its entry, each a section of one
    // column, a row for each cell; labels as in StoredSection, names those of its rows.
    private class OtherRow(val id: String, val title: String, val labels: String, val names: (StoredLang) -> List<String>)

    private val SHORT_ROWS = listOf("м. р.", "ж. р.", "ср. р.", "мн. ч.")
    private val OTHER_ROWS = listOf(
        OtherRow("short", "Краткая форма", "ui") { SHORT_ROWS },
        OtherRow("comp", "Сравнительная степень", "ui") { listOf("") },
        OtherRow("pres", "Настоящее время", "words") { it.verb.getValue("persons") },
        OtherRow("past", "Прошедшее время", "words") { it.verb.getValue("past") },
        OtherRow("fut", "Будущее время", "words") { it.verb.getValue("persons") },
        OtherRow("imp", "Повелительное наклонение", "words") { it.verb.getValue("imperative") },
        OtherRow("ger", "Деепричастие", "ui") { listOf("") },
    )

    // The table of a word stored whole: e, its entry; inf, the infinitive with its stress. A word
    // declined by number has the rows "sg" and "pl", either may be missing; one declined by gender
    // too has "m", "n", "f" for the singular and "mPl", "nPl", "fPl" for the plural, or "pl" where
    // its genders are alike there, and the accusative of a living being in "living" and "plLiving".
    // A Russian word has the rows of OTHER_ROWS too; the future of an imperfective is made here.
    fun storedTable(e: Map<String, String>, lang: StoredLang, inf: String): StoredTable {
        val sections = mutableListOf<StoredSection>()
        fun living(row: String, number: String) = e[row]?.let { Living(it.split("/"), lang.nouns.getValue(number).map { n -> "($n)" }) }
        fun genders(names: List<String>, of: Living?) =
            merged(caseRows(names.mapIndexed { i, n -> Column(e.getValue(n), if (i == 0) of else null) }, lang.cases))
        val both = "m" in e && ("mPl" in e || "pl" in e)
        if ("m" in e) sections += StoredSection("sg", if (both) "Единственное число" else null, GENDER_HEADS, genders(listOf("m", "n", "f"), living("living", "sg")))
        if ("mPl" in e) {
            sections += StoredSection("pl", if (both) "Множественное число" else null, GENDER_HEADS, genders(listOf("mPl", "nPl", "fPl"), null))
        } else if (both) {
            sections += StoredSection("pl", "Множественное число", emptyList(), caseRows(listOf(Column(e.getValue("pl"), living("plLiving", "pl"))), lang.cases))
        } else if ("sg" in e || "pl" in e) {
            val nums = listOf("sg", "pl").filter { it in e }
            val head = if (nums.size > 1) nums.map { NUMBER_HEADS.getValue(it) } else emptyList()
            sections += StoredSection("cases", null, head, caseRows(nums.map { Column(e.getValue(it), living(if (it == "pl") "plLiving" else "living", it)) }, lang.cases))
        }
        // A verb with no second person has only the persons of its present in the future too; one
        // whose present lacks the first alone (дерзи́ть) says it there.
        val said = e["pres"]?.split(" ")
        val future = said?.let { lang.verb.getValue("future").mapIndexed { i, b -> if (it[i] == "-" && it[1] == "-") "-" else "$b $inf" } }
        for (o in OTHER_ROWS) {
            val cells = e[o.id]?.split(" ") ?: future.takeIf { o.id == "fut" } ?: continue
            val names = o.names(lang)
            val rows = cells.mapIndexedNotNull { i, c -> if (c == "-") null else StoredRow(names[i], listOf(StoredCell(listOf(StoredLine(c.replace("/", " / ")))))) }
            sections += StoredSection(o.id, o.title, emptyList(), rows, o.labels)
        }
        return StoredTable(sections, e["note"]?.let { StoredNote(it, lang.notes.getValue(it)) })
    }

    // The stored table of a Serbian pronoun or numeral card, or null for a word without one.
    fun pronounTable(pos: String, cyr: String, data: StoredData): StoredTable? {
        val set = when (pos) {
            "pron" -> data.pronouns
            "num" -> data.numerals
            else -> return null
        }
        return set[Accents.strip(cyr)]?.let { storedTable(it, data.lang, cyr) }
    }

    // The stored table of a card of a deck that teaches Russian, or null for a word without one;
    // inf, the word with its stress.
    fun russianTable(key: String, inf: String, data: RussianData): StoredTable? = data[key]?.let { storedTable(it, data.lang, inf) }

    private lateinit var ctx: Context

    fun init(c: Context) {
        ctx = c.applicationContext
    }

    // The word lists of assets/forms.json; also what Lemmas makes the forms of nouns from.
    val data: Data by lazy { Data.parse(ctx.assets.open("forms.json").bufferedReader().use { it.readText() }) }

    // The forms of a noun of a deck that teaches Serbian, or null where it has no table.
    fun of(w: Word): Paradigm? = if (Decks.current.target == "sr") noun(w.pos, w.cyr, w.gram, w.forms, w.anim, data) else null

    // The rows of the table of forms of a noun with one.
    fun tableOf(p: Paradigm): List<TableRow> = table(p, data)

    private val adjData by lazy { AdjData.parse(ctx.assets.open("forms.json").bufferedReader().use { it.readText() }) }
    private val verbData by lazy { VerbData.parse(ctx.assets.open("forms.json").bufferedReader().use { it.readText() }) }

    // The forms of an adjective or a verb of a deck that teaches Serbian, or null where it has no
    // table. An ordinal numeral (трећи) is declined as an adjective.
    fun adjOf(w: Word): Adjective? = if (Decks.current.target == "sr") adjective(if (w.pos == "num") "adj" else w.pos, w.cyr, w.forms, adjData) else null
    fun verbOf(w: Word): Verb? = if (Decks.current.target == "sr") verb(w.pos, w.cyr, w.gram, w.forms, verbData) else null

    fun adjTableOf(a: Adjective): AdjTable = adjTable(a, adjData)

    private val storedData by lazy { StoredData.parse(ctx.assets.open("forms.json").bufferedReader().use { it.readText() }) }

    // The tables of the decks that teach Russian. The keys of the words with one, a small file, are
    // read with the cards of such a deck, so a card is whole from its first drawing. The tables,
    // large, are read after the cards on a thread of their own, and a screen that waits for them
    // draws them once they are in.
    private val russianKeys by lazy { ctx.assets.open("forms-ru-keys.txt").bufferedReader().useLines { it.toHashSet() } }
    private var russianData by mutableStateOf<RussianData?>(null)
    private var russianLoad: Thread? = null
    private var russianFailed by mutableStateOf(false)

    // Where the tables are read from; the tests hold them back here.
    @VisibleForTesting
    var readTables: () -> String = ::tablesAsset

    fun tablesAsset() = ctx.assets.open("forms-ru.json").bufferedReader().use { it.readText() }

    // Called off the main thread before the cards of a deck that teaches Russian are shown.
    fun preloadKeys() {
        russianKeys
    }

    // Whether the tables are still on their way, not in and not failed.
    val tablesPending get() = russianData == null && !russianFailed

    // A load that failed is tried again by the next call.
    @Synchronized
    fun loadTables() {
        if (russianData != null || russianLoad?.isAlive == true) return
        russianFailed = false
        russianLoad = thread(name = "forms-ru") {
            try {
                russianData = RussianData.parse(readTables())
            } catch (_: Exception) {
                russianFailed = true
            }
        }
    }

    @VisibleForTesting
    @Synchronized
    fun dropTables() {
        russianLoad?.join()
        russianLoad = null
        russianData = null
        russianFailed = false
    }

    // The table stored whole of a Serbian pronoun or numeral or of a Russian word, or null: also
    // for a Russian word whose table is not in yet, which hasTable tells.
    fun storedOf(w: Word): StoredTable? = when (Decks.current.target) {
        "sr" -> pronounTable(w.pos, w.cyr, storedData)
        "ru" -> russianData?.let { russianTable(w.key, w.acc.ifEmpty { w.cyr }, it) }
        else -> null
    }

    // The sections of the table of a verb, by its card.
    fun verbTableOf(v: Verb, w: Word): List<VerbSection> = verbTable(v, verbData, Accents.strip(w.cyr).removeSuffix(" се"))

    // Whether the word has a table of forms, and so a way to it from its card.
    fun hasTable(w: Word): Boolean {
        if (Decks.current.target == "ru") return w.key in russianKeys
        val made = when (w.pos) {
            "noun" -> of(w)
            "adj", "num" -> adjOf(w)
            "verb" -> verbOf(w)
            else -> null
        }
        return made != null || storedOf(w) != null
    }
}
