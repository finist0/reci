package org.kostja.reci.data

// When a learned word comes back for a check. Each word keeps its own interval (ivl, days) and
// ease (the factor of the interval, in percent): a word often forgotten comes back sooner, an
// easy one later. Pure functions of the progress and the time, so tests can run them directly;
// web/js/schedule.js and Schedule.swift are ports of this file, and tests/schedule.py is the
// model all three are checked against.
//
// Records saved before there were ivl, ease and lapses have them at 0, and nothing rewrites
// them: an answer to the word fills them in, and its due date is never moved before that.
object Schedule {
    internal fun counter(value: Int, delta: Int) =
        (value.toLong() + delta).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    private const val DAY = 24 * 60 * 60 * 1000L

    private const val FIRST_IVL = 7
    // A long press marks a word the user knows already.
    private const val LONG_IVL = 21
    private const val MAX_IVL = 365
    // A word forgotten comes back in a week at the soonest.
    private const val MIN_RELEARN = 7
    private const val EASE_START = 300
    private const val EASE_MIN = 150
    private const val EASE_MAX = 350
    private const val EASE_MISS = 20
    private const val EASE_PASS = 10
    // Misses while a word is learned the first time lower its ease three times at most.
    private const val EASE_LEARN_MIN = EASE_START - 3 * EASE_MISS

    // The ladder of the versions before, by which their records got their due date.
    private val oldLadder = intArrayOf(7, 21, 60, 180, 365)

    private fun ease(p: Progress) = if (p.ease == 0) EASE_START else p.ease

    // The interval a learned word was given; Renamed weighs records by it too.
    fun ivl(p: Progress) = if (p.ivl == 0) oldLadder[minOf(p.step, oldLadder.size - 1)] else p.ivl

    // When the word was learned first; 0 when nothing tells it. A record without learnedAt still
    // does before its first check, which is due an interval after that day.
    fun firstLearned(p: Progress): Long = when {
        p.learnedAt != 0L -> p.learnedAt
        p.ivl != 0 && p.step == 0 && p.lapses == 0 -> maxOf(0L, p.due - p.ivl * DAY)
        else -> 0L
    }

    // «Не знаю» while recalling. A word relearned after a check has paid for it with the lapse.
    fun missed(p: Progress) = if (p.ivl == 0 && ease(p) > EASE_LEARN_MIN) p.copy(ease = ease(p) - EASE_MISS) else p

    // The word has just been learned: by the third «Знаю», or by a long press. Learned again after
    // a failed check, it keeps the date of the first time, known or not.
    fun learned(p: Progress, now: Long, long: Boolean): Progress {
        val ivl = if (p.ivl != 0) p.ivl else (if (long) LONG_IVL else FIRST_IVL) * ease(p) / EASE_START
        return p.copy(ivl = ivl, step = 0, due = now + ivl * DAY, learnedAt = if (p.ivl != 0) p.learnedAt else now)
    }

    // «Знаю» on a learned word. Before the check is due (the word opened from a list) it proves
    // nothing. A late check adds at most the interval itself: the word may have been put off by
    // the settings or by the other language learned, not remembered for so long.
    fun passed(p: Progress, now: Long): Progress {
        if (now < p.due) return p
        val late = if (p.due == 0L) 0 else ((now - p.due) / DAY).toInt()
        val i = ivl(p)
        val e = ease(p)
        val next = minOf(MAX_IVL, maxOf(i + 1, (i + minOf(late / 2, i)) * e / 100))
        return p.copy(
            ivl = next, ease = minOf(EASE_MAX, e + EASE_PASS), step = Schedule.counter(p.step, 1), due = now + next * DAY,
            learnedAt = firstLearned(p),
        )
    }

    // «Не знаю» on a learned word: its interval goes a step back, two when it fails the first
    // check after it was relearned. The word is learned again and has no check until then.
    fun failed(p: Progress): Progress {
        val e = maxOf(EASE_MIN, ease(p) - EASE_MISS)
        var i = ivl(p) * 100 / e
        if (p.lapses > 0 && p.step == 0) i = i * 100 / e
        return p.copy(
            ivl = maxOf(MIN_RELEARN, i), ease = e, lapses = Schedule.counter(p.lapses, 1), step = 0, due = 0,
            learnedAt = firstLearned(p),
        )
    }
}
