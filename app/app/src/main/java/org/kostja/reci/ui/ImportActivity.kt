package org.kostja.reci.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.kostja.reci.data.*
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

// How many words of a deck are drawn at once: a deck may have thousands.
internal const val PORTION = 50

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

// The views of My decks, one on the screen at a time. The first five are places; the others lie over
// the place they were opened from, and Back returns to it.
internal enum class MyDecks { DECKS, FILE, CATALOGUE, LIST, DECK, FORM, FIELDS, PREVIEW }

// An import begun before and neither saved nor given up: its files, and the name of the file or the
// link it is of.
internal class Unfinished(val dir: File, val name: String)

// A word of the open deck being corrected: its two fields and the texts they were opened with.
internal class WordEdit(val id: String, private val word: String, private val meaning: String) {
    val wordField = TextFieldState(word)
    val meaningField = TextFieldState(meaning)
    // What was typed. A text left as it was is none, so that it keeps its formatting.
    val typedWord get() = wordField.text.toString().takeIf { it != word }
    val typedMeaning get() = meaningField.text.toString().takeIf { it != meaning }
    val changed get() = typedWord != null || typedMeaning != null
}

// The form of a message being filled in.
internal class FormEdit(val form: CatalogueForm) {
    private val offer = form as? CatalogueForm.Offer
    val comment = TextFieldState()
    val email = TextFieldState(Telemetry.email)
    var problem by mutableStateOf((form as? CatalogueForm.Flag)?.problem)
    val link = TextFieldState(offer?.link.orEmpty().take(Catalogue.LONGEST))
    var pair by mutableStateOf(LanguagePair(offer?.learned.orEmpty(),offer?.translation.orEmpty()))
    // What a language is called that the list lacks.
    val names = DeckSide.entries.associateWith { TextFieldState() }
    private val fields = listOf(comment,email,link) + names.values

    private fun filled() = fields.map { it.text.trim().toString() } to (problem to pair)
    private val before = filled()
    // Whether something was typed or chosen since it opened.
    val changed get() = filled() != before

    fun kept(): JSONObject = JSONObject().put("fields",JSONArray(fields.map { it.text.toString() })).put("problem",problem)
        .put("learned",pair.learned).put("translation",pair.translation).put("opened",when (form) {
            is CatalogueForm.Flag -> JSONObject().put("deck",form.deck.id).put("problem",form.problem)
            is CatalogueForm.Offer -> JSONObject().put("link",form.link).put("learned",form.learned).put("translation",form.translation)
        })
    fun fill(kept: JSONObject) {
        val texts = kept.getJSONArray("fields")
        fields.forEachIndexed { i,field -> field.setTextAndPlaceCursorAtEnd(texts.getString(i)) }
        problem = kept.text("problem")
        pair = LanguagePair(kept.getString("learned"),kept.getString("translation"))
    }
}

private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)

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
    var samples by mutableStateOf(emptyList<Pair<String,Pair<Int,String>>>())
    // The view an import or a form is opened from and comes back to.
    var place by mutableStateOf(MyDecks.DECKS)
        private set
    val view get() = when {
        review != null -> MyDecks.PREVIEW
        source != null -> MyDecks.FIELDS
        form != null -> MyDecks.FORM
        else -> place
    }
    var browsing by mutableStateOf<Browsing?>(null)
        private set
    var form by mutableStateOf<FormEdit?>(null)
        private set
    // The report offered after a deck of the catalogue failed, and whether we learn of it anyway.
    var flag by mutableStateOf<CatalogueForm.Flag?>(null)
        private set
    var counted by mutableStateOf(false)
        private set
    // The page of a deck whose file is no longer the one checked.
    var changedPage by mutableStateOf<String?>(null)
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
    // Whether the decks could be read; how many cards each has.
    var loaded by mutableStateOf(false)
        private set
    var families by mutableStateOf(emptyList<ImportFamily>())
        private set
    var sizes by mutableStateOf(emptyMap<String,Int>())
        private set
    private var revision = 0L
    // The open deck, with its new name and the word being corrected while there are such.
    var deck by mutableStateOf<OpenDeck?>(null)
        private set
    var renaming by mutableStateOf<TextFieldState?>(null)
        private set
    var edit by mutableStateOf<WordEdit?>(null)
        private set
    // The field just opened, until the view has gone to it.
    private var opened: Any? = null
    fun reached(field: Any) = (opened === field).also { if (it) opened = null }
    // The words looked for in the open deck, and how many are drawn of those found.
    val queryField = TextFieldState()
    var query by queryField
    private var portion by mutableStateOf("" to PORTION)
    val shown get() = portion.takeIf { it.first == query }?.second ?: PORTION
    fun showMore() { portion = query to shown + PORTION }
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
    var unfinished by mutableStateOf<Unfinished?>(null)
        private set
    // The files of an unfinished import whose link is on the screen again.
    private var taken: File? = null
    var job: File? = null
    var draft by mutableStateOf<ListDraft?>(null)
        private set
    private var lookup: Pair<List<Word>,Map<String,Word>>? = null
    // The words a confirmation asks to send to Wiktionary, while it is open.
    var wikiWords by mutableStateOf<List<String>?>(null)

    private fun work(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        forgetMessage()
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
                message = errorText(code)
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
    // Reads the decks, and the words of the one with this id. Without it none is open.
    private suspend fun load(id: String? = deck?.family?.id) {
        val (version,rows) = withContext(Dispatchers.IO) { coordinator.catalogue() }
        val counts = withContext(Dispatchers.IO) { coordinator.sizes() }
        val open = rows.firstOrNull { it.id == id }?.let { f -> withContext(Dispatchers.IO) { coordinator.contents(f,version) } }
        revision = version
        families = rows
        sizes = counts
        loaded = true
        if (open == null) closeDeck()
        else {
            deck = open
            if (open.words.none { it.id == edit?.id }) edit = null
        }
    }
    fun reload() = work { load() }
    private fun closeDeck() {
        deck = null
        endEdit()
        if (place == MyDecks.DECK || place == MyDecks.LIST && draft?.deck != null) place = MyDecks.DECKS
    }
    private fun enterDeck() {
        endEdit()
        query = ""
        portion = "" to PORTION
        place = MyDecks.DECK
    }
    // A change is in the library whatever happens now: when the decks cannot be read after it, the
    // message says so and the first view offers to read them again.
    private suspend fun stored(id: String?, text: String = t("Изменения сохранены")) {
        val open = deck?.family?.id
        try {
            load(id)
            if (deck == null) place = MyDecks.DECKS
            else if (open == id) place = MyDecks.DECK
            else enterDeck()
            message = text
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            closeDeck()
            place = MyDecks.DECKS
            loaded = false
            message = text + ". " + errorText(ImportMail.errorCode(e))
        }
    }
    fun start(input: DeckInput?, state: Bundle?, error: String? = null) {
        pendingMime = state?.getString("mime") ?: (input as? DeckInput.Document)?.mime
        pendingDocument = state?.getString("document") ?: (input as? DeckInput.Document)?.uri?.toString()
        url = state?.getString("url") ?: (input as? DeckInput.Link)?.address.orEmpty()
        if (input is DeckInput.Link) place = MyDecks.FILE
        // The system may end the process while the document picker is open, and its answer comes
        // before anything else here.
        picking = state?.getString("picking")?.let { Catalogue.known(coordinator.keptCatalogue(),null,it) }
        work {
            // With an input the screen is of that file, and what was typed before waits for the next time.
            val kept = if (state != null) state.getString("typed")?.let { JSONObject(it) }
                else if (input == null && error == null) ListDrafts.readTyped(context) else null
            // Also when given up at once: "My decks" without them would look empty.
            withContext(NonCancellable) { load(kept?.optString("deck")) }
            if (error != null) {
                message = errorText(error)
                step = "open"
                offerMail(error)
                step = null
            }
            if (kept != null) restoreTyped(kept)
            if (state != null) restore(state)
            else if (!unsaved && !unsent) closeDeck()
            val orphan = withContext(Dispatchers.IO) { coordinator.abandoned() }
            if (input == null && state?.getString("job") == null && orphan != null) unfinished = withContext(Dispatchers.IO) { left(orphan) }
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
                if (pending != null) { askLink(pending); return@work }
            }
            when (input) {
                is DeckInput.Link -> url = coordinator.address(input.address).toASCIIString()
                is DeckInput.Document -> acquire(input)
                null -> if (delivered == null) pendingDocument?.let { acquire(DeckInput.Document(android.net.Uri.parse(it),pendingMime,picking)) } else Unit
            }
        }
    }
    // What was on the screen when the system ended the process. The catalogue is not asked for anew.
    private suspend fun restore(state: Bundle) {
        val was = state.getString("place")?.let { name -> MyDecks.entries.firstOrNull { it.name == name } }
        val open = deck
        if (was == MyDecks.FILE) place = was
        if (was == MyDecks.LIST && (open != null || !state.getBoolean("words"))) {
            openDraft(open?.family)
            place = MyDecks.LIST
        }
    }
    fun save(out: Bundle) {
        out.putString("mime",pendingMime)
        out.putString("document",pendingDocument)
        out.putString("url",url)
        out.putString("picking",picking?.id)
        out.putString("job",job?.name)
        out.putString("place",place.name)
        out.putBoolean("words",draft?.deck != null)
        out.putString("typed",typed().toString())
    }
    // The open deck with what is typed into it, and the form over it.
    private fun typed(): JSONObject {
        val all = JSONObject().put("form",form?.kept())
        val open = deck ?: return all
        return all.put("deck",open.family.id).put("query",query).put("shown",shown).put("name",renaming?.text?.toString())
            .put("edit",edit?.let { JSONObject().put("card",it.id).put("word",it.wordField.text.toString()).put("meaning",it.meaningField.text.toString()) })
    }
    private suspend fun restoreTyped(kept: JSONObject) {
        try {
            val open = deck
            if (open != null) {
                enterDeck()
                query = kept.getString("query")
                portion = query to kept.getInt("shown")
                renaming = kept.text("name")?.let { TextFieldState(it) }
                kept.optJSONObject("edit")?.let { typed ->
                    val card = typed.getString("card")
                    edit = open.words.firstOrNull { it.id == card }?.let(::editOf)?.also {
                        it.wordField.setTextAndPlaceCursorAtEnd(typed.getString("word"))
                        it.meaningField.setTextAndPlaceCursorAtEnd(typed.getString("meaning"))
                    }
                }
            }
            kept.optJSONObject("form")?.let { typed ->
                val from = typed.getJSONObject("opened")
                val asked = if (from.has("link")) CatalogueForm.Offer(from.getString("link"),from.getString("learned"),from.getString("translation"))
                    else knownDeck(null,from.getString("deck"))?.let { CatalogueForm.Flag(it,from.text("problem")) }
                form = asked?.let { FormEdit(it).apply { fill(typed) } }
            }
        } catch (_: JSONException) { } // Another version wrote it.
        typedRead = true
    }
    // Until what was typed before is on the screen again, its file is not deleted for the lack of it.
    private var typedRead = false
    // The launcher icon finishes the screen without a question, and the system may end the process
    // once the app is in the background.
    fun keepTexts() {
        keepDraft()
        if (unsaved || unsent) {
            typedRead = true
            ListDrafts.writeTyped(context,typed())
        } else if (typedRead) ListDrafts.deleteTyped(context)
    }

    private fun left(dir: File) = Unfinished(dir,coordinator.origin(dir) ?: dir.resolve("download").takeIf { it.isFile }?.readText().orEmpty())
    // A link whose download did not end stands in its field again.
    private fun askLink(link: String) {
        url = link
        place = MyDecks.FILE
        message = t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.")
    }
    fun recover(keep: Boolean) = work {
        val dir = requireNotNull(unfinished).dir
        withContext(Dispatchers.IO) { coordinator.claim(dir) }
        unfinished = null
        if (!keep) { withContext(Dispatchers.IO) { coordinator.discard(dir) }; return@work }
        job = dir
        if (finishPublished(dir)) return@work
        val staged = withContext(Dispatchers.IO) { dir.listFiles()?.singleOrNull { it.name.startsWith("source.") } }
        if (staged != null) { resume(staged); return@work }
        val link = withContext(Dispatchers.IO) { dir.resolve("download").takeIf { it.exists() }?.readText().orEmpty() }
        taken = dir
        askLink(link)
        if (link.isEmpty()) message = t("Выберите файл APKG, CSV, TSV или TXT")
    }

    private suspend fun finishPublished(dir: File): Boolean {
        if (!withContext(Dispatchers.IO) { coordinator.published(dir.name) }) return false
        discardFile()
        stored(null)
        return true
    }

    fun openFamily(f: ImportFamily) = work {
        load(f.id)
        if (deck != null) enterDeck()
    }
    fun openFile() {
        forgetMessage()
        place = MyDecks.FILE
    }

    fun openCatalogue() = work {
        message = t("Загрузка каталога…")
        // The request cannot be interrupted, so one given up is left to end by itself.
        val list = CoroutineScope(Dispatchers.IO).async { coordinator.loadCatalogue() }.await()
        val origins = withContext(Dispatchers.IO) { coordinator.origins() }
        message = ""
        place = MyDecks.CATALOGUE
        if (list == null) {
            browsing = Browsing(emptyList(),emptySet(),Catalogue.NO_FILTER,failed=true)
            throw AnkiError("catalogueList")
        }
        browsing = Browsing(list.decks,origins.values.toSet(),Catalogue.NO_FILTER)
        if (list.kept) message = t("Каталог не обновился. Показан тот, что загрузился раньше.")
    }
    fun openForm(f: CatalogueForm?) {
        form = f?.let(::FormEdit)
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
        if (job != null && source == null) discardFile()
    }
    // The text options of a file that could not be read stand over the place it was chosen in.
    val unread get() = textFile != null && source == null && place in listOf(MyDecks.DECKS,MyDecks.FILE,MyDecks.CATALOGUE)
    // Whether a step back leads to another view of this screen.
    val inside get() = view != MyDecks.DECKS || unread
    // Text typed into the open deck and not saved.
    val unsaved get() = edit?.changed == true || renaming?.let { it.text.trim().toString() != deck?.family?.name } == true
    // A message filled in and not sent.
    val unsent get() = form?.changed == true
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
        when (view) {
            MyDecks.PREVIEW -> review = null
            MyDecks.FIELDS -> discardFile()
            MyDecks.FORM -> form = null
            MyDecks.LIST -> place = if (draft?.deck != null) MyDecks.DECK else MyDecks.DECKS
            MyDecks.DECK -> if (edit != null || renaming != null) endEdit() else closeDeck()
            else -> if (unread) discardFile() else {
                setAside()
                discardFile()
                browsing = null
                place = MyDecks.DECKS
            }
        }
        return true
    }
    // An import left from before waits in the first view again until it is given up there.
    private fun setAside() {
        val dir = job?.takeIf { it == taken } ?: return
        coordinator.release(dir)
        unfinished = left(dir)
        job = null
        url = ""
    }

    fun take(input: DeckInput) {
        if (input is DeckInput.Document) { pendingDocument = input.uri.toString(); pendingMime = input.mime }
        if (busy) delivered = input else work { acquire(input) }
    }
    private fun nameLink(link: String) {
        triedLink = link
        triedName = java.net.URI(link).path?.substringAfterLast('/')
    }
    // The deck of the catalogue an import is of.
    private suspend fun knownDeck(address: String?, id: String? = null): CatalogueDeck? =
        withContext(Dispatchers.IO) { Catalogue.known(coordinator.keptCatalogue(),address,id) }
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
        name = ""
        learned = ""
        translation = ""
        learnedChosen = false
        translationChosen = false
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
        show(file)
        nameDeck()
        url = ""
    }
    private suspend fun receive(input: DeckInput, dir: File): File {
        if (input is DeckInput.Link) loading = input.deck
        val file = runInterruptible(Dispatchers.IO) {
            coordinator.request(dir)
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
        mappings = withContext(Dispatchers.IO) { coordinator.mappings(parsed) }.mapValues { (id,m) ->
            deck?.let { Catalogue.mapping(it,parsed.types.getValue(id).fields) } ?: m
        }
        source = parsed
        suggestName()
    }

    private fun suggestName() {
        if (name.isNotBlank() && name != suggestedName) return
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
        val course = if (first) emptyList() else listOf(Decks.current.target, Decks.current.native)
        val result = runInterruptible(Dispatchers.Default) {
            coordinator.review(parsed,map,selected,course) { done,total -> previewCount = "$done/$total" }
        }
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
        val id = withContext(Dispatchers.IO) {
            coordinator.commit(requireNotNull(review),name,learned,translation,
                coordinator.mappingNames(requireNotNull(source),mappings),requireNotNull(job).name)
        }
        step = null
        discardFile()
        browsing = null
        Repo.refreshLibrary()
        stored(id)
        if (study != null) deck?.let { studyDeck(it.family,study) }
    }
    private suspend fun studyDeck(family: ImportFamily, study: () -> Unit) {
        val sections = withContext(Dispatchers.IO) { ImportLibrary(context).use { it.sectionIds(family.id) } }
        Repo.afterLoad {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val next = Decks.pick(family.learned,family.translation)
                val ready = {
                    Repo.setCategories(sections)
                    if (!Prefs.intro.pairAsked) Intro.choose(context,next.id)
                    study()
                }
                if (Prefs.deck == next.id) ready() else Repo.switchDeck(next.id,ready)
            }
        }
    }

    // Does a change of the library; null when the decks were changed meanwhile, which are then read
    // anew and shown.
    private suspend fun <T : Any> writing(store: suspend () -> T): T? {
        saving = true
        return try { withContext(Dispatchers.IO) { store() } }
        catch (e: Exception) {
            if (e.message != "staleRevision") throw e
            load()
            message = errorText("staleRevision")
            null
        }
    }
    // A change of the open deck, which stays on the screen. What was typed for it goes by `done`,
    // only once it is stored.
    private fun change(done: () -> Unit = {}, action: (ImportFamily,Long) -> Unit) = work {
        val family = requireNotNull(deck).family
        val version = revision
        writing { action(family,version) } ?: return@work
        done()
        Repo.refreshLibrary()
        stored(family.id)
    }
    fun rename() {
        forgetMessage()
        renaming = TextFieldState(requireNotNull(deck).family.name).also { opened = it }
    }
    fun saveName() {
        val text = requireNotNull(renaming).text.trim().toString()
        forgetMessage()
        if (text.isEmpty()) message = t("Введите название колоды")
        else if (text == deck?.family?.name) renaming = null
        else change({ renaming = null }) { f,version -> coordinator.rename(f,text,version) }
    }
    // The cards keep their progress in other languages. The language of the other side trades places.
    fun setLanguage(side: DeckSide, tag: String) {
        val now = requireNotNull(deck).family.let { LanguagePair(it.learned,it.translation) }
        val other = if (side == DeckSide.LEARN) DeckSide.FROM else DeckSide.LEARN
        val chosen = side.put(now,tag)
        val next = if (languageIdentity(tag) == languageIdentity(other.of(now))) other.put(chosen,side.of(now)) else chosen
        change { f,version -> coordinator.correct(f,next.learned,next.translation,version) }
    }
    private fun editOf(w: DeckWord) = WordEdit(w.id,SchoolList.squeeze(w.word),w.shownMeaning)
    fun openWord(w: DeckWord) {
        forgetMessage()
        edit = editOf(w).also { opened = it }
        renaming = null
    }
    fun saveWord() {
        val now = requireNotNull(edit)
        if (!now.changed) { forgetMessage(); edit = null; return }
        val typed = DeckEdits(changed=listOf(DeckEdits.Changed(now.id,now.typedWord,now.typedMeaning)))
        change({ edit = null }) { f,version -> coordinator.revise(f,typed,version) }
    }
    // The word being corrected is taken out after a question, which show asks: whether its star or
    // progress goes too. The last word stays.
    fun askRemoval(show: (Boolean) -> Unit) = work {
        val id = requireNotNull(edit).id
        require(requireNotNull(deck).words.size > 1) { "lastWord" }
        show(withContext(Dispatchers.IO) { coordinator.begun(id) })
    }
    fun removeWord() {
        val gone = DeckEdits(removed=setOf(requireNotNull(edit).id))
        change({ edit = null }) { f,version -> coordinator.revise(f,gone,version) }
    }
    fun endEdit() {
        edit = null
        renaming = null
    }
    // The question of the deletion tells the counts of now: the lock screen changes them too.
    fun askDeletion(show: (Triple<Int,Int,Int>) -> Unit) = work {
        val family = requireNotNull(deck).family
        load()
        val open = deck
        if (open?.family != family) message = errorText("staleRevision") else show(open.counts)
    }
    fun delete(counts: Triple<Int,Int,Int>) = work {
        val family = requireNotNull(deck).family
        writing { coordinator.delete(family,revision,counts) } ?: return@work
        if (draft?.deck == family.id) draft = null
        ListDrafts.delete(context,LanguagePair(family.learned,family.translation),family.id)
        Repo.refreshLibrary()
        stored(null)
    }

    // The draft of a new list, or of the words to add to the open deck.
    fun openList() {
        val family = deck?.family
        forgetMessage()
        scope.launch {
            openDraft(family)
            // Not over a view gone to meanwhile.
            if (draft?.deck == deck?.family?.id && view in listOf(MyDecks.DECKS,MyDecks.DECK)) place = MyDecks.LIST
        }
    }
    // The pair of a new list is settled once the cards are loaded, and may change while the screen is
    // open: the deck that gave it can be deleted here.
    private suspend fun openDraft(family: ImportFamily?) {
        if (family == null) loadedWords()
        val pair = family?.let { LanguagePair(it.learned,it.translation) } ?: Decks.current.pair
        if (draft?.let { it.pair == pair && it.deck == family?.id } == true) return
        keepDraft()
        draft = ListDrafts.read(context,pair,family?.id)
    }
    private fun keepDraft() { draft?.let { ListDrafts.write(context,it) } }
    fun dropDraft() {
        val d = draft ?: return
        if (place == MyDecks.LIST) place = if (d.deck != null) MyDecks.DECK else MyDecks.DECKS
        draft = null
        ListDrafts.delete(context,d.pair,d.deck)
    }
    // Whether the app has the cards of these languages loaded: the columns, our dictionary and the
    // favourites at hand are of the pair learned.
    fun learning(pair: LanguagePair) = !first && Decks.current.pair == pair
    // A shared file can open the screen before the dictionary is loaded.
    private suspend fun loadedWords() = suspendCancellableCoroutine<List<Word>> { c -> Repo.afterLoad { c.resume(Repo.words) } }
    private suspend fun dictionary(d: ListDraft): Map<String,Word> {
        if (d.deck != null && !learning(d.pair)) return emptyMap()
        val words = loadedWords()
        val cached = lookup
        if (cached != null && cached.first === words) return cached.second
        val lang = Decks.current.target
        return withContext(Dispatchers.Default) { SchoolList.dictionaryIndex(words,lang) }.also { lookup = words to it }
    }
    fun addWords() = work { message = repeats(addTyped(requireNotNull(draft))) }
    private suspend fun addTyped(d: ListDraft): Int {
        val lang = d.pair.learned
        val index = dictionary(d)
        val rows = withContext(Dispatchers.Default) { SchoolList.rowsOf(SchoolList.splitWords(d.text,lang),index,lang) }
        return add(d,rows).also { d.text = "" }
    }
    // Gives how many of the rows the deck has already.
    private suspend fun add(d: ListDraft, rows: List<SchoolList.Row>): Int {
        val lang = d.pair.learned
        val words = deck?.takeIf { it.family.id == d.deck }?.words.orEmpty()
        val fresh = withContext(Dispatchers.Default) {
            val has = words.mapTo(HashSet()) { SearchCore.fold(it.word,lang) }
            rows.filter { SearchCore.fold(it.word,lang) !in has }
        }
        d.rows = SchoolList.merge(d.rows,fresh,lang)
        return rows.size - fresh.size
    }
    private fun repeats(n: Int) = if (n > 0) t("Уже есть в колоде: %d",n) else ""
    fun addFavourites() = work {
        val (rows,skipped) = SchoolList.favouriteRows(loadedWords().filter { Repo.inCategory(it,"M:fav") })
        val had = add(requireNotNull(draft),rows)
        message = if (rows.isEmpty()) t("В избранном нет слов для этой пары языков")
            else listOf(repeats(had),if (skipped > 0) t("Пропущены сравнения и заметки: %d",skipped) else "").filter { it.isNotEmpty() }.joinToString(". ")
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
        val had = if (d.text.isNotBlank()) addTyped(d) else 0
        val title = d.name.trim()
        val problem = when {
            d.deck == null && title.isEmpty() -> t("Введите название списка")
            d.rows.isEmpty() -> repeats(had).ifEmpty { t("Добавьте в список хотя бы одно слово") }
            SchoolList.needsTranslation(d.rows) > 0 -> t("Впишите перевод или уберите слова без перевода")
            else -> null
        }
        if (problem != null) { message = problem; return@work }
        val family = deck?.family
        val version = revision
        val (id,text) = writing {
            ListDrafts.saving.withLock {
                val result = if (d.deck == null) coordinator.commitList(title,d.pair,SchoolList.previewOf(d.rows,title)) to t("Изменения сохранены")
                    else d.deck to t("Добавлено слов: %d",coordinator.revise(requireNotNull(family),DeckEdits(added=d.rows),version))
                // On the main thread, where the draft is kept, or it could be written again after
                // the deletion; also when the screen is closed meanwhile, as the list is saved by now.
                withContext(NonCancellable + Dispatchers.Main) { dropDraft() }
                result
            }
        } ?: return@work
        Repo.refreshLibrary()
        stored(id,text)
    }
    fun discardFile() {
        job?.let { dir -> cleanup.launch { coordinator.discard(dir) } }
        job = null
        taken = null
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
        "emptyWord" -> "Впишите и слово, и перевод"
        "lastWord" -> "В колоде должно остаться хотя бы одно слово. Ненужную колоду можно удалить целиком."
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
        if (::session.isInitialized) session.save(out)
        super.onSaveInstanceState(out)
    }
    override fun onPause() {
        session.keepTexts()
        super.onPause()
    }
    override fun onDestroy() {
        if (!isChangingConfigurations && ::session.isInitialized) session.close(discard=isFinishing)
        super.onDestroy()
    }
}
