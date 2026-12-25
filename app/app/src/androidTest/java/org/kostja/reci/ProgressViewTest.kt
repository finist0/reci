package org.kostja.reci

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Progress
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.StudyDays
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.SettingsProgress
import java.time.LocalDateTime
import java.time.ZoneId

// The pictures of «Мой прогресс»: what a screen reader hears, and that the periods can be read in
// full on a phone, with a large text, in the dark and on a tablet.
@RunWith(AndroidJUnit4::class)
class ProgressViewTest {
    @get:Rule
    val compose = createComposeRule()

    private val today = 20811L

    // Noon of a day before Thursday 24 December 2026.
    private fun ago(days: Long) = LocalDateTime.of(2026, 12, 24, 12, 0).minusDays(days).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun learned(days: Long) = Progress(State.KNOWN, phase = Repo.LEARNED, ivl = 7, due = ago(days) + 7 * 86_400_000L, learnedAt = ago(days), last = ago(days))

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        val now = ago(0)
        Repo.now = { now }
        Repo.replaceProgress(mapOf("вода" to learned(0), "кућа" to learned(1), "да" to learned(40)))
        waitIo()
    }

    @After
    fun restore() {
        Repo.now = System::currentTimeMillis
        Repo.resetAll()
        waitIo()
    }

    private fun show(width: Int = 360, scale: Float = 1f) {
        compose.setContent {
            val conf = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = width
                screenHeightDp = 640
                smallestScreenWidthDp = minOf(width, 640)
            }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalDensity provides Density(LocalDensity.current.density, scale)) {
                ReciTheme {
                    Box(Modifier.requiredSize(width.dp, 640.dp)) {
                        Column(Modifier.verticalScroll(rememberScrollState())) { SettingsProgress(0) {} }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun told(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    private fun pick(period: String) {
        compose.onNodeWithText(period).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(period).assertIsSelected()
    }

    // Each period can be picked and read whole, and both pictures stay as wide as their panel.
    private fun checkScreen() {
        for (period in listOf("7 дней", "30 дней", "12 месяцев")) {
            pick(period)
            val lines = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(period).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(lines) }
            // Not by hasVisualOverflow: see ShareAppLayoutTest.assertWhole.
            val l = lines.single()
            val whole = (0 until l.lineCount).none { l.isLineEllipsized(it) || l.getLineRight(it) - l.getLineLeft(it) > l.size.width }
            assertTrue("$period is cut", whole && !l.didOverflowHeight)
        }
        val panel = compose.onNodeWithTag("row:Выучено по дням").getUnclippedBoundsInRoot()
        for (tag in listOf("learnedBars", "row:Дни с карточками")) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            val b = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
            assertTrue("$tag: $b in $panel", b.left >= panel.left && b.right <= panel.right)
        }
    }

    @Test
    fun eachPictureIsOneElementInWords() {
        show()
        assertEquals("23 декабря: 1; 24 декабря: 1", told("learnedBars"))
        pick("12 месяцев")
        assertEquals("ноябрь 2026: 1; декабрь 2026: 2", told("learnedBars"))
        assertEquals("23 декабря, 24 декабря", told("row:Дни с карточками"))
    }

    @Test
    fun atLeastAndTheNoteStayOnlyWhileTheyReachBeforeTheJournal() {
        val note = "Карточка помнит только последний показ, поэтому дней с карточками могло быть больше."
        show()
        compose.onNode(hasText("Дней подряд") and hasText("не меньше 2")).assertExists()
        compose.onNodeWithText(note).assertExists()
        compose.runOnIdle { Prefs.replaceStudyDays(StudyDays.Journal(listOf(today - 40, today - 1, today), today - 40)) }
        compose.onNode(hasText("Дней подряд") and hasText("2")).assertExists()
        compose.onNodeWithText(note).assertDoesNotExist()
        compose.runOnIdle { Prefs.replaceStudyDays(StudyDays.Journal(listOf(today - 40), today - 40)) }
        compose.onNode(hasText("Последний день с карточками") and hasText("14 ноября")).assertExists()
    }

    @Test
    fun aPhone() {
        show()
        checkScreen()
    }

    @Test
    fun aLargeText() {
        show(width = 320, scale = 2f)
        checkScreen()
    }

    @Test
    fun aTabletInTheDark() {
        Prefs.pickTheme("palette", 5)
        show(width = 800, scale = 1.3f)
        checkScreen()
        val weeks = compose.onNodeWithTag("row:Дни с карточками").getUnclippedBoundsInRoot()
        assertTrue("the weeks are spread: $weeks", weeks.right - weeks.left <= 341.dp)
    }
}
