package org.kostja.reci.data

import java.time.Instant
import java.time.ZoneId

// The numbers of «Мой прогресс» and of the progress card of the settings. A pure function of the
// records, the time and the time zone of the device; web/v222/study-stats.js and StudyStats.swift
// are ports of this file, and tests/study-stats.py is the model all three are checked against.
class StudyStats(
    val known: Int,
    val strong: Int,
    // Begun and not learned yet, a word forgotten included.
    val working: Int,
    val fresh: Int,
    // Of those being learned, the ones answered «Не знаю» last.
    val unknown: Int,
    // The known words by the day they were learned; undated: nothing tells the day.
    val recent: Int,
    val earlier: Int,
    val undated: Int,
    // The most failed first.
    val hard: List<Hard>,
    // Today, Monday 0.
    val weekday: Int,
    // Null when the checks are turned off.
    val reviews: Reviews?,
) {
    // A word and how many checks it failed.
    class Hard(val key: String, val lapses: Int)

    // days: from today on, without what waits already (now); month: all up to the thirtieth day.
    class Reviews(val now: Int, val days: List<Int>, val month: Int)

    // chosen: in a section learned now, whose words alone come for checks.
    class Item(val key: String, val progress: Progress, val chosen: Boolean)

    companion object {
        // A word known well: its checks are three weeks apart or more.
        private const val STRONG = 21

        // The first check of a word comes five days after it was learned at the soonest
        // (Schedule), so an old record still tells the day of every word learned within this many
        // days, today included.
        private const val RECENT = 5

        // A hard word failed this many checks.
        private const val HARD = 3

        // words: every word and phrase, no articles, in the order of the deck.
        fun of(words: List<Item>, now: Long, zone: ZoneId, reviewKnown: Boolean): StudyStats {
            fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()
            val today = day(now)
            var known = 0
            var strong = 0
            var working = 0
            var fresh = 0
            var unknown = 0
            var recent = 0
            var earlier = 0
            var undated = 0
            var waiting = 0
            val days = IntArray(7)
            var month = 0
            for (w in words) {
                val p = w.progress
                if (p.state == State.KNOWN) {
                    known++
                    if (Schedule.ivl(p) >= STRONG) strong++
                    val learned = Schedule.firstLearned(p)
                    val ago = today - day(learned)
                    // A day to come: the clock was set back since.
                    if (learned == 0L || ago < 0) undated++ else if (ago < RECENT) recent++ else earlier++
                } else {
                    if (p.phase != 0 || p.state != State.NEW) working++ else fresh++
                    if (p.state != State.NEW) unknown++
                }
                if (!w.chosen || p.phase != Repo.LEARNED || p.due <= 0) continue
                val ahead = day(p.due) - today
                if (p.due <= now) waiting++ else if (ahead < days.size) days[ahead.toInt()]++
                if (p.due <= now || ahead < 30) month++
            }
            return StudyStats(
                known, strong, working, fresh, unknown, recent, earlier, undated,
                words.filter { it.progress.lapses >= HARD }.map { Hard(it.key, it.progress.lapses) }.sortedByDescending { it.lapses },
                Math.floorMod(today + 3, 7L).toInt(),
                if (reviewKnown) Reviews(waiting, days.toList(), month) else null,
            )
        }
    }
}
