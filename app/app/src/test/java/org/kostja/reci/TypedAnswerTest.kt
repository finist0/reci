package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.TypedAnswer
import org.kostja.reci.data.Word
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The check of a typed word over the fixture all three ports run; Robolectric reads the JSON.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TypedAnswerTest {
    private val fx = JSONObject(File("../../tests/typed-answer.json").readText())

    private fun rows(name: String) = fx.getJSONArray(name).let { a -> List(a.length()) { a.getJSONArray(it) } }

    private fun kind(name: String) = TypedAnswer.Kind.valueOf(name.uppercase())

    private fun runs(a: JSONArray) = List(a.length()) { i ->
        a.getJSONArray(i).let { TypedAnswer.Run(TypedAnswer.Type.valueOf(it.getString(0).uppercase()), it.getString(1)) }
    }

    @Test
    fun aTypedWordIsCheckedAgainstTheWordOfTheCard() {
        for (r in rows("check")) {
            val what = "${r.getString(0)} ${r.getString(1)} <- ${r.getString(2)}"
            val v = TypedAnswer.check(r.getString(2), r.getString(1), r.getString(0))
            assertEquals(what, kind(r.getString(3)), v.kind)
            assertEquals(what, if (r.isNull(4)) null else TypedAnswer.Hint.valueOf(r.getString(4).uppercase()), v.hint)
            if (r.length() > 5) assertEquals(what, runs(r.getJSONArray(5)), v.diff)
        }
    }

    private fun word(key: String, pos: String, meanings: List<String>) = Word(
        key = key, cyr = key, acc = "", pos = pos, gram = "", ruGram = "", ruNoun = "", forms = "", meanings = meanings, level = 1, topic = "",
        rank = 0, examples = emptyList(), syn = emptyList(), ant = emptyList(), related = emptyList(), note = "",
    )

    @Test
    fun theWordOfAnotherCardWithTheSameTranslationIsNotAMistake() {
        val s = fx.getJSONObject("synonyms")
        fun JSONObject.rows(name: String) = getJSONArray(name).let { a -> List(a.length()) { a.getJSONArray(it) } }
        fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
        val cards = s.getJSONArray("cards").let { a -> List(a.length()) { a.getJSONObject(it) } }
            .map { word(it.getString("key"), it.getString("pos"), strings(it.getJSONArray("meanings"))) }
        fun others(key: String) = TypedAnswer.synonyms(cards.first { it.key == key }, cards)
        for (r in s.rows("of")) assertEquals(r.getString(0), strings(r.getJSONArray(1)), others(r.getString(0)))
        for (r in s.rows("check")) {
            val what = "${r.getString(0)} <- ${r.getString(1)}"
            val v = TypedAnswer.check(r.getString(1), r.getString(0), "sr") { others(r.getString(0)) }
            assertEquals(what, kind(r.getString(2)), v.kind)
            assertEquals(what, if (r.isNull(3)) null else TypedAnswer.Hint.valueOf(r.getString(3).uppercase()), v.hint)
            if (v.hint == TypedAnswer.Hint.SYNONYM) assertEquals(what, emptyList<TypedAnswer.Run>(), v.diff)
        }
    }

    @Test
    fun aNearMissLeavesTheAnswerToTheUser() {
        for (r in rows("knows")) assertEquals(r.getString(0), if (r.isNull(1)) null else r.getBoolean(1), TypedAnswer.knows(kind(r.getString(0))))
    }

    @Test
    fun onlyWordsOfThreeWordsAtMostAreTyped() {
        for (r in rows("typeable")) assertEquals(r.getString(1), r.getBoolean(3), TypedAnswer.typeable(r.getString(1), r.getString(2), r.getString(0)))
    }

    @Test
    fun theTilesBuildOneWayToWriteTheAnswerAfterItsArticle() {
        for (r in rows("whole")) {
            val w = TypedAnswer.whole(r.getString(1), r.getString(0))
            assertEquals(r.getString(1), r.getString(2) to r.getString(3), w.given to w.text)
        }
    }
}
