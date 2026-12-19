package org.kostja.reci

import android.os.Bundle
import org.junit.runner.Description
import org.junit.runner.manipulation.Filter

// The part of the tests one job of the CI runs, when "numShards" and "shardIndex" split them
// among jobs. The runner's own split puts each test where the hash of its name falls, and so put
// both long tests of CardScreenTest into the same part on every device: that part took minutes
// longer than the other one, and the whole run waited for it. Here every test still goes where
// the hash puts it, but the tests in [placed] go to the part named there. Each test lands in
// exactly one part, a new one too, so all the parts together run every test once.
// ReciTestRunner takes the two arguments over from the runner and sets [count] and [index].
class Parts() : Filter() {
    @Suppress("UNUSED_PARAMETER")
    constructor(args: Bundle) : this()

    override fun shouldRun(description: Description): Boolean = !description.isTest || of(description) == index

    override fun describe(): String = "part ${index + 1} of $count"

    companion object {
        var count = 1
        var index = 0

        // Class#method: the part, counted from 0. The longest test of all goes apart from the
        // second longest, which the hash puts into part 2.
        private val placed = mapOf("org.kostja.reci.CardScreenTest#noRowPutsItsSpeakerIntoTheSelection" to 0)

        // The runner's own split is abs(hashCode) % numShards. Math.abs leaves Int.MIN_VALUE
        // negative; its remainder is 0 for an even count, as the 2 of the CI, but negative for
        // an odd one, which would put such a test into no part: here it gets one then too.
        fun of(d: Description): Int {
            placed["${d.className}#${d.methodName}"]?.let { return it % count }
            val part = Math.abs(d.hashCode()) % count
            return if (part < 0) part + count else part
        }
    }
}
