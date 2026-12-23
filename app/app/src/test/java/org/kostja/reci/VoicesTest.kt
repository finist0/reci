package org.kostja.reci

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.SystemVoice
import org.kostja.reci.data.Voices
import org.kostja.reci.data.spokenHeadword
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The voice of an imported deck and what it says, by tests/speech-voices.json, which ReciCore's
// VoicesTests and web/tests/voices.test.mjs check too: ./gradlew testDebugUnitTest --tests '*VoicesTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VoicesTest {
    private val fixture = JSONObject(File("../../tests/speech-voices.json").readText())

    @Test
    fun onlyAnOnDeviceVoiceOfTheLanguageOfTheDeckIsPicked() {
        val cases = fixture.getJSONArray("pick")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val list = c.getJSONArray("voices").let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
                .map { SystemVoice(it.getString(0), it.getString(1), it.getBoolean(2)) }
            val picked = Voices.pick(c.getString("tag"), list)
            val expected = if (c.isNull("voice")) null else c.getString("voice") to c.getBoolean("latin")
            assertEquals(c.getString("why"), expected, picked?.let { it.first.name to it.second })
        }
    }

    @Test
    fun onlyTheHeadwordTextIsSaid() {
        val cases = fixture.getJSONArray("spoken")
        for (i in 0 until cases.length()) {
            val (text, spoken) = cases.getJSONArray(i).let { it.getString(0) to it.getString(1) }
            assertEquals(JSONArray(listOf(text)).toString(), spoken, spokenHeadword(text))
        }
    }
}
