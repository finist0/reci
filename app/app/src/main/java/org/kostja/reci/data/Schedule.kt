package org.kostja.reci.data

// When a learned word comes back for a check. Pure functions of the progress and the time, so
// tests can run them directly; web/js/schedule.js and Schedule.swift are ports of this file.
object Schedule {
    const val DAY = 24 * 60 * 60 * 1000L

    // After five right answers in a row the first check comes in a week; each passed check
    // roughly triples the gap, as in spaced-repetition schedules.
    private val intervals = intArrayOf(7, 21, 60, 180, 365)

    private fun dueAfter(step: Int, now: Long) = now + intervals[minOf(step, intervals.size - 1)] * DAY

    // The word has just been learned.
    fun learned(p: Progress, now: Long) = p.copy(step = 0, due = dueAfter(0, now))

    // «Знаю» on a check.
    fun passed(p: Progress, now: Long) = p.copy(step = p.step + 1, due = dueAfter(p.step + 1, now))

    // «Не знаю» on a check: the word is learned again and has no check until then.
    fun failed(p: Progress) = p.copy(step = 0, due = 0)
}
