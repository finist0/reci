package org.kostja.reci

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Tours
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.ui.MainActivity
import org.kostja.reci.ui.TourAnchors
import java.io.File

// Settings → How to use: each question a card in a section, the sections with a tour linked to
// it, a link that opens its screen with the tour even when that tour was seen, the tours shown
// again from the top of the page; and pictures of the page to look at:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.HelpUiTest
@RunWith(AndroidJUnit4::class)
class HelpUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<MainActivity>? = null
    private val inst = InstrumentationRegistry.getInstrumentation()

    // Every tour seen: none comes by itself, only by a link of the help. `before`: after the
    // settings are written, before the app comes up.
    private fun start(before: () -> Unit = {}) {
        FakeServer.install(closeNotice = true)
        WhatsNew.close()
        Intro.leftScreen()
        Tours.running.value = null
        Tours.disarm()
        TourAnchors.shown = null
        val all = Tours.SCREENS + Tours.CARD + Tours.ARTICLE
        freshPrefs { putString("tours", Tours.State(all).toJson()) }
        Intro.showing.value = Intro.Show.NONE
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        before()
        Tours.off = true
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
        compose.waitUntil(20_000) { Repo.current() != null }
        compose.onNodeWithContentDescription("Настройки").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Как пользоваться").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.waitUntil(5_000) { has("help:tours") }
    }

    @After
    fun close() {
        activity?.close()
        Tours.running.value = null
        Tours.disarm()
        Tours.off = true
        Intro.showing.value = Intro.Show.NONE
    }

    private fun has(tag: String) = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag), useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()

    private fun tags(prefix: String): List<String> = compose.onAllNodes(
        SemanticsMatcher("a tag $prefix") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag] }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun awaitStep() {
        compose.waitUntil(20_000) { has("tour.main") && TourAnchors.shown != null }
    }

    // The screen of the app at this moment, for a look.
    private fun shot(name: String) {
        compose.waitForIdle()
        val bmp = runCatching { compose.onRoot().captureToImage().asAndroidBitmap() }.getOrNull() ?: return
        val dir = File(inst.targetContext.getExternalFilesDir(null), "help").apply { mkdirs() }
        val file = File(dir, "help-$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shell("mkdir -p $PULL")
        shell("cp ${file.absolutePath} $PULL/")
    }

    private fun shell(cmd: String) {
        inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    }

    @Test
    fun theHelpIsQuestionsOnCardsInSections() {
        start()
        shot("top")
        assertTrue("cards", tags("help.card").size >= 20)
        // Sections over the cards.
        for (title in listOf("КАРТОЧКА", "ЧТО УЧИМ", "ПОИСК", "СПРАВОЧНИК", "ЭКРАН БЛОКИРОВКИ")) compose.onNodeWithText(title).assertExists()
        // A card reads as one: the question, then its answer.
        compose.onNode(hasTestTag("help.card") and hasText("Когда слово считается выученным?"))
            .assertTextContains("Три «Знаю» подряд", substring = true)
        // The sections with a tour link to it; the favourites only with a starred card.
        assertEquals(
            setOf("card", "categories", "list", "search", "reference", "settings").map { "help.show:$it" }.toSet(),
            tags("help.show:").toSet(),
        )
        // The lines of the iPhone app and the web are not here, nor is the obvious.
        for (other in listOf("Shift+F10", "«Скопировать»", "Card Wallpaper", "очистка данных сайта", "«‹»")) {
            compose.onAllNodes(hasText(other, substring = true)).fetchSemanticsNodes().let { assertTrue(other, it.isEmpty()) }
        }
        compose.onNode(hasTestTag("help.card") and hasText("Как работают туры?")).performScrollTo()
        shot("middle")
        compose.onNode(hasTestTag("help.card") and hasText("Что приложение отправляет?")).performScrollTo()
        shot("bottom")
    }

    // The link starts the tour of its screen even when that tour was seen.
    @Test
    fun aLinkOpensItsScreenWithItsTour() {
        start()
        tap("help.show:categories")
        awaitStep()
        assertEquals(Tours.CATEGORIES, Tours.running.value!!.id)
        compose.onNodeWithText("Что учим").assertExists()
        // A step of tips at their targets alone: the main tip, sized for its buttons, says them.
        val spoken = compose.onNodeWithTag("tour.main", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString("\n")
        val tips = compose.onAllNodes(
            SemanticsMatcher("a tip") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tour.tip:") == true },
            useUnmergedTree = true,
        ).fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString("") { it.text } }
        assertTrue("tips at targets", tips.isNotEmpty())
        for (tip in tips) assertTrue(tip, spoken.contains(tip))
        compose.onNodeWithTag("tour.main", useUnmergedTree = true).assertIsDisplayed()
        shot("link-categories")
        while (Tours.running.value != null) {
            awaitStep()
            tap("tour.next")
        }
        assertTrue(Tours.CATEGORIES in Prefs.tours!!.done)
    }

    @Test
    fun theCardLinkGoesBackToTheCardWithItsTour() {
        start()
        tap("help.show:card")
        awaitStep()
        assertEquals(Tours.Run(Tours.CARD), Tours.running.value)
        compose.onNodeWithContentDescription("Поиск").assertExists()
    }

    // A step of tips alone (the settings have no main text) is said whole by its main tip.
    @Test
    fun theSettingsLinkSaysAStepOfTipsAlone() {
        start()
        tap("help.show:settings")
        awaitStep()
        assertEquals(Tours.SETTINGS, Tours.running.value!!.id)
        val spoken = compose.onNodeWithTag("tour.main", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString("\n")
        assertTrue(spoken, spoken.contains("Все приёмы по пунктам"))
    }

    @Test
    fun aStarredCardBringsTheLinkOfTheFavourites() {
        start(before = { Repo.toggleFav(Repo.words.first { !Repo.isArticle(it) }) })
        assertTrue(has("help.show:favourites"))
        tap("help.show:favourites")
        awaitStep()
        assertEquals(Tours.FAVOURITES, Tours.running.value!!.id)
    }

    @Test
    fun showTheToursAgainStartsTheCardTour() {
        start()
        // The tours come by themselves again, as for a user.
        Tours.off = false
        tap("help:tours")
        awaitStep()
        assertEquals(Tours.Run(Tours.CARD), Tours.running.value)
        assertFalse(Tours.CATEGORIES in Prefs.tours!!.done)
    }

    companion object {
        const val PULL = "/data/local/tmp/reci-help"
    }
}
