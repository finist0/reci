package org.kostja.reci.data

// A card merged into another one, such as a misspelt twin of a word, leaves the deck, and the
// card that takes it over names the old key in "was". The progress kept under the old key moves
// to that card, so a word learned under the old spelling stays learned. web/js/repo.js and
// ReciCore do the same; tests/renamed.json checks all three.
object Renamed {
    // What changes: the new progress of the cards that took keys over, and the old keys to drop.
    class Moves(val put: Map<String, Progress>, val drop: Set<String>) {
        fun isEmpty() = drop.isEmpty()

        fun applyTo(all: Map<String, Progress>): Map<String, Progress> = all - drop + put
    }

    // cards: the key of each card in the deck and the keys it took over.
    fun moves(cards: List<Pair<String, List<String>>>, progress: Map<String, Progress>): Moves {
        val live = cards.mapTo(HashSet()) { it.first }
        val put = HashMap<String, Progress>()
        val drop = HashSet<String>()
        for ((key, was) in cards) {
            for (old in was) {
                // A key that is still a card keeps its own progress; one is taken over only once.
                if (old in live || old in drop) continue
                val p = progress[old] ?: continue
                put[key] = (put[key] ?: progress[key])?.let { merge(it, p) } ?: p
                drop += old
            }
        }
        return Moves(put, drop)
    }

    fun movesIn(words: List<Word>, progress: Map<String, Progress>): Moves =
        if (words.none { it.was.isNotEmpty() }) Moves(emptyMap(), emptySet())
        else moves(words.map { it.key to it.was }, progress)

    // Both keys were studied: the record further along wins whole (order: tests/renamed.json), but the
    // word was learned on the earlier of the days known.
    fun merge(kept: Progress, old: Progress): Progress {
        val ahead = compareValuesBy(
            old, kept, { it.phase }, { interval(it) }, { if (it.phase == Repo.LEARNED) it.due else 0 },
            { -it.lapses }, { it.streak }, { it.last },
        ) > 0
        val w = if (ahead) old else kept
        val favs = (kept.favs.keys + old.favs.keys).sorted().associateWith { kept.starredIn(it) || old.starredIn(it) }
        val learnedAt = listOf(kept, old).map(Schedule::firstLearned).filter { it > 0 }.minOrNull()
        return w.copy(learnedAt = learnedAt?.takeIf { it != Schedule.firstLearned(w) } ?: w.learnedAt, fav = kept.fav || old.fav, favs = favs, seen = Schedule.counter(kept.seen, old.seen), last = maxOf(kept.last, old.last))
    }

    // A learned word's interval; a word learned again after a failed check keeps the one it had.
    private fun interval(p: Progress) = if (p.phase == Repo.LEARNED) Schedule.ivl(p) else p.ivl
}
