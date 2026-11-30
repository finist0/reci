package org.kostja.reci

import android.content.pm.ActivityInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.ui.MainActivity

// On the device itself: a phone keeps the app upright, a tablet lets it turn. Robolectric cannot
// tell, as it forgets the request over a relaunch; run this on a phone and on a tablet.
@RunWith(AndroidJUnit4::class)
class OrientationTest {
    @Test
    fun aPhoneStaysUprightATabletTurns() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val phone = a.resources.configuration.smallestScreenWidthDp < 600
                val want = if (phone) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                assertEquals("smallest width ${a.resources.configuration.smallestScreenWidthDp}dp", want, a.requestedOrientation)
            }
        }
    }
}
