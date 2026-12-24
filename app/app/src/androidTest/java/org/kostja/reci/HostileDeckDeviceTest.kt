package org.kostja.reci

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HostileDeckDeviceTest : HostileDeckChecks() {
    override fun fixture(name: String) = InstrumentationRegistry.getInstrumentation().context.assets.open("anki/$name").use { it.readBytes() }
}
