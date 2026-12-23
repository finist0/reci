package org.kostja.reci.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.kostja.reci.data.*
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

internal class ImportSession(val context: Context, val coordinator: ImportCoordinator) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var busy by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var message by mutableStateOf("")
    var url by mutableStateOf("")
    // The draft of a mail about the import that failed.
    var mail by mutableStateOf<String?>(null)
        private set
    // The file of this import, and the step an action takes with it: null for any other action.
    private var triedName: String? = null
    private var triedSize: Long? = null
    private var triedLink: String? = null
    private var facts = AnkiFacts()
    private var step: String? = null
    var learnedChosen = false
    var translationChosen = false
    var mappingChange by mutableStateOf(MappingChange.SAME)
    val reverse get() = mappingChange != MappingChange.SAME
    val changingPair get() = !reverse && editing?.let { it.learned != learned || it.translation != translation } == true
    var samples by mutableStateOf(emptyList<Pair<String,Pair<Int,String>>>())
    var unchanged by mutableIntStateOf(0)
    private var impact by mutableStateOf<Pair<Pair<String,Long>,Triple<Int,Int,Int>>?>(null)
    val affected get() = impact?.takeIf { it.first == (editing?.id to revision) }?.second
    private var delivered: DeckInput? = null
    var pendingDocument: String? = null
    var pendingMime: String? = null
    var families by mutableStateOf(emptyList<ImportFamily>())
    var editing by mutableStateOf<ImportFamily?>(null)
    var sectionNames by mutableStateOf(emptyMap<String,String>())
    var branches by mutableStateOf(emptyMap<String,Set<String>>())
    var examples by mutableStateOf(emptyMap<String,Pair<Int,List<String>>>())
    var selected by mutableStateOf(emptySet<String>())
    var textFile by mutableStateOf<File?>(null)
    var separator by mutableStateOf<Char?>(null)
    var header by mutableStateOf(false)
    var source by mutableStateOf<AnkiSource?>(null)
    var review by mutableStateOf<ImportReview?>(null)
    var mappings by mutableStateOf(emptyMap<String,AnkiMapping?>())
    private var suggestedName = ""
    var name by mutableStateOf("")
    var learned by mutableStateOf("")
    var translation by mutableStateOf("")
    var changes by mutableStateOf(Triple(0,0,0))
    var revision by mutableLongStateOf(0L)
    var abandoned by mutableStateOf<File?>(null)
    var job: File? = null
    var family = UUID.randomUUID().toString()
    var draft by mutableStateOf<ListDraft?>(null)
    var listing by mutableStateOf(false)
    // The list just saved, offered for study until the next action.
    var savedList by mutableStateOf<String?>(null)
    private var lookup: Pair<List<Word>,Map<String,Word>>? = null
    // The words a confirmation asks to send to Wiktionary, while it is open.
    var wikiWords by mutableStateOf<List<String>?>(null)
    var wikiJob by mutableStateOf<Job?>(null)

    private fun work(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        savedList = null
        mail = null
        step = null
        scope.launch {
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: OutOfMemoryError) { message = errorText("limit"); offerMail("limit") }
            catch (e: Exception) {
                val code = ImportMail.errorCode(e)
                message = if (message == t("Изменения сохранены")) message + ". " + errorText(code) else errorText(code)
                offerMail(code)
            }
            finally { previewCount = ""; saving = false; busy = false; delivered?.let { delivered = null; take(it) } }
        }
    }
    private fun offerMail(error: String) {
        val at = step?.takeIf { ImportMail.offered(it,error) } ?: return
        mail = ImportMail.draft(ImportMail.Report(triedName,triedSize,triedLink,at,error,
            Telemetry.appVersion,"android, " + Telemetry.osName,facts))
    }
    private suspend fun catalogue() {
        val (version, rows) = withContext(Dispatchers.IO) { coordinator.catalogue() }
        revision = version
        families = rows
    }
    fun start(input: DeckInput?, state: Bundle?, error: String? = null) {
        pendingMime = state?.getString("mime") ?: (input as? DeckInput.Document)?.mime
        pendingDocument = state?.getString("document") ?: (input as? DeckInput.Document)?.uri?.toString()
        url = state?.getString("url") ?: (input as? DeckInput.Link)?.address.orEmpty()
        work {
            catalogue()
            if (error != null) {
                message = errorText(error)
                step = "open"
                offerMail(error)
                step = null
            }
            if (state?.getBoolean("list") == true) {
                openDraft()
                listing = true
            }
            val orphan = withContext(Dispatchers.IO) { coordinator.abandoned() }
            if (input == null && state == null) abandoned = orphan
            state?.getString("family")?.let { id ->
                choose(families.firstOrNull { it.id == id })
                family = id
                if (state.getBoolean("editing") && editing == null) {
                    choose(null)
                    message = t("Исходная колода удалена. Подтвердите новый импорт.")
                }
            }
            val existing = state?.getString("job")?.let { UUID.fromString(it).toString() }
            if (existing != null) {
                val dir = File(File(context.cacheDir,"anki-intake"),existing)
                withContext(Dispatchers.IO) { if (dir.isDirectory) coordinator.claim(dir) }
                job = dir
                if (finishPublished(dir)) return@work
                val file = withContext(Dispatchers.IO) { job?.listFiles()?.singleOrNull { it.name.startsWith("source.") } }
                if (file != null && withContext(Dispatchers.IO) { System.currentTimeMillis() - file.lastModified() <= 86_400_000 }) {
                    pendingDocument = null
                    show(file)
                    return@work
                }
                if (withContext(Dispatchers.IO) { System.currentTimeMillis() - dir.lastModified() > 86_400_000 }) {
                    discardFile()
                    return@work
                }
                val pending = withContext(Dispatchers.IO) {
                    job?.resolve("download")?.takeIf { it.isFile }?.readText()
                }
                if (pending != null) { url = pending; message = t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз."); return@work }
            }
            when (input) {
                is DeckInput.Link -> url = coordinator.address(input.address).toASCIIString()
                is DeckInput.Document -> acquire(input)
                null -> if (delivered == null) pendingDocument?.let { acquire(DeckInput.Document(android.net.Uri.parse(it),pendingMime)) } else Unit
            }
        }
    }
    fun recover(keep: Boolean) = work {
        val dir = requireNotNull(abandoned)
        abandoned = null
        withContext(Dispatchers.IO) { coordinator.claim(dir) }
        if (!keep) { withContext(Dispatchers.IO) { coordinator.discard(dir) }; return@work }
        job = dir
        if (finishPublished(dir)) return@work
        val request = withContext(Dispatchers.IO) {
            org.json.JSONObject(dir.resolve("request").readText())
        }
        val id = request.getString("family")
        choose(families.firstOrNull { it.id == id })
        family = id
        if (request.optBoolean("editing") && editing == null) {
            choose(null)
            message = t("Исходная колода удалена. Подтвердите новый импорт.")
        }
        val staged = withContext(Dispatchers.IO) { dir.listFiles()?.singleOrNull { it.name.startsWith("source.") } }
        if (staged != null) show(staged)
        else {
            url = withContext(Dispatchers.IO) { dir.resolve("download").takeIf { it.exists() }?.readText().orEmpty() }
            message = if (url.isEmpty()) t("Выберите файл APKG, CSV, TSV или TXT") else t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.")
        }
    }

    private suspend fun finishPublished(dir: File): Boolean {
        if (!withContext(Dispatchers.IO) { coordinator.published(dir.name) }) return false
        discardFile()
        choose(null)
        message = t("Изменения сохранены")
        catalogue()
        return true
    }

    fun choose(f: ImportFamily?, retryImpact: Boolean = true) {
        editing = f
        mappingChange = MappingChange.SAME
        loadImpact(f,retryImpact)
        learnedChosen = f != null
        translationChosen = f != null
        family = f?.id ?: UUID.randomUUID().toString()
        name = f?.name.orEmpty()
        learned = f?.learned.orEmpty()
        translation = f?.translation.orEmpty()
    }
    fun openFamily(f: ImportFamily) = work {
        catalogue()
        choose(families.firstOrNull { it.id == f.id })
    }

    private fun loadImpact(f: ImportFamily?, retry: Boolean = true) {
        impact = null
        val version = revision
        if (f != null) scope.launch {
            val counts = try { withContext(Dispatchers.IO) { coordinator.affected(f.id,version) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (editing == f && revision == version) {
                    if (retry && e.message == "staleRevision" && source == null && !saving) {
                        val updated = try { withContext(Dispatchers.IO) { coordinator.catalogue() } }
                        catch (cancel: CancellationException) { throw cancel }
                        catch (failure: Exception) { message = errorText(failure.message); return@launch }
                        if (editing != f || revision != version || source != null || saving) return@launch
                        revision = updated.first
                        families = updated.second
                        choose(families.firstOrNull { it.id == f.id },retryImpact=false)
                    }
                    message = errorText(e.message)
                }
                return@launch
            }
            if (editing == f && revision == version) impact = (f.id to version) to counts
        }
    }
    fun take(input: DeckInput) {
        if (input is DeckInput.Document) { pendingDocument = input.uri.toString(); pendingMime = input.mime }
        if (busy) delivered = input else work { acquire(input) }
    }
    private fun nameLink(link: String) {
        triedLink = link
        triedName = java.net.URI(link).path?.substringAfterLast('/')
    }
    private suspend fun acquire(input: DeckInput) {
        triedSize = null
        facts = AnkiFacts()
        when (input) {
            is DeckInput.Document -> { triedName = null; triedLink = null; step = "open" }
            is DeckInput.Link -> { nameLink(coordinator.address(input.address).toASCIIString()); step = "download" }
        }
        val previous = job
        val retry = input is DeckInput.Link && previous != null && withContext(Dispatchers.IO) {
            previous.resolve("download").takeIf { it.isFile }?.readText() == coordinator.address(input.address).toASCIIString()
        }
        if (!retry) discardFile()
        if (editing == null) {
            name = ""
            learned = ""
            translation = ""
            learnedChosen = false
            translationChosen = false
        }
        val dir = if (retry) requireNotNull(previous) else withContext(Dispatchers.IO) { coordinator.newJob() }
        job = dir
        val file = runInterruptible(Dispatchers.IO) {
            dir.resolve("request").writeText(org.json.JSONObject().put("family",family).put("editing",editing != null).toString())
            when (input) {
                is DeckInput.Document -> coordinator.document(input.uri,dir,input.mime) { name,size -> triedName = name; triedSize = size }
                is DeckInput.Link -> try {
                    val address = coordinator.address(input.address).toASCIIString()
                    dir.resolve("download").writeText(address)
                    coordinator.download(address,dir).also { dir.resolve("download").delete() }
                }
                    catch (e: java.io.IOException) { throw AnkiError(if (diskFull(e)) "quota" else "network") }
            }
        }
        pendingDocument = null
        abandoned = null
        show(file)
        url = ""
    }
    private suspend fun show(file: File) {
        source = null
        review = null
        textFile = file.takeIf { it.extension in listOf("txt","csv","tsv") }
        step = "read"
        val known = AnkiFacts()
        facts = known
        if (triedLink == null && triedName == null) withContext(Dispatchers.IO) { coordinator.origin(requireNotNull(file.parentFile)) }?.let {
            if (it.startsWith("https://",true)) nameLink(it) else triedName = it
        }
        triedSize = withContext(Dispatchers.IO) { file.length() }
        val parsed = runInterruptible(Dispatchers.IO) { coordinator.read(file,separator,header,known) }
        sectionNames = parsed.summary.sections.toMap()
        branches = withContext(Dispatchers.Default) {
            val paths = sortedMapOf<String,MutableSet<String>>()
            for ((id,name) in sectionNames) {
                var path = name
                while (true) {
                    paths.getOrPut(path) { mutableSetOf() }.add(id)
                    if ("::" !in path) break
                    path = path.substringBeforeLast("::")
                }
            }
            paths
        }
        examples = parsed.summary.notes.mapValues { (type,count) ->
            count to parsed.summary.rows[type]?.firstOrNull().orEmpty().map { AnkiReader.clean(it,parsed.html).take(100) }
        }
        selected = sectionNames.keys
        mappings = withContext(Dispatchers.IO) { coordinator.mappings(parsed,editing) }
        source = parsed
        suggestName()
    }

    private fun suggestName() {
        if (editing != null || (name.isNotBlank() && name != suggestedName)) return
        val common = commonDeckName(selected.mapNotNull(sectionNames::get))
        suggestedName = common.takeUnless { it.isEmpty() || it == "Imported deck" } ?: t("Импортированная колода")
        name = suggestedName
    }
    fun reparse() = work { show(requireNotNull(textFile)) }
    var previewCount by mutableStateOf("")
        private set
    fun preview() = work { buildPreview() }
    private suspend fun buildPreview() {
        val parsed = requireNotNull(source)
        step = "preview"
        suggestName()
        val map = mappings
        previewCount = "0"
        val f = editing
        val course = listOf(Decks.current.target, Decks.current.native)
        val result = runInterruptible(Dispatchers.Default) {
            coordinator.review(parsed,map,selected,f?.id,course) { done,total -> previewCount = "$done/$total" }
        }
        val change = result.change
        if (change != mappingChange && f != null) {
            val swapped = change == MappingChange.REVERSED
            learned = if (swapped) f.translation else f.learned
            translation = if (swapped) f.learned else f.translation
        }
        mappingChange = change
        changes = result.changes
        unchanged = result.unchanged
        samples = result.preview.types.map { (id,type) ->
            val (count,c) = type
            parsed.types.getValue(id).name to (count to (c.word.take(100) + " — " + senseLine(c.meaning).take(100)))
        }
        review = result
        if (!learnedChosen) learned = result.learned.tag.orEmpty()
        if (!translationChosen) translation = result.translation.tag.orEmpty()
    }
    fun commit(study: (() -> Unit)? = null) = work {
        saving = true
        step = "save"
        val id = if (reverse) UUID.randomUUID().toString() else family
        try { withContext(Dispatchers.IO) {
            val impact = if (changingPair) requireNotNull(affected) { "staleRevision" } else null
            coordinator.commit(requireNotNull(review),name,learned,translation,id,revision,
                coordinator.mappingNames(requireNotNull(source),mappings),requireNotNull(job).name,impact)
        } } catch (e: Exception) {
            if (e.message != "staleRevision") throw e
            catalogue()
            if (editing != null && families.none { it.id == family }) {
                choose(null)
                review = null
                message = t("Исходная колода удалена. Подтвердите новый импорт.")
            } else {
                val latest = families.firstOrNull { it.id == family }
                if (latest != null && !reverse) choose(latest) else {
                    editing = latest
                    loadImpact(latest)
                }
                buildPreview()
                message = t("Колода изменилась. Проверьте обновлённый предпросмотр.")
            }
            return@work
        }
        step = null
        discardFile()
        choose(null)
        message = t("Изменения сохранены")
        val sections = withContext(Dispatchers.IO) { ImportLibrary(context).use { it.sectionIds(id) } }
        val updated = withContext(Dispatchers.IO) { coordinator.catalogue() }
        val pair = updated.second.first { it.id == id }
        Repo.refreshLibrary()
        if (study != null) {
            Repo.afterLoad {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    val next = Decks.pick(pair.learned,pair.translation)
                    val ready = {
                        Repo.setCategories(sections)
                        if (!Prefs.intro.pairAsked) Intro.choose(context,next.id)
                        study()
                    }
                    if (Prefs.deck == next.id) ready() else Repo.switchDeck(next.id,ready)
                }
            }
        }
        families = updated.second
        revision = updated.first
        message = t("Изменения сохранены")
    }
    fun confirmDeletion(show: () -> Unit) = work {
        val family = requireNotNull(editing)
        catalogue()
        val latest = families.firstOrNull { it.id == family.id }
        if (latest != family) {
            choose(latest)
            message = errorText("staleRevision")
            return@work
        }
        impact = null
        val counts = withContext(Dispatchers.IO) { coordinator.affected(family.id,revision) }
        impact = (family.id to revision) to counts
        show()
    }

    fun rename() = write { coordinator.rename(requireNotNull(editing),name,revision) }
    fun correct() = write {
        require(affected != null) { "staleRevision" }
        coordinator.correct(requireNotNull(editing),learned,translation,revision,requireNotNull(affected))
    }
    fun delete() = write {
        require(affected != null) { "staleRevision" }
        coordinator.delete(requireNotNull(editing),revision,requireNotNull(affected))
    }
    private fun write(action: () -> Unit) = work { writing(action) }
    private suspend fun writing(action: suspend () -> Unit) {
        saving = true
        try { withContext(Dispatchers.IO) { action() } }
        catch (e: Exception) {
            if (e.message != "staleRevision") throw e
            val id = editing?.id
            catalogue()
            choose(families.firstOrNull { it.id == id })
            message = errorText(e.message)
            return
        }
        Repo.refreshLibrary()
        discardFile()
        choose(null)
        message = t("Изменения сохранены")
        catalogue()
    }
    fun openList() {
        scope.launch {
            openDraft()
            listing = true
        }
    }
    // The pair is settled once the cards are loaded, and may change while the screen is open: the
    // deck that gave it can be deleted here.
    private suspend fun openDraft() {
        loadedWords()
        val pair = Decks.current.pair
        if (draft?.pair == pair) return
        keepDraft()
        draft = ListDrafts.read(context,pair)
    }
    fun keepDraft() { draft?.let { ListDrafts.write(context,it) } }
    fun dropDraft() {
        val pair = draft?.pair ?: return
        listing = false
        draft = null
        ListDrafts.delete(context,pair)
    }
    // A shared file can open the screen before the dictionary is loaded.
    private suspend fun loadedWords() = suspendCancellableCoroutine<List<Word>> { c -> Repo.afterLoad { c.resume(Repo.words) } }
    private suspend fun dictionary(): Map<String,Word> {
        val words = loadedWords()
        val cached = lookup
        if (cached != null && cached.first === words) return cached.second
        val lang = Decks.current.target
        return withContext(Dispatchers.Default) { SchoolList.dictionaryIndex(words,lang) }.also { lookup = words to it }
    }
    fun addWords() = work { addTyped(requireNotNull(draft)) }
    private suspend fun addTyped(d: ListDraft) {
        val lang = d.pair.learned
        val index = dictionary()
        d.rows = withContext(Dispatchers.Default) {
            SchoolList.merge(d.rows,SchoolList.rowsOf(SchoolList.splitWords(d.text,lang),index,lang),lang)
        }
        d.text = ""
    }
    fun addFavourites() = work {
        val d = requireNotNull(draft)
        val (rows,skipped) = SchoolList.favouriteRows(loadedWords().filter { Repo.inCategory(it,"M:fav") })
        d.rows = withContext(Dispatchers.Default) { SchoolList.merge(d.rows,rows,d.pair.learned) }
        message = if (rows.isEmpty()) t("В избранном нет слов для этой пары языков")
            else if (skipped > 0) t("Пропущены сравнения и заметки: %d",skipped) else ""
    }
    fun askWiktionary() {
        wikiWords = requireNotNull(draft).rows.filter { it.meanings.isEmpty() }.map { it.word }
    }
    // Only the words listed in the confirmation leave the device, one request each. Found rows
    // keep their place when a later word fails or the lookup is stopped.
    fun findMissing() {
        val words = requireNotNull(wikiWords)
        wikiWords = null
        val d = requireNotNull(draft)
        work {
            wikiJob = currentCoroutineContext()[Job]
            try {
                var found = 0
                var failure: String? = null
                for (word in words) {
                    val deadline = android.os.SystemClock.elapsedRealtime() + 15000
                    val hit = try {
                        runInterruptible(Dispatchers.IO) { Wiktionary.lookUp(word,d.pair.learned,d.pair.translation) { coordinator.wiktionary(it,deadline) } }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (e: Exception) {
                        currentCoroutineContext().ensureActive()
                        failure = if (e.message == "busy") "Викисловарь просит подождать. Повторите позже или впишите перевод сами."
                            else "Викисловарь не ответил. Проверьте интернет и повторите или впишите перевод сами."
                        break
                    }
                    if (hit != null) {
                        d.fill(word,hit)
                        found++
                    }
                }
                message = (failure?.let { t(it) + " " }.orEmpty()) + t("Нашлось в Викисловаре: %d из %d",found,words.size)
            } finally {
                wikiJob = null
                // The app may have gone to the background, where the draft is kept, before the answers.
                keepDraft()
            }
        }
    }
    fun stopWiktionary() {
        wikiJob?.cancel()
        coordinator.cancelRead()
    }
    // A draft the library would refuse stays on screen with the reason. Words left in the text
    // field are added first.
    fun saveList() = work {
        // From the first moment: a list being saved can no longer be given up.
        saving = true
        val d = requireNotNull(draft)
        if (d.text.isNotBlank()) addTyped(d)
        val title = d.name.trim()
        val problem = when {
            title.isEmpty() -> "Введите название списка"
            d.rows.isEmpty() -> "Добавьте в список хотя бы одно слово"
            SchoolList.needsTranslation(d.rows) > 0 -> "Впишите перевод или уберите слова без перевода"
            else -> null
        }
        if (problem != null) { message = t(problem); return@work }
        val preview = SchoolList.previewOf(d.rows,title)
        writing {
            ListDrafts.saving.withLock {
                savedList = coordinator.commitList(title,d.pair,preview)
                // On the main thread, where the draft is kept, or it could be written again after
                // the deletion; also when the screen is closed meanwhile, as the list is saved by now.
                withContext(NonCancellable + Dispatchers.Main) { dropDraft() }
            }
        }
    }
    fun discardFile() {
        job?.let { dir -> cleanup.launch { coordinator.discard(dir) } }
        job = null
        textFile = null
        separator = null
        header = false
        source = null
        review = null
        mappings = emptyMap()
    }
    private val cleanup = CoroutineScope(Dispatchers.IO)
    fun close(discard: Boolean = true) {
        val worker = scope.coroutineContext.job
        worker.cancel()
        cleanup.launch {
            coordinator.cancelRead()
            worker.join()
            coordinator.finishJobs(discard)
        }
    }

    internal fun errorText(code: String?) = t(when (code) {
        "busy" -> "Завершите или закройте другой импорт"
        "limit" -> "Колода слишком велика. Экспортируйте меньший раздел."
        "invalidURL" -> "Введите прямую ссылку HTTPS без имени пользователя и пароля"
        "network" -> "Не удалось скачать колоду. Повторите загрузку или выберите файл."
        "collectionBackup" -> "Резервная копия Anki не поддерживается. Экспортируйте колоду."
        "unsupportedFormat","unsupportedVersion" -> "Выберите файл APKG, CSV, TSV или TXT"
        "invalidLanguage","invalidMapping","needsTwoColumns" -> "Проверьте языки и поля слова и перевода"
        "quota" -> "Недостаточно места. Освободите место и повторите импорт."
        "staleRevision" -> "Колода изменилась. Откройте её снова."
        "invalidArchive","invalidCollection","invalidEncoding","invalidQuoting","missingCollection" -> "Не удалось прочитать формат колоды"
        else -> "Не удалось прочитать или сохранить колоду"
    })
}

class ImportActivity : ComponentActivity() {
    internal companion object {
        var createCoordinator: (Context) -> ImportCoordinator = { ImportCoordinator(it) }
    }
    private lateinit var session: ImportSession
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) session.take(DeckInput.Document(uri))
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        session = lastCustomNonConfigurationInstance as? ImportSession ?: ImportSession(applicationContext,
            createCoordinator(applicationContext)).also { s ->
            try {
                val replay = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
                val input = if (state != null || replay) null else sharedDeck(intent)
                if (input is DeckInput.Document) {
                    require(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 &&
                        checkUriPermission(input.uri,android.os.Process.myPid(),android.os.Process.myUid(),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                }
                s.start(input,state)
            } catch (e: Exception) { s.start(null,state,ImportMail.errorCode(e)) }
        }
        setContent {
            ReciTheme {
                ImportScreen(session, { picker.launch(arrayOf("*/*")) }, { finish() },
                    study = { leaveFor(Intent(this,AppActivity::class.java).putExtra("importStudy",true)) },
                    columns = { leaveFor(Intent(this,AppActivity::class.java).putExtra(AppActivity.EXTRA_COLUMNS,it)) })
            }
        }
    }
    private fun leaveFor(app: Intent) {
        startActivity(app)
        finish()
    }
    override fun onRetainCustomNonConfigurationInstance(): Any? = if (::session.isInitialized) session else null
    override fun onSaveInstanceState(out: Bundle) {
        if (::session.isInitialized) {
            out.putString("mime",session.pendingMime)
            out.putString("document",session.pendingDocument)
            out.putString("url",session.url)
            out.putString("job",session.job?.name)
            out.putBoolean("editing",session.editing != null)
            out.putString("family",session.family)
            out.putBoolean("list",session.listing)
        }
        super.onSaveInstanceState(out)
    }
    // The launcher icon finishes this screen without a question, and the system may end the process
    // once the app is in the background.
    override fun onPause() {
        session.keepDraft()
        super.onPause()
    }
    override fun onDestroy() {
        if (!isChangingConfigurations && ::session.isInitialized) session.close(discard=isFinishing)
        super.onDestroy()
    }
}
