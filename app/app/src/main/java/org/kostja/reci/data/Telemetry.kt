package org.kostja.reci.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import org.kostja.reci.ui.WinterTheme
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

// Control characters the server refuses in a message; line breaks and tabs are kept.
internal val CONTROL = Regex("[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]")

// Anonymous daily statistics and messages to the developer, sent to the project's server.
// Kept in a file of their own, out of the progress file and the Android backup, so that a
// restored or copied install never carries the same id.
object Telemetry {
    const val SERVER = "https://reci.finist.workers.dev"
    // The policy is in Russian and in Serbian; the English interface links the Russian one.
    fun privacyPage(lang: String) = if (lang == "sr") "privacy-sr.html" else "privacy.html"
    val privacy get() = "https://finist0.github.io/reci/web/" + privacyPage(I18n.lang)
    const val LICENSES = "https://finist0.github.io/reci/web/licenses.html"
    private const val RETRY = 60 * 60 * 1000L
    const val NO_NETWORK = -1
    const val TIMED_OUT = -2
    private const val PICTURE_TRIES = 3
    // Failed tries of the waiting picture, kept next to it.
    private const val TRIES = "tries"
    // The spaces \s matches in JavaScript, where the server checks the address.
    private const val SPACE = "\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"
    private val EMAIL = Regex("^[^$SPACE@<>\"]{1,64}@[^$SPACE@<>\"]{1,128}\\.[^$SPACE@<>\"]{2,32}$")
    private val LOCALE = Regex("""^[\w-]{1,40}$""")
    // Everything the server's check lets through in app and system names.
    private val TEXT_JUNK = Regex("""[^\p{L}\p{N}_ .:+()/-]""")

    private lateinit var sp: SharedPreferences
    lateinit var appVersion: String
        private set

    // Answers an HTTP POST with its status, NO_NETWORK when it could not be sent or TIMED_OUT when
    // the server did not answer in time. Tests replace it.
    var post: (url: String, body: String) -> Int = ::httpPost
    var now: () -> Long = System::currentTimeMillis
    // Whether the lock card may start over the lock screen; without it the card never shows.
    private var canShowLockCard: () -> Boolean = { false }
    // Google Play runs every uploaded build on Firebase Test Lab phones, which would count as
    // new users that never answer a card.
    private var testLab = false

    // Network calls run one at a time off the main thread; results come back on it.
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Bumped on every change so that Compose readers recompose.
    val version = mutableIntStateOf(0)

    fun init(ctx: Context) {
        // The app starts with nothing on its way to the server. The Robolectric tests start it
        // afresh for each test in the same process and drop what the main thread had not run
        // yet: a flush or a ping cut short so would hold up every later one.
        sending = false
        flushing = false
        flushWaiters.clear()
        sp = ctx.getSharedPreferences("telemetry", Context.MODE_PRIVATE)
        pictures = ctx.getSharedPreferences("telemetry_picture", Context.MODE_PRIVATE)
        appVersion = clean(ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName)
        val app = ctx.applicationContext
        canShowLockCard = { Settings.canDrawOverlays(app) }
        testLab = Settings.System.getString(ctx.contentResolver, "firebase.test.lab") == "true"
        sp.edit {
            if (!sp.contains("id")) putString("id", UUID.randomUUID().toString())
            if (!sp.contains("feedback_id")) putString("feedback_id", UUID.randomUUID().toString())
        }
    }

    private fun changed() {
        version.intValue++
    }

    private fun str(key: String): String {
        version.intValue
        return sp.getString(key, "") ?: ""
    }

    val id get() = str("id")
    val feedbackId get() = str("feedback_id")

    var enabled: Boolean
        get() {
            version.intValue
            return sp.getBoolean("enabled", true)
        }
        set(v) {
            // Sums collected while statistics were off are never sent.
            sp.edit {
                putBoolean("enabled", v)
                if (!v) remove("counts")
            }
            changed()
        }

    val noticeShown get() = sp.getBoolean("notice_shown", false)

    val noticeClosed: Boolean
        get() {
            version.intValue
            return sp.getBoolean("notice_closed", false)
        }

    fun markNoticeShown() {
        if (!noticeShown) sp.edit { putBoolean("notice_shown", true) }
    }

    fun closeNotice() {
        sp.edit { putBoolean("notice_closed", true) }
        changed()
    }

    val sentDay get() = str("sent_day")

    // The last ping sent, shown in the settings as it went out.
    val last: JSONObject?
        get() = str("last").takeIf { it.isNotEmpty() }?.let { JSONObject(it) }

    var email: String
        get() = str("email")
        set(v) = sp.edit { putString("email", v) }

    fun isEmail(s: String) = EMAIL.matches(s)

    // --- What the app does, summed since the last ping ---

    @Synchronized
    fun count(name: String, sub: String? = null) {
        if (!enabled) return
        val c = JSONObject(sp.getString("counts", "{}")!!)
        if (sub == null) {
            c.put(name, c.optInt(name) + 1)
        } else {
            val o = c.optJSONObject(name) ?: JSONObject()
            o.put(sub, o.optInt(sub) + 1)
            c.put(name, o)
        }
        sp.edit { putString("counts", c.toString()) }
    }

    // The most counters of one kind the server takes in a ping.
    private const val COUNTERS = 20

    // A deck of the catalogue whose file is gone for everyone (Catalogue.gone): its id and the
    // reason go with the next ping, once for each file from one install. Whether they will.
    @Synchronized
    fun deadDeck(deck: String, reason: String, file: String): Boolean {
        val told = JSONArray(sp.getString("told_decks", "[]")!!).let { a -> List(a.length()) { a.getString(it) } }
        if (!enabled || file in told) return false
        val key = "$deck:$reason"
        val counted = counts().optJSONObject("deaddecks")
        if (counted != null && !counted.has(key) && counted.length() >= COUNTERS) return false
        sp.edit { putString("told_decks", JSONArray((told + file).takeLast(100)).toString()) }
        count("deaddecks", key)
        return true
    }

    fun counts() = JSONObject(sp.getString("counts", "{}")!!)

    // What was counted while a ping was on its way stays for the next one.
    private fun minus(now: JSONObject, sent: JSONObject): JSONObject {
        val out = JSONObject()
        for (k in now.keys()) {
            val v = now.get(k)
            if (v is JSONObject) {
                val o = JSONObject()
                for (sub in v.keys()) {
                    val n = v.getInt(sub) - (sent.optJSONObject(k)?.optInt(sub) ?: 0)
                    if (n > 0) o.put(sub, n)
                }
                if (o.length() > 0) out.put(k, o)
            } else {
                val n = now.getInt(k) - sent.optInt(k)
                if (n > 0) out.put(k, n)
            }
        }
        return out
    }

    // A vendor's odd version string would get every ping refused.
    private fun clean(s: String?) = s?.replace(TEXT_JUNK, "")?.trim()?.take(40)?.ifEmpty { null } ?: "unknown"

    val osName get() = clean("Android " + Build.VERSION.RELEASE)

    // --- The daily ping ---

    fun localDay(millis: Long = now()): String {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return "%04d-%02d-%02d".format(Locale.ROOT, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun ping(day: String, learned: Int, c: JSONObject = counts()): JSONObject {
        val locale = Locale.getDefault().toLanguageTag()
        val p = JSONObject()
            .put("id", id).put("day", day).put("platform", "android").put("app", appVersion)
            .put("os", osName).put("locale", if (LOCALE.matches(locale)) locale else "other")
            .put("cats", JSONArray(Repo.categories.filter { Repo.publicDeckId.isNotEmpty() && Labels.isShippedCategory(it) }.sorted().take(100)))
            .put("mode", Prefs.cardMode).put("theme", WinterTheme.stat(Prefs.themeMode, Prefs.theme)).put("latin", Prefs.latinFirst)
            .put("lock", if (Prefs.lockEnabled) "overlay" else "off").put("learned", learned)
            .put("deck", Repo.publicDeckId).put("ui", Prefs.uiLang.takeIf { it in setOf("ru","sr","en") }.orEmpty()).put("overlay", canShowLockCard())
        for (k in listOf("cards", "answers", "opened", "lockans", "deaddecks")) if (c.has(k)) p.put(k, c.get(k))
        return p
    }

    private var sending = false

    // Sends today's ping once: when statistics are on, the notice about them has been shown and
    // nothing went out today. A failed attempt is retried an hour later at the earliest.
    // `learned` is called off the main thread, as counting needs the loaded dictionary.
    fun sendPing(learned: () -> Int, done: (Boolean) -> Unit = {}) {
        val t = now()
        val day = localDay(t)
        if (testLab || sending || !enabled || !noticeShown || sentDay == day || t - sp.getLong("tried_at", 0) < RETRY) return
        sending = true
        sp.edit { putLong("tried_at", t) }
        io.execute {
            val sentCounts = counts()
            val p = ping(day, learned(), sentCounts)
            val status = post("$SERVER/ping", p.toString())
            main.post {
                sending = false
                // A rejected ping would be rejected again: drop it with the sums, as if it was sent.
                if (status in 200..299 || status == 400 || status == 413) {
                    synchronized(this) {
                        sp.edit {
                            putString("sent_day", day)
                            putString("counts", minus(counts(), sentCounts).toString())
                            // A forget that finished meanwhile gave the install a new id.
                            if (status in 200..299 && p.getString("id") == id) putString("last", p.toString())
                        }
                    }
                    changed()
                }
                done(status in 200..299)
            }
        }
    }

    // --- Messages to the developer ---

    private fun queue() = JSONArray(sp.getString("queue", "[]")!!)

    // The picture of a waiting message, apart from the queue: the counters beside the queue are
    // written on every answer, and a picture is up to a megabyte. One waits at most; a message
    // names it by "picture", a field that never leaves the device.
    private lateinit var pictures: SharedPreferences

    val waiting: Int
        get() {
            version.intValue
            return queue().length()
        }

    private var flushing = false
    private val flushWaiters = mutableListOf<(Int) -> Unit>()

    // Sends the waiting messages in order. One that the server rejects is dropped; one that hit a
    // limit or no network waits for the next try. `done` gets the number still waiting, also when
    // a flush was already running.
    // A message with a picture that does not get through waits without holding up the ones behind
    // it: a slow uplink or a proxy may never pass a big body. After PICTURE_TRIES such failures
    // with the network up (a timeout or an error from the server other than its limit) the text goes alone.
    fun flush(done: (Int) -> Unit = {}) {
        flushWaiters.add(done)
        if (flushing) return
        flushing = true
        io.execute {
            var i = 0
            while (true) {
                val q = queue()
                if (i >= q.length()) break
                val m = q.getJSONObject(i)
                val name = m.remove("picture") as String?
                val image = name?.let { pictures.getString(it, null) }?.let(::JSONObject)
                if (image != null) m.put("image", image)
                val status = post("$SERVER/feedback", m.toString())
                val failed = status < 0 || status == 429 || status >= 500
                if (failed && image == null) break
                synchronized(this) {
                    val left = queue()
                    val dropPicture = when {
                        // A server from before pictures refuses the field: the text goes alone.
                        !failed -> image != null && (status == 400 || status == 413)
                        // The server's own limit on messages is no fault of the picture.
                        status == NO_NETWORK || status == 429 -> false
                        else -> pictures.getInt(TRIES, 0) + 1 >= PICTURE_TRIES
                    }
                    when {
                        dropPicture -> left.getJSONObject(i).remove("picture")
                        failed -> i++
                        else -> left.remove(i)
                    }
                    sp.edit(commit = true) { putString("queue", left.toString()) }
                    // Only the picture that went with this message is kept, with its tries.
                    if (image != null) pictures.edit(commit = true) {
                        if (!failed || dropPicture) clear() else if (status != NO_NETWORK && status != 429) putInt(TRIES, pictures.getInt(TRIES, 0) + 1)
                    } else if (name != null) pictures.edit(commit = true) { remove(name) }
                }
            }
            main.post {
                flushing = false
                changed()
                val left = queue().length()
                val callbacks = flushWaiters.toList()
                flushWaiters.clear()
                callbacks.forEach { it(left) }
            }
        }
    }

    // Queues a message (kind, text, card, a picture as Picture.json) and tries to send it; `done`
    // gets true when it went out.
    // It carries its own id, so that it cannot be tied to the statistics of the same install.
    // `env` says where the app runs (Env.of); a crash report carries no email and leaves the
    // remembered one alone.
    fun sendFeedback(kind: String, text: String, card: JSONObject?, mail: String, env: JSONObject?, image: JSONObject?, done: (Boolean) -> Unit = {}) {
        if (kind != "crash") email = mail
        val m = JSONObject()
            .put("kind", kind).put("platform", "android").put("app", appVersion)
            .put("os", osName)
        if (env != null) m.put("env", env)
        val clean = text.replace(CONTROL, "")
        if (clean.isNotEmpty()) m.put("text", clean)
        if (card != null) m.put("card", card)
        // The headword and the key of an imported card come from the deck, as its parts do.
        card?.optJSONObject("imported")?.let { parts ->
            for (k in listOf("key", "word")) card.put(k, card.getString(k).replace(CONTROL, ""))
            for (k in parts.keys().asSequence().toList()) parts.put(k, parts.getString(k).replace(CONTROL, ""))
        }
        if (mail.isNotEmpty()) m.put("email", mail)
        // The id is read under the lock forget takes, so a message never goes out with the id of
        // an install that was just forgotten. A picture makes a megabyte to write: that is done on
        // the network thread, and the flush starts once it is written, as a flush running already
        // would not see it.
        io.execute {
            synchronized(this) {
                if (image != null) {
                    val name = UUID.randomUUID().toString()
                    pictures.edit(commit = true) { clear().putString(name, image.toString()) }
                    m.put("picture", name)
                }
                m.put("id", feedbackId)
                sp.edit(commit = true) { putString("queue", queue().put(m).toString()) }
            }
            main.post {
                changed()
                flush { done(it == 0) }
            }
        }
    }

    // Asks the server to delete what this install sent: the statistics by its id and the messages
    // by theirs. On success the install starts afresh with new ids, so what it sends later is not
    // tied to what was deleted, and the messages still waiting are dropped. The ids change on the
    // network thread, before a flush queued behind could send a waiting message again.
    fun forget(done: (Boolean) -> Unit) {
        val body = JSONObject().put("id", id).put("feedbackId", feedbackId).toString()
        io.execute {
            val ok = post("$SERVER/forget", body) in 200..299
            if (ok) {
                synchronized(this) {
                    sp.edit(commit = true) {
                        putString("id", UUID.randomUUID().toString())
                        putString("feedback_id", UUID.randomUUID().toString())
                        remove("queue")
                        remove("last")
                        remove("email")
                        remove("counts")
                    }
                    pictures.edit(commit = true) { clear() }
                }
            }
            main.post {
                changed()
                done(ok)
            }
        }
    }

    private fun httpPost(url: String, body: String): Int {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                val bytes = body.toByteArray()
                c.requestMethod = "POST"
                c.connectTimeout = 5000
                // A message with a picture takes a while to upload on a slow network.
                c.readTimeout = if (bytes.size > 60_000) 30_000 else 5000
                c.doOutput = true
                c.setFixedLengthStreamingMode(bytes.size)
                c.setRequestProperty("Content-Type", "application/json")
                // A server out of reach is no network; only a slow upload or answer counts as a timeout.
                try {
                    c.connect()
                } catch (e: SocketTimeoutException) {
                    return NO_NETWORK
                }
                c.outputStream.use { it.write(bytes) }
                c.responseCode
            } finally {
                c.disconnect()
            }
        } catch (e: SocketTimeoutException) {
            TIMED_OUT
        } catch (e: Exception) {
            NO_NETWORK
        }
    }
}
