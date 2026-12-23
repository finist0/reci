package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.TypedAnswer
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

    @Test
    fun aNearMissLeavesTheAnswerToTheUser() {
        for (r in rows("knows")) assertEquals(r.getString(0), if (r.isNull(1)) null else r.getBoolean(1), TypedAnswer.knows(kind(r.getString(0))))
    }

    @Test
    fun onlyWordsOfThreeWordsAtMostAreTyped() {
        for (r in rows("typeable")) assertEquals(r.getString(1), r.getBoolean(3), TypedAnswer.typeable(r.getString(1), r.getString(2), r.getString(0)))
    }
}
