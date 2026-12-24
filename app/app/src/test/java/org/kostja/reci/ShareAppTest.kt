package org.kostja.reci

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.ShareApp
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The links of "Поделиться приложением" against tests/share-app.json, which the iPhone app and
// the web version are checked against too: ./gradlew testDebugUnitTest --tests org.kostja.reci.ShareAppTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareAppTest {
    private val fixture = JSONObject(File("../../tests/share-app.json").readText())

    @After
    fun back() {
        I18n.langOverride = null
        Prefs.latinFirst = false
    }

    @Test
    fun theTilesHoldTheSharedLinksInTheirOrder() {
        val links = fixture.getJSONArray("links")
        assertEquals(links.length(), ShareApp.targets.size)
        for ((i, target) in ShareApp.targets.withIndex()) {
            assertEquals(links.getJSONObject(i).getString("id"), target.id)
            assertEquals(links.getJSONObject(i).getString("url"), target.url)
        }
        assertEquals(listOf("play", "appstore", "apk", "web"), ShareApp.targets.map { it.id })
    }

    @Test
    fun theLinksAreOfProductionAndOfTheLatestRelease() {
        assertEquals("https://play.google.com/store/apps/details?id=org.kostja.reci", ShareApp.PLAY)
        assertEquals("https://apps.apple.com/app/id6831608708", ShareApp.APP_STORE)
        assertEquals("https://github.com/finist0/reci/releases/latest/download/reci-release.apk", ShareApp.APK)
        assertEquals("https://finist0.github.io/reci/web/", ShareApp.WEB)
        for (t in ShareApp.targets) assertTrue(t.url, t.url.startsWith("https://"))
        assertTrue(ShareApp.targets.none { "testing" in it.url })
    }

    @Test
    fun eachTileSaysWhatItOpens() {
        for (lang in listOf("ru", "en", "sr")) {
            I18n.langOverride = lang
            for (t in ShareApp.targets) {
                assertTrue("$lang ${t.id}", t.title.isNotBlank() && t.summary.isNotBlank() && t.about.isNotBlank())
            }
        }
        I18n.langOverride = "en"
        assertEquals(listOf("Google Play", "App Store", "APK file", "Web app"), ShareApp.targets.map { it.title })
        I18n.langOverride = "sr"
        assertEquals("Веб верзија", ShareApp.target("web")!!.title)
        Prefs.latinFirst = true
        assertEquals("Veb verzija", ShareApp.target("web")!!.title)
        assertNull(ShareApp.target("nowhere"))
    }

    // The text with all the links: Google Play for Android, the App Store for an iPhone, the web
    // version for a computer.
    @Test
    fun theTextWithAllTheLinks() {
        val tails = fixture.getJSONObject("shareTail")
        for (lang in listOf("ru", "en", "sr")) {
            I18n.langOverride = lang
            assertEquals(Decks.shareText + tails.getString(lang), ShareApp.text)
        }
        I18n.langOverride = "ru"
        assertTrue(ShareApp.text.startsWith("НЕРодная речь"))
        I18n.langOverride = "sr"
        Prefs.latinFirst = true
        assertTrue(ShareApp.text, ShareApp.text.startsWith("НЕРодная речь — srpske reči"))
    }
}
