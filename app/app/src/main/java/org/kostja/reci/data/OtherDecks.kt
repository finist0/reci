package org.kostja.reci.data

import androidx.compose.runtime.mutableIntStateOf
import java.util.concurrent.Executors

// The cards of decks other than the current one, loaded only while something holds them. The
// search holds the deck searched along with the current one (SearchCore.pairedDeck) and lets it
// go when the user leaves it, so that a second deck is not kept for good; a tap on a word of the
// user's language on a card holds the deck of that language (Lemmas.otherDeck) the same way. Its
// reference is not loaded: a card of it opens no topic.
object OtherDecks {
    class Held(val deck: Deck, val words: List<Word>) {
        val byKey: Map<String, Word> = words.associateBy { it.key }

        // The card for a word mentioned elsewhere, as Repo.wordByCyr.
        val byCyr: Map<String, Word> by lazy {
            HashMap<String, Word>().also { m -> for (w in words) if (w.level > 0 || w.pos == "phrase") m.putIfAbsent(w.cyr, w) }
        }

        // The search index of its cards, made once, off the main thread, by the search.
        @Volatile
        var searchIndex: SearchCore.Index? = null
            private set

        fun index(): SearchCore.Index = searchIndex ?: SearchCore.index(deck, words).also { searchIndex = it }

        // The comparisons that discuss a word, as Repo.comparesFor.
        val compares: Map<String, List<Word>> by lazy {
            HashMap<String, MutableList<Word>>().also { m ->
                for (c in words) if (c.pos == "compare") for (r in c.related) m.getOrPut(r.word) { mutableListOf() } += c
            }
        }
    }

    private class Entry(val deck: Deck) {
        val holders = HashSet<String>()
        @Volatile
        var held: Held? = null
    }

    private val entries = HashMap<String, Entry>()
    // The thread that loads the cards; a test holds it up to see a deck on its way.
    internal val io = Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    // Bumped when the cards of a deck come in, so that Compose readers recompose.
    val version = mutableIntStateOf(0)

    // Holds the cards of deck id for holder, and loads them unless they are held already: its
    // cards as shipped, with the patch of that deck. A load that fails leaves the deck out; one
    // that ends after the last holder let go is dropped. Called on the main thread.
    fun hold(id: String, holder: String) {
        val d = Decks.all.firstOrNull { it.id == id } ?: return
        val e = entries.getOrPut(id) {
            // A reader that saw nothing held learns that it is loading.
            version.intValue++
            Entry(d).also { e ->
                io.execute {
                    val words = runCatching {
                        Repo.builtIn(d).let { b -> DictUpdate.stored(d)?.let { DictUpdate.apply(b, it) } ?: b }
                    }.getOrNull()
                    main.post {
                        if (words != null && entries[id] === e) {
                            e.held = Held(d, words)
                            version.intValue++
                        } else if (entries[id] === e) {
                            entries.remove(id)
                            version.intValue++
                        }
                    }
                }
            }
        }
        e.holders += holder
    }

    fun release(id: String, holder: String) {
        val e = entries[id] ?: return
        e.holders -= holder
        if (e.holders.isEmpty()) {
            entries.remove(id)
            version.intValue++
        }
    }

    // Lets go a moment later: a tap that opens a card of the deck lets go once the screen of
    // that card holds it, so that its cards are not loaded again. The screen holds the deck when
    // it is first drawn, after the tap's own screen has gone.
    fun releaseSoon(id: String, holder: String) {
        main.postDelayed({ release(id, holder) }, 1000)
    }

    // How long the cards last read alone took, for the timing test.
    @Volatile
    var peekMs = -1L

    // Some cards of deck id by key, for the screen of a card a tap opened and the cards a tap
    // offers, before the whole deck is in: read alone (Repo.builtInCards), with the patch of that
    // deck on top. Held as a deck of those cards only, which is enough to show them; null if none
    // is found. Off the main thread.
    fun peek(id: String, keys: List<String>): Held? {
        val d = Decks.all.firstOrNull { it.id == id } ?: return null
        val patch = DictUpdate.stored(d)
        val patched = patch?.words?.associateBy { it.key }.orEmpty()
        val gone = patch?.removed?.toHashSet().orEmpty()
        val rest = keys.filter { it !in patched && it !in gone }
        val t = System.nanoTime()
        val read = runCatching { Repo.builtInCards(d, rest) }.getOrDefault(emptyMap())
        peekMs = (System.nanoTime() - t) / 1_000_000
        val words = keys.mapNotNull { k -> if (k in gone) null else patched[k] ?: read[k] }
        return Held(d, words).takeIf { it.words.isNotEmpty() }
    }

    // The cards of a deck held and loaded, else null.
    fun held(id: String): Held? {
        version.intValue
        return entries[id]?.held
    }

    // Whether the cards of a deck held are still on their way: not once they are in or have
    // failed.
    fun loading(id: String): Boolean {
        version.intValue
        return entries[id]?.let { it.held == null } ?: false
    }
}
