package org.kostja.reci

import android.app.Application
import android.os.Bundle
import android.view.View
import androidx.test.espresso.Espresso
import androidx.test.espresso.FailureHandler
import androidx.test.espresso.base.DefaultFailureHandler
import androidx.test.runner.AndroidJUnitRunner
import org.hamcrest.Matcher
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Tours

// The tours are off before the app starts: a test of something else must not find one over its
// screen. TourUiTest turns them on for itself. The dictionary site and the statistics server are
// out of reach from the start too, also for a test that never puts in FakeServer, or puts it in
// only after its activity has started and looked for a patch.
class ReciTestRunner : AndroidJUnitRunner() {
    // The watchdog joins whatever listeners the run asks for.
    override fun onCreate(arguments: Bundle) {
        val listeners = listOfNotNull(arguments.getString("listener")?.takeIf { it.isNotBlank() }, Watchdog::class.java.name)
        arguments.putString("listener", listeners.joinToString(","))
        super.onCreate(arguments)
    }

    override fun callApplicationOnCreate(app: Application) {
        Tours.off = true
        DictUpdate.get = { null }
        Telemetry.post = { _, _ -> Telemetry.NO_NETWORK }
        super.callApplicationOnCreate(app)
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
