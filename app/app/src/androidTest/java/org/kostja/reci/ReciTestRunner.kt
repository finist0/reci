package org.kostja.reci

import android.app.Application
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.test.espresso.Espresso
import androidx.test.espresso.FailureHandler
import androidx.test.espresso.base.DefaultFailureHandler
import androidx.test.runner.AndroidJUnitRunner
import org.hamcrest.Matcher
import java.time.LocalDate
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Season
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Tours

// The tours are off before the app starts: a test of something else must not find one over its
// screen. TourUiTest turns them on for itself. The dictionary site and the statistics server are
// out of reach from the start too, also for a test that never puts in FakeServer, or puts it in
// only after its activity has started and looked for a patch. The day is a summer one, with no
// season, whenever the tests run, and the icon stays as it is: changing it might close the app
// under a test. A test that needs another day sets it and puts this one back.
class ReciTestRunner : AndroidJUnitRunner() {
    // The watchdog joins whatever listeners the run asks for. "only" names the classes or the tests
    // of a run, apart by ":"; a "class" of several, apart by commas, ran only its first one on CI.
    override fun onCreate(arguments: Bundle) {
        arguments.getString("only")?.takeIf { it.isNotBlank() }?.let { only ->
            arguments.putString("class", only.split(':').joinToString(",") { "org.kostja.reci.$it" })
        }
        // A split among the jobs of the CI goes by Parts, not by the runner's own sharding, which
        // is left without its arguments.
        arguments.getString("numShards")?.toIntOrNull()?.takeIf { it > 1 }?.let { shards ->
            Parts.count = shards
            Parts.index = arguments.getString("shardIndex")?.toIntOrNull() ?: 0
            arguments.remove("numShards")
            arguments.remove("shardIndex")
            val filters = listOfNotNull(arguments.getString("filter")?.takeIf { it.isNotBlank() }, Parts::class.java.name)
            arguments.putString("filter", filters.joinToString(","))
        }
        // The device log tells what the run was asked for.
        Log.i("ReciTestRunner", "class=${arguments.getString("class")} only=${arguments.getString("only")} part=${Parts.index + 1}/${Parts.count}")
        val listeners = listOfNotNull(arguments.getString("listener")?.takeIf { it.isNotBlank() }, Watchdog::class.java.name)
        arguments.putString("listener", listeners.joinToString(","))
        super.onCreate(arguments)
    }

    override fun callApplicationOnCreate(app: Application) {
        Tours.off = true
        DictUpdate.get = { null }
        Telemetry.post = { _, _ -> Telemetry.NO_NETWORK }
        Season.today = { SUMMER }
        Season.switchIcon = false
        super.callApplicationOnCreate(app)
    }

    companion object {
        val SUMMER: LocalDate = LocalDate.of(2026, 7, 1)
    }

    // A dialog of another process that isn't responding, left on the screen by the boot of the
    // emulator, is answered before the first test. An Espresso action that waited in vain for the
    // window of the app to take the focus says who held the focus instead, and how the windows of
    // the app stood: drawn and shown or not, and why the input dispatcher held back the focus.
    // Every other failure goes as Espresso reports it.
    override fun onStart() {
        Focus.answerForeignAnr()
        val default = DefaultFailureHandler(targetContext)
        Espresso.setFailureHandler(object : FailureHandler {
            override fun handle(error: Throwable, viewMatcher: Matcher<View>) {
                if (error.javaClass.simpleName != "RootViewWithoutFocusException") return default.handle(error, viewMatcher)
                throw AssertionError("${error.message.orEmpty().lineSequence().first()} (${Focus.holder()}; ${Focus.windowsOfApp()})", error)
            }
        })
        super.onStart()
    }
}
