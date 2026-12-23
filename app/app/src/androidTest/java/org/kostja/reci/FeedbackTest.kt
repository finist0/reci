package org.kostja.reci

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.text.TextRange
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isFocused
import org.hamcrest.Matcher
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMapping
import org.kostja.reci.data.AnkiReader
import org.kostja.reci.data.AnkiText
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Picture
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Telemetry
import org.kostja.reci.ui.AppActivity
import java.io.File

// The statistics notice and switch, reporting a card and writing to the developer, on a device
// with the server faked: ./gradlew connectedDebugAndroidTest.
@RunWith(AndroidJUnit4::class)
class FeedbackTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun freshStart() {
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
    }

    @After
    fun close() {
        activity?.close()
        Picture.picked = null
    }

    private fun launch(closeNotice: Boolean = true, route: String? = null) {
        FakeServer.install(closeNotice)
        val intent = Intent(ctx, AppActivity::class.java)
        if (route != null) intent.putExtra(AppActivity.EXTRA_ROUTE, route)
        activity = ActivityScenario.launch(intent)
        // A route opens a word screen over the card, which then never picks a card.
        if (route == null) compose.awaitCard() else compose.waitForIdle()
    }

    private fun click(text: String, substring: Boolean = false) {
        compose.onNodeWithText(text, substring = substring).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun exists(text: String, substring: Boolean = false) =
        runCatching { compose.onNodeWithText(text, substring = substring).assertExists() }.isSuccess

    private fun waitPosts(kind: String, n: Int = 1) {
        compose.waitUntil(10_000) { FakeServer.of(kind).size >= n }
        assertEquals(n, FakeServer.of(kind).size)
    }

    private fun report() {
        // The flag sits after the text of a long card.
        compose.onAllNodesWithContentDescription("Сообщить об ошибке")[0].performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun theFirstStartTellsAboutStatisticsAndWhereToTurnThemOff() {
        launch(closeNotice = false)
        compose.onNodeWithTag("statsNotice").assertExists()
        assertTrue(exists("Настройки → Обратная связь → «Анонимная статистика»", substring = true))
        waitPosts("ping")
        assertEquals(Telemetry.id, FakeServer.of("ping")[0].getString("id"))
        assertEquals("android", FakeServer.of("ping")[0].getString("platform"))
        click("✕")
        compose.onNodeWithTag("statsNotice").assertDoesNotExist()
        activity!!.recreate()
        compose.waitForIdle()
        compose.onNodeWithTag("statsNotice").assertDoesNotExist()
    }

    @Test
    fun withStatisticsOffNothingIsSent() {
        FakeServer.install(closeNotice = false)
        Telemetry.enabled = false
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
        compose.onNodeWithTag("statsNotice").assertDoesNotExist()
        click("Дальше")
        Thread.sleep(500)
        assertEquals(emptyList<Any>(), FakeServer.posts.toList())
    }

    @Test
    fun theLastCrashIsOfferedOnceAndSentOnYes() {
        File(ctx.filesDir, "crash-v2.txt").writeText("java.lang.IllegalStateException: boom\n\tat org.kostja.reci.X")
        launch()
        assertTrue(exists("Приложение закрылось с ошибкой"))
        click("Отправить")
        waitPosts("feedback")
        val m = FakeServer.of("feedback")[0]
        assertEquals("crash", m.getString("kind"))
        assertTrue(m.getString("text").startsWith("java.lang.IllegalStateException: boom"))
        assertTrue(m.has("env"))
        assertFalse(File(ctx.filesDir, "crash-v2.txt").exists())
        activity?.close()
        launch()
        assertFalse(exists("Приложение закрылось с ошибкой"))
    }

    @Test
    fun aDeclinedCrashReportIsDroppedUnsent() {
        File(ctx.filesDir, "crash-v2.txt").writeText("java.lang.IllegalStateException: boom")
        launch()
        click("Не отправлять")
        Thread.sleep(500)
        assertEquals(emptyList<Any>(), FakeServer.of("feedback"))
        assertFalse(File(ctx.filesDir, "crash-v2.txt").exists())
    }

    @Test
    fun aCardIsReportedFromTheCardAndTheEmailIsRemembered() {
        launch()
        val key = Repo.current()!!.key
        report()
        assertTrue(exists("Что не так с карточкой?"))
        compose.onNodeWithText("Отправить").assertIsNotEnabled()
        click("Ударение")
        click("Отправить")
        assertTrue(exists("Напишите, что не так"))
        compose.onNodeWithTag("comment").performTextInput("ударение на втором слоге")
        compose.onNodeWithTag("email").performTextInput("me@example.org")
        click("Отправить")
        waitPosts("feedback")
        val m = FakeServer.of("feedback")[0]
        assertEquals("card", m.getString("kind"))
        assertEquals(key, m.getJSONObject("card").getString("key"))
        assertEquals("stress", m.getJSONObject("card").getString("problem"))
        assertEquals("sr-ru", m.getJSONObject("card").getString("deck"))
        assertEquals("ударение на втором слоге", m.getString("text"))
        assertEquals("me@example.org", m.getString("email"))
        assertNotEquals(Telemetry.id, m.getString("id"))
        assertTrue(m.getJSONObject("env").getString("device").isNotBlank())
        report()
        compose.onNodeWithTag("email").assert(hasText("me@example.org"))
    }

    // In a winter theme the form has the line of the card round it, or it would melt into the dark
    // picture: the edge of the form is lighter than the form just inside it. A theme that draws no
    // line round the card draws none round the form either.
    @Test
    fun theFormHasTheLineOfTheCardRoundItInAWinterTheme() {
        Prefs.pickTheme("winter-fir", Prefs.theme)
        launch()
        report()
        val (edge, inside) = edgeAndInside()
        assertTrue("edge $edge, inside $inside", edge > inside + 0.02f)
    }

    @Test
    fun theFormHasNoLineRoundItInAThemeWithoutOne() {
        launch()
        report()
        val (edge, inside) = edgeAndInside()
        assertEquals(inside, edge, 0.01f)
    }

    // The brightness of the form at its left edge and a little inside it, half way down, where
    // nothing is drawn on it.
    private fun edgeAndInside(): Pair<Float, Float> {
        val px = dialogPixels()
        val y = px.height / 2
        val density = ctx.resources.displayMetrics.density
        return px[0, y].luminance() to px[(8 * density).toInt(), y].luminance()
    }

    private fun dialogPixels(): PixelMap {
        val end = SystemClock.uptimeMillis() + 60_000
        while (true) {
            try {
                return compose.onNodeWithTag("reportDialog").captureToImage().toPixelMap()
            } catch (e: AssertionError) {
                if (e.message != "Failed waiting for PixelCopy!" || SystemClock.uptimeMillis() > end) throw e
                compose.waitForIdle()
            }
        }
    }

    // TalkBack hears which kind of error is chosen: the kinds are radio buttons, one selected.
    @Test
    fun theChosenKindOfErrorIsSelected() {
        launch()
        report()
        val stress = compose.onNodeWithText("Ударение")
        val translation = compose.onNodeWithText("Перевод")
        stress.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertIsNotSelected()
        translation.assertIsNotSelected()
        stress.performClick()
        compose.waitForIdle()
        stress.assertIsSelected()
        translation.assertIsNotSelected()
        translation.performClick()
        compose.waitForIdle()
        stress.assertIsNotSelected()
        translation.assertIsSelected()
    }

    @Test
    fun aMistypedEmailIsCaughtBeforeSending() {
        launch()
        report()
        click("Перевод")
        compose.onNodeWithTag("comment").performTextInput("не тот перевод")
        compose.onNodeWithTag("email").performTextInput("me@example")
        click("Отправить")
        assertTrue(exists("Проверьте адрес почты"))
        Thread.sleep(300)
        assertEquals(0, FakeServer.of("feedback").size)
    }

    @Test
    fun anArticleOffersTheKindsOfErrorsThatFitIt() {
        Repo.setCategories(setOf("X:compare"))
        launch()
        assertTrue(Repo.current()!!.key.startsWith("cmp:"))
        report()
        assertTrue(exists("Ошибка в тексте"))
        assertFalse(exists("Ударение"))
    }

    @Test
    fun aWordOpenedFromSearchOrAListIsReportedFromItsScreen() {
        launch(route = "grammar:w:кућа")
        report()
        click("Пример")
        compose.onNodeWithTag("comment").performTextInput("пример без слова")
        click("Отправить")
        waitPosts("feedback")
        assertEquals("кућа", FakeServer.of("feedback")[0].getJSONObject("card").getString("word"))
    }

    @Test
    fun theFlagOnTheLockCardOpensTheFormInTheApp() {
        launch(route = "report:кућа")
        assertTrue(exists("Что не так с карточкой?"))
        click("Отмена")
        // The flag on the lock card tapped again for the same word.
        ctx.startActivity(
            Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "report:кућа")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        compose.waitUntil(10_000) { exists("Что не так с карточкой?") }
        click("Отмена")
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.awaitCard()
    }

    // An imported card has the flag as well; its form starts with what the deck says of the card,
    // and only what is left in goes.
    @Test
    fun anImportedCardIsReportedWithThePartsLeftInTheForm() {
        val deck = AnkiText.read("#columns:Word\tMeaning\tNote\nvodica\tводичка\tx\n".toByteArray())
        val preview = AnkiReader.map(deck, mapOf("Text" to AnkiMapping(0, 1, note = 2)))
        val (family, card) = ImportLibrary(ctx).use { db ->
            val family = db.commit("Report fixture", "sr", "ru", preview, expected = db.revision, origin = "moja.tsv")
            family to db.cards("sr").single { it.word == "vodica" }.id
        }
        try {
            Repo.refreshLibrary()
            waitIo()
            launch(route = "report:$card")
            compose.waitUntil(10_000) { compose.onAllNodesWithTag("reportDeck").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("reportDeck").assert(hasText("Report fixture"))
            compose.onNodeWithTag("reportSource").assert(hasText("moja.tsv"))
            compose.onNodeWithTag("reportType").assert(hasText("Text · Слово: Word, Перевод: Meaning, Примечание: Note"))
            compose.onNodeWithTag("picture").assertExists()
            assertTrue(exists("снимок карточки, название колоды, откуда колода, тип записи и поля, исходная запись", substring = true))
            click("Карточка разобрана с ошибкой")
            compose.onNodeWithTag("reportSource").performScrollTo().performTextClearance()
            compose.onNodeWithTag("reportRaw").performScrollTo().performClick()
            compose.waitForIdle()
            assertTrue(exists("Вместе с сообщением уйдёт: снимок карточки, название колоды, тип записи и поля, слово карточки и начало её текста, версия приложения, устройство и настройки.", substring = true))
            // The comment may stay empty: the parts say what is wrong.
            click("Отправить")
            waitPosts("feedback")
            val m = FakeServer.of("feedback")[0]
            val sent = m.getJSONObject("card")
            assertEquals(listOf("vodica", "parse"), listOf(sent.getString("word"), sent.getString("problem")))
            assertTrue(sent.getString("key").startsWith("t:"))
            assertEquals("""{"deck":"Report fixture","type":"Text · Слово: Word, Перевод: Meaning, Примечание: Note"}""", sent.getJSONObject("imported").toString())
            assertFalse(sent.has("deck"))
            assertEquals("image/jpeg", m.getJSONObject("image").getString("type"))
        } finally {
            ImportLibrary(ctx).use { db -> db.delete(family, db.revision) }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test
    fun theRecentAppsOpenTheCardNotTheFormTheLockCardOpenedBefore() {
        FakeServer.install(closeNotice = true)
        activity = ActivityScenario.launch(
            Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "report:кућа")
                .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        )
        compose.awaitCard()
        assertFalse(exists("Что не так с карточкой?"))
    }

    @Test
    fun aTurnedScreenKeepsTheFormFromTheLockCardOnce() {
        launch(route = "report:кућа")
        activity!!.recreate()
        compose.waitForIdle()
        click("Отмена")
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.awaitCard()
    }

    @Test
    fun aTurnedScreenKeepsTheFormFromTheLockCardOverTheScreenUnderIt() {
        launch(route = "schools")
        ctx.startActivity(
            Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "report:кућа")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        compose.waitUntil(10_000) { exists("Что не так с карточкой?") }
        activity!!.recreate()
        compose.waitForIdle()
        click("Отмена")
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        assertTrue(exists("Куда пойти учиться?"))
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.awaitCard()
    }

    @Test
    fun withoutNetworkAMessageWaitsAndGoesOutLater() {
        launch()
        FakeServer.status = -1
        report()
        click("Другое")
        compose.onNodeWithTag("comment").performTextInput("карточка повторяется")
        click("Отправить")
        compose.waitUntil(10_000) { FakeServer.of("feedback").isNotEmpty() }
        assertEquals(1, Telemetry.waiting)
        compose.openSettings()
        compose.waitForIdle()
        assertTrue(exists("Ждут отправки: 1"))
        FakeServer.status = 204
        activity!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        activity!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.waitUntil(10_000) { Telemetry.waiting == 0 }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theMessageFieldsTakeSeveralLinesAndCountUpToTheServersLimit() {
        launch()
        report()
        compose.onNodeWithTag("comment-count", useUnmergedTree = true).assertTextEquals("0 / 2000")
        compose.onNodeWithTag("comment").performTextInput("перевод")
        compose.onNodeWithTag("comment").performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithTag("comment").performTextInput("и пример")
        compose.onNodeWithTag("comment").assert(hasText("перевод\nи пример"))
        compose.onNodeWithTag("comment-count", useUnmergedTree = true).assertTextEquals("16 / 2000")
        click("Отмена")
        compose.openSettings()
        compose.waitForIdle()
        click("Написать разработчику")
        compose.onNodeWithTag("message-count", useUnmergedTree = true).assertTextEquals("0 / 4000")
        compose.onNodeWithTag("message").performTextInput("x".repeat(4100))
        compose.onNodeWithTag("message-count", useUnmergedTree = true).assertTextEquals("4000 / 4000")
    }

    // Microsoft SwiftKey sends Enter after a space as one batch: it drops the space, then presses Enter.
    @Test
    fun enterAfterASpaceBreaksTheLineWithAKeyboardThatTrimsTheSpace() {
        launch()
        compose.openSettings()
        compose.waitForIdle()
        click("Написать разработчику")
        compose.onNodeWithTag("message").performTextInput("Hi hi ")
        onView(isFocused()).inRoot(isDialog()).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(View::class.java)
            override fun getDescription() = "type as SwiftKey does"
            override fun perform(uiController: UiController, view: View) {
                val ic = view.onCreateInputConnection(EditorInfo())!!
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.finishComposingText()
                val now = android.os.SystemClock.uptimeMillis()
                val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
                for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                    ic.sendKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_ENTER, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags))
                ic.endBatchEdit()
            }
        })
        compose.waitForIdle()
        // The line breaks after the word, and the cursor goes to the new line. No letter is
        // typed there through this connection: the keyboard of the phone holds one of its own,
        // and a word it takes back for composing would give its place to the letter.
        val message = compose.onNodeWithTag("message").fetchSemanticsNode().config
        assertEquals("Hi hi\n", message[SemanticsProperties.EditableText].text)
        assertEquals(TextRange(6), message[SemanticsProperties.TextSelectionRange])
    }

    @Test
    fun writingToTheDeveloperFromTheSettings() {
        launch()
        compose.openSettings()
        compose.waitForIdle()
        click("Написать разработчику")
        click("Отправить")
        assertTrue(exists("Напишите сообщение"))
        compose.onNodeWithTag("message").performTextInput("Добавьте глаголы движения")
        click("Отправить")
        waitPosts("feedback")
        val m = FakeServer.of("feedback")[0]
        assertEquals("app", m.getString("kind"))
        assertEquals("Добавьте глаголы движения", m.getString("text"))
        assertFalse(m.has("card"))
        assertFalse(m.has("email"))
    }

    // A photo of noise, the hardest case for JPEG: it must still come under the limit.
    private fun noise(w: Int, h: Int): Bitmap {
        val r = java.util.Random(1)
        return Bitmap.createBitmap(IntArray(w * h) { r.nextInt() or 0xff000000.toInt() }, w, h, Bitmap.Config.ARGB_8888)
    }

    // The picture is made off the main thread: wait until the form shows it or says it failed.
    private fun attach() {
        compose.onNodeWithTag("attach").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("picture").fetchSemanticsNodes().isNotEmpty() || exists("Эту картинку не удалось открыть")
        }
    }

    private fun writeToTheDeveloper() {
        compose.openSettings()
        compose.waitForIdle()
        click("Написать разработчику")
    }

    @Test
    fun aPictureGoesWithAMessageScaledDownAsAJpeg() {
        launch()
        // Square noise is the worst case for the size of the JPEG.
        Picture.picked = { noise(3000, 3000) }
        writeToTheDeveloper()
        assertFalse(exists("Картинка уйдёт только разработчику", substring = true))
        attach()
        compose.onNodeWithTag("picture").assertExists()
        assertTrue(exists("Картинка уйдёт только разработчику", substring = true))
        compose.onNodeWithTag("message").performTextInput("Посмотрите на снимок")
        click("Отправить")
        waitPosts("feedback")
        val image = FakeServer.of("feedback")[0].getJSONObject("image")
        assertEquals("image/jpeg", image.getString("type"))
        val jpeg = Base64.decode(image.getString("data"), Base64.DEFAULT)
        assertTrue("${jpeg.size} bytes", jpeg.size <= Picture.MAX_BYTES)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        assertEquals(Picture.MAX_SIDE to Picture.MAX_SIDE, o.outWidth to o.outHeight)
    }

    @Test
    fun aRemovedPictureStaysBehindAndAnUnreadableOneIsSaidSo() {
        launch()
        Picture.picked = { null }
        report()
        attach()
        assertTrue(exists("Эту картинку не удалось открыть"))
        Picture.picked = { noise(400, 300) }
        attach()
        assertFalse(exists("Эту картинку не удалось открыть"))
        // The icon on the line of the count gives way to the picture, and comes back when it goes.
        compose.onNodeWithContentDescription("Приложить картинку").assertDoesNotExist()
        compose.onNodeWithTag("unattach").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("picture").assertDoesNotExist()
        compose.onNodeWithContentDescription("Приложить картинку").assertIsDisplayed()
        click("Перевод")
        compose.onNodeWithTag("comment").performTextInput("не тот перевод")
        click("Отправить")
        waitPosts("feedback")
        assertFalse(FakeServer.of("feedback")[0].has("image"))
    }

    @Test
    fun theStatisticsSwitchAndWhatIsSent() {
        launch()
        waitPosts("ping")
        compose.openSettings("Обратная связь")
        assertTrue(exists("Последний раз:", substring = true))
        click("Что отправляется")
        compose.onNodeWithTag("packet").assert(hasText(Telemetry.id, substring = true))
        click("Закрыть")
        click("Анонимная статистика")
        assertFalse(Telemetry.enabled)
        click("Анонимная статистика")
        assertTrue(Telemetry.enabled)
    }

    @Test
    fun whatIsSentShowsBothIdsAndForgetsThemOnRequest() {
        launch()
        waitPosts("ping")
        val (id, feedbackId) = Telemetry.id to Telemetry.feedbackId
        compose.openSettings("Обратная связь")
        click("Что отправляется")
        compose.onNodeWithTag("installId").assert(hasText(id))
        compose.onNodeWithTag("feedbackId").assert(hasText(feedbackId))
        click("Удалить мои данные с сервера")
        click("Отмена")
        assertTrue(FakeServer.of("forget").isEmpty())
        click("Удалить мои данные с сервера")
        click("Удалить")
        compose.waitUntil(5000) { FakeServer.of("forget").isNotEmpty() && Telemetry.id != id }
        val sent = FakeServer.of("forget").single()
        assertEquals(id, sent.getString("id"))
        assertEquals(feedbackId, sent.getString("feedbackId"))
        // The screen follows the new ids once the main thread has run changed().
        compose.waitUntil(5000) { runCatching { compose.onNodeWithTag("installId").assert(hasText(Telemetry.id)) }.isSuccess }
        assertNotEquals(feedbackId, Telemetry.feedbackId)
    }

    @Test
    fun statisticsCountShownCardsAndAnswers() {
        launch()
        waitPosts("ping")
        click("Знаю")
        click("Знаю")
        click("Дальше")
        click("Не знаю")
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.waitForIdle()
        val c = Telemetry.counts()
        assertEquals(1, c.getJSONObject("answers").getInt("know"))
        assertEquals(1, c.getJSONObject("answers").getInt("dontknow"))
        assertTrue(c.getInt("cards") >= 1)
        assertEquals(1, c.getJSONObject("opened").getInt("search"))
    }

    // Catches the activity a tap would start, without starting it.
    private fun catchStart(tap: () -> Unit): Intent {
        var caught: Intent? = null
        val inst = InstrumentationRegistry.getInstrumentation()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                caught = intent
                return Instrumentation.ActivityResult(0, null)
            }
        }
        inst.addMonitor(monitor)
        try {
            tap()
            compose.waitUntil(5_000) { caught != null }
        } finally {
            inst.removeMonitor(monitor)
        }
        return caught!!
    }

    @Test
    fun helpTheAuthorSharesRatesAndStars() {
        launch()
        compose.openSettings()
        click("Поделиться")
        compose.onNodeWithText("Поделиться приложением").assertIsDisplayed()
        val chooser = catchStart { compose.onNodeWithContentDescription("Поделиться").performClick() }
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val text = (chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))!!.getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text.contains("Android: https://play.google.com/store/apps/details?id=org.kostja.reci"))
        assertTrue(text.contains("iPhone: https://apps.apple.com/app/id6831608708"))
        assertTrue(text.contains("Компьютер: https://finist0.github.io/reci/web/"))
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.enterSettingsSection("Обратная связь")
        click("Помочь автору")
        compose.onNodeWithText("Поделиться с другом").assertDoesNotExist()
        val rate = catchStart { click("Оценить приложение") }
        assertTrue(rate.dataString!!.endsWith("details?id=org.kostja.reci"))
        assertEquals("https://github.com/finist0/reci", catchStart { click("Поставить звезду на GitHub") }.dataString)
        val opened = Telemetry.counts().getJSONObject("opened")
        assertEquals(listOf(1, 1, 1), listOf("share", "rate", "star").map { opened.getInt(it) })
    }
}
