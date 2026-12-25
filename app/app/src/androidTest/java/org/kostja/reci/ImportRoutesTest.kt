package org.kostja.reci

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.LanguagePair
import org.kostja.reci.data.Repo
import org.kostja.reci.data.LibraryBackup
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.ImportActivity
import org.kostja.reci.ui.ImportCoordinator
import org.kostja.reci.ui.ImportSession
import org.kostja.reci.ui.ListDrafts
import java.net.HttpURLConnection

@RunWith(AndroidJUnit4::class)
class ImportRoutesTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val requests = java.util.concurrent.atomic.AtomicInteger()
    private val oldFactory = ImportActivity.createCoordinator
    private var scenario: ActivityScenario<ImportActivity>? = null
    private var document: Uri? = null
    private val alias get() = android.content.ComponentName(ctx, "org.kostja.reci.ui.ImportDeck")

    @Before fun enable() {
        freshPrefs()
        ImportActivity.createCoordinator = { context ->
            ImportCoordinator(context) { uri ->
                requests.incrementAndGet()
                object : HttpURLConnection(uri.toURL()) {
                    override fun getResponseCode() = 200
                    override fun getInputStream() = inst.context.assets.open(
                        if (uri.path.endsWith(".apkg")) "anki/modern.apkg" else "anki/pair.tsv"
                    )
                    override fun getContentLengthLong() = -1L
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy() = false
                }
            }
        }
    }
    @After fun restore() {
        scenario?.close()
        document?.let { ctx.contentResolver.delete(it,null,null) }
        ImportActivity.createCoordinator = oldFactory
        for (deck in listOf("ru","en")) ListDrafts.delete(ctx,LanguagePair("sr",deck))
    }
    private fun launch(intent: Intent = Intent()) {
        if (intent.action == null) intent.setClass(ctx,ImportActivity::class.java)
        else {
            val routes = ctx.packageManager.queryIntentActivities(intent.setPackage(ctx.packageName),0)
            Assert.assertTrue(routes.any { it.activityInfo.name == alias.className })
            intent.component = alias
        }
        scenario = ActivityScenario.launch(intent)
    }
    // Between two activities the app has no screen at all, which is no error while one is awaited.
    private fun shows(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
    private fun waitText(text: String) {
        compose.waitUntil(60000) { shows(hasText(text)) }
    }
    private fun tap(text: String) {
        waitText(text)
        compose.waitUntil(60000) { compose.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        press(compose.onNodeWithText(text))
    }
    private fun press(node: SemanticsNodeInteraction) {
        settleKeyboard()
        still(node)
        node.performScrollTo()
        still(node)
        node.performClick()
    }
    // Text put in while the keyboard still attaches to the field can be wiped.
    private fun type(node: SemanticsNodeInteraction, text: String) {
        node.requestFocus()
        settleKeyboard(up = true)
        node.performTextInput(text)
    }
    // The keyboard opened by a text input slides in over several frames and the
    // screen shrinks with it, so a button scrolled into view can leave it before
    // the click lands. Wait until the node keeps its place over two frames.
    private fun still(node: SemanticsNodeInteraction) {
        var before = node.fetchSemanticsNode().boundsInWindow
        compose.waitUntil(60000) {
            twoFrames()
            val after = node.fetchSemanticsNode().boundsInWindow
            (after == before).also { before = after }
        }
    }
    private fun twoFrames() = repeat(2) {
        val drawn = java.util.concurrent.CountDownLatch(1)
        inst.runOnMainSync { android.view.Choreographer.getInstance().postFrameCallback { drawn.countDown() } }
        drawn.await(5,java.util.concurrent.TimeUnit.SECONDS)
    }
    // How far the keyboard reaches up the screen; null while a field is edited and it is not up, or
    // while a dialog that closes still has the focus: the keyboard comes back after it.
    private fun keyboard(): Int? {
        var height: Int? = 0
        inst.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).firstOrNull() ?: return@runOnMainSync
            val ime = androidx.core.view.WindowInsetsCompat.Type.ime()
            val insets = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
            val editing = activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java).isAcceptingText
            height = if (insets?.isVisible(ime) == true) insets.getInsets(ime).bottom
                else if (editing || !activity.hasWindowFocus()) null else 0
        }
        return height
    }
    // The list shrinks as the keyboard comes up and goes back to the field edited: a row scrolled
    // to before that is gone again. After a dialog the keyboard may stay away from a field edited.
    private fun settleKeyboard(up: Boolean = false) {
        val end = android.os.SystemClock.elapsedRealtime() + 5000
        var before = keyboard()
        compose.waitUntil(60000) {
            twoFrames()
            val after = keyboard()
            (after == before && (after != null && (after > 0 || !up) || android.os.SystemClock.elapsedRealtime() > end)).also { before = after }
        }
    }
    // The draft of a word list is a lazy list: a node below the screen exists once scrolled to.
    private fun reach(what: SemanticsMatcher): SemanticsNodeInteraction {
        settleKeyboard()
        compose.waitUntil(60000) { runCatching { compose.onNode(hasScrollToIndexAction()).performScrollToNode(what) }.isSuccess }
        return compose.onNode(what)
    }
    private fun translation(word: String) = reach(hasTestTag("translation-$word"))
    private fun remove(word: String) {
        press(reach(hasContentDescription("Убрать: $word")))
    }
    private fun saveList() {
        reach(hasText("Сохранить список"))
        tap("Сохранить список")
    }
    private fun draftRows(): List<Pair<String,String>> {
        val rows = ArrayList<Pair<String,String>>()
        scenario!!.onActivity { activity ->
            val session = activity.onRetainCustomNonConfigurationInstance() as ImportSession
            requireNotNull(session.draft).rows.mapTo(rows) { it.word to it.origin }
        }
        return rows
    }
    private fun preview() {
        tap("Предпросмотр")
        waitText("Сохранить колоду")
        scenario!!.recreate()
        waitText("Сохранить колоду")
    }
    private fun testDocument(name: String): Uri {
        val directory = java.io.File(ctx.cacheDir,"route-fixtures").apply { mkdirs() }
        return androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName + ".route-fixtures",java.io.File(directory,name))
    }
    private fun fixture(file: String = "modern.apkg", name: String = file): Uri {
        val uri = testDocument(name)
        document = uri
        requireNotNull(ctx.contentResolver.openOutputStream(uri)).use { out ->
            inst.context.assets.open("anki/" + file).use { it.copyTo(out) }
        }
        ctx.grantUriPermission(ctx.packageName,uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return uri
    }

    @Test fun restartAfterProcessDeathAtEachBackupBoundary() {
        val component = android.content.ComponentName(ctx,"org.kostja.reci.BackupCrashProvider")
        val manager = ctx.packageManager
        val old = manager.getComponentEnabledSetting(component)
        val uri = Uri.parse("content://"+ctx.packageName+".backup-test")
        val bytes = inst.context.assets.open("sample.recibackup").use { it.readBytes() }
        val tags = (Decks.all.map { it.target } + listOf("sr","fr")).distinct()
        val stops = listOf("marker","prepared","library","route","committed") + tags.flatMap { listOf("progress:$it","prefs:$it") }
        try {
            manager.setComponentEnabledSetting(component,android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                android.content.pm.PackageManager.DONT_KILL_APP)
            for (stop in stops) {
                val id = java.util.UUID.randomUUID().toString()
                val args = android.os.Bundle().apply { putByteArray("archive",bytes); putString("stop",stop) }
                requireNotNull(ctx.contentResolver.acquireUnstableContentProviderClient(uri)).use { client ->
                    try {
                        client.call("interrupt",id,args)
                        Assert.fail("writer survived $stop")
                    } catch (_: android.os.DeadObjectException) {
                        // The next call acquires a fresh provider in a new process.
                    }
                }
                val deadline = android.os.SystemClock.elapsedRealtime() + 10000
                var recovered: android.os.Bundle? = null
                while (recovered == null && android.os.SystemClock.elapsedRealtime() < deadline) {
                    try {
                        recovered = ctx.contentResolver.acquireUnstableContentProviderClient(uri)?.use { it.call("recover",id,null) }
                    } catch (_: android.os.DeadObjectException) { }
                    if (recovered == null) android.os.SystemClock.sleep(50)
                }
                val result = requireNotNull(recovered) { "Recovery provider unavailable at $stop" }
                Assert.assertEquals(stop,stop != "committed",result.getBoolean("before"))
                Assert.assertEquals(stop,stop == "committed",result.getBoolean("after"))
                Assert.assertEquals(stop,if (stop == "committed") 2 else 0,result.getInt("private"))
                Assert.assertEquals(stop,"device",result.getString("local"))
            }
        } finally {
            manager.setComponentEnabledSetting(component,old,android.content.pm.PackageManager.DONT_KILL_APP)
        }
    }

    @Test fun exportWaitsForThePendingShowingClock() {
        Repo.allProgress()
        val release = java.util.concurrent.CountDownLatch(1)
        val waiting = java.util.concurrent.CountDownLatch(1)
        val unit = java.util.concurrent.TimeUnit.SECONDS
        val before = org.kostja.reci.data.Prefs.cardCount
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            waiting.countDown()
            if (release.await(3,unit)) org.kostja.reci.data.Prefs.bumpCardCount()
        }
        Assert.assertTrue(waiting.await(5,unit))
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val snapshot = worker.submit<Int> { Repo.backupWork { app ->
                org.kostja.reci.data.Backup.projection(app,Decks.current.target).getJSONObject("prefs").optInt("cardCount")
            } }
            try {
                snapshot.get(300,java.util.concurrent.TimeUnit.MILLISECONDS)
                Assert.fail("export overtook the pending showing")
            } catch (_: java.util.concurrent.TimeoutException) { } finally { release.countDown() }
            Assert.assertEquals(before+1,snapshot.get(10,unit).toInt())
        } finally { release.countDown(); worker.shutdownNow() }
    }

    @Test fun compatibleProgressPickerAcceptsAnUntypedDocument() {
        FakeServer.install(closeNotice = true)
        ActivityScenario.launch<AppActivity>(Intent(ctx,AppActivity::class.java)).use {
            compose.awaitCard()
            compose.openSettings("Данные и прогресс")
            val opened = java.util.concurrent.atomic.AtomicReference<Intent>()
            val monitor = object : Instrumentation.ActivityMonitor() {
                override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                    opened.set(intent)
                    return Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null)
                }
            }
            inst.addMonitor(monitor)
            try {
                tap("Загрузить прогресс из файла")
                compose.waitUntil(60000) { opened.get() != null }
                Assert.assertEquals(Intent.ACTION_OPEN_DOCUMENT,opened.get().action)
                Assert.assertTrue("application/octet-stream" in opened.get().getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty())
            } finally { inst.removeMonitor(monitor) }
        }
    }

    @Test fun fullBackupPickerPreviewsBeforeReplacingTheLibrary() {
        FakeServer.install(closeNotice = true)
        val uri = testDocument("sample.recibackup")
        document = uri
        val prior = java.io.File.createTempFile("prior-library-",".recibackup",ctx.cacheDir)
        Repo.backupWork { app ->
            prior.outputStream().use { LibraryBackup.export(app,it) }
        }
        requireNotNull(ctx.contentResolver.openOutputStream(uri)).use { out -> inst.context.assets.open("sample.recibackup").use { it.copyTo(out) } }
        val result = Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(uri))
        val monitor = inst.addMonitor(IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addDataType("*/*")
        },result,true)
        try {
            ActivityScenario.launch<AppActivity>(Intent(ctx,AppActivity::class.java)).use {
                compose.awaitCard()
                compose.openSettings("Данные и прогресс")
                tap("Восстановить всю библиотеку")
                waitText("Карточек: 2")
                compose.onNodeWithText("Отмена").performClick()
                compose.onNodeWithText("Заменить всю библиотеку?").assertDoesNotExist()
                tap("Восстановить всю библиотеку")
                waitText("Карточек: 2")
                compose.onNodeWithText("Заменить").performClick()
                compose.waitUntil(60000) { Decks.current.id == "pair.fr.en" }
                val destination = testDocument("saved.recibackup")
                val create = inst.addMonitor(IntentFilter(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); addDataType("*/*")
                },Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(destination)),true)
                try {
                    tap("Сохранить всю библиотеку")
                    compose.waitUntil(60000) {
                        runCatching {
                            requireNotNull(ctx.contentResolver.openInputStream(destination)).use { input ->
                                LibraryBackup.read(ctx,input).use { image -> image.count == 2 }
                            }
                        }.getOrDefault(false)
                    }
                } finally {
                    inst.removeMonitor(create)
                    ctx.contentResolver.delete(destination,null,null)
                }
            }
        } finally {
            inst.removeMonitor(monitor)
            try {
                prior.inputStream().use { LibraryBackup.read(ctx,it) }.use { archive ->
                    Repo.restoreBackup(archive) { stage ->
                        if (stage == "library") inst.runOnMainSync {
                            val count = org.kostja.reci.data.Prefs.cardCount
                            Assert.assertNull(Repo.current())
                            Repo.step(1)
                            Assert.assertEquals(count,org.kostja.reci.data.Prefs.cardCount)
                        }
                    }
                }
            } finally { prior.delete() }
        }
    }

    @Test fun oversizedNotesStillOpenTheDeckForReview() {
        pickDocument(fixture("mixed-vocabulary.apkg"))
        compose.onNodeWithText("Пропущены записи с очень длинным полем: 2",substring = true).assertExists()
        compose.onNodeWithText("Аудио и изображения не импортируются",substring = true).assertExists()
        compose.onNodeWithText("Curso").assertExists()
    }
    @Test fun interruptedLinkOffersRetryWithoutStartingAnotherDownload() {
        val coordinator = ImportCoordinator(ctx)
        val job = coordinator.newJob()
        val link = "https://example.org/pair.tsv"
        try {
            job.resolve("request").writeText(org.json.JSONObject().put("family",java.util.UUID.randomUUID().toString()).toString())
            job.resolve("download").writeText(link)
            coordinator.release(job)
            launch()
            tap("Продолжить")
            waitText("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.")
            compose.onNodeWithText(link).assertExists()
            Assert.assertEquals(0,requests.get())
        } finally { coordinator.discard(job) }
    }

    @Test fun chooseDocument() = pickDocument(fixture())

    // Answers the file picker with document and keeps the mail program shut.
    private fun answering(document: Uri, sent: java.util.concurrent.atomic.AtomicReference<Intent>) = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? = when (intent.action) {
            Intent.ACTION_OPEN_DOCUMENT -> Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(document))
            Intent.ACTION_SENDTO -> { sent.set(intent); Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null) }
            else -> null
        }
    }

    @Test fun aDamagedDeckOffersAMailWithItsDiagnostics() {
        val uri = testDocument("Spanish & Co.apkg")
        document = uri
        requireNotNull(ctx.contentResolver.openOutputStream(uri)).use { it.write("PK broken".toByteArray()) }
        val sent = java.util.concurrent.atomic.AtomicReference<Intent>()
        val monitor = answering(uri,sent)
        inst.addMonitor(monitor)
        try {
            launch()
            waitText("Выбрать файл")
            compose.onNodeWithText("Написать нам письмо").assertDoesNotExist()
            tap("Выбрать файл")
            tap("Написать нам письмо")
            compose.waitUntil(60000) { sent.get() != null }
            compose.onNodeWithText("reci.serbian.app@gmail.com").assertExists()
            val address = requireNotNull(sent.get().data)
            Assert.assertEquals("mailto",address.scheme)
            Assert.assertTrue(address.toString().startsWith("mailto:reci.serbian.app@gmail.com?subject="))
            val text = Uri.decode(address.toString().substringAfter("&body=")).replace("\r\n","\n")
            Assert.assertTrue(text,text.startsWith("Файл: Spanish & Co.apkg, 1 KB\nВставьте ссылку на колоду, если она есть:\n\nДиагностика:\nstep: read\nerror: invalidArchive\napp: "))
            Assert.assertTrue(text,text.contains("\nsystem: android, Android ") && text.endsWith("\nformat: apkg"))
            tap("Скопировать текст письма")
            waitText("Текст письма скопирован")
        } finally { inst.removeMonitor(monitor) }
    }

    @Test fun aFailedDownloadNamesItsLinkAndADismissedReviewOffersNoMail() {
        val fail = java.util.concurrent.atomic.AtomicBoolean(true)
        val full = java.util.concurrent.atomic.AtomicBoolean()
        val coordinator = ImportCoordinator(ctx) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode() = if (fail.get()) 503 else 200
                override fun getInputStream(): java.io.InputStream {
                    if (full.get()) throw java.io.IOException("write failed",android.system.ErrnoException("write",android.system.OsConstants.ENOSPC))
                    return inst.context.assets.open("anki/pair.tsv")
                }
                override fun getContentLengthLong() = -1L
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
        val session = org.kostja.reci.ui.ImportSession(ctx,coordinator)
        fun take(link: String) {
            inst.runOnMainSync { session.take(org.kostja.reci.ui.DeckInput.Link(link)) }
            compose.waitUntil(60000) { !session.busy }
        }
        try {
            val link = "https://example.org/pair.tsv?token=secret"
            take(link)
            val draft = requireNotNull(session.mail)
            Assert.assertTrue(draft,draft.startsWith("Файл: pair.tsv\nСсылка на колоду: $link\n"))
            Assert.assertTrue(draft,draft.contains("\nstep: download\nerror: network\n"))
            take("http://example.org/pair.tsv")
            Assert.assertNull("A bad link is for the user to mend",session.mail)
            fail.set(false)
            full.set(true)
            take(link)
            Assert.assertEquals("Недостаточно места. Освободите место и повторите импорт.",session.message)
            Assert.assertNull(session.mail)
            full.set(false)
            take(link)
            Assert.assertNotNull(session.source)
            Assert.assertNull(session.mail)
            inst.runOnMainSync { session.discardFile() }
            Assert.assertNull(session.mail)
        } finally { inst.runOnMainSync { session.close() } }
    }

    @Test fun pickTextWithUnknownExtension() = pickDocument(fixture("pair.tsv","vocab.export"))

    private fun pickDocument(uri: Uri) {
        val result = Instrumentation.ActivityResult(Activity.RESULT_OK,Intent().setData(uri))
        val monitor = inst.addMonitor(IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addDataType("*/*")
        },result,true)
        try { launch(); tap("Выбрать файл"); preview() }
        finally { inst.removeMonitor(monitor) }
    }
    @Test fun bothImportEntrancesAreAvailable() {
        fun checkEntrance() {
            val row = compose.onNodeWithText("Мои колоды")
            row.assertExists()
        }
        FakeServer.install(closeNotice = true)
        ActivityScenario.launch<AppActivity>(Intent(ctx,AppActivity::class.java)).use {
            compose.waitUntil(60_000) {
                compose.onAllNodesWithContentDescription("Настройки").fetchSemanticsNodes().isNotEmpty()
            }
            compose.openSettings()
            checkEntrance()
            tap("Что учим")
            checkEntrance()
        }
    }

    @Test fun settingsOpensTheLibrary() {
        FakeServer.install(closeNotice = true)
        ActivityScenario.launch<AppActivity>(Intent(ctx,AppActivity::class.java)).use {
            compose.waitUntil(60_000) {
                compose.onAllNodesWithContentDescription("Настройки").fetchSemanticsNodes().isNotEmpty()
            }
            compose.openSettings()
            tap("Мои колоды")
            waitText("Выбрать файл")
            compose.onNodeWithContentDescription("Назад").performClick()
        }
    }
    private fun preparePaste(fresh: Boolean = true) {
        if (fresh) launch()
        waitText("Ссылка HTTPS")
        type(compose.onNodeWithText("Ссылка HTTPS"),"https://example.org/pair.tsv")
        tap("Скачать и проверить")
        if (fresh) preview() else {
            tap("Предпросмотр")
            waitText("Сохранить колоду")
        }
        for ((label,tag) in listOf("Учу" to "fr","Перевод на" to "en")) {
            compose.onNodeWithTag("language-" + label).performScrollTo().performClick()
            type(compose.onNodeWithTag("languageQuery"),tag)
            compose.onNodeWithTag("languageCode").performClick()
        }
        compose.onNodeWithTag("deckName").performScrollTo().performTextReplacement("Routes fixture")
    }

    @Test fun saveAndStudySelectsTheImportedPair() {
        preparePaste()
        try {
            tap("Сохранить и учить")
            compose.waitUntil(60000) {
                Decks.current.target == "fr" && Decks.current.native == "en" &&
                    Repo.current()?.imported == true
            }
            compose.waitUntil(60000) { shows(hasContentDescription("Настройки")) }
            Assert.assertTrue(Repo.categories.all { it.startsWith("S:") })
            compose.openSettings()
            compose.enterSettingsSection("Что учим")
            val section = Repo.deckSections.first().id
            compose.onNodeWithTag(section).assertDoesNotExist()
            compose.onNodeWithContentDescription("Разделы").performScrollTo().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
            compose.onNodeWithTag(section).assertIsOn()
            finishApp()
        } finally { forgetImport() }
    }
    private fun finishApp() = inst.runOnMainSync { androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<AppActivity>().forEach { it.finish() } }
    private fun forgetImport() {
        freshPrefs()
        org.kostja.reci.data.ImportLibrary(ctx).use { db ->
            db.families().filter { it.name == "Routes fixture" }.forEach { db.delete(it.id,db.revision) }
        }
        Repo.refreshLibrary()
        waitIo()
    }

    @Test fun pasteLink() {
        preparePaste()
        tap("Сохранить колоду")
        tap("Routes fixture · fr → en")
        tap("Удалить колоду")
        val confirm = hasText("Удалить колоду") and hasAnyAncestor(isDialog())
        compose.waitUntil(60000) { compose.onAllNodes(confirm).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(confirm).performClick()
        waitText("Изменения сохранены")
        scenario?.close()
        launch()
        waitText("Выбрать файл")
        compose.onNodeWithText("Routes fixture · fr → en").assertDoesNotExist()
    }
    @Test fun shareLinkWaitsForDownload() {
        launch(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://example.org/pair.tsv"))
        waitText("Скачать и проверить")
        Assert.assertEquals(0,requests.get())
        tap("Скачать и проверить")
        preview()
    }
    @Test fun viewPackageLinkWaitsForDownload() {
        launch(Intent(Intent.ACTION_VIEW,Uri.parse("https://example.org/modern.apkg")))
        waitText("Скачать и проверить")
        Assert.assertEquals(0,requests.get())
        tap("Скачать и проверить")
        preview()
    }
    @Test fun possibleGuessesAreSelectedAndKeepExplicitOverrides() {
        launch()
        waitText("Выбрать файл")
        lateinit var session: org.kostja.reci.ui.ImportSession
        scenario!!.onActivity { session = it.onRetainCustomNonConfigurationInstance() as org.kostja.reci.ui.ImportSession }
        val section = org.kostja.reci.data.AnkiSection("child","Parent::Child")
        val type = org.kostja.reci.data.AnkiType("t","Words",listOf("word","meaning"))
        val words = listOf("山川","森林","土地","花園","河水")
        val notes = words.map { org.kostja.reci.data.AnkiNote(null,"t",listOf(it,it),listOf(section)) }
        try {
            inst.runOnMainSync {
                session.source = AnkiSource(notes,mapOf("t" to type),false)
                session.selected = setOf(section.id)
                session.mappings = mapOf("t" to org.kostja.reci.data.AnkiMapping())
                session.preview()
            }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertEquals("possible",session.review?.learned?.confidence)
            Assert.assertEquals("zh",session.learned)
            Assert.assertEquals("zh",session.translation)
            for ((label,tag) in listOf("Учу" to "zh","Перевод на" to "ja")) {
                compose.onNodeWithTag("language-" + label).performScrollTo().performClick()
                type(compose.onNodeWithTag("languageQuery"),tag)
                compose.onNodeWithTag("languageCode").performClick()
            }
            inst.runOnMainSync {
                session.source = AnkiSource(notes.mapIndexed { i,n ->
                    n.copy(fields=listOf("かな" + words[i],"한글" + words[i]))
                },mapOf("t" to type),false)
                session.preview()
            }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertNotEquals("zh",session.review?.learned?.tag)
            Assert.assertEquals("zh",session.learned)
            Assert.assertEquals("ja",session.translation)
        } finally { inst.runOnMainSync { session.close() } }
    }

    @Test fun aFileOfNewWordsWithoutFieldNamesGoesIntoTheDeckWhoseLanguagesItHas() {
        val coordinator = ImportCoordinator(ctx)
        val cases = org.json.JSONObject(inst.context.assets.open("anki/new-words.json").use { it.reader().readText() }).getJSONArray("cases")
        val families = ArrayList<String>()
        try {
            for (c in (0 until cases.length()).map(cases::getJSONObject)) {
                val dir = coordinator.newJob()
                try {
                    val family = "Words-" + java.util.UUID.randomUUID()
                    fun review(rows: String) = c.getJSONArray(rows).let { a ->
                        val file = dir.resolve("source.tsv")
                        file.writeText((0 until a.length()).joinToString("\n") { a.getJSONArray(it).let { r -> r.getString(0) + "\t" + r.getString(1) } })
                        val parsed = coordinator.read(file)
                        val mapping = coordinator.mappings(parsed,null)
                        coordinator.review(parsed,mapping,family = family) to coordinator.mappingNames(parsed,mapping)
                    }
                    fun save(review: Pair<org.kostja.reci.ui.ImportReview,String>) = coordinator.commit(review.first,family,
                        c.getString("learned"),c.getString("translation"),family,coordinator.catalogue().first,review.second)
                    families += family
                    save(review("stored"))
                    val update = review("file")
                    val about = c.getString("about")
                    Assert.assertEquals(about,c.getString("direction"),update.first.change.name.lowercase())
                    val counts = c.optJSONArray("counts")
                    // The library compares again when it saves.
                    if (counts == null) Assert.assertThrows(about,IllegalArgumentException::class.java) { save(update) }
                    else {
                        Assert.assertEquals(about,(0..2).map(counts::getInt),
                            listOf(update.first.changes.first,update.first.changes.second,update.first.unchanged))
                        save(update)
                    }
                    val stored = c.getJSONArray("stored").length()
                    org.kostja.reci.data.ImportLibrary(ctx).use { Assert.assertEquals(about,stored + (counts?.getInt(0) ?: 0),it.size(family)) }
                } finally { coordinator.discard(dir) }
            }
        } finally {
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                val known = db.families().map { it.id }.toSet()
                families.filter { it in known }.forEach { db.delete(it,db.revision) }
            }
        }
    }

    @Test fun staleReviewKeepsItsSourceAndReversedMappingCreatesANewFamily() {
        val counted = java.util.concurrent.CountDownLatch(1)
        val coordinator = object : ImportCoordinator(ctx) {
            override fun affected(id: String, revision: Long): Triple<Int,Int,Int> {
                check(counted.await(60,java.util.concurrent.TimeUnit.SECONDS))
                return super.affected(id,revision)
            }
        }
        val dir = coordinator.newJob()
        val file = dir.resolve("source.tsv")
        inst.context.assets.open("anki/pair.tsv").use { input -> file.outputStream().use { input.copyTo(it) } }
        val parsed = coordinator.read(file)
        val mapping = coordinator.mappings(parsed,null)
        val original = java.util.UUID.randomUUID().toString()
        val review = coordinator.review(parsed,mapping)
        val title = "Routes-" + original
        coordinator.commit(review,title,"fr","en",original,coordinator.catalogue().first,coordinator.mappingNames(parsed,mapping))
        val (revision,rows) = coordinator.catalogue()
        val existing = rows.single { it.id == original }
        val session = org.kostja.reci.ui.ImportSession(ctx,coordinator)
        try {
            inst.runOnMainSync {
                session.revision = revision
                session.choose(existing)
                Assert.assertNull(session.affected)
                session.job = dir
                session.source = parsed
                session.selected = parsed.notes.flatMap { it.sections }.map { it.id }.toSet()
                session.mappings = mapping
                session.preview()
            }
            counted.countDown()
            compose.waitUntil(60000) { !session.busy && session.affected != null }
            val count = review.preview.cards.distinctBy { org.kostja.reci.data.ImportLibrary.sourceKey(it) }.size
            Assert.assertTrue(count > 0)
            Assert.assertEquals(Triple(count,0,0),session.affected)
            Assert.assertEquals(count,session.unchanged)
            Assert.assertEquals(Triple(0,0,0),session.changes)
            inst.runOnMainSync {
                session.mappings = mapping.mapValues { (_,m) -> m?.copy(word=m.meaning,meaning=m.word) }
                session.preview()
            }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertTrue(session.reverse)
            coordinator.rename(existing,"New title",revision)
            inst.runOnMainSync { session.commit() }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertEquals(coordinator.catalogue().first,session.revision)
            Assert.assertTrue(file.isFile)
            Assert.assertTrue(session.reverse)
            inst.runOnMainSync { session.commit() }
            compose.waitUntil(60000) { !session.busy }
            val after = coordinator.catalogue().second
            Assert.assertEquals("New title",after.single { it.id == original }.name)
            Assert.assertTrue(after.any { it.id != original && it.name == title && it.learned == "en" })
        } finally {
            counted.countDown()
            inst.runOnMainSync { session.close() }
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                db.families().filter { it.id == original || it.name == title }.forEach { db.delete(it.id,db.revision) }
            }
        }
    }

    @Test fun deletionRequiresLoadedCountsAndAnotherConfirmationAfterAStar() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val coordinator = object : ImportCoordinator(ctx) {
            override fun affected(id: String, revision: Long): Triple<Int,Int,Int> {
                entered.countDown()
                check(release.await(30,java.util.concurrent.TimeUnit.SECONDS))
                return super.affected(id,revision)
            }
        }
        ImportActivity.createCoordinator = { coordinator }
        val dir = coordinator.newJob()
        val id = java.util.UUID.randomUUID().toString()
        try {
            val file = inst.context.assets.open("anki/pair.tsv").use { coordinator.stage("pair.tsv",it,dir) }
            val parsed = coordinator.read(file)
            coordinator.commit(coordinator.review(parsed,coordinator.mappings(parsed,null)),
                "Count fixture","fr","en",id,coordinator.catalogue().first)
            launch()
            tap("Count fixture · fr → en")
            Assert.assertTrue(entered.await(30,java.util.concurrent.TimeUnit.SECONDS))
            waitText("Удалить колоду")
            compose.onNodeWithText("Удалить колоду").assertIsNotEnabled()
            compose.onNodeWithText("Изменить языки").assertIsNotEnabled()
            val (version,rows) = coordinator.catalogue()
            coordinator.rename(rows.single { it.id == id },"Updated count fixture",version)
            release.countDown()
            waitText("Updated count fixture")
            tap("Удалить колоду")
            val confirm = hasText("Удалить колоду") and hasAnyAncestor(isDialog())
            compose.waitUntil(60000) { compose.onAllNodes(confirm).fetchSemanticsNodes().isNotEmpty() }
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                val sections = db.sectionIds(id)
                val card = db.cards("fr").first { it.sections.any(sections::contains) }
                db.update(card.id,org.kostja.reci.data.Progress(),org.kostja.reci.data.Progress(fav=true))
            }
            compose.onNode(confirm).performClick()
            waitText("Колода изменилась. Откройте её снова.")
            Assert.assertTrue(coordinator.catalogue().second.any { it.id == id })
            tap("Удалить колоду")
            compose.waitUntil(60000) { compose.onAllNodes(confirm).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(confirm).performClick()
            waitText("Изменения сохранены")
            Assert.assertFalse(coordinator.catalogue().second.any { it.id == id })
        } finally {
            release.countDown()
            coordinator.discard(dir)
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.delete(id,db.revision) }
        }
    }

    @Test fun staleInPlaceUpdateReadsNewMetadataAndRequiresANewTargetAfterDeletion() {
        val coordinator = ImportCoordinator(ctx)
        val dir = coordinator.newJob()
        val file = dir.resolve("source.tsv")
        file.writeText("#separator:tab\n#guid column:3\npain\tbread\tg1\nlait\tmilk\tg2\n")
        val parsed = coordinator.read(file)
        val mapping = coordinator.mappings(parsed,null)
        val family = java.util.UUID.randomUUID().toString()
        coordinator.commit(coordinator.review(parsed,mapping),"Before","fr","en",family,
            coordinator.catalogue().first,coordinator.mappingNames(parsed,mapping))
        val session = org.kostja.reci.ui.ImportSession(ctx,coordinator)
        try {
            file.writeText(file.readText().replace("bread","loaf"))
            inst.runOnMainSync { session.start(null,android.os.Bundle().apply {
                putString("job",dir.name)
                putString("family",family)
                putBoolean("editing",true)
            }) }
            compose.waitUntil(60000) { !session.busy }
            inst.runOnMainSync { session.preview() }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertEquals(Triple(0,1,0),session.changes)
            Assert.assertEquals(1,session.unchanged)
            val target = requireNotNull(session.editing)
            coordinator.rename(target,"Concurrent edit",session.revision)
            inst.runOnMainSync { session.commit() }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertEquals("Concurrent edit",session.name)
            coordinator.delete(target,session.revision)
            inst.runOnMainSync { session.commit() }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertNull(session.editing)
            Assert.assertNull(session.review)
            Assert.assertNotEquals(family,session.family)
            Assert.assertTrue(file.exists())
            Assert.assertFalse(coordinator.catalogue().second.any { it.id == family })
        } finally {
            inst.runOnMainSync { session.close() }
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                if (db.families().any { it.id == family }) db.delete(family,db.revision)
            }
        }
    }

    @Test fun parentBranchReviewsEverySelectedTypeAndPublicationSurvivesRefreshFailure() {
        var failRefresh = false
        val coordinator = object : ImportCoordinator(ctx) {
            override fun catalogue() = if (failRefresh) throw java.io.IOException() else super.catalogue()
        }
        val dir = coordinator.newJob()
        val file = dir.resolve("source.tsv")
        file.writeText("#separator:tab\n#deck column:3\n#notetype column:4\n" +
            "pain\tbread\tSchool::Food\tWords\nbonjour\thello\tSchool::Greetings\tGreetings\n" +
            "lait\tmilk\tOther\tWords\n")
        val family = java.util.UUID.randomUUID().toString()
        ImportActivity.createCoordinator = { coordinator }
        launch()
        waitText("Выбрать файл")
        lateinit var session: org.kostja.reci.ui.ImportSession
        scenario!!.onActivity { session = it.onRetainCustomNonConfigurationInstance() as org.kostja.reci.ui.ImportSession }
        try {
            inst.runOnMainSync { session.start(null,android.os.Bundle().apply {
                putString("job",dir.name)
                putString("family",family)
            }) }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertFalse("School" in session.sectionNames.values)
            inst.runOnMainSync {
                session.selected = session.branches.getValue("School")
                session.preview()
            }
            compose.waitUntil(60000) { !session.busy }
            compose.onNodeWithText("Words · Карточек: 1\npain — bread").performScrollTo().assertExists()
            compose.onNodeWithText("Greetings · Карточек: 1\nbonjour — hello").performScrollTo().assertExists()
            inst.runOnMainSync {
                session.learned = "fr"
                session.translation = "en"
                failRefresh = true
                session.commit()
            }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertTrue(session.message.startsWith("Изменения сохранены."))
            Assert.assertTrue(session.message.endsWith("Не удалось прочитать или сохранить колоду"))
            Assert.assertNull(session.review)
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                Assert.assertEquals(2,db.affected(family,db.revision).first)
            }
        } finally {
            inst.runOnMainSync { session.close() }
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.delete(family,db.revision) }
        }
    }

    @Test fun closingReleasesAnUndeliveredSlotAndDisconnectsABlockedTransfer() {
        for (duringAllocation in listOf(true,false)) {
            val paused = java.util.concurrent.CountDownLatch(1)
            val resume = java.util.concurrent.CountDownLatch(1)
            val staged = java.util.concurrent.atomic.AtomicReference<java.io.File>()
            val coordinator = object : ImportCoordinator(ctx,connect = { uri ->
                object : HttpURLConnection(uri.toURL()) {
                    override fun getResponseCode(): Int {
                        paused.countDown()
                        // Some providers ignore thread interruption until the handle closes.
                        while (resume.count > 0) try {
                            check(resume.await(20,java.util.concurrent.TimeUnit.SECONDS))
                        } catch (_: InterruptedException) { continue }
                        throw java.io.IOException("closed")
                    }
                    override fun connect() {}
                    override fun disconnect() = resume.countDown()
                    override fun usingProxy() = false
                }
            }) {
                override fun newJob(): java.io.File {
                    val dir = super.newJob()
                    staged.set(dir)
                    if (duringAllocation) {
                        paused.countDown()
                        check(resume.await(20,java.util.concurrent.TimeUnit.SECONDS))
                    }
                    return dir
                }
            }
            val session = org.kostja.reci.ui.ImportSession(ctx,coordinator)
            try {
                inst.runOnMainSync { session.take(org.kostja.reci.ui.DeckInput.Link("https://example.org/pair.tsv")) }
                Assert.assertTrue(paused.await(20,java.util.concurrent.TimeUnit.SECONDS))
                inst.runOnMainSync { session.close() }
                if (duringAllocation) resume.countDown()
                compose.waitUntil(15000) { !staged.get().exists() }
                Assert.assertEquals(0L,resume.count)
            } finally { resume.countDown(); inst.runOnMainSync { session.close() } }
        }
    }

    @Test fun recoveringPublishedJobShowsSuccess() {
        val dir = java.io.File(ctx.cacheDir,"anki-intake/" + java.util.UUID.randomUUID()).apply { mkdirs() }
        val source = dir.resolve("source.tsv")
        inst.context.assets.open("anki/pair.tsv").use { input -> source.outputStream().use { input.copyTo(it) } }
        val coordinator = ImportCoordinator(ctx)
        val parsed = coordinator.read(source)
        val review = coordinator.review(parsed,parsed.types.mapValues { org.kostja.reci.data.AnkiReader.suggest(it.value.fields) })
        val family = java.util.UUID.randomUUID().toString()
        coordinator.commit(review,"Recovery","fr","en",family,coordinator.catalogue().first,job=dir.name)
        lateinit var session: org.kostja.reci.ui.ImportSession
        try {
            inst.runOnMainSync {
                session = org.kostja.reci.ui.ImportSession(ctx,coordinator)
                session.start(null,android.os.Bundle().apply { putString("job",dir.name); putString("family",family) })
            }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertNull(session.source)
            Assert.assertEquals("Изменения сохранены",session.message)
        } finally {
            inst.runOnMainSync { session.close() }
            org.kostja.reci.data.ImportLibrary(ctx).use { it.delete(family,it.revision) }
        }
    }

    @Test fun restoredPickerDeliveryAndUntappedLink() {
        lateinit var session: org.kostja.reci.ui.ImportSession
        val uri = fixture()
        launch(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"https://example.org/deck.apkg"))
        waitText("Скачать и проверить")
        val saved = android.os.Bundle()
        scenario!!.onActivity { inst.callActivityOnSaveInstanceState(it,saved) }
        scenario!!.close()
        inst.runOnMainSync {
            session = org.kostja.reci.ui.ImportSession(ctx,ImportCoordinator(ctx))
            session.start(null,saved)
        }
        compose.waitUntil(60000) { !session.busy }
        Assert.assertEquals("https://example.org/deck.apkg",session.url)
        inst.runOnMainSync { session.close() }
        val reading = java.util.concurrent.CountDownLatch(1)
        val resume = java.util.concurrent.CountDownLatch(1)
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun catalogue(): Pair<Long,List<org.kostja.reci.data.ImportFamily>> {
                reading.countDown()
                check(resume.await(30,java.util.concurrent.TimeUnit.SECONDS))
                return super.catalogue()
            }
        } }
        val pending = android.os.Bundle()
        lateinit var interrupted: org.kostja.reci.ui.ImportSession
        try {
            launch()
            Assert.assertTrue(reading.await(30,java.util.concurrent.TimeUnit.SECONDS))
            scenario!!.onActivity { activity ->
                interrupted = activity.onRetainCustomNonConfigurationInstance() as org.kostja.reci.ui.ImportSession
                interrupted.take(org.kostja.reci.ui.DeckInput.Document(uri))
                inst.callActivityOnSaveInstanceState(activity,pending)
            }
        } finally { resume.countDown() }
        compose.waitUntil(60000) { interrupted.source != null }
        scenario!!.close()
        inst.runOnMainSync {
            session = org.kostja.reci.ui.ImportSession(ctx,ImportCoordinator(ctx))
            session.start(null,pending)
        }
        try { compose.waitUntil(60000) { session.source != null } }
        finally { inst.runOnMainSync { session.close() } }
    }

    @Test fun externalProviderRequiresGrantAndAcceptsUnnamedText() {
        fun send(grant: Boolean) {
            ctx.startActivity(Intent().setClassName(inst.context.packageName,ImportFixtureSender::class.java.name)
                .putExtra("grant",grant).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val coordinator = ImportCoordinator(ctx)
        val seed = java.util.UUID.randomUUID().toString()
        val dir = coordinator.newJob()
        try {
            val file = inst.context.assets.open("anki/pair.tsv").use { coordinator.stage("pair.tsv",it,dir) }
            val parsed = coordinator.read(file)
            coordinator.commit(coordinator.review(parsed,coordinator.mappings(parsed,null)),
                "Seed","fr","en",seed,coordinator.catalogue().first)
            send(false)
            waitText("Не удалось прочитать или сохранить колоду")
            preparePaste(fresh=false)
            tap("Сохранить колоду")
            waitText("Routes fixture · fr → en")
            compose.onNodeWithContentDescription("Назад").performClick()
        } finally {
            coordinator.discard(dir)
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                db.families().filter { it.id == seed || it.name == "Routes fixture" }.forEach { db.delete(it.id,db.revision) }
            }
        }
        send(true)
        tap("Предпросмотр")
        waitText("Сохранить колоду")
        val uri = Uri.parse("content://" + inst.context.packageName + ".export/download")
        fun canRead() = ctx.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),
            Intent.FLAG_GRANT_READ_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        Assert.assertTrue(canRead())
        for (view in listOf("Предпросмотр","Открыть каталог")) {
            compose.onNodeWithContentDescription("Назад").performClick()
            waitText(view)
        }
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitUntil(60000) { !canRead() }
        val session = org.kostja.reci.ui.ImportSession(ctx,ImportCoordinator(ctx))
        try {
            inst.runOnMainSync { session.start(null,android.os.Bundle().apply { putString("document",uri.toString()) }) }
            compose.waitUntil(60000) { !session.busy }
            Assert.assertNull(session.source)
            Assert.assertEquals("Не удалось прочитать или сохранить колоду",session.message)
        } finally { inst.runOnMainSync { session.close() } }
    }

    @Test fun readableViewDocumentStillRequiresAnExplicitGrant() {
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(fixture(),"application/octet-stream"))
        waitText("Не удалось прочитать или сохранить колоду")
        compose.onNodeWithText("Предпросмотр").assertDoesNotExist()
    }

    private fun grantedArchive(send: Boolean) {
        val uri = Uri.parse("content://" + inst.context.packageName + ".export/modern.apkg")
        val intent = if (send) Intent(Intent.ACTION_SEND).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM,uri)
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/octet-stream")
        val routes = ctx.packageManager.queryIntentActivities(intent.setPackage(ctx.packageName),0)
        Assert.assertTrue("A file sender must be able to find the app",routes.any { it.activityInfo.name == alias.className })
        ctx.startActivity(Intent().setClassName(inst.context.packageName,ImportFixtureSender::class.java.name)
            .putExtra("grant",true).putExtra("archive",true).putExtra("send",send)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            tap("Предпросмотр")
            waitText("Сохранить колоду")
            inst.runOnMainSync {
                androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                    .filterIsInstance<ImportActivity>().single().recreate()
            }
            waitText("Сохранить колоду")
        } finally {
            inst.runOnMainSync {
                androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                    .filterIsInstance<ImportActivity>().forEach { it.finish() }
            }
        }
    }
    @Test fun shareDocument() = grantedArchive(true)
    @Test fun viewDocument() = grantedArchive(false)

    private fun typed(node: SemanticsNodeInteraction) =
        node.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text

    @Test fun aListMadeFromPastedWordsAndTheFavouritesIsSavedAsAPrivateDeckOfThePair() {
        Repo.resetAll()
        waitIo()
        inst.runOnMainSync { Repo.toggleFav(requireNotNull(Repo.word("молим"))) }
        try {
            launch()
            tap("Создать список")
            type(compose.onNodeWithText("Название списка"),"К пятнице")
            type(compose.onNodeWithText("Слова"),"kuća, molim\nnepoznato – neznano\nnepoznato drugo")
            tap("Добавить слова")
            reach(hasText("Слов: 4"))
            Assert.assertEquals("",typed(reach(hasText("Слова"))))
            tap("Добавить избранное")
            reach(hasText("Слов: 4"))
            val rows = listOf("кућа" to "дом; здание","молим" to "пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)",
                "nepoznato" to "neznano","nepoznato drugo" to "")
            for ((word,translation) in rows) Assert.assertEquals(word,translation,typed(translation(word)))
            Assert.assertEquals(listOf("кућа" to "deck","молим" to "deck","nepoznato" to "own","nepoznato drugo" to ""),draftRows())
            reach(hasText("Свой перевод"))
            // A screen reader hears the word as the label of the field, and the text typed in it.
            translation("nepoznato").assert(hasText("nepoznato") and hasText("neznano") and
                SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription))
            translation("nepoznato drugo").assert(hasText("Нужен перевод"))

            saveList()
            waitText("Впишите перевод или уберите слова без перевода")
            translation("nepoznato drugo").performTextReplacement("  ")
            remove("nepoznato drugo")
            reach(hasText("Слов: 3"))
            translation("кућа").performTextReplacement("дом;  кућа-здание")
            saveList()
            waitText("К пятнице · sr → ru")
            waitText("Изменения сохранены")

            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                val family = db.families().single { it.name == "К пятнице" }
                Assert.assertEquals("sr" to "ru",family.learned to family.translation)
                val section = db.sections("sr","ru").single { it.family == family.id }
                Assert.assertEquals("К пятнице",section.name)
                Assert.assertEquals(listOf("кућа" to "дом; кућа-здание",rows[1],"nepoznato" to "neznano"),
                    db.cards("sr").filter { section.id in it.sections }.map { it.word to it.meaning })
                val sources = db.readableDatabase.rawQuery("SELECT source FROM cards WHERE family=?",arrayOf(family.id)).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0)) }
                }
                Assert.assertTrue(sources.toString(),sources.size == 3 && sources.all { it.startsWith("g:") })
            }
            compose.waitUntil(60000) { Repo.deckSections.any { it.name == "К пятнице" } }

            tap("Учить столбиком")
            waitText("Скрыть переводы")
            compose.onNodeWithText("К пятнице").assertExists()
            for (word in listOf("кућа","молим","nepoznato")) compose.onNodeWithTag("column:$word").assertExists()
            inst.runOnMainSync { androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).filterIsInstance<AppActivity>().forEach { it.finish() } }
        } finally {
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                db.families().filter { it.name == "К пятнице" }.forEach { db.delete(it.id,db.revision) }
            }
            Repo.resetAll()
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test fun wiktionaryIsAskedOnlyForTheConfirmedWordsWithoutATranslation() {
        val saved = org.json.JSONObject(inst.context.assets.open("school-lists-wiktionary.json").bufferedReader().use { it.readText() })
            .getJSONArray("wikitext")
        fun response(title: String) = (0 until saved.length()).map { saved.getJSONObject(it) }
            .first { it.getString("title") == title }.getJSONObject("response").toString()
        val answers = mapOf("pospanko" to response("ljubav"),"nepoznato" to response("кућа"))
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        ImportActivity.createCoordinator = { context ->
            ImportCoordinator(context) { uri ->
                val page = java.net.URLDecoder.decode(uri.rawQuery.substringAfter("&page="),"UTF-8")
                asked += uri.host + " " + page
                object : HttpURLConnection(uri.toURL()) {
                    override fun getResponseCode() = 200
                    override fun getInputStream() = answers.getValue(page).byteInputStream()
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy() = false
                }
            }
        }
        try {
            launch()
            tap("Создать список")
            type(compose.onNodeWithText("Название списка"),"Вики")
            type(compose.onNodeWithText("Слова"),"кућа, pospanko, nepoznato")
            tap("Добавить слова")
            reach(hasText("Слов: 3"))
            reach(hasText("Найти в Викисловаре: 2"))
            waitText("Слова без перевода можно поискать в Викисловаре: по кнопке они будут отправлены на ru.wiktionary.org.")
            tap("Найти в Викисловаре: 2")
            waitText("Отправить эти слова на ru.wiktionary.org?\n\npospanko\nnepoznato")
            compose.onNodeWithText("Отмена").performClick()
            compose.waitForIdle()
            Assert.assertEquals("a declined confirmation sends nothing",emptyList<String>(),asked.toList())
            tap("Найти в Викисловаре: 2")
            compose.onNodeWithText("Отправить").performClick()
            waitText("Нашлось в Викисловаре: 1 из 2")
            Assert.assertEquals(listOf("ru.wiktionary.org pospanko","ru.wiktionary.org nepoznato"),asked.toList())
            Assert.assertEquals("дом; здание",typed(translation("кућа")))
            Assert.assertEquals("любовь",typed(translation("pospanko")))
            Assert.assertEquals("",typed(translation("nepoznato")))
            reach(hasText("Викисловарь"))
            remove("nepoznato")
            saveList()
            waitText("Вики · sr → ru")
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                val family = db.families().single { it.name == "Вики" }
                val section = db.sections("sr","ru").single { it.family == family.id }
                val card = db.cards("sr").filter { section.id in it.sections }[1]
                Assert.assertEquals(listOf("pospanko","любовь","","","Wiktionary (CC BY-SA 4.0): https://ru.wiktionary.org/wiki/ljubav"),
                    listOf(card.word,card.meaning,card.example,card.gloss,card.note))
            }
        } finally {
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                db.families().filter { it.name == "Вики" }.forEach { db.delete(it.id,db.revision) }
            }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test fun aListKeepsItsNameAndWordsWhenItCannotBeSavedYet() {
        Repo.resetAll()
        waitIo()
        launch()
        tap("Создать список")
        saveList()
        waitText("Введите название списка")
        type(reach(hasText("Название списка")),"Пусто")
        saveList()
        waitText("Добавьте в список хотя бы одно слово")
        reach(hasText("Добавить избранное"))
        tap("Добавить избранное")
        waitText("В избранном нет слов для этой пары языков")
        type(reach(hasText("Слова")),"ђак")
        tap("Добавить слова")
        reach(hasText("Слов: 1"))
        toDecks()
        tap("Создать список")
        Assert.assertEquals("Пусто",typed(reach(hasText("Название списка"))))
        Assert.assertEquals("школьник; ученик",typed(translation("ђак")))
        reach(hasText("Из словаря"))
    }

    private fun toDecks() {
        val button = reach(hasText("Мои колоды") and hasClickAction())
        still(button)
        button.performClick()
    }

    private fun switch(deck: String) {
        val switched = java.util.concurrent.CountDownLatch(1)
        Repo.switchDeck(deck) { switched.countDown() }
        Assert.assertTrue(switched.await(60,java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test fun anUnsavedListWaitsWhenAnImportIsSavedAndStudied() {
        Repo.resetAll()
        waitIo()
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Черновик")
        type(compose.onNodeWithText("Слова"),"pospanko – соня")
        tap("Добавить слова")
        reach(hasText("Слов: 1"))
        toDecks()
        preparePaste(fresh = false)
        try {
            tap("Сохранить и учить")
            val question = hasText("Список не сохранён. Закрыть и потерять его?")
            compose.waitUntil(60000) { shows(question) || Decks.current.target == "fr" && Repo.current()?.imported == true }
            compose.waitUntil(60000) { shows(question) || shows(hasContentDescription("Настройки")) }
            compose.onNode(question).assertDoesNotExist()
            finishApp()
            switch("sr-ru")
            launch()
            tap("Создать список")
            waitText("sr → ru")
            Assert.assertEquals("Черновик",typed(reach(hasText("Название списка"))))
            Assert.assertEquals("соня",typed(translation("pospanko")))
        } finally { forgetImport() }
    }

    @Test fun anUnsavedListOutlivesTheScreenAndTheProcessAndStaysInItsPair() {
        Repo.resetAll()
        waitIo()
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Черновик")
        type(compose.onNodeWithText("Слова"),"кућа, pospanko")
        tap("Добавить слова")
        type(translation("pospanko"),"соня")
        type(reach(hasText("Слова")),"ђак")
        // As the launcher icon does: the screen is finished without a question.
        scenario!!.close()
        launch()
        tap("Создать список")
        Assert.assertEquals("Черновик",typed(reach(hasText("Название списка"))))
        Assert.assertEquals("ђак",typed(reach(hasText("Слова"))))
        Assert.assertEquals("соня",typed(translation("pospanko")))
        Assert.assertEquals(listOf("кућа" to "deck","pospanko" to "own"),draftRows())

        // After the end of the process only the saved state and the files are left.
        val state = android.os.Bundle()
        scenario!!.onActivity { inst.callActivityOnSaveInstanceState(it,state) }
        scenario!!.close()
        lateinit var restored: ImportSession
        inst.runOnMainSync { restored = ImportSession(ctx,ImportCoordinator(ctx)).also { it.start(null,state) } }
        try {
            compose.waitUntil(60000) { !restored.busy }
            Assert.assertTrue(restored.listing)
            Assert.assertEquals(listOf("кућа","pospanko"),requireNotNull(restored.draft).rows.map { it.word })
        } finally { inst.runOnMainSync { restored.close() } }

        // The pair changes while My decks is open, as it does when its last deck is deleted.
        launch()
        try {
            tap("Создать список")
            toDecks()
            switch("sr-en")
            tap("Создать список")
            waitText("sr → en")
            Assert.assertEquals(emptyList<Pair<String,String>>(),draftRows())
            toDecks()
        } finally { switch("sr-ru") }
        tap("Создать список")
        waitText("sr → ru")
        Assert.assertEquals(2,draftRows().size)

        compose.onNodeWithContentDescription("Назад").performClick()
        waitText("Создать список")
        compose.onNodeWithContentDescription("Назад").performClick()
        waitText("Список не сохранён. Закрыть и потерять его?")
        compose.onNodeWithText("Закрыть").performClick()
        compose.waitUntil(60000) { scenario!!.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        launch()
        tap("Создать список")
        waitText("sr → ru")
        Assert.assertEquals(emptyList<Pair<String,String>>(),draftRows())
    }

    private fun session(use: (ImportSession) -> Unit) = scenario!!.onActivity { use(it.onRetainCustomNonConfigurationInstance() as ImportSession) }
    private fun system() { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
    private fun nothingTold() = session {
        Assert.assertEquals("",it.message)
        Assert.assertNull(it.mail)
        Assert.assertNull(it.flag)
    }

    @Test fun backAndCancelGiveUpAPreviewAndKeepTheFields() {
        val gate = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch?>()
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun review(source: org.kostja.reci.data.AnkiSource, mappings: Map<String,org.kostja.reci.data.AnkiMapping?>,
                                sections: Set<String>?, family: String?, course: List<String>, progress: (Int,Int) -> Unit): org.kostja.reci.ui.ImportReview {
                gate.get()?.let { check(it.await(60,java.util.concurrent.TimeUnit.SECONDS)) }
                return super.review(source,mappings,sections,family,course,progress)
            }
        } }
        gate.set(java.util.concurrent.CountDownLatch(1))
        try {
            val uri = fixture()
            launch()
            waitText("Открыть каталог")
            session { it.take(org.kostja.reci.ui.DeckInput.Document(uri)) }
            for (stop in listOf<() -> Unit>({ compose.onNodeWithContentDescription("Назад").performClick() },{ system() },{ tap("Отмена") })) {
                tap("Предпросмотр")
                waitText("Отмена")
                stop()
                waitText("Поменять поля местами")
                compose.onNodeWithText("Сохранить колоду").assertDoesNotExist()
                session { Assert.assertNotNull(it.job) }
                nothingTold()
            }
            gate.getAndSet(null)!!.countDown()
            tap("Предпросмотр")
            waitText("Сохранить колоду")
        } finally { gate.getAndSet(null)?.countDown() }
    }

    @Test fun aSecondPressStaysInTheOpenDeckAndADeletionGivenUpLeavesItsButtons() {
        val counting = java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CountDownLatch?>()
        val reviewing = java.util.concurrent.CountDownLatch(1)
        fun hold(gate: java.util.concurrent.CountDownLatch?) {
            while (gate != null && gate.count > 0) try { gate.await() } catch (_: InterruptedException) { }
        }
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun affected(id: String, revision: Long): Triple<Int,Int,Int> { hold(counting.get()); return super.affected(id,revision) }
            override fun review(source: org.kostja.reci.data.AnkiSource, mappings: Map<String,org.kostja.reci.data.AnkiMapping?>,
                                sections: Set<String>?, family: String?, course: List<String>, progress: (Int,Int) -> Unit): org.kostja.reci.ui.ImportReview {
                hold(reviewing)
                return super.review(source,mappings,sections,family,course,progress)
            }
        } }
        val coordinator = ImportCoordinator(ctx)
        val dir = coordinator.newJob()
        val id = java.util.UUID.randomUUID().toString()
        try {
            val file = inst.context.assets.open("anki/pair.tsv").use { coordinator.stage("pair.tsv",it,dir) }
            val parsed = coordinator.read(file)
            coordinator.commit(coordinator.review(parsed,coordinator.mappings(parsed,null)),"Back fixture","fr","en",id,coordinator.catalogue().first)
            val uri = fixture()
            launch()
            tap("Back fixture · fr → en")
            waitText("Удалить колоду")
            session { it.take(org.kostja.reci.ui.DeckInput.Document(uri)) }
            tap("Предпросмотр")
            waitText("Отмена")
            system()
            system()
            scenario!!.onActivity { Assert.assertFalse(it.isFinishing) }
            session { Assert.assertNull(it.job); Assert.assertEquals(id,it.editing?.id) }
            reviewing.countDown()

            compose.waitUntil(60000) { compose.onAllNodes(hasText("Удалить колоду") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            nothingTold()
            val gate = java.util.concurrent.CountDownLatch(1)
            counting.set(gate)
            tap("Удалить колоду")
            waitText("Отмена")
            system()
            gate.countDown()
            compose.waitUntil(60000) { compose.onAllNodes(hasText("Удалить колоду") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Изменить языки").assertIsEnabled()
            compose.onNode(isDialog()).assertDoesNotExist()
        } finally {
            reviewing.countDown()
            counting.get()?.countDown()
            coordinator.discard(dir)
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.delete(id,db.revision) }
        }
    }

    @Test fun aProviderThatIgnoresTheCancelDoesNotHoldMyDecks() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val answer = java.util.concurrent.CountDownLatch(1)
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun document(uri: Uri, dir: java.io.File, mime: String?, known: (String?, Long?) -> Unit): java.io.File {
                asked.countDown()
                while (answer.count > 0) try { answer.await() } catch (_: InterruptedException) { }
                return super.document(uri,dir,mime,known)
            }
        } }
        try {
            val uri = fixture()
            launch()
            waitText("Открыть каталог")
            session { it.take(org.kostja.reci.ui.DeckInput.Document(uri)) }
            Assert.assertTrue(asked.await(60,java.util.concurrent.TimeUnit.SECONDS))
            waitText("Отмена")
            system()
            scenario!!.onActivity { Assert.assertFalse(it.isFinishing) }
            session { Assert.assertTrue(it.busy) }
            nothingTold()
            system()
            compose.waitUntil(60000) { scenario!!.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        } finally { answer.countDown() }
    }

    @Test fun backGivesUpAFileOnItsWay() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val closed = java.util.concurrent.CountDownLatch(1)
        ImportActivity.createCoordinator = { context -> ImportCoordinator(context) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode(): Int {
                    asked.countDown()
                    // A socket takes no interrupt either: only the closed connection ends the request.
                    while (closed.count > 0) try { closed.await() } catch (_: InterruptedException) { }
                    throw java.io.IOException("closed")
                }
                override fun connect() {}
                override fun disconnect() = closed.countDown()
                override fun usingProxy() = false
            }
        } }
        try {
            launch()
            waitText("Ссылка HTTPS")
            type(compose.onNodeWithText("Ссылка HTTPS"),"https://example.org/pair.tsv")
            tap("Скачать и проверить")
            Assert.assertTrue(asked.await(60,java.util.concurrent.TimeUnit.SECONDS))
            compose.onNodeWithContentDescription("Назад").performClick()
            waitText("Открыть каталог")
            session { Assert.assertNull(it.job) }
            nothingTold()
        } finally { closed.countDown() }
    }

    @Test fun aListBeingSavedCannotBeGivenUp() {
        Repo.resetAll()
        waitIo()
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Сохраняемый")
        type(compose.onNodeWithText("Слова"),"кућа")
        reach(hasText("Сохранить список"))
        // The save waits for the dictionary behind this.
        val dictionary = java.util.concurrent.CountDownLatch(1)
        Repo.afterLoad { dictionary.await(60,java.util.concurrent.TimeUnit.SECONDS) }
        try {
            tap("Сохранить список")
            compose.onNodeWithContentDescription("Назад").performClick()
            scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            compose.onNodeWithText("Список не сохранён. Закрыть и потерять его?").assertDoesNotExist()
            dictionary.countDown()
            waitText("Сохраняемый · sr → ru")
            scenario!!.onActivity {
                val session = it.onRetainCustomNonConfigurationInstance() as ImportSession
                Assert.assertNull("the save drops the draft",session.draft)
                session.dropDraft()
            }
            scenario!!.close()
            launch()
            tap("Создать список")
            waitText("sr → ru")
            Assert.assertEquals("a saved list is no draft",emptyList<Pair<String,String>>(),draftRows())
        } finally {
            dictionary.countDown()
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.families().filter { it.name == "Сохраняемый" }.forEach { db.delete(it.id,db.revision) } }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test fun aListSavedWhileMyDecksIsClosedAndOpenedAgainIsNoDraft() {
        Repo.resetAll()
        waitIo()
        val committing = java.util.concurrent.CountDownLatch(1)
        val resume = java.util.concurrent.CountDownLatch(1)
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun commitList(name: String, pair: LanguagePair, preview: org.kostja.reci.data.AnkiPreview): String {
                committing.countDown()
                check(resume.await(60,java.util.concurrent.TimeUnit.SECONDS))
                return super.commitList(name,pair,preview)
            }
        } }
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Закрытый")
        type(compose.onNodeWithText("Слова"),"кућа")
        try {
            saveList()
            Assert.assertTrue(committing.await(60,java.util.concurrent.TimeUnit.SECONDS))
            scenario!!.close()
            launch()
            tap("Создать список")
            waitIo()
            compose.waitForIdle()
            compose.onNodeWithText("Новый список").assertDoesNotExist()
            resume.countDown()
            waitText("Новый список")
            Assert.assertEquals(emptyList<Pair<String,String>>(),draftRows())
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> Assert.assertEquals(1,db.families().count { it.name == "Закрытый" }) }
        } finally {
            resume.countDown()
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.families().filter { it.name == "Закрытый" }.forEach { db.delete(it.id,db.revision) } }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test fun anUnsavedListIsNotLostByBackNorTheWordsStillInTheFieldBySave() {
        Repo.resetAll()
        waitIo()
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Черновик")
        type(compose.onNodeWithText("Слова"),"кућа")
        tap("Добавить слова")
        reach(hasText("Слов: 1"))
        type(reach(hasText("Слова")),"pospanko – соня")
        val question = "Список не сохранён. Закрыть и потерять его?"
        for (back in listOf({ compose.onNodeWithContentDescription("Назад").performClick(); Unit },
            { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() } })) {
            back()
            waitText("Создать список")
            compose.onNodeWithText(question).assertDoesNotExist()
            back()
            waitText(question)
            compose.onNodeWithText("Отмена").performClick()
            compose.waitForIdle()
            compose.onNodeWithText(question).assertDoesNotExist()
            tap("Создать список")
            waitText("Новый список")
            Assert.assertEquals("дом; здание",typed(translation("кућа")))
        }
        try {
            saveList()
            waitText("Черновик · sr → ru")
            org.kostja.reci.data.ImportLibrary(ctx).use { db ->
                val family = db.families().single { it.name == "Черновик" }
                val section = db.sections("sr","ru").single { it.family == family.id }
                Assert.assertEquals(listOf("кућа","pospanko"),db.cards("sr").filter { section.id in it.sections }.map { it.word })
            }
        } finally {
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.families().filter { it.name == "Черновик" }.forEach { db.delete(it.id,db.revision) } }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test fun aLetterTypedRightBeforeTheSaveIsInTheSavedList() {
        Repo.resetAll()
        waitIo()
        val saved = java.util.concurrent.CompletableFuture<String>()
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun commitList(name: String, pair: LanguagePair, preview: org.kostja.reci.data.AnkiPreview): String {
                saved.complete(preview.cards.single().meaning)
                return "none"
            }
        } }
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Буква")
        type(compose.onNodeWithText("Слова"),"pospanko – сон")
        tap("Добавить слова")
        reach(hasText("Слов: 1"))
        val field = translation("pospanko")
        field.requestFocus()
        settleKeyboard(up = true)
        val view = (field.fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view
        var typed = false
        // One turn of the main thread: nothing put off to a later one runs between the two.
        scenario!!.onActivity {
            val session = it.onRetainCustomNonConfigurationInstance() as ImportSession
            val keys = view.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!
            // A keyboard may hold the word before the cursor as one it composes, and a letter would replace it.
            keys.finishComposingText()
            typed = keys.commitText("я",1)
            session.saveList()
        }
        Assert.assertTrue("the field took the letter",typed)
        Assert.assertEquals("соня",saved.get(60,java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test fun aSavedListIsSaidToBeSavedWhenTheDecksCannotBeReadAfterIt() {
        Repo.resetAll()
        waitIo()
        var saved = false
        ImportActivity.createCoordinator = { context -> object : ImportCoordinator(context) {
            override fun catalogue(): Pair<Long,List<org.kostja.reci.data.ImportFamily>> {
                check(!saved) { "the decks cannot be read" }
                return super.catalogue()
            }
            override fun commitList(name: String, pair: org.kostja.reci.data.LanguagePair, preview: org.kostja.reci.data.AnkiPreview) =
                super.commitList(name,pair,preview).also { saved = true }
        } }
        launch()
        tap("Создать список")
        type(compose.onNodeWithText("Название списка"),"Сохранён")
        type(compose.onNodeWithText("Слова"),"кућа")
        try {
            saveList()
            waitText("Изменения сохранены. Не удалось прочитать или сохранить колоду")
            waitText("Учить столбиком")
            compose.onNodeWithText("Сохранить список").assertDoesNotExist()
        } finally {
            org.kostja.reci.data.ImportLibrary(ctx).use { db -> db.families().filter { it.name == "Сохранён" }.forEach { db.delete(it.id,db.revision) } }
            Repo.refreshLibrary()
            waitIo()
        }
    }
}
