package org.kostja.reci

import android.app.Application
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import org.kostja.reci.data.Crash
import org.kostja.reci.data.Decks
import org.kostja.reci.data.I18n
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.ExampleNotes
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Tours
import org.kostja.reci.data.Tutorial
import org.kostja.reci.lock.LockService
import org.kostja.reci.data.t

open class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // The debug interruption fixture initializes its own scoped stores.
        if (BuildConfig.DEBUG && Application.getProcessName() == "$packageName:backup_test") return
        Crash.init(this)
        Prefs.init(this)
        Decks.init(this)
        Repo.recoverBackupAtStartup(this)
        // Before the first card stores its key, which would make a first start look like an
        // earlier user's.
        Prefs.beginIntro()
        Prefs.beginTours()
        Prefs.uiLang
        I18n.init(this)
        Telemetry.init(this)
        DictUpdate.init(this)
        ExampleNotes.init(this)
        Grammar.init(this)
        Repo.init(this)
        Forms.init(this)
        Tutorial.init(this)
        Tours.init(this)
        Speaker.init(this)
        Repo.loadAsync()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(LockService.CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(t("Слова на экране блокировки"))
                .setShowBadge(false)
                .build()
        )
    }
}
