package org.kostja.reci

import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Prefs
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The date under the clock of the card speaks the language of the interface, as on the iPhone
// and the web: an English or Serbian interface once showed a Russian date.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClockDateTest {
    private val friday = Date(1_797_595_200_000L) // 2026-12-18, 12:00 UTC

    private fun date(lang: String, latin: Boolean = false) =
        SimpleDateFormat(I18n.shortDatePattern(lang), I18n.localeOf(lang, latin))
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(friday)

    @After
    fun back() {
        Prefs.uiLang = "ru"
        Prefs.latinFirst = false
    }

    @Test
    fun eachLanguageWritesItsOwnDate() {
        assertTrue(date("ru"), date("ru").startsWith("пт, 18 дек"))
        assertEquals("Fri, Dec 18", date("en"))
        assertTrue(date("sr"), date("sr").startsWith("пет, 18. дец"))
        assertTrue(date("sr", latin = true), date("sr", latin = true).startsWith("pet, 18. dec"))
        assertFalse(Regex("\\p{IsCyrillic}").containsMatchIn(date("sr", latin = true)))
    }

    @Test
    fun localeFollowsTheInterfaceSettings() {
        Prefs.uiLang = "en"
        assertEquals("en", I18n.locale.language)
        Prefs.uiLang = "sr"
        Prefs.latinFirst = false
        assertEquals("sr", I18n.locale.language)
        assertEquals("", I18n.locale.script)
        Prefs.latinFirst = true
        assertEquals("Latn", I18n.locale.script)
        Prefs.uiLang = "ru"
        assertEquals("ru", I18n.locale.language)
    }
}
