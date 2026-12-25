package org.kostja.reci.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONObject
import org.kostja.reci.BuildConfig
import org.kostja.reci.data.*
import java.io.File
import java.io.InputStream
import java.net.URI
import java.util.Locale
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal sealed interface DeckInput {
    // The deck of the catalogue this is, if it was chosen there.
    val deck: CatalogueDeck?
    data class Document(val uri: Uri, val mime: String? = null, override val deck: CatalogueDeck? = null) : DeckInput
    data class Link(val address: String, override val deck: CatalogueDeck? = null) : DeckInput
}

internal fun sharedDeck(intent: Intent): DeckInput? {
    if (intent.action !in setOf(Intent.ACTION_VIEW,Intent.ACTION_SEND)) {
        if (intent.action == null) return null
        throw AnkiError("unsupportedFormat")
    }
    val mime = intent.type?.substringBefore(';')?.lowercase(Locale.ROOT)
    require(mime == null || mime in setOf("application/apkg","application/vnd.anki","application/x-apkg",
        "application/x-anki","application/x-anki-package","application/octet-stream","application/zip",
        "text/plain","text/csv","text/tab-separated-values")) { "unsupportedFormat" }
    val uri = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> {
            require((intent.clipData?.itemCount ?: 0) <= 1) { "unsupportedFormat" }
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: intent.clipData?.getItemAt(0)?.uri
                ?: return if (mime == "text/plain") sharedLink(intent) else throw AnkiError("unsupportedFormat")
        }
        else -> return null
    } ?: throw AnkiError("unsupportedFormat")
    return when (uri.scheme) {
        "content" -> DeckInput.Document(uri,mime)
        "https" -> if (intent.action == Intent.ACTION_VIEW && (mime == null || mime == "text/plain")) DeckInput.Link(uri.toString()) else throw AnkiError("unsupportedFormat")
        else -> throw AnkiError("unsupportedFormat")
    }
}

private fun sharedLink(intent: Intent): DeckInput.Link {
    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        ?: intent.clipData?.getItemAt(0)?.text?.toString().orEmpty()
    val urls = text.split(Regex("\\s+")).filter { it.startsWith("https://",true) }
    return DeckInput.Link(urls.singleOrNull() ?: throw AnkiError("invalidURL"))
}

// The status a server refused a download with.
internal class RefusedDownload(val status: Int) : Exception("network")

internal data class ImportReview(val preview: AnkiPreview, val learned: AnkiLanguages.Guess,
                                 val translation: AnkiLanguages.Guess)

// A deck or a list as the library had it at one revision: its words, the numbers of its cards, stars
// and cards with progress, the section new words go to if there are several, and what to offer it for
// the catalogue with, if it may be offered.
internal class OpenDeck(val family: ImportFamily, val words: List<DeckWord>, val counts: Triple<Int,Int,Int>,
                        val lastSection: String?, val offer: CatalogueForm.Offer?) {
    // Made at the first search: a deck may have thousands of words.
    private val folded by lazy {
        words.map { SearchCore.fold(it.word,family.learned) to SearchCore.fold(it.shownMeaning,family.translation) }
    }
    // The words with the text in them or in their translation.
    fun matching(query: String): List<DeckWord> {
        val text = query.trim()
        if (text.isEmpty()) return words
        val word = SearchCore.fold(text,family.learned)
        val meaning = SearchCore.fold(text,family.translation)
        return words.filterIndexed { i,_ -> folded[i].let { word in it.first || meaning in it.second } }
    }
}

internal open class ImportCoordinator(private val ctx: Context, private val limits: AnkiLimits = AnkiLimits(),
                                 private val timeoutMillis: Long = 120_000,
                                 private val connect: (URI) -> java.net.HttpURLConnection = { it.toURL().openConnection() as HttpsURLConnection }) {
    private val detector by lazy {
        val json = JSONObject(ctx.assets.open("anki-languages.json").bufferedReader().use { it.readText() })
        AnkiLanguages(json.keys().asSequence().associateWith { json.getString(it) })
    }
    fun published(job: String) = ctx.getDatabasePath("import-library.db").exists() && ImportLibrary(ctx).use { it.published(job) }

    open fun catalogue(): Pair<Long,List<ImportFamily>> {
        if (!ctx.getDatabasePath("import-library.db").exists()) return 0L to emptyList()
        return ImportLibrary(ctx).use { it.revision to it.families() }
    }

    // How many cards each deck has.
    fun sizes(): Map<String,Int> =
        if (ctx.getDatabasePath("import-library.db").exists()) ImportLibrary(ctx).use { it.sizes() } else emptyMap()

    // The counts are read last: they are refused if the library is no longer at this revision.
    open fun contents(f: ImportFamily, revision: Long): OpenDeck = ImportLibrary(ctx).use { lib ->
        val words = lib.words(f.id)
        val last = lib.sectionNames(f.id).takeIf { it.size > 1 }?.last()
        val link = runCatching { Catalogue.own(keptCatalogue(),origins()[f.id]) }.getOrNull()
        OpenDeck(f,words,lib.affected(f.id,revision),last,link?.let { CatalogueForm.Offer(it,f.learned,f.translation) })
    }

    // Whether a card has a star or progress.
    fun begun(card: String) = ImportLibrary(ctx).use { it.begun(card) }

    private val root get() = File(ctx.cacheDir,"anki-intake")
    companion object {
        private val deadlines = java.util.concurrent.ScheduledThreadPoolExecutor(1) { task ->
            Thread(task,"Anki input deadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
        private val owners = mutableMapOf<File,ImportCoordinator>()
        // The file in a job of the picked file's name or the link, without query or fragment.
        private const val ORIGIN = "origin"
        private const val DECK = "deck"
    }

    fun abandoned(): File? = synchronized(owners) {
        val expiry = System.currentTimeMillis() - 86_400_000
        root.listFiles()?.filter { it !in owners && it.lastModified() < expiry }?.forEach { it.deleteRecursively() }
        root.listFiles()?.filter { dir ->
            dir.isDirectory && dir !in owners &&
                dir.resolve("request").isFile
        }?.maxByOrNull { it.lastModified() }
    }

    open fun newJob(): File = synchronized(owners) {
        root.mkdirs()
        require(root.listFiles().orEmpty().count { it.isDirectory } < 4) { "busy" }
        File(root, UUID.randomUUID().toString()).apply {
            check(mkdir())
            owners[this] = this@ImportCoordinator
        }
    }

    fun claim(dir: File) = synchronized(owners) {
        require(dir.isDirectory && (owners[dir] == null || owners[dir] === this)) { "busy" }
        owners[dir] = this
        AnkiReader.dropCopies(dir)
    }

    // Marks a job as one to take up again later.
    fun request(dir: File) { dir.resolve("request").createNewFile() }

    fun release(dir: File) { synchronized(owners) { if (owners[dir] === this) owners.remove(dir) } }

    fun discard(dir: File): Unit = synchronized(owners) {
        if (owners[dir] === this) {
            dir.deleteRecursively()
            owners.remove(dir)
        }
    }

    fun finishJobs(discard: Boolean) = synchronized(owners) {
        for (dir in owners.filterValues { it === this }.keys.toList()) {
            if (discard || !dir.resolve("request").isFile) this.discard(dir) else release(dir)
        }
    }

    @Volatile private var cancelTransfer: (() -> Unit)? = null
    fun cancelRead() { cancelTransfer?.invoke() }

    open fun document(uri: Uri, dir: File, mime: String? = null, known: (String?, Long?) -> Unit = { _,_ -> }): File {
        require(uri.scheme == "content") { "unsupportedFormat" }
        val resolver = ctx.contentResolver
        val signal = android.os.CancellationSignal()
        val stream = java.util.concurrent.atomic.AtomicReference<InputStream?>()
        val cancel = Runnable {
            signal.cancel()
            runCatching { stream.get()?.close() }
        }
        cancelTransfer = cancel::run
        val timeout = deadlines.schedule(cancel,timeoutMillis,java.util.concurrent.TimeUnit.MILLISECONDS)
        try {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
            val display = try {
                resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null,signal)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            } catch (_: UnsupportedOperationException) { null }
            // The size is for a report only: a provider that knows no such column still gives the file.
            val size = runCatching {
                resolver.query(uri,arrayOf(OpenableColumns.SIZE),null,null,null,signal)?.use {
                    val column = it.getColumnIndex(OpenableColumns.SIZE)
                    if (column >= 0 && it.moveToFirst() && !it.isNull(column)) it.getLong(column) else null
                }
            }.getOrNull()
            known(display,size)
            val basename = display ?: uri.lastPathSegment.orEmpty()
            // The last path segment of a document is the provider's id for it, which can hold the
            // folders above the file or only a number: a report names the file by its display name.
            if (!display.isNullOrEmpty()) File(dir,ORIGIN).writeText(display)
            val name = basename.takeIf { it.substringAfterLast('.',"").lowercase(Locale.ROOT) in setOf("apkg","colpkg","txt","csv","tsv") } ?: when (mime) {
                "text/plain" -> "deck.txt"
                "text/csv" -> "deck.csv"
                "text/tab-separated-values" -> "deck.tsv"
                else -> basename
            }
            return resolver.openAssetFileDescriptor(uri,"r",signal)?.use { descriptor ->
                descriptor.createInputStream().use {
                    stream.set(it)
                    stage(name,it,dir,unnamedText = mime == null || !basename.contains('.')) { signal.throwIfCanceled() }
                }
            } ?: throw AnkiError("readFailed")
        } finally { cancelTransfer = null; timeout.cancel(false) }
    }

    // One Wiktionary request: the status and, for a success, the body. The connection sends no
    // cookies, as the app sets no cookie handler, and is cut at the deadline of its word.
    fun wiktionary(url: String, deadline: Long): Pair<Int,String> {
        val connection = connect(URI(url))
        cancelTransfer = connection::disconnect
        val timer = deadlines.schedule({ connection.disconnect() },
            (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(1),java.util.concurrent.TimeUnit.MILLISECONDS)
        try {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.useCaches = false
            // Wikimedia asks for the app and a contact; the default names the model of the phone.
            connection.setRequestProperty("User-Agent","Reci/" + BuildConfig.VERSION_NAME + " (" + ShareApp.WEB + ")")
            val status = connection.responseCode
            return status to if (status in 200..299) connection.inputStream.bufferedReader().use { it.readText() } else ""
        } finally { cancelTransfer = null; timer.cancel(false); connection.disconnect() }
    }

    fun address(text: String): URI {
        val uri = try { URI(text.substringBefore('#')) } catch (_: Exception) { throw AnkiError("invalidURL") }
        require(uri.scheme.equals("https",true) && uri.host != null && uri.rawUserInfo == null) { "invalidURL" }
        return uri
    }

    // Where a server sends the download on to: another public site, as the hosts of real decks do, or
    // the host of the link itself. An address by number or a name of the local network was not chosen
    // by the user, so nothing is asked there.
    fun redirect(text: String, link: URI): URI {
        val uri = address(text)
        val host = uri.host.lowercase(Locale.ROOT).removeSuffix(".")
        val public = publicName.matches(host) && localNames.none(host::endsWith)
        if (!public && !uri.host.equals(link.host,true)) throw AnkiError("network")
        return uri
    }
    private val publicName = Regex("""[a-z0-9_-]+(\.[a-z0-9_-]+)*\.[a-z][a-z0-9-]*""")
    private val localNames = listOf(".local",".localhost",".internal",".home.arpa",".lan")

    fun download(text: String, dir: File): File {
        val initial = address(text)
        var uri = initial
        val partial = File(dir,"transfer.part")
        val metadata = File(dir,"validator")
        fun forget() { partial.delete(); metadata.delete() }
        fun network() = java.io.IOException("network")
        val started = android.os.SystemClock.elapsedRealtime()
        repeat(6) {
            if (android.os.SystemClock.elapsedRealtime() - started > timeoutMillis) throw AnkiError("network")
            val connection = connect(uri)
            cancelTransfer = connection::disconnect
            val deadline = deadlines.schedule({ connection.disconnect() },
                (timeoutMillis - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1),java.util.concurrent.TimeUnit.MILLISECONDS)
            try {
                if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.useCaches = false
                connection.setRequestProperty("Accept-Encoding","identity")
                val saved = metadata.takeIf { it.isFile && partial.isFile }?.let {
                    runCatching { JSONObject(it.readText()) }.getOrNull()
                }
                val validator = saved?.takeIf { it.optString("url") == uri.toASCIIString() }?.getString("etag")
                val offset = if (validator == null) 0L else partial.length()
                if (offset > 0) {
                    connection.setRequestProperty("Range","bytes=$offset-")
                    connection.setRequestProperty("If-Range",validator)
                }
                when (connection.responseCode) {
                    in listOf(301,302,303,307,308) -> {
                        val target = connection.getHeaderField("Location") ?: throw AnkiError("network")
                        uri = redirect(uri.resolve(target).toString(),initial)
                    }
                    416 -> {
                        if (offset == 0L) throw network()
                        forget()
                        uri = initial
                    }
                    200,206 -> {
                        val resume = connection.responseCode == 206
                        val etag = connection.getHeaderField("ETag")
                        val identity = connection.contentEncoding?.equals("identity",true) != false
                        val range = connection.getHeaderField("Content-Range")?.let {
                            Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(it)
                        }?.groupValues
                        val total = if (resume) range?.get(3)?.toLongOrNull() ?: -1L else connection.contentLengthLong
                        if (resume && (offset == 0L || validator != etag || !identity || total <= offset ||
                                range?.get(1)?.toLongOrNull() != offset || range?.getOrNull(2)?.toLongOrNull() != total - 1)) {
                            forget()
                            if (offset == 0L) throw network()
                            uri = initial
                            return@repeat
                        }
                        if (!resume) forget()
                        if (total > limits.input) { forget(); throw AnkiError("limit") }
                        val reusable = identity && etag != null && etag.length in 2..1024 &&
                            etag.startsWith('"') && etag.endsWith('"')
                        try {
                            if (reusable) metadata.writeText(JSONObject().put("url",uri.toASCIIString()).put("etag",etag).toString())
                            connection.inputStream.use { stream ->
                                copyBytes(stream,partial,resume) {
                                    if (android.os.SystemClock.elapsedRealtime() - started > timeoutMillis) throw network()
                                }
                            }
                            if (identity && total >= 0 && partial.length() != total) throw network()
                            // A report of a card names the link without its query: tokens live there.
                            File(dir,ORIGIN).writeText(initial.toString().substringBefore('?'))
                            return publish(downloadName(connection,uri),partial,dir).also { metadata.delete() }
                        } catch (e: Exception) {
                            if (!reusable || e !is java.io.IOException) forget()
                            throw e
                        }
                    }
                    else -> throw RefusedDownload(connection.responseCode)
                }
            } finally { cancelTransfer = null; deadline.cancel(false); connection.disconnect() }
        }
        throw AnkiError("network")
    }

    private fun downloadName(connection: java.net.HttpURLConnection, uri: URI): String {
        val disposition = connection.getHeaderField("Content-Disposition").orEmpty()
        val attachment = Regex("""(?:^|;)\s*filename="([^"]+)"""",RegexOption.IGNORE_CASE)
            .find(disposition)?.groupValues?.get(1)
        val name = attachment ?: uri.path.substringAfterLast('/')
        if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("apkg","colpkg","csv","tsv","txt")) return name
        return when (connection.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)) {
            "text/tab-separated-values" -> "deck.tsv"
            "text/plain" -> "deck.txt"
            "text/csv" -> "deck.csv"
            else -> name
        }
    }

    internal fun stage(name: String, input: InputStream, dir: File, unnamedText: Boolean = false, checkTime: () -> Unit = {}): File {
        val part = File.createTempFile("incoming-", ".part", dir)
        try {
            copyBytes(input,part,false,checkTime)
            return publish(name,part,dir,unnamedText)
        } finally { part.delete() }
    }

    private fun copyBytes(input: InputStream, part: File, append: Boolean, checkTime: () -> Unit) {
        var total = if (append) part.length() else 0L
        java.io.FileOutputStream(part,append).use { out ->
            val buf = ByteArray(32768)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
                checkTime()
                val count = input.read(buf)
                if (count < 0) break
                total += count
                require(total <= limits.input) { "limit" }
                out.write(buf,0,count)
            }
        }
    }

    private fun publish(name: String, part: File, dir: File, unnamedText: Boolean = false): File {
        require(!name.substringAfterLast('/').equals("collection.apkg",true)) { "collectionBackup" }
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val ext = when (extension) {
            "apkg","colpkg","csv","txt","tsv" -> extension
            else -> if (part.inputStream().use { it.read() == 80 && it.read() == 75 }) "apkg" else if (unnamedText) "txt" else throw AnkiError("unsupportedFormat")
        }
        return File(dir,"source." + ext).also { check(part.renameTo(it)) }
    }

    // The name of the picked file or the link, without query or fragment, or the address of a deck
    // of the catalogue.
    fun origin(dir: File) = dir.resolve(ORIGIN).takeIf(File::isFile)?.readText()

    fun setOrigin(dir: File, origin: String) = File(dir,ORIGIN).writeText(origin)

    // The id of the deck of the catalogue a job is of.
    fun deck(dir: File) = File(dir,DECK).takeIf(File::isFile)?.readText()

    fun setDeck(dir: File, id: String?) {
        if (id == null) File(dir,DECK).delete() else File(dir,DECK).writeText(id)
    }

    // The file or link each deck of the library came from.
    fun origins(): Map<String,String> =
        if (ctx.getDatabasePath(ImportNotes.FILE).exists()) ImportNotes(ctx).use { it.origins() } else emptyMap()

    private val listCopy get() = File(ctx.filesDir,"dict/catalogue.json")
    // One at a time: a request given up may still be on its way when the next one begins.
    @Synchronized open fun loadCatalogue() = Catalogue.load(listCopy,DictUpdate.get)
    fun keptCatalogue() = Catalogue.kept(listCopy).orEmpty()

    fun read(file: File, separator: Char? = null, header: Boolean = false, facts: AnkiFacts = AnkiFacts()) =
        AnkiReader.read(file, requireNotNull(file.parentFile), separator, header, limits = limits, facts = facts)

    // One pass over the notes gathers everything the review shows; course is the pair learned now.
    open fun review(source: AnkiSource, mappings: Map<String,AnkiMapping?>, sections: Set<String>? = null,
               course: List<String> = emptyList(), progress: (Int,Int) -> Unit = { _,_ -> }): ImportReview {
        val sample = AnkiLanguages.Sample()
        val hints = AnkiLanguages.Hints(source, mappings)
        val preview = AnkiReader.map(source, mappings, limits, sections, progress) { note, card ->
            hints.add(note)
            if (card != null) sample.add(card)
        }
        val languages = detector.pair(sample, hints.learned, hints.translation, course)
        return ImportReview(preview, languages.learned, languages.translation)
    }

    fun mappings(source: AnkiSource): Map<String,AnkiMapping?> = source.types.mapValues { (_,type) -> AnkiReader.suggestType(source,type) }

    fun mappingNames(source: AnkiSource, mappings: Map<String,AnkiMapping?>): String {
        val result = JSONObject()
        for ((id,m) in mappings) {
            val fields = source.types.getValue(id).fields
            result.put(id, if (m == null) JSONObject.NULL else org.json.JSONArray(
                listOf(m.word,m.meaning,m.example,m.exampleTranslation,m.note).map { it?.let { i -> fields.getOrNull(i) } }))
        }
        return result.toString()
    }

    // Saves an import as a deck of its own and gives its id.
    fun commit(review: ImportReview, name: String, learned: String, translation: String, mapping: String? = null, job: String? = null): String {
        require(name.isNotBlank() && review.preview.count > 0) { "invalidMapping" }
        val origin = job?.let { origin(root.resolve(it)) }
        return ImportLibrary(ctx).use { it.commit(name.trim(),learned.trim(),translation.trim(),review.preview,mapping = mapping,job = job,origin = origin) }
    }

    // A new family cannot collide with a change of another one, so no revision is checked.
    open fun commitList(name: String, pair: LanguagePair, preview: AnkiPreview) =
        ImportLibrary(ctx).use { it.commit(name,pair.learned,pair.translation,preview) }

    fun rename(f: ImportFamily, name: String, revision: Long) {
        require(name.isNotBlank()) { "invalidMapping" }
        ImportLibrary(ctx).use { it.rename(f.id,name.trim(),revision) }
    }
    fun correct(f: ImportFamily, learned: String, translation: String, revision: Long) =
        ImportLibrary(ctx).use { it.correct(f.id,learned,translation,revision) }
    open fun revise(f: ImportFamily, edits: DeckEdits, revision: Long) = ImportLibrary(ctx).use { it.revise(f.id,edits,revision) }
    fun delete(f: ImportFamily, revision: Long, counts: Triple<Int,Int,Int>? = null) = ImportLibrary(ctx).use { it.delete(f.id,revision,counts) }
}

// The decks by id under each deck name and under the names of the decks above it. An unusually long
// or deep name stands alone: all its beginnings together could fill the memory.
internal fun deckBranches(names: Map<String,String>): Map<String,Set<String>> {
    val paths = sortedMapOf<String,MutableSet<String>>()
    for ((id,name) in names) {
        val alone = name.length > 1024 || name.split("::").size > 32
        var path = name
        while (true) {
            paths.getOrPut(path) { mutableSetOf() }.add(id)
            if (alone || "::" !in path) break
            path = path.substringBeforeLast("::")
        }
    }
    return paths
}

internal fun commonDeckName(names: Collection<String>): String {
    val paths = names.map { it.split("::") }
    val first = paths.firstOrNull().orEmpty()
    return first.take(first.indices.takeWhile { i -> paths.all { it.getOrNull(i) == first[i] } }.size).joinToString("::")
}
