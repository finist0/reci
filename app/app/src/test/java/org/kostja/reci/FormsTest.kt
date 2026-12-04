package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Accents
import org.kostja.reci.data.FormRow
import org.kostja.reci.data.Forms
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// Noun, adjective and verb forms by tests/forms.json, tests/forms-adj.json, tests/forms-verbs.json
// and tests/forms-deck.json, which web/tests/forms.test.mjs and ReciCore's FormsTests run too, and
// over every noun, adjective and verb of both Serbian decks.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FormsTest {
    companion object {
        private val fixture = JSONObject(File("../../tests/forms.json").readText())
        private val data = Forms.Data.parse(File("src/main/assets/forms.json").readText())
        private val ru by lazy { nouns("words.json") }
        private val en by lazy { nouns("words-sr-en.json") }
        private val adjFixture = JSONObject(File("../../tests/forms-adj.json").readText())
        private val adjData = Forms.AdjData.parse(File("src/main/assets/forms.json").readText())
        private val adjRu by lazy { words("words.json", "adj") }
        private val adjEn by lazy { words("words-sr-en.json", "adj") }
        private val verbFixture = JSONObject(File("../../tests/forms-verbs.json").readText())
        private val verbData = Forms.VerbData.parse(File("src/main/assets/forms.json").readText())
        private val verbRu by lazy { words("words.json", "verb") }
        private val verbEn by lazy { words("words-sr-en.json", "verb") }

        private fun nouns(file: String) = words(file, "noun")

        private fun words(file: String, pos: String): List<JSONObject> {
            val a = JSONArray(File("src/main/assets/$file").readText())
            return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.getString("pos") == pos }
        }
    }

    private fun forms(o: JSONObject) =
        Forms.noun(o.optString("pos", "noun"), o.getString("cyr"), o.optString("gram"), o.optString("forms"), o.optBoolean("anim"), data)

    // The words of a number in a row of the table as one phrase: без нове куће.
    private fun phrase(x: Forms.Phrase?) = x?.let { listOf(it.before, it.adj, it.noun).filter(String::isNotEmpty).joinToString(" ") } ?: "-"

    // A row as in the fixture; "-" stands for a case the noun has no form in.
    private fun line(r: FormRow?) = r?.let { Forms.CASES.joinToString(" ") { c -> r.getValue(c).joinToString("/").ifEmpty { "-" } } }

    // The line of tests/forms-deck.json, as web/tests/forms-deck.mjs makes it.
    private fun deckLine(p: Forms.Paradigm?): String? = p?.let {
        val count = it.count?.let { c -> "${c.one} ${c.few} ${c.many}" + if (c.collective) " (двојица)" else "" }
        listOf(
            it.gender, if (it.animate) "a" else "-", if (it.irregular) "I" + (it.special?.let { s -> " $s" } ?: "") else "-",
            if (it.pluralCollective) "C" else "-", line(it.sg) ?: "-", line(it.pl) ?: "-",
            it.sgAdj?.getValue("nom")?.first() ?: "-", it.plAdj?.getValue("nom")?.first() ?: "-", count ?: "-",
        ).joinToString(" | ")
    }

    private fun shown(p: Forms.Paradigm?): Map<String, Any?>? = p?.let {
        mapOf(
            "gender" to it.gender, "animate" to it.animate, "irregular" to it.irregular, "special" to it.special,
            "pluralCollective" to it.pluralCollective, "sg" to line(it.sg), "pl" to line(it.pl),
            "sgAdj" to line(it.sgAdj), "plAdj" to line(it.plAdj), "count" to it.count?.let { c -> "${c.one} ${c.few} ${c.many}" + if (c.collective) " (двојица)" else "" },
        )
    }

    private fun json(v: Any?): Any? = when (v) {
        JSONObject.NULL -> null
        is JSONObject -> v.keys().asSequence().associateWith { json(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { json(v.get(it)) }
        else -> v
    }

    @Test
    fun theFormsFieldGivesItsStemsInBothDecksLabels() {
        val cases = fixture.getJSONArray("hints")
        for (i in 0 until cases.length()) {
            val forms = cases.getJSONArray(i).getString(0)
            val h = Forms.hints(forms)
            val got = h.words.toMutableMap<String, Any>()
            if (h.indecl) got["indecl"] = true
            if (h.bare) got["bare"] = true
            if (h.sgOnly) got["sgOnly"] = true
            h.gender?.let { got["gender"] = it }
            assertEquals(forms, json(cases.getJSONArray(i).getJSONObject(1)), got)
        }
    }

    @Test
    fun eachCardOfTheFixtureGetsItsParadigm() {
        val cases = fixture.getJSONArray("nouns")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val card = c.getJSONObject("card")
            assertEquals("${card.getString("cyr")} ${card.getString("forms")}", json(c.get("expect")), shown(forms(card)))
        }
    }

    @Test
    fun theTableOfACardShowsEachCaseWithItsQuestionAndTheWordsBeforeIt() {
        val cases = fixture.getJSONArray("tables")
        for (i in 0 until cases.length()) {
            val card = cases.getJSONArray(i).getJSONObject(0)
            val want = cases.getJSONArray(i).getJSONArray(1).let { a -> (0 until a.length()).map { a.getString(it) } }
            val got = Forms.table(forms(card)!!, data).map { r -> listOf(r.case, r.question.ifEmpty { "-" }, phrase(r.sg), phrase(r.pl)).joinToString(" | ") }
            assertEquals(card.getString("cyr"), want, got)
        }
    }

    @Test
    fun everyNounOfTheDeckGetsTheFormsTestsFormsDeckKeepsForIt() {
        val want = JSONObject(File("../../tests/forms-deck.json").readText()).getJSONObject("nouns")
        assertEquals(ru.map { it.getString("key") }.sorted(), want.keys().asSequence().toList().sorted())
        val wrong = ru.map { it.getString("key") to deckLine(forms(it)) }.filter { (k, l) -> l != json(want.get(k)) }.map { it.first }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun everyNounOfTheDecksGetsItsFormsInEachNumberItHasOrNone() {
        for (w in ru + en) {
            val p = forms(w) ?: continue
            assertTrue(w.getString("cyr"), p.sg != null || p.pl != null)
            for (r in listOfNotNull(p.sg, p.pl, p.sgAdj, p.plAdj)) {
                for (c in Forms.CASES) {
                    val f = r.getValue(c)
                    val none = c == "voc" && !w.getBoolean("anim") && w.getString("cyr") !in data.vocAlways
                    assertTrue("${w.getString("cyr")} $c", if (none) f.isEmpty() else f.isNotEmpty() && f.all { it.isNotEmpty() })
                }
            }
        }
    }

    @Test
    fun theEnglishDeckGetsTheSameFormsAsTheRussianOne() {
        val byKey = ru.associateBy { it.getString("key") }
        for (w in en) assertEquals(w.getString("key"), forms(byKey.getValue(w.getString("key"))), forms(w))
    }

    private fun adjective(o: JSONObject) = Forms.adjective(o.optString("pos", "adj"), o.getString("cyr"), o.optString("forms"), adjData)

    private fun list(a: List<String>?) = a?.joinToString("/") ?: "-"

    // The line of an adjective in tests/forms-deck.json, as web/tests/forms-deck.mjs makes it.
    private fun adjLine(a: Forms.Adjective?): String? = a?.let {
        listOf(
            it.short ?: "-", it.long ?: "-", if (it.possessive) "P" else "-", line(it.sg["m"]), line(it.sg["n"]), line(it.sg["f"]),
            list(it.accLiving), line(it.pl["m"]), line(it.pl["n"]), line(it.pl["f"]), list(it.comp), list(it.sup), list(it.adverb),
            list(it.adverbComp),
        ).joinToString(" | ")
    }

    @Test
    fun theFormsFieldOfAnAdjectiveGivesItsFormsInBothDecksLabels() {
        val cases = adjFixture.getJSONArray("hints")
        for (i in 0 until cases.length()) {
            val forms = cases.getJSONArray(i).getString(0)
            val got = Forms.adjHints(forms)?.let { mapOf("fem" to it.fem, "neut" to it.neut) }
            assertEquals(forms, json(cases.getJSONArray(i).get(1)), got)
        }
    }

    @Test
    fun eachAdjectiveCardOfTheFixtureGetsItsForms() {
        val cases = adjFixture.getJSONArray("adjectives")
        for (i in 0 until cases.length()) {
            val card = cases.getJSONArray(i).getJSONObject(0)
            assertEquals("${card.getString("cyr")} ${card.getString("forms")}", json(cases.getJSONArray(i).get(1)), adjLine(adjective(card)))
        }
    }

    @Test
    fun everyAdjectiveOfTheDeckGetsTheFormsTestsFormsDeckKeepsForIt() {
        val want = JSONObject(File("../../tests/forms-deck.json").readText()).getJSONObject("adjectives")
        assertEquals(adjRu.map { it.getString("key") }.sorted(), want.keys().asSequence().toList().sorted())
        val wrong = adjRu.map { it.getString("key") to adjLine(adjective(it)) }.filter { (k, l) -> l != json(want.get(k)) }.map { it.first }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun everyAdjectiveOfTheDecksGetsAFormInEachCellOrNoTable() {
        for (w in adjRu + adjEn) {
            val a = adjective(w) ?: continue
            for (r in a.sg.values + a.pl.values) {
                for (c in Forms.CASES) assertTrue("${w.getString("cyr")} $c", r.getValue(c).let { f -> f.isNotEmpty() && f.all { it.isNotEmpty() } })
            }
            assertTrue(w.getString("cyr"), a.short != null || a.long != null)
        }
    }

    @Test
    fun theEnglishDeckGetsTheSameAdjectiveFormsAsTheRussianOne() {
        val byKey = adjRu.associateBy { it.getString("key") }
        for (w in adjEn) assertEquals(w.getString("key"), adjective(byKey.getValue(w.getString("key"))), adjective(w))
    }

    private fun verb(o: JSONObject) =
        Forms.verb(o.optString("pos", "verb"), o.getString("cyr"), o.optString("gram"), o.optString("forms"), verbData)

    // A row of a verb as web/tests/forms-deck.mjs writes it: cells joined by ", ", variants by "/".
    private fun cells(r: List<List<String>>?) = r?.joinToString(", ") { it.joinToString("/").ifEmpty { "-" } } ?: "-"

    // The line of a verb in tests/forms-deck.json, as web/tests/forms-deck.mjs makes it.
    private fun verbLine(v: Forms.Verb?): String? = v?.let {
        listOf(
            it.aspect, if (it.reflexive) "R" else "-", if (it.third) "3" else "-", if (it.irregular) "I" else "-", cells(it.pres), cells(it.lp),
            cells(it.fut), cells(it.imp), it.impNeg?.joinToString(", ") ?: "-", list(it.adv), cells(it.aor), cells(it.presPf), cells(it.neg),
        ).joinToString(" | ")
    }

    @Test
    fun theFormsFieldOfAVerbGivesItsStemsInBothDecksLabels() {
        val cases = verbFixture.getJSONArray("hints")
        for (i in 0 until cases.length()) {
            val forms = cases.getJSONArray(i).getString(0)
            val got = Forms.verbHints(forms)?.let { mapOf("sg1" to it.sg1, "pl3" to it.pl3, "sg3" to it.sg3, "lp" to it.lp) }
            assertEquals(forms, json(cases.getJSONArray(i).get(1)), got)
        }
    }

    @Test
    fun eachVerbCardOfTheFixtureGetsItsForms() {
        val cases = verbFixture.getJSONArray("verbs")
        for (i in 0 until cases.length()) {
            val card = cases.getJSONArray(i).getJSONObject(0)
            assertEquals("${card.getString("cyr")} ${card.getString("forms")}", json(cases.getJSONArray(i).get(1)), verbLine(verb(card)))
        }
    }

    @Test
    fun thePerfectAndTheConditionalOfAVerbPutTheAuxiliaryAndSeInTheirPlaces() {
        val cases = verbFixture.getJSONArray("compound")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val kind = c.getString(1)
            assertEquals("${c.getJSONObject(0).getString("cyr")} $kind", json(c.get(2)), Forms.compound(verb(c.getJSONObject(0))!!, kind, verbData))
        }
    }

    @Test
    fun everyVerbOfTheDeckGetsTheFormsTestsFormsDeckKeepsForIt() {
        val want = JSONObject(File("../../tests/forms-deck.json").readText()).getJSONObject("verbs")
        assertEquals(verbRu.map { it.getString("key") }.sorted(), want.keys().asSequence().toList().sorted())
        val wrong = verbRu.map { it.getString("key") to verbLine(verb(it)) }.filter { (k, l) -> l != json(want.get(k)) }.map { it.first }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun everyVerbOfTheDecksGetsAFormInEachCellItHasOrNoTable() {
        for (w in verbRu + verbEn) {
            val v = verb(w) ?: continue
            val cyr = w.getString("cyr")
            val persons = if (v.third) listOf(2, 5) else (0..5).toList()
            for (r in listOfNotNull(v.pres, v.fut, v.aor)) {
                r.forEachIndexed { i, c -> assertTrue("$cyr $i", if (i in persons) c.all { it.isNotEmpty() } else c.isEmpty()) }
                assertTrue(cyr, r[2].isNotEmpty())
            }
            assertTrue(cyr, v.lp.all { c -> c.isNotEmpty() && c.all { it.isNotEmpty() } })
            v.imp?.let { imp -> assertTrue(cyr, imp.all { c -> c.isNotEmpty() && c.all { it.isNotEmpty() } }) }
            assertEquals(cyr, v.aspect != "impf", v.aor != null)
            assertTrue(cyr, v.adv == null || v.aspect != "pf")
            for (kind in listOf("perfect", "conditional")) {
                Forms.compound(v, kind, verbData).forEachIndexed { i, c ->
                    assertTrue("$cyr $kind $i", if (i in persons && v.pres[i].isNotEmpty()) c.isNotEmpty() else c.isEmpty())
                }
            }
        }
    }

    @Test
    fun theEnglishDeckGetsTheSameVerbFormsAsTheRussianOne() {
        val byKey = verbRu.associateBy { it.getString("key") }
        for (w in verbEn) assertEquals(w.getString("key"), verb(byKey.getValue(w.getString("key"))), verb(w))
    }

    // The tables of an adjective and a verb as the fixtures keep them (web/tests/forms.test.mjs).
    private fun adjTableLines(t: Forms.AdjTable): List<String> =
        listOf("sg" to t.sg, "pl" to t.pl).flatMap { (n, rows) ->
            rows.map { r ->
                "$n ${r.cases.joinToString(" ")} | " + r.cells.joinToString(" | ") { c ->
                    c.genders.joinToString("") + " " + c.forms.joinToString("/") + (c.living?.let { " ~ " + it.joinToString("/") } ?: "")
                }
            }
        } + ("agree | " + t.agreeSg.joinToString(", ") { "${it.first} ${it.second}" } + " | " + t.agreePl.joinToString(", ") { "${it.first} ${it.second}" })

    private fun verbTableLines(sections: List<Forms.VerbSection>) = sections.map { x ->
        "${x.id} ${x.topic ?: "-"} ${if (x.grid) "grid" else "list"} | " +
            x.rows.joinToString(" | ") { r -> r?.let { (if (it.label.isEmpty()) "" else it.label + ": ") + it.text } ?: "-" } +
            (x.note?.let { " | $it" } ?: "")
    }

    private fun lemmaOf(o: JSONObject) = Accents.strip(o.getString("cyr")).removeSuffix(" се")

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }

    private val topicsSr by lazy { strings(JSONObject(File("../../tests/grammar-links.json").readText()).getJSONObject("topics").getJSONArray("sr")) }

    @Test
    fun eachAdjectiveCardOfTheFixtureGetsItsTable() {
        val cases = adjFixture.getJSONArray("tables")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val card = c.getJSONObject(0)
            assertEquals(card.getString("cyr"), strings(c.getJSONArray(1)), adjTableLines(Forms.adjTable(adjective(card)!!, adjData)))
        }
    }

    @Test
    fun eachVerbCardOfTheFixtureGetsItsTable() {
        val cases = verbFixture.getJSONArray("tables")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val card = c.getJSONObject(0)
            assertEquals(card.getString("cyr"), strings(c.getJSONArray(1)), verbTableLines(Forms.verbTable(verb(card)!!, verbData, lemmaOf(card))))
        }
    }

    @Test
    fun everyAdjectiveOfTheDecksWithFormsGetsATableThatShowsEachCaseOfEachGenderOnce() {
        for (w in adjRu + adjEn) {
            val a = adjective(w) ?: continue
            val cyr = w.getString("cyr")
            val t = Forms.adjTable(a, adjData)
            for ((n, rows) in listOf("sg" to t.sg, "pl" to t.pl)) {
                assertEquals("$cyr $n", listOf("acc", "dat", "gen", "ins", "loc", "nom"), rows.flatMap { it.cases }.sorted())
                for (r in rows) assertEquals("$cyr $n ${r.cases}", listOf("m", "n", "f"), r.cells.flatMap { it.genders })
            }
            assertTrue(cyr, (t.agreeSg + t.agreePl).all { it.first.isNotEmpty() && it.second.isNotEmpty() })
        }
    }

    @Test
    fun everyVerbOfTheDecksWithFormsGetsATableWithThePresentThePastTheFutureAndTheConditional() {
        for (w in verbRu + verbEn) {
            val v = verb(w) ?: continue
            val cyr = w.getString("cyr")
            val sections = Forms.verbTable(v, verbData, lemmaOf(w))
            val ids = sections.map { it.id }
            for (id in listOf("present", "perfect", "future", "conditional")) assertTrue("$cyr $id", id in ids)
            assertEquals(cyr, v.imp != null, "imperative" in ids)
            assertEquals(cyr, v.aor != null, "aorist" in ids)
            for (s in sections) {
                assertTrue("$cyr ${s.id}", s.rows.any { it != null && it.text.isNotEmpty() })
                assertTrue("$cyr ${s.topic}", s.topic == null || s.topic in topicsSr)
                if (v.reflexive) assertTrue("$cyr ${s.id}", s.rows.all { it == null || Regex("(^| )се( |$)").containsMatchIn(it.text) })
            }
        }
    }
}
