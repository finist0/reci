package org.kostja.reci.data

// The Ijekavian spellings of our Serbian words, by which the search finds the Ekavian cards:
// vrijeme and вријеме the card време. A list made from a dictionary (assets/ijekavian.txt,
// data/scripts/build_ijekavian.py), as a rule would take prijatelj and nije for such words. The
// same as web ijekavian.js and Ijekavian.swift; tests/ijekavian.json holds the cases all three
// run. About half a megabyte in memory.
class Ijekavian(text: String) {
    // A headword with its spellings, as written or without marks; all: they and their forms, between commas.
    private class Side(head: String, spellings: List<String>, forms: List<String>) {
        val head = " $head "
        val all = (spellings + forms).joinToString(",", ",", ",")
        val twins = spellings.map { it to least(it, head) }
    }

    private class Entry(val head: String, val strict: Side, val plain: Side)

    private val entries = text.lineSequence().filter { it.isNotEmpty() }.map { line ->
        val (head, t, f) = line.split("\t")
        val twins = if (t.isEmpty()) emptyList() else t.split(",")
        val forms = if (f.isEmpty()) emptyList() else f.split(",")
        val own = head.removeSuffix(" se")
        Entry(head, Side(own, twins, forms), Side(SearchCore.markless(own), twins.map(SearchCore::markless), forms.map(SearchCore::markless)))
    }.toList()

    // The Ekavian headwords a folded Serbian query spells in Ijekavian, each with its tier as
    // SearchCore.titleTier gives it, a form of the word as its start; null if none. plain: the
    // query is in plain Latin letters. Its dj stays, unlike in a loose key: djela is Ijekavian,
    // dela is not.
    fun find(query: String, plain: Boolean): Map<String, Int>? {
        val q = query.removeSuffix(" se")
        val word = " $q "
        val form = ",$q,"
        var out: HashMap<String, Int>? = null
        for (e in entries) {
            val s = if (plain) e.plain else e.strict
            if (!s.all.contains(q)) continue
            var best = if (s.all.contains(form)) 1 else 3
            for ((twin, min) in s.twins) {
                if (twin == q) best = 0
                else if (q.length >= min && twin.startsWith(q)) best = minOf(best, 1)
                else if (" $twin ".contains(word) && !s.head.contains(word)) best = minOf(best, 2)
            }
            if (best < 3) (out ?: HashMap<String, Int>().also { out = it })[e.head] = best
        }
        return out
    }

    companion object {
        // The list the app carries, once a search has read it (load, off the main thread).
        @Volatile
        var shipped: Ijekavian? = null
            private set

        fun load(): Ijekavian? = shipped ?: Repo.asset("ijekavian.txt")?.let(::Ijekavian).also { shipped = it }

        // The letters of a spelling a query has at least to find it by its start: up to the yat
        // and a letter more, so that nije does not find нем (nijem).
        private fun least(twin: String, head: String): Int {
            val n = twin.commonPrefixWith(head).length
            return twin.length - twin.drop(n).commonSuffixWith(head.drop(n)).length + 2
        }
    }
}
