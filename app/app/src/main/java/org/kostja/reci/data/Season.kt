package org.kostja.reci.data

import java.time.LocalDate

// The seasonal look: snow on the card in winter, a garland over it at New Year, and the icon of
// the season. The counterpart of web/js/season.js and ReciCore's Season.swift; the dates are
// checked against tests/seasons.json on all three.
object Season {
    const val NONE = ""
    const val SNOW = "snow"
    const val GARLAND = "garland"
    val ALL = listOf(NONE, SNOW, GARLAND)

    // The season of a date: none, snow from 1 December to the end of February, the garland on
    // top of the snow from 15 December to 15 January, both days counted. Spring, summer and
    // autumn come here later, under the same setting.
    fun of(date: LocalDate): String {
        val m = date.monthValue
        val d = date.dayOfMonth
        return when {
            (m == 12 && d >= 15) || (m == 1 && d <= 15) -> GARLAND
            m == 12 || m <= 2 -> SNOW
            else -> NONE
        }
    }

    // The date of the device. The tests put a summer day here (ReciTestRunner, TestApp), and a
    // test of the seasonal look the day it needs, so that none depends on the day it runs.
    @Volatile
    var today: () -> LocalDate = { LocalDate.now() }

    // The season shown now: none with «Сезонное оформление» off.
    fun current(): String = if (Prefs.seasonal) of(today()) else NONE
}
