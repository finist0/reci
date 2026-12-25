package org.kostja.reci.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.kostja.reci.data.*
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

// The catalogue on screen: its decks, the origins of the decks in the library and the two filters.
// failed: the list did not come, and the way to AnkiWeb stands alone.
internal class Browsing(val decks: List<CatalogueDeck>, val origins: Set<String>, filter: LanguagePair, val failed: Boolean = false) {
    var filter by mutableStateOf(filter)
}

// The forms of the two messages about the catalogue.
internal sealed interface CatalogueForm {
    data class Flag(val deck: CatalogueDeck, val problem: String?) : CatalogueForm
    // With what a deck of the library brings: the link it came by, "" for a file, and its languages.
    data class Offer(val link: String, val learned: String, val translation: String) : CatalogueForm
}

internal class ImportSession(val context: Context, val coordinator: ImportCoordinator) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var busy by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var message by mutableStateOf("")
    val urlField = TextFieldState()
    var url by urlField
    // The draft of a mail about the import that failed.
    var mail by mutableStateOf<String?>(null)
        private set
    // The file of this import, and the step an action takes with it: null for any other action.
    private var triedName: String? = null
    private var triedSize: Long? = null
    private var triedLink: String? = null
    // The deck of the catalogue this import is of, and why its file is gone for everyone.
    private var triedDeck: CatalogueDeck? = null
    private var triedReason: String? = null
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
    var browsing by mutableStateOf<Browsing?>(null)
    var form by mutableStateOf<CatalogueForm?>(null)
    // The report offered after a deck of the catalogue failed, and whether we learn of it anyway.
    var flag by mutableStateOf<CatalogueForm.Flag?>(null)
        private set
    var counted by mutableStateOf(false)
        private set
    // The page of a deck whose file is no longer the one checked.
    var changedPage by mutableStateOf<String?>(null)
        private set
    // The deck just imported or open, if it may be offered for the catalogue.
    var offer by mutableStateOf<CatalogueForm.Offer?>(null)
        private set
    var loading by mutableStateOf<CatalogueDeck?>(null)
        private set
    // The work at hand; none once it was given up, as some of it ends late or never.
    var working by mutableStateOf<Job?>(null)
        private set
    // The deck of the catalogue whose file the system picker was opened for.
    var picking: CatalogueDeck? = null
    // The first start still asks for the languages: no deck is learned yet, so nothing here goes by
    // its languages, and an import is studied at once.
    val first get() = !Prefs.intro.pairAsked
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
    val nameField = TextFieldState()
    var name by nameField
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

    private fun work(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        forgetMessage()
        savedList = null
        if (editing == null) offer = null
        step = null
        scope.launch {
            working = coroutineContext.job
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: VirtualMachineError) {
                // The memory, or the stack in a pattern run on a hostile text.
                if (e !is OutOfMemoryError && e !is StackOverflowError) throw e
                message = errorText("limit"); offerMail("limit")
            }
            catch (e: Exception) {
                // Work given up may end with an error of its own, which nobody waits for.
                ensureActive()
                val code = ImportMail.errorCode(e)
                message = if (message == t("Изменения сохранены")) message + ". " + errorText(code) else errorText(code)
                offerMail(code)
            }
            finally {
                previewCount = ""
                saving = false
                busy = false
                delivered?.let { delivered = null; take(it) }
            }
        }
    }
    // What the last action told, with what was offered for it.
    private fun forgetMessage() {
        message = ""
        mail = null
        flag = null
        counted = false
        changedPage = null
    }
    private fun offerMail(error: String) {
        val at = step?.takeIf { ImportMail.offered(it,error) } ?: return
        triedDeck?.let { deck ->
            val reason = triedReason
            flag = CatalogueForm.Flag(deck,Catalogue.problemOf(at,reason))
            changedPage = deck.page.takeIf { reason == "sum" }
            counted = reason != null && Telemetry.deadDeck(deck.id,reason,deck.source)
            return
        }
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
        // The system may end the process while the document picker is open, and its answer comes
        // before anything else here.
        picking = state?.getString("picking")?.let { Catalogue.known(coordinator.keptCatalogue(),null,it) }
        work {
            // Also when given up at once: "My decks" without them would look empty.
            withContext(NonCancellable) { catalogue() }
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
                    resume(file)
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
                null -> if (delivered == null) pendingDocument?.let { acquire(DeckInput.Document(android.net.Uri.parse(it),pendingMime,picking)) } else Unit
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
        if (staged != null) resume(staged)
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
        offer = null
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
        offer = editing?.let { offerOf(it) }
    }
    private suspend fun offerOf(f: ImportFamily) = withContext(Dispatchers.IO) {
        runCatching { Catalogue.own(coordinator.keptCatalogue(),coordinator.origins()[f.id]) }.getOrNull()
    }?.let { CatalogueForm.Offer(it,f.learned,f.translation) }

    fun openCatalogue() = work {
        message = t("Загрузка каталога…")
        // The request cannot be interrupted, so one given up is left to end by itself.
        val list = CoroutineScope(Dispatchers.IO).async { coordinator.loadCatalogue() }.await()
        val origins = withContext(Dispatchers.IO) { coordinator.origins() }
        message = ""
        if (list == null) {
            browsing = Browsing(emptyList(),emptySet(),Catalogue.NO_FILTER,failed=true)
            throw AnkiError("catalogueList")
        }
        browsing = Browsing(list.decks,origins.values.toSet(),Catalogue.NO_FILTER)
        if (list.kept) message = t("Каталог не обновился. Показан тот, что загрузился раньше.")
    }
    fun openForm(f: CatalogueForm?) {
        form = f
        forgetMessage()
    }
    // Gives up the work at hand; the view under it stays.
    fun cancel() {
        working?.cancel()
        working = null
        pendingDocument = null
        forgetMessage()
        coordinator.cancelRead()
        // A file given up before its fields were read is not wanted.
        if (job != null && source == null) dropImport()
        // The deletion reads the counts of the open deck anew, and they may be missing now.
        else if (affected == null) loadImpact(editing)
    }
    // The import in hand is on screen: its fields, or its text options alone when it could not be read.
    private val importing get() = source != null || textFile != null && !listing
    // Whether a step back leads to another view of this screen.
    val inside get() = importing || form != null || browsing != null || listing || editing != null
    // One step back; false when the screen itself is to be left. Saving ends by itself; any other
    // work is given up first. Until that has ended no view is drawn, so nothing new is begun, but
    // the steps go on: it may never end.
    fun back(): Boolean {
        if (saving) return true
        if (busy && working != null) {
            cancel()
            return true
        }
        if (!inside) return false
        forgetMessage()
        if (review != null) review = null
        // Over the text options of a file that could not be read.
        else if (form != null && source == null) form = null
        else if (importing) dropImport()
        else if (browsing != null) {
            // A file that could not be read is of the catalogue, and would hide its button in My decks.
            discardFile()
            browsing = null
        }
        else if (listing) listing = false
        else {
            discardFile()
            choose(null)
        }
        return true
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
    // The deck of the catalogue an import is of. An update of a deck here keeps that deck's own name,
    // languages and fields.
    private suspend fun knownDeck(address: String?, id: String? = null): CatalogueDeck? =
        if (editing != null) null
        else withContext(Dispatchers.IO) { Catalogue.known(coordinator.keptCatalogue(),address,id) }
    // An import taken up after the process ended, perhaps before its file was checked.
    private suspend fun resume(file: File) {
        val dir = requireNotNull(file.parentFile)
        val (origin,id) = withContext(Dispatchers.IO) { coordinator.origin(dir) to coordinator.deck(dir) }
        val deck = knownDeck(origin,id)
        triedDeck = deck
        triedReason = null
        if (deck != null && !settleDeck(file,dir,deck) && origin == deck.source) {
            triedDeck = deck
            step = "download"
            discardFile()
            triedReason = Catalogue.gone("changedDeck",null)
            throw AnkiError("changedDeck")
        }
        show(file)
        nameDeck()
    }
    // Whether the file is the one of the deck. Another file of the same page is an import of its own:
    // its name, languages and fields are its own.
    private suspend fun settleDeck(file: File, dir: File, deck: CatalogueDeck) = withContext(Dispatchers.IO) {
        val same = deck.sha256 == null || Catalogue.sha256(file) == deck.sha256
        if (same) coordinator.setOrigin(dir,deck.source) else coordinator.setDeck(dir,null)
        same
    }.also { if (!it) triedDeck = null }
    private fun nameDeck() {
        val deck = triedDeck ?: return
        name = deck.title
        learned = deck.learn
        translation = deck.from
        learnedChosen = true
        translationChosen = true
    }
    private suspend fun acquire(chosen: DeckInput) {
        triedSize = null
        facts = AnkiFacts()
        val input = when (chosen) {
            is DeckInput.Document -> { triedName = null; triedLink = null; step = "open"; chosen }
            is DeckInput.Link -> {
                val address = coordinator.address(chosen.address).toASCIIString()
                nameLink(address)
                step = "download"
                if (chosen.deck != null) chosen else chosen.copy(deck=knownDeck(address)?.takeIf { it.file != null })
            }
        }
        val previous = job
        val retry = input is DeckInput.Link && previous != null && withContext(Dispatchers.IO) {
            previous.resolve("download").takeIf { it.isFile }?.readText() == coordinator.address(input.address).toASCIIString()
        }
        if (!retry) discardFile()
        triedDeck = input.deck
        triedReason = null
        if (editing == null) {
            name = ""
            learned = ""
            translation = ""
            learnedChosen = false
            translationChosen = false
        }
        val dir = if (retry) requireNotNull(previous) else withContext(Dispatchers.IO) { coordinator.newJob() }
        job = dir
        val file = try { receive(input,dir) } catch (e: Exception) {
            val listed = input is DeckInput.Link && input.deck != null
            // A download of the catalogue is begun there again, so nothing of it waits here.
            if (listed) discardFile()
            currentCoroutineContext().ensureActive()
            if (!listed) throw e
            val code = ImportMail.errorCode(e)
            triedReason = Catalogue.gone(code,(e as? RefusedDownload)?.status)
            throw if (code != "network") e else AnkiError(if (triedReason != null) "deadLink" else "catalogueNetwork")
        } finally { loading = null }
        pendingDocument = null
        abandoned = null
        show(file)
        nameDeck()
        url = ""
    }
    private suspend fun receive(input: DeckInput, dir: File): File {
        if (input is DeckInput.Link) loading = input.deck
        val file = runInterruptible(Dispatchers.IO) {
            dir.resolve("request").writeText(org.json.JSONObject().put("family",family).put("editing",editing != null).toString())
            coordinator.setDeck(dir,input.deck?.id)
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
        val deck = input.deck ?: return file
        if (!settleDeck(file,dir,deck) && input is DeckInput.Link) {
            triedDeck = deck
            throw AnkiError("changedDeck")
        }
        return file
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
        branches = withContext(Dispatchers.Default) { deckBranches(sectionNames) }
        examples = parsed.summary.notes.mapValues { (type,count) ->
            count to parsed.summary.rows[type]?.firstOrNull().orEmpty().map { AnkiReader.clean(it,parsed.html).take(100) }
        }
        selected = sectionNames.keys
        val deck = triedDeck
        mappings = withContext(Dispatchers.IO) { coordinator.mappings(parsed,editing) }.mapValues { (id,m) ->
            deck?.let { Catalogue.mapping(it,parsed.types.getValue(id).fields) } ?: m
        }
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
        val course = if (first) emptyList() else listOf(Decks.current.target, Decks.current.native)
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
        browsing = null
        message = t("Изменения сохранены")
        offer = offerOf(pair)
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
                // The app may have gone to the background, where the draft is kept, before the answers.
                keepDraft()
            }
        }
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
    // An open deck gets back its name and languages, which the import may have changed on screen.
    private fun dropImport() {
        discardFile()
        val offered = offer
        editing?.let { choose(it) }
        offer = offered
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
        "catalogueNetwork" -> "Не удалось скачать колоду. Проверьте интернет и попробуйте ещё раз."
        "catalogueList" -> "Каталог не загрузился. Проверьте интернет или обновите приложение."
        "deadLink" -> "Файла этой колоды по ссылке больше нет"
        "changedDeck" -> "Файл колоды изменился после нашей проверки, поэтому он не загружен. Новый файл можно взять на странице колоды."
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
        if (uri != null) session.take(DeckInput.Document(uri,deck=session.picking))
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
                ImportScreen(session, { session.picking = it; picker.launch(arrayOf("*/*")) }, { finish() },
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
            out.putString("picking",session.picking?.id)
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
