package org.kostja.reci

import android.app.Application
import androidx.test.runner.AndroidJUnitRunner
import org.kostja.reci.data.Tours

// The tours are off before the app starts: a test of something else must not find one over its
// screen. TourUiTest turns them on for itself.
class ReciTestRunner : AndroidJUnitRunner() {
    override fun callApplicationOnCreate(app: Application) {
        Tours.off = true
        super.callApplicationOnCreate(app)
    }
}
