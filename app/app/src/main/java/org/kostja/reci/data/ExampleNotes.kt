package org.kostja.reci.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Notes on the examples of a card: why a sentence is built the way it is
// (data/scripts/build_example_notes.py). The app does not carry them: the site serves them next
// to the dictionary patches, in small files by card key (shards) with an index of every note.
// The index, fetched once a day and kept, tells which examples have a note before anything else
// is fetched; a shard is fetched when a note in it is asked for, and kept while the index names
// its hash. A note belongs to its sentence, whatever its place on the card: an example a patch
// rewords has none until it is written again. tests/example-notes.json keeps this in step with
// the build and the other apps.
object ExampleNotes {
    private const val RETRY = 60 * 60 * 1000L
    private const val MAX_SIZE = 4 * 1024 * 1024
    // Stress and length marks do not make another sentence.
    private const val MARKS = "\u0300\u0301\u0302\u0304\u030f\u0311"

    class Index(val shards: Map<String, String>, val ids: Set<String>)

    // The notes of a shard by card key: the sentence and the note on it.
    class Shard(val notes: Map<String, List<Pair<String, String>>>)

    fun normalize(sentence: String): String {
        val bare = Normalizer.normalize(sentence, Normalizer.Form.NFD).filterNot { it in MARKS || it in "[]{}" }
        return Normalizer.normalize(bare, Normalizer.Form.NFC)
    }

    // 32-bit FNV-1a of the UTF-8 bytes, as the build computes it.
    fun fnv(text: String): String {
        var h = 0x811C9DC5.toInt()
        for (b in text.toByteArray()) h = (h xor (b.toInt() and 0xFF)) * 0x01000193
        return Integer.toHexString(h).padStart(8, '0')
    }

    fun id(key: String, sentence: String) = fnv(key + "\n" + normalize(sentence))

    fun shard(key: String) = fnv(key).take(2)

    private fun strings(a: JSONArray) = List(a.length()) { a.get(it) as? String ?: error("not a string") }

    fun parseIndex(data: ByteArray): Index? = try {
        val o = JSONObject(String(data))
        val shards = o.getJSONObject("shards")
        val map = shards.keys().asSequence().associateWith { shards.get(it) as? String ?: error("not a hash") }
        val ids = strings(o.getJSONArray("ids")).toSet()
        if (o.getInt("format") == 1) Index(map, ids) else null
    } catch (e: Exception) {
        null
    }

    // The sentence of a note is in the field of the language learned, as on the cards.
    fun parseShard(data: ByteArray, target: String): Shard? = try {
        val o = JSONObject(String(data))
        val notes = o.getJSONObject("notes")
        val map = notes.keys().asSequence().associateWith { key ->
            val list = notes.getJSONArray(key)
            List(list.length()) {
                val n = list.getJSONObject(it)
                (n.get(target) as? String ?: error("no sentence")) to (n.get("note") as? String ?: error("no note"))
            }
        }
        if (o.getInt("format") == 1) Shard(map) else null
    } catch (e: Exception) {
        null
    }

    fun find(shard: Shard, key: String, sentence: String): String? {
        val bare = normalize(sentence)
        return shard.notes[key]?.firstOrNull { normalize(it.first) == bare }?.second
    }

    private lateinit var dir: File
    private lateinit var sp: SharedPreferences

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "example-notes")
    }
    private val main = Handler(Looper.getMainLooper())

    // The index kept for each deck, once read.
    private val indexes = ConcurrentHashMap<String, Index>()

    // The decks with a check running; on the main thread only.
    private val checking = HashSet<String>()

    fun init(c: Context) {
        dir = File(c.applicationContext.filesDir, "notes")
        sp = c.applicationContext.getSharedPreferences("notes", Context.MODE_PRIVATE)
    }

    private fun url(d: Deck, name: String) = DictUpdate.SITE + "notes/" + d.id + "/" + name

    private fun file(d: Deck, name: String) = File(dir, d.id + "/" + name)

    private fun keep(f: File, data: ByteArray): Boolean {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(data)
        return tmp.renameTo(f)
    }

    // Whether the example has a note, by the index kept for the deck: false until check() has
    // read it.
    fun has(d: Deck, key: String, sentence: String): Boolean = indexes[d.id]?.ids?.contains(id(key, sentence)) == true

    // Reads the index kept for the deck and, once a local day, fetches the site's; a failed fetch
    // is tried again an hour later at the earliest. Returns at once; `done` gets true when has()
    // may answer otherwise than before, false at once when there is nothing to do.
    fun check(d: Deck, done: (Boolean) -> Unit = {}) {
        val t = DictUpdate.now()
        val due = sp.getInt(d.id + "/checked_day", 0) != DictUpdate.localDay(t) && t - sp.getLong(d.id + "/tried_at", 0) >= RETRY
        if (d.id in checking || !due && indexes.containsKey(d.id)) return done(false)
        checking += d.id
        if (due) sp.edit { putLong(d.id + "/tried_at", t) }
        val before = indexes[d.id]
        io.execute {
            if (before == null) runCatching { parseIndex(file(d, "index.json").readBytes()) }.getOrNull()?.let { indexes[d.id] = it }
            val fetched = due && runCatching { fetchIndex(d) }.getOrDefault(false)
            main.post {
                checking -= d.id
                if (fetched) sp.edit { putInt(d.id + "/checked_day", DictUpdate.localDay(t)) }
                done(indexes[d.id] !== before)
            }
        }
    }

    // Whether the site's index came whole; kept, and read when it differs from the one kept.
    private fun fetchIndex(d: Deck): Boolean {
        val data = DictUpdate.get(url(d, "index.json"))?.takeIf { it.size <= MAX_SIZE } ?: return false
        val f = file(d, "index.json")
        if (indexes.containsKey(d.id) && runCatching { f.readBytes() }.getOrNull()?.contentEquals(data) == true) return true
        val index = parseIndex(data) ?: return false
        if (!keep(f, data)) return false
        indexes[d.id] = index
        return true
    }

    // The note on an example, from the shard kept if the index names its hash, else from the
    // site. `done` gets it on the main thread, null when the example has none or the shard did
    // not come whole.
    fun note(d: Deck, key: String, sentence: String, done: (String?) -> Unit) {
        val index = indexes[d.id]
        val s = shard(key)
        val sha = index?.takeIf { id(key, sentence) in it.ids }?.shards?.get(s)
        io.execute {
            val found = sha?.let { runCatching { loadShard(d, s, it)?.let { shard -> find(shard, key, sentence) } }.getOrNull() }
            main.post { done(found) }
        }
    }

    private fun loadShard(d: Deck, s: String, sha: String): Shard? {
        val f = file(d, "$s.json")
        val data = runCatching { f.readBytes() }.getOrNull()?.takeIf { DictUpdate.sha(it) == sha }
            ?: DictUpdate.get(url(d, "$s.json"))?.takeIf { it.size <= MAX_SIZE && DictUpdate.sha(it) == sha }?.also { keep(f, it) }
            ?: return null
        return parseShard(data, d.target)
    }

    // Unit tests: lets the work queued finish and hand its result over (`runMain` runs the main
    // looper), then forgets what was read, as a new start of the app would.
    @VisibleForTesting
    fun settle(runMain: () -> Unit) {
        io.submit {}.get(60, TimeUnit.SECONDS)
        runMain()
        checking.clear()
        indexes.clear()
    }
}
