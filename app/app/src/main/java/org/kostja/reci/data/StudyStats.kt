package org.kostja.reci.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The numbers of «Мой прогресс» and of the progress card of the settings. A pure function of the
// records, the time and the time zone of the device; web/v224/study-stats.js and StudyStats.swift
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

// The words learned by day and the days with cards.
class StudyDays(
    val today: Long,
    // By period (PERIODS), the oldest first, the last one today or this month.
    val learned: List<List<Int>>,
    // The days in a row with cards, up to today or yesterday; atLeast: there may have been more, as
    // the row reaches back to days known from the records of the cards.
    val row: Int,
    val atLeast: Boolean,
    // The last day with cards; null for none.
    val last: Long?,
    // Five weeks from Monday to Sunday; partial: some of their days are known from the records.
    val weeks: List<Day>,
    val partial: Boolean,
) {
    class Day(val day: Long, val on: Boolean)

    // The days with an answer in one language, in order. Those before the day from were taken from
    // the records of the cards at the first answer; 0 when no record told of study before it, so the
    // journal is whole.
    class Journal(val days: List<Long>, val from: Long)

    companion object {
        // How far back the screen looks, in the order it offers: days, or months for the longest.
        val PERIODS = listOf(7, 30, 12)
        private const val WEEKS = 5

        private fun month(day: Long) = LocalDate.ofEpochDay(day).let { it.year * 12 + it.monthValue }

        fun dayOf(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()

        private fun learnedFirst(p: Progress, article: Boolean) = if (article) 0L else Schedule.firstLearned(p)

        // cards: the records of all cards of the deck, true for an article. A record keeps the day
        // its word was learned first and the last time it was shown, no more: these days are the
        // least there was.
        fun recorded(cards: List<Pair<Progress, Boolean>>, zone: ZoneId): Set<Long> =
            cards.flatMapTo(HashSet()) { (p, article) -> listOf(p.last, learnedFirst(p, article)).filter { it > 0 }.map { dayOf(it, zone) } }

        // Whether a record tells of study before an answer on a day: more than one first look on that
        // day. A word put in turn to be learned has the phase INTRO before it is shown.
        fun begun(p: Progress, day: Long, zone: ZoneId) =
            p.state != State.NEW || p.phase > Repo.INTRO || p.seen > 1 || p.last > 0 && dayOf(p.last, zone) != day

        // The journal after an answer on a day; records: the days they told before it, begun: whether
        // any saved progress told of study before.
        fun answered(journal: Journal?, day: Long, records: Set<Long>, begun: Boolean): Journal {
            if (journal == null) {
                val before = records.filter { it < day }.sorted()
                return Journal(before + day, if (before.isEmpty() && !begun) 0L else day)
            }
            // Later days were written by a clock that ran ahead.
            return Journal(journal.days.filter { it < day } + day, minOf(journal.from, day))
        }

        fun of(cards: List<Pair<Progress, Boolean>>, journal: Journal?, now: Long, zone: ZoneId): StudyDays {
            val today = dayOf(now, zone)
            val from = journal?.from ?: Long.MAX_VALUE
            val learned = PERIODS.map { IntArray(it) }
            val days = (journal?.days ?: recorded(cards, zone)).filterTo(HashSet()) { it <= today }
            for ((p, article) in cards) {
                val first = learnedFirst(p, article)
                if (first <= 0 || p.state != State.KNOWN) continue
                val d = dayOf(first, zone)
                if (d > today) continue
                val ago = today - d
                listOf(ago, ago, (month(today) - month(d)).toLong()).forEachIndexed { i, back ->
                    if (back < PERIODS[i]) learned[i][PERIODS[i] - 1 - back.toInt()]++
                }
            }
            // The row goes on until a whole day is missed: today may still come.
            val end = if (today in days) today else today - 1
            var row = 0
            while (end - row in days) row++
            val monday = today - Math.floorMod(today + 3, 7L) - (WEEKS - 1) * 7
            return StudyDays(
                today,
                learned.map { it.toList() },
                row,
                row > 0 && end - row + 1 <= from,
                days.maxOrNull(),
                List(WEEKS * 7) { Day(monday + it, monday + it in days) },
                monday <= from,
            )
        }
    }
}
