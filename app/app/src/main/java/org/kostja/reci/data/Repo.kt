package org.kostja.reci.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import android.util.JsonReader
import java.text.Collator
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import java.util.regex.Pattern

private val numberedSenses = Regex("""(?:^|\n)[ \t]*1[.)]\s""")
// Takes each run of semicolons and spaces once, whole, with the sense number after it when there is
// one: a pattern that looks for the number from each place of a run takes minutes over a field of
// 64 KB of spaces, and a deck saved with one is read at every start.
private val senseNumber = Pattern.compile("""^\d{1,2}[.)]\s+|([;\s]+)(\d{1,2}[.)]\s+)?""")
private val senseBreak = Pattern.compile("""[;\n]+""")

private fun breakCuts(text: String): List<IntRange> = buildList {
    val m = senseBreak.matcher(text)
    while (m.find()) add(m.start() until m.end())
}

// Where a numbered list is cut: at a sense number with the semicolons and spaces before it and the
// spaces after it, and at the breaks of the other runs of semicolons and spaces.
private fun numberedCuts(text: String): List<IntRange> = buildList {
    val m = senseNumber.matcher(text)
    val breaks = senseBreak.matcher(text)
    while (m.find()) {
        if (m.start(1) < 0 || m.start(2) >= 0) { add(m.start() until m.end()); continue }
        breaks.region(m.start(1), m.end(1))
        while (breaks.find()) add(breaks.start() until breaks.end())
    }
}

// A meaning keeps the structure of a dictionary entry in its lines, marked by a control character
// no deck editor types: a line that starts with it names the part of speech of the senses below,
// and a sense line that has it inside ends with a note, shown under the sense. A meaning without it
// is split into senses at line breaks, semicolons and sense numbers. Numbers count only in a list that
// starts with "1." or "1)" on a line of its own: "Pos. 2)" or a year inside a rule or sentence is text.
internal const val SENSE_MARK = "\u0001"

internal fun importedSenses(text: String): List<Sense> {
    if (SENSE_MARK !in text) {
        val cuts = if (numberedSenses.containsMatchIn(AnkiMarkup.plain(text))) ::numberedCuts else ::breakCuts
        return AnkiMarkup.splitRich(text, cuts).map { AnkiMarkup.keepShown(it, AnkiMarkup.plain(it).trim()) }
            .filter { AnkiMarkup.plain(it).isNotEmpty() }.ifEmpty { listOf(text) }.map { Sense(it) }
    }
    var label = ""
    return text.split('\n').mapNotNull { line ->
        val at = line.indexOf(SENSE_MARK)
        if (at == 0) { label = line.substring(1); return@mapNotNull null }
        (if (at < 0) Sense(line, label) else Sense(line.substring(0, at), label, line.substring(at + 1))).also { label = "" }
    }
}

// The senses on one line, as a preview of the deck shows them.
internal fun senseLine(text: String) = importedSenses(text).joinToString("; ") { AnkiMarkup.plain(it.text) }

// A reader keeps several examples as parallel lines of the example and its translation.
internal fun importedExamples(text: String, tr: String): List<Example> {
    if (text.isEmpty() && tr.isEmpty()) return emptyList()
    val texts = text.split('\n')
    val trs = tr.split('\n')
    return if (texts.size > 1 && texts.size == trs.size) texts.zip(trs) { t, r -> Example(t, r) } else listOf(Example(text, tr))
}

// "[x]" marks the headword inside an example sentence, as parts of text and whether each is
// marked. A backslash keeps the next character as it is: an imported example escapes its own
// brackets so.
internal fun markedParts(text: String): List<Pair<String, Boolean>> {
    var close = -1
    var at = 0
    while (at < text.length) {
        if (text[at] == '\\') at++ else if (text[at] == ']') close = at
        at++
    }
    val parts = ArrayList<Pair<String, Boolean>>()
    val part = StringBuilder()
    var marked = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\\' && i + 1 < text.length) part.append(text[++i])
        else if (!marked && c == '[' && close > i || marked && c == ']') {
            if (part.isNotEmpty() || marked) parts += part.toString() to marked
            part.setLength(0)
            marked = !marked
        } else part.append(c)
        i++
    }
    if (part.isNotEmpty()) parts += part.toString() to false
    return parts
}

internal fun plainExample(text: String) = markedParts(text).joinToString("") { it.first }

object Repo {
    private lateinit var ctx: Context
    private var importDb: ImportLibrary? = null
    private val library get() = importDb ?: ImportLibrary(ctx).also { importDb = it }
    @Volatile private var sections: Map<String,String> = emptyMap()
    internal var deckSections = emptyList<LibrarySection>()
        private set
    val importedSections get() = sections
    @Volatile private var libraryRevision = -1L
    @Volatile private var pairCategories: Set<String>? = null
    val categories get() = pairCategories ?: Prefs.categories

    val publicDeckId get() = Decks.current.let { d ->
        d.id.takeIf { d.words.isNotEmpty() && (categories.isEmpty() || categories.any { !it.startsWith("S:") }) }.orEmpty()
    }

    private fun hasLibrary() = ctx.getDatabasePath("import-library.db").exists()

    private fun attachImports(builtin: List<Word>, d: Deck): List<Word> {
        if (!hasLibrary()) return builtin
        libraryRevision = library.revision
        deckSections = library.sections(d.target,d.native)
        sections = deckSections.associate { it.id to (if (it.familyName == it.name) it.name else it.familyName + " · " + it.name) }
        val initial = if (d.words.isEmpty()) importedSections.keys else Prefs.categories
        val stored = library.selection(d.target, d.native)
        val saved = stored
            ?: if (library.pairs().isEmpty()) null else try {
                library.initializeSelection(d.target,d.native,JSONArray(initial.toList()).toString())
            } catch (_: Exception) {
                reportWriteFailure()
                JSONArray(initial.toList()).toString()
            }
        // The shared course stands in for a selection never made or left without its decks.
        var shared = stored == null
        pairCategories = saved?.let {
            val values = JSONArray(it)
            val valid = (0 until values.length()).map { i -> values.getString(i) }
                .filter { id -> !id.startsWith("S:") || id in importedSections }.toSet()
            if (values.length() > 0 && valid.isEmpty()) initial.also { shared = true } else valid
        }
        if (d.words.isNotEmpty() && saved != null) {
            var published = true
            val edited = Prefs.legacyCourseEdited(d)
            // With the shared course comes what the favourites replaced in it.
            if (shared || edited) Prefs.keepFavBefore(d,d.native,Prefs.favBefore(d,""))
            if (edited) {
                pairCategories = categories.filter { it.startsWith("S:") }.toSet() + Prefs.categories
                try { library.select(d.target,d.native,JSONArray(categories.toList()).toString()) }
                catch (_: Exception) { published = false; reportWriteFailure() }
            }
            if (published) Prefs.saveShippedCategories(d, categories)
        }
        return builtin + importedCards(library, d) { r -> r.progress?.let { progress[r.id] = it } }
    }

    // The cards imported for the pair of a deck not learned (OtherDecks), without their progress; a
    // library of its own, as they are read on another thread. None if they cannot be read.
    internal fun importedCards(d: Deck): List<Word> =
        if (!hasLibrary()) emptyList() else runCatching { ImportLibrary(ctx).use { importedCards(it, d) {} } }.getOrDefault(emptyList())

    private fun importedCards(from: ImportLibrary, d: Deck, each: (LibraryCard) -> Unit) =
        from.cards(d.target).filter { it.translation == d.native }.map { r ->
            each(r)
            val senses = importedSenses(r.meaning)
            // Search, the lists and the lock screen read the plain text; only the card shows the marks.
            Word(key = r.id, cyr = r.word, acc = "", pos = "imported", gram = "", ruGram = "",
                ruNoun = "", forms = "", meanings = senses.map { AnkiMarkup.plain(it.text) }, senses = senses, level = -1, topic = "", rank = 0,
                examples = importedExamples(r.example, r.gloss), syn = emptyList(), ant = emptyList(), related = emptyList(),
                note = AnkiMarkup.plain(r.note), richNote = r.note, importedFamily = r.family,
                importedLearned = d.target, importedTranslation = r.translation, importedSections = r.sections)
        }
    private lateinit var db: ProgressDb
    private val io = Executors.newSingleThreadExecutor()
    private val progress = ConcurrentHashMap<String, Progress>()

    @Volatile
    private var loaded: List<Word>? = null
    private var byKey: Map<String, Word> = emptyMap()

    // Bumped on every progress change so that Compose readers recompose.
    val version = mutableIntStateOf(0)

    fun init(c: Context) {
        // A new application can choose a different deck and own different databases.
        // Finish the previous session's writes before replacing either helper.
        val application = c.applicationContext
        if (!::db.isInitialized) {
            ctx = application
            db = dbFor(Decks.current)
            return
        }
        io.submit {
            db.close()
            importDb?.close()
            importDb = null
            discardDeck()
            ctx = application
            db = dbFor(Decks.current)
            // Readers of a warm repository can look up a card and its grammar
            // as soon as init returns. Both must belong to the new session.
            load()
            Grammar.preload()
        }.get()
    }

    // Each language learned keeps its own progress: Russian вода and Serbian вода are different
    // cards, Serbian вода with Russian or English translations is one.
    private fun dbFor(d: Deck) = ProgressDb(ctx, d.progressFilename)

    private fun discardDeck() {
        loaded = null
        byKey = emptyMap()
        byCyr = null
        compareIndex = null
        shuffled = emptyList()
        queueCache = emptyList()
        queueKey = emptyList()
        history.clear()
        forward.clear()
        answers.clear()
        ticked.clear()
        progress.clear()
        revisit = false
        exhausted.value = false
        libraryRevision = -1L
        pairCategories = null
        deckSections = emptyList()
        sections = emptyMap()
        Grammar.reset()
    }

    // Switches to another deck: its cards, its progress and its place in the cards. `then` runs
    // on the main thread once the switch is done.
    fun switchDeck(id: String, then: (() -> Unit)? = null) {
        if (restoringBackup) return
        if (id == Prefs.deck) return
        io.execute {
            synchronized(this) {
                db.close()
                Prefs.deck = id
                db = dbFor(Decks.current)
                discardDeck()
            }
            load()
            // The card on screen may stay, as the decks of one language share the place in the
            // cards; its snapshot is redone in the languages of the new deck.
            Prefs.setCurrent(Prefs.position, Prefs.currentKey, Prefs.currentKey?.let { word(it) }?.let(::snapshot))
            Grammar.preload()
            main.post {
                Speaker.reset()
                version.intValue++
                // The deck has a patch of its own, looked for once a day per deck.
                if (Decks.current.words.isNotEmpty()) DictUpdate.check()
                then?.invoke()
            }
        }
    }

    // Empty until loaded; never blocks the caller.
    val words: List<Word>
        get() {
            version.intValue
            return loaded ?: emptyList()
        }

    val isLoaded: Boolean
        get() {
            version.intValue
            return loaded != null
        }

    // What a report of an imported card starts with; a library of its own, as the decks may be
    // reloading. Null when it cannot be read: the form goes on without the deck details.
    internal fun importedReport(key: String) = runCatching { ImportLibrary(ctx).use { it.report(key) } }.getOrNull()

    fun word(key: String): Word? {
        words
        return byKey[key]
    }

    @Volatile
    private var byCyr: Map<String, Word>? = null

    // The card for a word mentioned elsewhere (a synonym, an antonym), if the dictionary has one.
    fun wordByCyr(cyr: String): Word? {
        if (!isLoaded) return null
        val m = byCyr ?: HashMap<String, Word>().also { m ->
            for (w in words) if (w.level > 0 || w.pos == "phrase") m.putIfAbsent(w.cyr, w)
        }.also { byCyr = it }
        return m[cyr]
    }

    fun loadAsync() {
        if (loaded == null) io.execute { load(); Grammar.preload() }
    }

    // Another component can commit to the private library while the activity is away.
    fun refreshLibrary() {
        io.execute {
            if (!ctx.getDatabasePath("import-library.db").exists() || library.revision == libraryRevision) return@execute
            synchronized(this) {
                val previous = Decks.current
                Decks.refreshPairs(library.pairs())
                db.close()
                db = dbFor(Decks.current)
                if (previous != Decks.current) discardDeck() else {
                    loaded = null
                    progress.clear()
                    shuffled = emptyList()
                    queueKey = emptyList()
                    compareIndex = null
                    byCyr = null
                    pairCategories = null
                }
                load()
                Grammar.preload()
            }
        }
    }

    // Runs f on the io thread once the dictionary is loaded.
    fun afterLoad(f: () -> Unit) = io.execute { load(); f() }

    // A text file the app carries in its assets, or null.
    fun asset(name: String): String? = runCatching { ctx.assets.open(name).bufferedReader().use { it.readText() } }.getOrNull()

    // Some cards of a deck built into the app, as it was shipped, by key, without the others: the
    // file is read through once at most, and the JSON of only those cards is parsed. A tap on a
    // word opens a card of another deck so, without the second or so its whole file takes.
    fun builtInCards(d: Deck, keys: Collection<String>): Map<String, Word> {
        if (d.words.isEmpty()) return emptyMap()
        val wanted = keys.toHashSet()
        val out = HashMap<String, Word>()
        if (wanted.isEmpty()) return out
        ctx.assets.open(d.words).use { input -> CardScan(wanted) { k, json -> WordJson.parse(json, d)?.let { out[k] = it } }.run(input) }
        return out
    }

    // The dictionary of a deck built into the app, as it was shipped.
    fun builtIn(d: Deck = Decks.current): List<Word> {
        if (d.words.isEmpty()) return emptyList()
        val list = ArrayList<Word>(4096)
        JsonReader(ctx.assets.open(d.words).bufferedReader()).use { r ->
            r.beginArray()
            while (r.hasNext()) list += WordJson.read(r, d)
            r.endArray()
        }
        return list
    }

    internal fun recoverBackupAtStartup(ctx: Context): java.util.concurrent.Future<*>? {
        val abandoned = java.io.File(ctx.cacheDir,"library-restore").listFiles().orEmpty()
        if (abandoned.isNotEmpty()) io.execute { abandoned.forEach { it.delete() } }
        if (!LibraryBackup.interrupted(ctx)) return null
        restoringBackup = true
        val library = ImportLibrary(ctx)
        try { io.submit { LibraryBackup.recoverPreferences(library) }.get() }
        catch (e: Exception) { library.close(); restoringBackup = false; throw e }
        return io.submit {
            try { library.use { LibraryBackup.recover(ctx,it) } }
            finally { restoringBackup = false }
        }
    }

    @Volatile private var restoringBackup = false

    // The caller runs on a worker distinct from the study executor. Flush the
    // callbacks of earlier private answers before capturing their scoped clock.
    internal fun <T> backupWork(block: (Context) -> T): T {
        fun onMain(action: () -> Unit) {
            java.util.concurrent.FutureTask<Unit> { action() }.also { main.post(it); it.get() }
        }
        onMain { check(!restoringBackup); restoringBackup = true }
        try {
            io.submit {}.get()
            onMain {}
            return io.submit<T> { load(); block(ctx) }.get()
        } finally { onMain { restoringBackup = false; version.intValue++ } }
    }

    internal fun restoreBackup(image: LibraryBackup.Image, boundary: (String) -> Unit = {}) = backupWork { app ->
        LibraryBackup.restore(app,image,boundary)
        backupReplaced()
    }

    private fun backupReplaced() {
        db.close()
        discardDeck()
        Decks.refreshPairs(library.pairs())
        db = dbFor(Decks.current)
        load()
        Grammar.preload()
        main.post { Speaker.reset(); version.intValue++ }
    }

    @Synchronized
    private fun load(): List<Word> {
        loaded?.let { return it }
        if (ctx.getDatabasePath("import-library.db").exists()) LibraryBackup.recover(ctx,library)
        if (!Decks.pairsReady) {
            Decks.refreshPairs(if (ctx.getDatabasePath("import-library.db").exists()) library.pairs() else emptyList())
            db.close()
            db = dbFor(Decks.current)
        }
        // Each deck has its own patch, which the lock card shows as well.
        val d = Decks.current
        val builtin = builtIn(d).let { b -> DictUpdate.stored(d)?.let { DictUpdate.apply(b, it) } ?: b }
        progress.putAll(db.loadAll())
        val list = attachImports(builtin, d)
        adoptRenamed(list)
        pendingKey()?.takeIf { key -> key.startsWith("I:") && list.none { it.key == key } }?.let {
            Prefs.pendingAnswer = ""
            answers.remove(it)
        }
        restorePending()
        byKey = list.associateBy { it.key }
        if (d.target == "ru") Forms.preloadKeys()
        loaded = list
        if (d.target == "ru") Forms.loadTables()
        val cursor = Prefs.currentKey
        if (cursor != null && cursor.startsWith("I:") && byKey[cursor]?.let { w -> categories.any { inCategory(w,it) } } != true) {
            Prefs.setCurrent(0, null, null)
            Prefs.pendingAnswer = ""
            answers.remove(cursor)
        }
        version.intValue++
        return list
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    // Puts a patched dictionary of the deck in place of the one in use; called on the main thread.
    // The cards derived from the old one are dropped; a card on screen that the patch removed gives
    // way to the next one, as the card screen steps on when its card is gone.
    fun swap(list: List<Word>, deck: String = Prefs.deck) {
        // A switch to another deck while the dictionary loads leaves the cards of the new deck.
        if (deck != Prefs.deck) return
        if (loaded == null) {
            afterLoad { main.post { swap(list, deck) } }
            return
        }
        // Publish a shipped patch immediately, including progress under old spellings. Only the
        // cards of imported decks need an off-thread read.
        if (!hasLibrary()) {
            publishPatch(list)
            return
        }
        io.execute {
            if (deck == Prefs.deck) {
                val combined = attachImports(list, Decks.current)
                main.post { if (deck == Prefs.deck) publishPatch(combined) }
            }
        }
    }

    private fun publishPatch(combined: List<Word>) {
        adoptRenamed(combined)
        val keys = combined.associateBy { it.key }
        byKey = keys
        byCyr = null
        compareIndex = null
        shuffled = emptyList()
        queueKey = emptyList()
        history.removeAll { it !in keys }
        forward.removeAll { it !in keys }
        loaded = combined
        version.intValue++
    }

    // The progress of cards merged into others goes over to the cards that took their keys.
    private fun adoptRenamed(list: List<Word>) {
        val m = Renamed.movesIn(list, progress)
        if (m.isEmpty()) return
        progress.putAll(m.put)
        m.drop.forEach { progress.remove(it) }
        // A changed answer would bring back the record the card had before the move.
        val moved = m.put.keys + m.drop
        moved.forEach {
            answers.remove(it)
            ticked.remove(it)
        }
        if (runCatching { JSONObject(Prefs.pendingAnswer).optString("key") }.getOrNull() in moved) Prefs.pendingAnswer = ""
        io.execute { db.move(m.put, m.drop) }
    }

    fun progress(w: Word): Progress {
        version.intValue
        return progress[w.key] ?: Progress()
    }

    private class PrivateWrite(val rollback: () -> Unit, val rejected: () -> Unit) {
        @Volatile var failed = false
    }
    private val privateWrites = mutableMapOf<String, MutableList<PrivateWrite>>()
    private val pendingShowings = mutableSetOf<String>()

    private fun update(w: Word, undo: () -> Unit = {}, saved: () -> Unit = {}, rejected: () -> Unit = {}, f: (Progress) -> Progress) {
        if (loaded == null) {
            afterLoad { update(w,undo,saved,rejected,f) }
            return
        }
        val before = progress[w.key] ?: Progress()
        val p = f(before)
        progress[w.key] = p
        if (w.imported) {
            queueKey = emptyList()
            val chain = privateWrites.getOrPut(w.key) { mutableListOf() }
            val deck = Decks.current
            val previous = chain.lastOrNull()
            val write = PrivateWrite({
                if (Decks.current == deck) progress[w.key] = before
                undo()
            },rejected)
            chain.add(write)
            io.execute {
                val result = if (previous?.failed == true) null else try {
                    library.update(w.key,before,p)
                } catch (_: Exception) { null }
                write.failed = result == null
                main.post {
                    if (privateWrites[w.key] !== chain) return@post
                    if (result == null) {
                        // Later optimistic changes used this change as their starting point.
                        chain.asReversed().forEach { edit ->
                            edit.rollback()
                            edit.rejected()
                        }
                        privateWrites.remove(w.key)
                        queueKey = emptyList()
                        reportWriteFailure()
                    } else {
                        chain.remove(write)
                        if (chain.isEmpty()) {
                            progress.replace(w.key,p,result)
                            privateWrites.remove(w.key)
                        }
                        saved()
                    }
                }
            }
        } else {
            io.execute { db.put(w.key, p) }
            saved()
        }
        version.intValue++
    }

    private fun historyUndo(w: Word): () -> Unit {
        if (!w.imported) return {}
        val answer = answers[w.key]
        val tick = ticked[w.key]
        val deck = Decks.current
        val pending = Prefs.pendingAnswer
        return {
            if (Decks.current.store == deck.store) {
                if (answer == null) answers.remove(w.key) else answers[w.key] = answer
                if (tick == null) ticked.remove(w.key) else ticked[w.key] = tick
            }
            Prefs.restorePending(deck,w.key,pending)
        }
    }

    // Tests move time forward to make checks due.
    internal var now: () -> Long = System::currentTimeMillis

    // A word goes: not started -> INTRO (word and translation shown) -> RECALL (translation
    // only, the user names the word) -> LEARNED, then comes back for checks.
    const val INTRO = 1
    const val RECALL = 2
    const val LEARNED = 3
    private const val INTRO_STREAK = 1
    private const val RECALL_STREAK = 3

    // A word answered «Не знаю» comes back this many cards later, while it is still fresh.
    private const val RETRY_AFTER = 5

    private fun learned(p: Progress, long: Boolean) =
        Schedule.learned(p.copy(phase = LEARNED, streak = 0, state = State.KNOWN), now(), long)

    fun isArticle(w: Word) = w.pos == "compare" || w.pos == "note"

    fun isDue(p: Progress?) =
        p != null && p.phase == LEARNED && Prefs.reviewKnown && p.due in 1L..now()

    // Whether the card should hide the Serbian side so the user recalls it.
    fun asksRecall(w: Word): Boolean {
        if (isArticle(w)) return false
        if (Prefs.cardMode == 1) return true
        if (Prefs.cardMode == 2) return false
        val p = shownProgress(w)
        return p.phase == RECALL || isDue(p)
    }

    private class Answer(val before: Progress, val state: State, val learned: Boolean)

    // Answers to recently shown cards with the progress they were given on, so an answer can
    // be changed, also after going back to the card.
    private val answers = ConcurrentHashMap<String, Answer>()

    // What a word had before its first tick or untick in the list open now: its progress, the
    // answer its card gave it and whether that answer was the one kept over a restart.
    private class Ticked(val before: Progress, val answer: Answer?, val pending: Boolean)

    private val ticked = ConcurrentHashMap<String, Ticked>()

    fun answerOf(w: Word): State? = answers[w.key]?.state

    // The progress the card was shown with, before it was answered.
    fun shownProgress(w: Word): Progress = answers[w.key]?.before ?: progress(w)

    // KNOWN or DONT_KNOW; learned skips the stages for a word the user already knows, and on a
    // learned word passes its check. A new answer to the same card replaces the previous one.
    // False when it repeats the last answer.
    fun answer(w: Word, a: State, learned: Boolean = false): Boolean {
        if (restoringBackup) return false
        val old = answers[w.key]
        if (old != null && old.state == a && old.learned == learned) return false
        // An answer is meant: a tick after it starts from it, not from before it.
        val undo = historyUndo(w)
        ticked.remove(w.key)
        val at = now()
        val deck = Decks.current
        var keepDay: () -> Unit = {}
        update(w,undo,saved = { keepDay() }) { cur ->
            keepDay = studyDay(at, deck)
            val before = answers[w.key]?.before ?: cur
            answers[w.key] = Answer(before, a, learned)
            val p = cur.copy(
                state = before.state, phase = before.phase, streak = before.streak, step = before.step,
                due = before.due, showAt = before.showAt, ivl = before.ivl, ease = before.ease, lapses = before.lapses,
                learnedAt = before.learnedAt,
            )
            when {
                !learned -> advance(w, p, a)
                p.phase == LEARNED -> Schedule.passed(p, now())
                else -> learned(p, true)
            }
        }
        savePending(w.key)
        return true
    }

    // Writes the day of an answer into the journal, once its card is saved. Called when the cards are
    // loaded and before the answer changes its record, as the first answer takes the days they tell.
    private fun studyDay(at: Long, deck: Deck): () -> Unit {
        // The cards of another language, switched to before the answer was taken, tell nothing of it.
        if (Decks.current.store != deck.store) return {}
        val zone = ZoneId.systemDefault()
        val day = StudyDays.dayOf(at, zone)
        val first = Prefs.studyJournal(deck) == null
        val records = if (first) StudyDays.recorded(cardRecords(), zone) else emptySet()
        val begun = first && studied(deck) { StudyDays.begun(it, day, zone) }
        val seen = resets
        // The save of an imported card may end after a reset, which that answer must not undo.
        return { if (resets == seen) Prefs.keepStudyDay(day, records, begun, deck) }
    }

    // Whether any saved progress tells of study before: of the deck, of another language or of an own
    // deck. A library that cannot be read counts as such.
    private fun studied(deck: Deck, begun: (Progress) -> Boolean) =
        progress.values.any(begun) || ProgressDb.studied(ctx, deck.progressFilename, begun) ||
            hasLibrary() && runCatching { ImportLibrary(ctx).use { it.studied(begun) } }.getOrDefault(true)

    // The answer to the card on screen outlives the process, so that a changed answer after a
    // restart still replaces the first one instead of adding to it.
    private fun savePending(key: String) {
        val a = answers[key] ?: return
        val b = a.before
        val before = JSONObject().put("state", b.state.ordinal).put("fav", b.fav).put("seen", b.seen).put("last", b.last)
            .put("due", b.due).put("step", b.step).put("phase", b.phase).put("streak", b.streak).put("showAt", b.showAt)
            .put("ivl", b.ivl).put("ease", b.ease).put("lapses", b.lapses).put("learnedAt", b.learnedAt)
        Prefs.pendingAnswer = JSONObject().put("key", key).put("state", a.state.ordinal).put("learned", a.learned)
            .put("before", before).toString()
    }

    private fun restorePending() {
        val o = runCatching { JSONObject(Prefs.pendingAnswer) }.getOrNull() ?: return
        val key = o.optString("key")
        if (key != Prefs.currentKey) return
        val b = o.getJSONObject("before")
        val before = Progress(
            State.entries.getOrElse(b.optInt("state")) { State.NEW }, b.optBoolean("fav"), b.optInt("seen"), b.optLong("last"),
            b.optLong("due"), b.optInt("step"), b.optInt("phase"), b.optInt("streak"),
            b.optLong("showAt"),
            b.optInt("ivl"), b.optInt("ease"), b.optInt("lapses"),
            learnedAt = b.optLong("learnedAt"),
        )
        answers[key] = Answer(before, State.entries.getOrElse(o.optInt("state")) { State.NEW }, o.optBoolean("learned"))
    }

    // What a process restart forgets; the tests use it to stand for one.
    internal fun restart() {
        history.clear()
        forward.clear()
        answers.clear()
        ticked.clear()
        revisit = false
        exhausted.value = false
        restorePending()
    }

    private fun advance(w: Word, p: Progress, a: State): Progress {
        val n = Prefs.studyClock
        return when {
            // «Не показывать» hides an article for good; «Перечитать позже» leaves it in the round.
            isArticle(w) ->
                if (a == State.KNOWN) p.copy(state = State.KNOWN, phase = LEARNED, streak = 0, step = 0, due = 0)
                else p.copy(state = State.NEW, phase = 0, streak = 0, due = 0)
            // A forgotten learned word skips the introduction and is asked again a full round later.
            p.phase == LEARNED ->
                if (a == State.KNOWN) Schedule.passed(p, now())
                else Schedule.failed(p.copy(phase = RECALL, streak = 0, state = a, showAt = retryAt(n, Prefs.activeSize)))
            p.phase == RECALL -> when (a) {
                State.KNOWN -> if (Schedule.counter(p.streak, 1) >= RECALL_STREAK) learned(p, false) else p.copy(streak = Schedule.counter(p.streak, 1), state = State.NEW)
                // A word once known is asked again, not shown: the count of «Знаю» starts over.
                State.UNSURE -> p.copy(streak = 0, state = a)
                else -> Schedule.missed(p).copy(streak = 0, state = State.DONT_KNOW, showAt = retryAt(n, RETRY_AFTER))
            }
            a == State.KNOWN ->
                if (Schedule.counter(p.streak, 1) >= INTRO_STREAK) p.copy(phase = RECALL, streak = 0, state = State.NEW)
                else p.copy(phase = INTRO, streak = Schedule.counter(p.streak, 1), state = State.NEW)
            else -> p.copy(phase = INTRO, streak = 0, state = a, showAt = retryAt(n, RETRY_AFTER))
        }
    }

    // An imported card belongs to one pair and keeps the plain star.
    fun toggleFav(w: Word) {
        val native = Decks.current.native
        if (!restoringBackup) update(w) { if (w.imported) it.copy(fav = !it.fav) else it.withStar(native, !it.starredIn(native)) }
        if ("M:fav" in categories) queueKey = emptyList()
    }

    // The star off the cards with these keys, for the pair learned only; the progress stays. The own
    // decks go first: when their library refuses the write, every star stays and `done` is not called.
    fun clearFavs(keys: Set<String>, done: () -> Unit) {
        if (restoringBackup) return
        val deck = Decks.current
        val (own, shared) = keys.mapNotNull(::word).partition { it.imported }
        fun finish() {
            if (restoringBackup || Decks.current != deck) return
            val cleared = shared.associate { it.key to (progress[it.key] ?: Progress()).withStar(deck.native, false) }
            progress.putAll(cleared)
            for (w in own) progress.computeIfPresent(w.key) { _, p -> p.copy(fav = false) }
            if (cleared.isNotEmpty()) io.execute { db.move(cleared, emptySet()) }
            queueKey = emptyList()
            version.intValue++
            done()
        }
        if (own.isEmpty()) return finish()
        io.execute {
            try {
                library.clearStars(own.map { it.key })
                main.post { finish() }
            } catch (_: Exception) {
                reportWriteFailure()
            }
        }
    }

    fun starred(w: Word) = progress(w).starredIn(Decks.current.native)

    private fun pendingKey() = runCatching { JSONObject(Prefs.pendingAnswer).optString("key") }.getOrNull()

    // A list with ticks opened: a tap there takes back only what was tapped since.
    fun listOpened() = ticked.clear()

    // The tick of a word in a list. Ticked, the word is learned as by a long press on «Знаю».
    // Unticked, it is not known after all but no longer new either: it is recalled from the
    // translation again, from no «Знаю» on, and learned anew it gets the first check of a new
    // word. Articles have no tick: for them «learned» means «Не показывать». An answer the
    // card gave the word before is forgotten, so that changing it on the card does not bring
    // back the progress the tick replaced. False when nothing changes.
    //
    // A tap that brings the tick back to where it was when the list opened takes a slip back
    // instead: the word gets its progress and its card's answer from before the first tap, so
    // a new word is new again and a learned one keeps the interval of its checks. The star and
    // the showings are left as they are now: the tick never changes them.
    fun setLearned(w: Word, on: Boolean): Boolean {
        if (restoringBackup) return false
        val cur = progress(w)
        if (isArticle(w) || (cur.state == State.KNOWN) == on) return false
        val undo = historyUndo(w)
        val first = ticked.getOrPut(w.key) { Ticked(cur, answers[w.key], pendingKey() == w.key) }
        answers.remove(w.key)
        if (pendingKey() == w.key) Prefs.pendingAnswer = ""
        if ((first.before.state == State.KNOWN) == on) {
            val b = first.before
            update(w,undo) {
                it.copy(
                    state = b.state, phase = b.phase, streak = b.streak, step = b.step, due = b.due, showAt = b.showAt,
                    ivl = b.ivl, ease = b.ease, lapses = b.lapses, learnedAt = b.learnedAt,
                )
            }
            first.answer?.let { answers[w.key] = it }
            // Unless another answer was kept since.
            if (first.pending && Prefs.pendingAnswer.isEmpty()) savePending(w.key)
            return true
        }
        update(w,undo) { p ->
            when {
                !on -> p.copy(state = State.NEW, phase = RECALL, streak = 0, step = 0, due = 0, ivl = 0, showAt = 0, learnedAt = 0)
                p.phase == LEARNED -> Schedule.passed(p.copy(state = State.KNOWN), now())
                else -> learned(p, true)
            }
        }
        return true
    }

    // The day of the device, as countShown keeps it.
    fun today(): Int {
        val c = Calendar.getInstance().apply { timeInMillis = now() }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    fun markShown(w: Word, onCounted: () -> Unit = {}): Boolean {
        if (restoringBackup) return false
        val showing = "${w.key}#${Prefs.studyClock}"
        if (revisit || Prefs.lastShown == showing) return false
        if (!w.imported) {
            update(w) { it.copy(seen = Schedule.counter(it.seen, 1), last = now(), showAt = 0) }
            Prefs.countShown(today(), showing)
            onCounted()
            return true
        }
        if (!pendingShowings.add(showing)) return false
        val today = today()
        val deck = Decks.current
        update(w,rejected = { pendingShowings.remove(showing) },saved = {
            pendingShowings.remove(showing)
            Prefs.countShown(today, showing,deck)
            onCounted()
        }) { it.copy(seen = Schedule.counter(it.seen, 1), last = now(), showAt = 0) }
        return true
    }

    // Whether a card links to another card: a synonym, an antonym or a related word with a card of
    // its own, which the card shows in the link colour.
    fun linksOut(w: Word): Boolean =
        (w.syn.asSequence() + w.ant.asSequence() + w.related.asSequence().map { it.word }).any { wordByCyr(it)?.let { c -> c.key != w.key } == true }

    // How many words have been shown at least once, in the app or on the lock screen.
    fun seenWords(): Int = progress.values.count { it.seen > 0 }

    // Waits for the dictionary and for pending writes, so call it off the main thread.
    fun allProgress(): Map<String, Progress> {
        return io.submit<Map<String, Progress>> {
            load()
            val snapshot = HashMap(progress)
            snapshot.filterKeys { !it.startsWith("I:") }
        }.get()
    }

    // A file saved before a card was merged into another one still has the old key.
    fun replaceProgress(file: Map<String, Progress>) {
        val words = loaded ?: io.submit<List<Word>> { load() }.get()
        val all = Renamed.movesIn(words, file).applyTo(file)
        io.submit { db.replaceAll(all) }.get()
        progress.keys.removeAll { byKey[it]?.imported != true }
        progress.putAll(all)
        resetPosition()
        version.intValue++
    }

    internal var onLibraryWriteError: () -> Unit = {
        android.widget.Toast.makeText(ctx, t("Не удалось сохранить изменения в колоде"), android.widget.Toast.LENGTH_LONG).show()
    }

    private fun reportWriteFailure() = main.post {
        version.intValue++
        onLibraryWriteError()
    }

    @Volatile private var resets = 0

    fun resetAll() {
        if (restoringBackup) return
        io.execute {
            if (Decks.current.target in Decks.privateTargets) {
                try {
                    library.clearProgress(Decks.current.target)
                } catch (_: Exception) {
                    reportWriteFailure()
                    return@execute
                }
                queueKey = emptyList()
            }
            db.clear()
            progress.clear()
            answers.clear()
            ticked.clear()
            Prefs.pendingAnswer = ""
            resets++
            Prefs.replaceStudyDays(null)
            version.intValue++
        }
    }

    fun inCategory(w: Word, id: String): Boolean {
        val p = progress[w.key]
        return when {
            w.imported && !id.startsWith("M:") -> id in w.importedSections
            id.startsWith("L") -> id.length == 2 && id[1] - '0' == w.level
            id.startsWith("T:") -> id.length == w.topic.length + 2 && id.endsWith(w.topic)
            id.startsWith("X:") -> w.pos.length == id.length - 2 && id.endsWith(w.pos)
            // UNSURE is left over from the removed «Почти» answer.
            id == "M:dontknow" -> p?.state == State.DONT_KNOW || p?.state == State.UNSURE
            id == "M:known" -> p?.state == State.KNOWN
            id == "M:fav" -> p?.starredIn(Decks.current.native) == true
            else -> false
        }
    }

    // Per category: all words and words marked ✓, in one pass.
    fun counts(): Map<String, IntArray> {
        val out = HashMap<String, IntArray>()
        fun add(id: String, known: Boolean) {
            val a = out.getOrPut(id) { IntArray(2) }
            a[0]++
            if (known) a[1]++
        }
        for (w in words) {
            val known = progress[w.key]?.state == State.KNOWN
            if (w.level > 0) add("L${w.level}", known)
            if (w.level == 0) add("X:${w.pos}", known)
            if (w.imported) w.importedSections.forEach { add(it, known) } else add("T:${w.topic}", known)
            for (id in Labels.lists.keys) if (inCategory(w, id)) add(id, known)
        }
        return out
    }

    private var shuffled: List<Word> = emptyList()
    private var shuffledSeed = 0L

    // The whole dictionary is shuffled once per seed, so the order stays stable as words move on.
    private fun shuffled(seed: Long): List<Word> {
        if (shuffled.isEmpty() || seed != shuffledSeed) {
            shuffled = words.shuffled(Random(seed))
            shuffledSeed = seed
        }
        return shuffled
    }

    // Words and phrases are learned; comparisons and notes are only read and checked.
    private fun learnable(w: Word, cats: Set<String>): Boolean {
        if (isArticle(w)) return false
        if (w.pos == "phrase") return "X:phrase" in cats || cats.any { it.startsWith("M:") && inCategory(w, it) }
        return cats.any { !it.startsWith("X:") && inCategory(w, it) }
    }

    // The numbers of «Мой прогресс», of the cards of the pair learned now.
    fun progressStats(zone: ZoneId = ZoneId.systemDefault()): StudyStats {
        val cats = categories
        return StudyStats.of(words.filterNot(::isArticle).map { StudyStats.Item(it.key, progress(it), learnable(it, cats)) }, now(), zone, Prefs.reviewKnown)
    }

    // Its pictures, of the articles too: a day with an article alone is a day with cards.
    fun progressDays(zone: ZoneId = ZoneId.systemDefault()): StudyDays =
        StudyDays.of(cardRecords(), Prefs.studyJournal(), now(), zone)

    private fun cardRecords() = words.map { progress(it) to isArticle(it) }

    private var queueKey: List<Any> = emptyList()
    private var queueCache: List<Word> = emptyList()

    // Everything learnable in the chosen order; every fifth item is a phrase when both are chosen.
    private fun queue(): List<Word> {
        val cats = categories
        val order = Prefs.order
        val seed = Prefs.shuffleSeed
        val key = listOf(cats, order, seed, words.size)
        if (key == queueKey) return queueCache
        val chosen = (if (order == Order.RANDOM) shuffled(seed) else words).filter { learnable(it, cats) }
        val phrases = shuffled(seed).filter { it.pos == "phrase" && learnable(it, cats) }
        val plain = chosen.filter { it.pos != "phrase" }.let { list ->
            if (order != Order.ALPHA) list
            else {
                val coll = Collator.getInstance(Locale.forLanguageTag(Decks.current.target))
                list.sortedWith { a, b -> coll.compare(a.cyr, b.cyr) }
            }
        }
        val out = ArrayList<Word>(plain.size + phrases.size)
        var ph = 0
        plain.forEachIndexed { i, w ->
            out += w
            if (i % 4 == 3 && ph < phrases.size) out += phrases[ph++]
        }
        out += phrases.drop(ph)
        queueKey = key
        queueCache = out
        return out
    }

    private fun phaseOf(w: Word) = progress[w.key]?.phase ?: 0

    private fun retryAt(n: Long, delay: Int) =
        n + delay

    private fun showAtOf(w: Word) = progress[w.key]?.showAt ?: 0L

    private fun untouched(w: Word) = progress[w.key].let { it != null && it.phase == INTRO && it.state == State.NEW && it.showAt == 0L }

    // The words being learned now; topped up from the queue when some were learned.
    private fun activeSet(): List<Word> {
        val q = queue()
        val active = q.filter { phaseOf(it) == INTRO || phaseOf(it) == RECALL }
        val missing = Prefs.activeSize - active.size
        if (missing < 0) {
            // A smaller set takes effect at once: words that were only shown, never answered,
            // give way from the end of the queue.
            val drop = active.asReversed().filter { untouched(it) }.take(-missing)
            for (w in drop) update(w) { it.copy(phase = 0) }
            return active - drop.toSet()
        }
        if (missing == 0) return active
        val fresh = q.asSequence().filter { phaseOf(it) == 0 && progress[it.key]?.state != State.KNOWN }.take(missing).toList()
        for (w in fresh) update(w) { it.copy(phase = INTRO, streak = 0) }
        return active + fresh
    }

    // The article shown longest ago, a comparison and a note in turn while both are left.
    private fun articleFor(exclude: String?): Word? {
        val cats = categories
        val pool = words.filter { isArticle(it) && "X:${it.pos}" in cats && it.key != exclude && phaseOf(it) != LEARNED }
        val lastPos = words.filter { isArticle(it) }.maxByOrNull { progress[it.key]?.last ?: 0 }
            ?.takeIf { (progress[it.key]?.last ?: 0) > 0 }?.pos
        return pool.filter { it.pos != lastPos }.ifEmpty { pool }.minByOrNull { progress[it.key]?.last ?: 0 }
    }

    // Articles of one kind ("compare" or "note") hidden with «Не показывать».
    fun hiddenArticles(pos: String): Int = words.count { it.pos == pos && phaseOf(it) == LEARNED }

    fun showArticlesAgain(pos: String) {
        if (restoringBackup) return
        for (w in words) {
            if (w.pos == pos && phaseOf(w) == LEARNED) update(w) { it.copy(state = State.NEW, phase = 0, step = 0, due = 0, last = 0) }
        }
    }

    private fun dueFor(exclude: String?): Word? =
        queue().asSequence().filter { it.key != exclude && isDue(progress[it.key]) }.minByOrNull { progress[it.key]!!.due }

    // Next card: a word whose return after «Не знаю» is due, every fifth an article, every fourth
    // a check of a learned word when one is due, otherwise the active word shown longest ago.
    private fun pickNext(exclude: String?): Word? {
        val n = Prefs.studyClock
        val active = activeSet()
        active.filter { it.key != exclude && showAtOf(it) in 1L..n }.minByOrNull { showAtOf(it) }?.let { return it }
        if (n % 5 == 4L) articleFor(exclude)?.let { return it }
        if (n % 4 == 3L) dueFor(exclude)?.let { return it }
        return active.filter { it.key != exclude && showAtOf(it) <= n }.minByOrNull { progress[it.key]?.last ?: 0 }
            ?: active.firstOrNull()
            ?: dueFor(exclude)
            ?: articleFor(exclude)
    }

    private val history = ArrayDeque<String>()

    // Cards left by going back, shown again in the same order by going forward.
    private val forward = ArrayDeque<String>()

    // The card on screen was reached by going back or forward, so it was already counted.
    @Volatile
    private var revisit = false

    // Set when nothing is left to show for the chosen sections.
    val exhausted = mutableStateOf(false)

    private val onlyFav = setOf("M:fav")

    private fun favSlot() = if (pairCategories != null) Decks.current.native else ""

    // True while the favourites alone are learned.
    fun learnsFavOnly() = categories == onlyFav

    // The sections «Учить только их» replaced, without those of decks deleted since; empty when
    // there is nothing to go back to.
    fun favSaved(): Set<String> {
        if (!learnsFavOnly()) return emptySet()
        return Prefs.favBefore(Decks.current,favSlot()).filter { !it.startsWith("S:") || it in importedSections }.toSet()
    }

    // «Учить только их»: the favourites become the whole selection, the one they replace is kept.
    // A set of its own for each tap: a refused write tells by it whether it was the last one.
    fun learnFavOnly() = setCategories(setOf("M:fav"), keepReplaced = true)

    // The words being learned then come back too: only their sections were left out meanwhile. A
    // second tap finds nothing kept any more.
    fun learnFavSaved() {
        favSaved().ifEmpty { null }?.let { setCategories(it) }
    }

    // keepReplaced: the sections learned now can be brought back (learnFavSaved).
    fun setCategories(ids: Set<String>, keepReplaced: Boolean = false) {
        if (restoringBackup) return
        val d = Decks.current
        val slot = favSlot()
        val kept = Prefs.favBefore(d,slot)
        // What the favourites replaced stays only while they alone are learned: a new order of
        // them keeps it, other sections drop it.
        val before: Set<String> = when {
            ids != onlyFav -> emptySet()
            learnsFavOnly() -> kept
            keepReplaced -> categories
            else -> emptySet()
        }
        // Written before the selection and dropped after it: stopped in between, the app keeps it
        // without the favourites alone being learned, and then it counts for nothing.
        if (before.isNotEmpty()) Prefs.keepFavBefore(d,slot,before)
        if (pairCategories != null) {
            val previous = pairCategories
            pairCategories = ids
            io.execute {
                try {
                    library.select(d.target,d.native,JSONArray(ids.toList()).toString())
                    if (pairCategories === ids) Prefs.keepFavBefore(d,slot,before)
                    if (d.words.isNotEmpty()) Prefs.saveShippedCategories(d, ids)
                } catch (_: Exception) {
                    if (pairCategories === ids) {
                        pairCategories = previous
                        Prefs.keepFavBefore(d,slot,kept)
                    }
                    reportWriteFailure()
                }
            }
        } else {
            Prefs.categories = ids
            Prefs.keepFavBefore(d,slot,before)
        }
        resetPosition()
    }

    fun resetPosition() {
        if (restoringBackup) return
        history.clear()
        forward.clear()
        answers.clear()
        ticked.clear()
        Prefs.pendingAnswer = ""
        exhausted.value = false
        Prefs.setCurrent(0, null, null, System.nanoTime())
    }

    // Only shipped card snapshots can be decoded before the library supplies their origin.
    private fun snapshot(w: Word) = if (w.imported) null else WordJson.write(w)

    // The card on screen. Null until the first step(1) picks one.
    fun current(): Word? {
        if (restoringBackup) return null
        if (!isLoaded) return Prefs.snapshot?.let { WordJson.parse(it) }?.takeIf { it.key == Prefs.currentKey }
        return Prefs.currentKey?.let { word(it) }
    }

    fun step(delta: Int) {
        if (restoringBackup) return
        if (!isLoaded) return
        val cur = Prefs.currentKey
        if (delta < 0) {
            val prev = history.removeLastOrNull()?.let { word(it) } ?: return
            if (cur != null) forward.addLast(cur)
            revisit = true
            Prefs.setCurrent(0, prev.key, snapshot(prev))
            return
        }
        if (cur != null) {
            history.addLast(cur)
            if (history.size > 100) history.removeFirst()
        }
        forward.removeLastOrNull()?.let { word(it) }?.let {
            revisit = true
            Prefs.setCurrent(0, it.key, snapshot(it))
            return
        }
        revisit = false
        Prefs.bumpCardCount()
        val next = pickNext(cur)
        exhausted.value = next == null
        // A fresh showing of a card takes a fresh answer, also after a restart.
        next?.let {
            answers.remove(it.key)
            if (pendingKey() == it.key) Prefs.pendingAnswer = ""
        }
        answers.keys.retainAll(history.toSet() + listOfNotNull(next?.key))
        Prefs.setCurrent(0, next?.key, next?.let(::snapshot))
    }

    @Volatile
    private var compareIndex: Map<String, List<Word>>? = null

    // Comparison cards that discuss this word, for the links under its grammar line.
    fun comparesFor(w: Word): List<Word> {
        if (!isLoaded || w.pos == "compare") return emptyList()
        val index = compareIndex ?: HashMap<String, MutableList<Word>>().also { m ->
            for (c in words) if (c.pos == "compare") for (r in c.related) m.getOrPut(r.word) { mutableListOf() } += c
        }.also { compareIndex = it }
        return index[w.cyr].orEmpty().take(2)
    }

    fun reviewWord(): Word? {
        if (!isLoaded) return null
        val marked = words.filter {
            progress[it.key]?.state.let { s -> s == State.DONT_KNOW || s == State.UNSURE }
        }
        return marked.randomOrNull()
    }
}
