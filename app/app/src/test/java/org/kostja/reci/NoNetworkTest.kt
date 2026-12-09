package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Telemetry
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// Every Robolectric test runs in TestApp, offline for the dictionary site and the statistics
// server: a test of something else must not reach them, nor wait on them.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NoNetworkTest {
    @Test
    fun noTestReachesTheSiteOrTheServer() {
        assertTrue(RuntimeEnvironment.getApplication().javaClass.name, RuntimeEnvironment.getApplication() is TestApp)
        assertNull(DictUpdate.get(DictUpdate.SITE + "manifest.json"))
        assertEquals(Telemetry.NO_NETWORK, Telemetry.post(Telemetry.SERVER + "/ping", "{}"))
    }

}
