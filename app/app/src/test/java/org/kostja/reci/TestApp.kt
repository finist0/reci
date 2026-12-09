package org.kostja.reci

import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Telemetry

// The app of every Robolectric test (robolectric.properties): no test reaches the real dictionary
// site or the statistics server. Before the app starts, each test is offline as far as they go; a
// test that needs an answer from them puts in its own stand-in, which lasts until the next test.
class TestApp : App() {
    override fun onCreate() {
        DictUpdate.get = { null }
        Telemetry.post = { _, _ -> Telemetry.NO_NETWORK }
        super.onCreate()
    }
}
