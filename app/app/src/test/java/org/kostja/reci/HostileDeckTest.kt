package org.kostja.reci

import java.io.File
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HostileDeckTest : HostileDeckChecks() {
    override fun fixture(name: String) = File("../../tests/anki", name).readBytes()
}
