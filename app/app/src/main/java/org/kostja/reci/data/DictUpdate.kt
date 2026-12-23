package org.kostja.reci.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Card fixes without a new release: once a day the app fetches the patch made for the dictionary
// it carries (data/scripts/build_patches.py), keeps it and applies it on top of that dictionary.
// Everything runs on a thread of its own with short timeouts, so a slow or dropping network never
// holds up a card; until a patch is complete and checked, the cards come from what the app has.
//
// Patches for every deck: each deck has a dictionary and a reference of its own, so each looks
// for its own patch and keeps it apart (build_patches.py writes the patches of the other decks
// only for releases whose updater has the words of this line). The first deck keeps the names
// it had before there were others, so nothing is moved on an update.
//
// Patches bring the word index: the index of the patched cards (WordIndex), which the manifest
// names with the patch, is fetched and kept with it, so that a tap looks the patched cards up as
// quickly as the shipped ones. It is taken with its patch or not at all: a patch whose index did
// not come is looked up in its cards, as before there were indexes, and a new patch without one
// drops the old one.
object DictUpdate {
    const val SITE = "https://finist0.github.io/reci/dict/"
    private const val MAX_SIZE = 16 * 1024 * 1024
    private const val RETRY = 60 * 60 * 1000L

    class Patch(val base: String, val words: List<Word>, val removed: List<String>, val grammar: List<GrammarTopic>?)

    private lateinit var ctx: Context
    private lateinit var sp: SharedPreferences

    // The body of a 200 answer, or null on anything else. Tests replace it.
    var get: (url: String) -> ByteArray? = ::httpGet
    var now: () -> Long = System::currentTimeMillis

    // Below the threads that draw the cards and load the dictionary at start.
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "dict-update")
    }
    private val main = Handler(Looper.getMainLooper())

    fun init(c: Context) {
        ctx = c.applicationContext
        sp = ctx.getSharedPreferences("dict", Context.MODE_PRIVATE)
    }

    // Storage names by deck.id, not by Deck.store: sr-ru and sr-en share the progress, not the
    // dictionary.
    private fun key(name: String, d: Deck) = Decks.ownScoped(name, d)

    private fun file(d: Deck) = File(ctx.filesDir, "dict/" + key("patch.json", d))

    // The word index kept with the patch of a deck, by its hash: a new one never overwrites the
    // one the kept patch goes with.
    private fun indexFile(d: Deck, sha: String) = File(ctx.filesDir, "dict/" + key("index-" + sha.take(16) + ".txt", d))

    // Changes with every install and update, so a patch kept for one build is not applied to another.
    private val installed get() = ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime

    // The id build_patches.py gives the dictionary of a deck: a hash of its words, a newline and
    // its reference, nothing for a deck released without one.
    fun baseId(d: Deck = Decks.current): String {
        if (sp.contains(key("base_of", d)) && sp.getLong(key("base_of", d), 0) == installed) sp.getString(key("base", d), null)?.let { return it }
        val grammar = if (d.grammar.isEmpty()) ByteArrayInputStream(ByteArray(0)) else ctx.assets.open(d.grammar)
        val id = baseIdOf(ctx.assets.open(d.words), grammar)
        sp.edit { putString(key("base", d), id).putLong(key("base_of", d), installed) }
        return id
    }

    fun baseIdOf(words: InputStream, grammar: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        fun add(s: InputStream) = s.use {
            val buf = ByteArray(65536)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        add(words)
        md.update('\n'.code.toByte())
        add(grammar)
        return hex(md.digest()).take(32)
    }

    private fun hasPatch(d: Deck) = d.words.isNotEmpty() && sp.contains(key("patch_of", d)) && sp.getLong(key("patch_of", d), 0) == installed

    // Whether a patch is kept for this build of the deck, without reading it: its cards may differ
    // from those the app carries.
    fun patched(d: Deck): Boolean = hasPatch(d)

    // Whether the patch kept for the deck brings a reference: the tab and the links of a deck
    // released without one are decided by it before anything is parsed.
    fun bringsGrammar(d: Deck): Boolean = hasPatch(d) && sp.getBoolean(key("patch_grammar", d), false)

    // The last patch read, so that the cards and the reference, loaded one after the other, do
    // not parse the file twice. Keyed by what names the patch, so a new or dropped one misses.
    private var cached: Pair<String, Patch?>? = null

    // The patch kept for this build of the deck, or null. Reads only the small patch file, never
    // the dictionary.
    fun stored(d: Deck = Decks.current): Patch? {
        if (!hasPatch(d)) return null
        val base = sp.getString(key("patch_base", d), null) ?: return null
        val id = listOf(d.id, base, sp.getString(key("patch_sha", d), ""), sp.getLong(key("patch_of", d), 0)).joinToString("/")
        synchronized(this) { cached?.takeIf { it.first == id }?.let { return it.second } }
        val p = try {
            parse(file(d).readBytes(), base, d)
        } catch (e: Exception) {
            null
        }
        synchronized(this) { cached = id to p }
        return p
    }

    private fun forget() = synchronized(this) { cached = null }

    // The hash of the word index kept with the patch of the deck, null when it has none.
    fun indexId(d: Deck): String? = if (hasPatch(d)) sp.getString(key("index_sha", d), null) else null

    // The word index kept with the patch of the deck, null when it has none.
    fun index(d: Deck): String? = indexId(d)?.let { sha -> runCatching { indexFile(d, sha).readText() }.getOrNull() }

    // Fetches the word index a manifest entry names with a patch: its text if it came whole and is
    // an index of the deck, kept in its file, else null.
    private fun fetchIndex(entry: JSONObject?, d: Deck): String? {
        entry ?: return null
        val sha = entry.optString("sha256")
        val name = entry.optString("file")
        if (sha.length != 64 || !Regex("""index-[\w.-]+\.txt""").matches(name)) return null
        val f = indexFile(d, sha)
        if (f.exists() && runCatching { sha(f.readBytes()) }.getOrNull() == sha) return f.readText()
        val data = get(SITE + name) ?: return null
        if (data.size > MAX_SIZE || sha(data) != sha) return null
        val text = String(data)
        if (WordIndex.finder(text, d) == null) return null
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(data)
        return if (tmp.renameTo(f)) text else null
    }

    // Deletes the index files of the deck but the one kept.
    private fun dropIndexes(d: Deck, keep: String?) {
        val prefix = key("index-", d)
        File(ctx.filesDir, "dict").listFiles()?.filter { it.name.startsWith(prefix) && (keep == null || it != indexFile(d, keep)) }?.forEach { it.delete() }
    }

    // Which dictionary the cards of the current deck come from, for reports.
    fun describe(): String {
        val d = Decks.current
        return if (hasPatch(d)) "patch " + (sp.getString(key("patch_sha", d), "") ?: "").take(8) else "built-in"
    }

    // The built-in cards with the patch on top, in the order the build sorts them.
    fun apply(base: List<Word>, p: Patch): List<Word> {
        val byKey = LinkedHashMap<String, Word>(base.size * 2)
        for (w in base) byKey[w.key] = w
        for (k in p.removed) byKey.remove(k)
        for (w in p.words) byKey[w.key] = w
        return byKey.values.sortedWith(compareBy<Word> { it.rank }.thenBy { it.key })
    }

    // The cards are read as cards of the patch's deck, whatever deck is in use: the fields of
    // an example are keyed by language.
    fun parse(data: ByteArray, base: String, d: Deck = Decks.current): Patch? = try {
        val o = JSONObject(String(data))
        val words = o.getJSONArray("words")
        val removed = o.getJSONArray("removed")
        val list = List(words.length()) { WordJson.parse(words.getJSONObject(it).toString(), d) ?: error("bad card") }
        if (o.getInt("format") != 1 || o.getString("base") != base || list.any { it.key.isEmpty() }) null
        else Patch(base, list, List(removed.length()) { removed.getString(it) }, o.optJSONArray("grammar")?.let { Grammar.parseAll(it.toString()) })
    } catch (e: Exception) {
        null
    }

    internal fun localDay(t: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    // The decks with a look running; on the main thread only. A switch to another deck during a
    // look starts the look of that deck instead of waiting for the next start.
    private val checking = HashSet<String>()

    // Looks for a new patch of the current deck once a local day; a failed look is tried again an
    // hour later at the earliest. Returns at once. `done` gets true when a new patch was applied.
    fun check(done: (Boolean) -> Unit = {}) {
        val t = now()
        // The look belongs to the deck it started in: a switch meanwhile must not get its cards.
        val d = Decks.current
        if (d.words.isEmpty() || d.id in checking || sp.getInt(key("checked_day", d), 0) == localDay(t) || t - sp.getLong(key("tried_at", d), 0) < RETRY) return
        checking += d.id
        sp.edit { putLong(key("tried_at", d), t) }
        io.execute {
            val result = runCatching { fetch(d) }.getOrNull()
            // The new cards are built here, so the main thread only swaps them in.
            val fresh = runCatching { (result as? Patch)?.let { apply(Repo.builtIn(d), it) to (it.grammar ?: Grammar.parseAll(null, d)) } }.getOrNull()
            main.post {
                checking -= d.id
                if (result != null) sp.edit { putInt(key("checked_day", d), localDay(t)) }
                // Kept on disk all the same: the deck gets it when it is loaded next.
                val applied = fresh?.takeIf { Decks.current.id == d.id }?.also { (words, topics) ->
                    Repo.swap(words, d.id)
                    Grammar.swap(topics)
                }
                done(applied != null)
            }
        }
    }

    // Unit tests: lets a look still running finish and hand its result over (`runMain` runs the
    // main looper), then forgets a hand-over that never came. Robolectric empties the main looper
    // between tests, and a hand-over dropped there would leave every later look skipped.
    @VisibleForTesting
    fun settle(runMain: () -> Unit) {
        io.submit {}.get(60, TimeUnit.SECONDS)
        runMain()
        checking.clear()
        forget()
    }

    // A new patch, Unit when there is nothing new, null when the look failed.
    private fun fetch(d: Deck): Any? {
        val base = baseId(d)
        val manifest = get(SITE + "manifest.json")?.let { runCatching { JSONObject(String(it)) }.getOrNull() } ?: return null
        val entry = manifest.optJSONObject("patches")?.optJSONObject(base) ?: return dropIfAny(d)
        val sha = entry.optString("sha256")
        val file = file(d)
        val indexEntry = entry.optJSONObject("index")
        if (sha == sp.getString(key("patch_sha", d), null) && hasPatch(d) && runCatching { sha(file.readBytes()) }.getOrNull() == sha) {
            // The same patch: its index, if the manifest names one the deck has not got yet.
            val indexSha = indexEntry?.optString("sha256")
            if (indexSha != null && indexSha != indexId(d) && fetchIndex(indexEntry, d) != null) {
                sp.edit(commit = true) { putString(key("index_sha", d), indexSha) }
                dropIndexes(d, indexSha)
            }
            return Unit
        }
        val name = entry.optString("file")
        if (!Regex("""[\w.-]+\.json""").matches(name)) return null
        val data = get(SITE + name) ?: return null
        if (data.size > MAX_SIZE || sha(data) != sha) return null
        val p = parse(data, base, d) ?: return null
        // Fetched before the patch is kept, and named in one write with it.
        val indexSha = indexEntry?.let { e -> fetchIndex(e, d)?.let { e.optString("sha256") } }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(file)) return null
        sp.edit(commit = true) {
            putString(key("patch_sha", d), sha).putString(key("patch_base", d), base).putLong(key("patch_of", d), installed)
                .putBoolean(key("patch_grammar", d), !p.grammar.isNullOrEmpty())
            if (indexSha != null) putString(key("index_sha", d), indexSha) else remove(key("index_sha", d))
        }
        dropIndexes(d, indexSha)
        return p
    }

    // The manifest has no patch for this dictionary any more: back to the built-in one.
    private fun dropIfAny(d: Deck): Any {
        if (!hasPatch(d)) return Unit
        file(d).delete()
        sp.edit(commit = true) { remove(key("patch_sha", d)).remove(key("patch_of", d)).remove(key("patch_grammar", d)).remove(key("index_sha", d)) }
        dropIndexes(d, null)
        return Patch(sp.getString(key("base", d), "") ?: "", emptyList(), emptyList(), null)
    }

    internal fun sha(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(Locale.ROOT, it) }

    private fun httpGet(url: String): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5000
            c.readTimeout = 10000
            c.useCaches = false
            if (c.responseCode != 200 || c.contentLengthLong > MAX_SIZE) null
            else c.inputStream.use { it.readNBytesCompat(MAX_SIZE + 1) }
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(65536)
        while (out.size() < limit) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
