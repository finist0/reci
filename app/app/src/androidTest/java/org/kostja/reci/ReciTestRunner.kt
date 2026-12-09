package org.kostja.reci

import android.app.Application
import android.view.View
import androidx.test.espresso.Espresso
import androidx.test.espresso.FailureHandler
import androidx.test.espresso.base.DefaultFailureHandler
import androidx.test.runner.AndroidJUnitRunner
import org.hamcrest.Matcher
import org.kostja.reci.data.Tours

// The tours are off before the app starts: a test of something else must not find one over its
// screen. TourUiTest turns them on for itself.
class ReciTestRunner : AndroidJUnitRunner() {
    override fun callApplicationOnCreate(app: Application) {
        Tours.off = true
        super.callApplicationOnCreate(app)
    }

    // A dialog of another process that isn't responding, left on the screen by the boot of the
    // emulator, is answered before the first test. An Espresso action that waited in vain for the
    // window of the app to take the focus says who held the focus instead; every other failure
    // goes as Espresso reports it.
    override fun onStart() {
        Focus.answerForeignAnr()
        val default = DefaultFailureHandler(targetContext)
        Espresso.setFailureHandler(object : FailureHandler {
            override fun handle(error: Throwable, viewMatcher: Matcher<View>) {
                if (error.javaClass.simpleName != "RootViewWithoutFocusException") return default.handle(error, viewMatcher)
                throw AssertionError("${error.message.orEmpty().lineSequence().first()} (${Focus.holder()})", error)
            }
        })
        super.onStart()
    }
}
