package org.kostja.reci

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Telemetry
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The privacy policy in the language of the interface, as web/tests/page-lang.test.mjs checks it.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivacyPageTest {
    @After
    fun reset() {
        I18n.langOverride = null
    }

    @Test
    fun theInterfaceLinksThePolicyInItsLanguage() {
        assertEquals(listOf("privacy.html", "privacy-sr.html", "privacy.html"), listOf("ru", "sr", "en").map(Telemetry::privacyPage))
        I18n.langOverride = "sr"
        assertEquals("https://finist0.github.io/reci/web/privacy-sr.html", Telemetry.privacy)
    }
}
