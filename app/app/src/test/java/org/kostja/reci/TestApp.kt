package org.kostja.reci

import java.time.LocalDate
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Season
import org.kostja.reci.data.Telemetry

// The app of every Robolectric test (robolectric.properties): no test reaches the real dictionary
// site or the statistics server. Before the app starts, each test is offline as far as they go; a
// test that needs an answer from them puts in its own stand-in, which lasts until the next test.
// The day is a summer one, with no seasonal look, whenever the tests run, and the icon stays: a
// test of the seasonal look sets the day it needs (SeasonTest).
class TestApp : App() {
    override fun onCreate() {
        DictUpdate.get = { null }
        Telemetry.post = { _, _ -> Telemetry.NO_NETWORK }
        Season.today = { SUMMER }
        Season.switchIcon = false
        super.onCreate()
    }
}

val SUMMER: LocalDate = LocalDate.of(2026, 7, 1)
