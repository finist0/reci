package org.kostja.reci.lock

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.ui.CardScreen
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.sendStats
import org.kostja.reci.ui.uprightOnPhonesOnly

class LockActivity : ComponentActivity() {
    private var spokenKey: String? = null

    // A call that starts while the card is waiting behind the dark screen closes it.
    private val modeListener = AudioManager.OnModeChangedListener { if (isInCall(this)) finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uprightOnPhonesOnly()
        enableEdgeToEdge()
        if (Prefs.autoSpeak) Speaker.connect()
        if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(AudioManager::class.java).addOnModeChangedListener(mainExecutor, modeListener)
        }
        setContent {
            Prefs.version.intValue
            ReciTheme {
                CardScreen(
                    onNext = { Repo.step(1) },
                    onDone = {
                        Repo.step(1)
                        finish()
                    },
                    onSearch = { openApp("search") },
                    onSettings = { openApp("settings") },
                    onCategories = { openApp("categories") },
                    onFavorites = { openApp("favorites") },
                    onGrammar = { id -> openApp(if (id == null) "grammar" else "grammar:$id") },
                    onReport = { key -> openApp("report:$key") },
                    onSchools = { openApp("schools") },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (isInCall(this)) {
            finish()
        } else {
            sendStats()
            DictUpdate.check()
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(AudioManager::class.java).removeOnModeChangedListener(modeListener)
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Prefs.newWordEachTime) Repo.step(1)
    }

    override fun onResume() {
        super.onResume()
        // Also resumed briefly when started on screen-off; speak only on a screen the user sees.
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        Speaker.refresh()
        val w = Repo.current() ?: return
        if (spokenKey != w.key) {
            spokenKey = w.key
            Speaker.autoSpeak(w)
        }
    }

    private fun openApp(route: String) {
        val go = {
            startActivity(
                Intent(this, AppActivity::class.java)
                    .putExtra(AppActivity.EXTRA_ROUTE, route)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            finish()
        }
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) {
            go()
            return
        }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = go()
        })
    }

    companion object {
        fun canReadCalls(ctx: Context) =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

        @SuppressLint("MissingPermission")
        fun isInCall(ctx: Context): Boolean {
            if (!Prefs.skipDuringCalls) return false
            val mode = ctx.getSystemService(AudioManager::class.java).mode
            // Without the phone permission every mode above NORMAL counts: ringing, a phone or
            // VoIP call, call screening. An app may leave such a mode set after its call ends.
            if (!canReadCalls(ctx)) return mode > AudioManager.MODE_NORMAL
            // Telecom knows phone calls and their ringing; a talk in an app that does not report
            // to Telecom shows only as the communication mode.
            return ctx.getSystemService(TelecomManager::class.java).isInCall || mode == AudioManager.MODE_IN_COMMUNICATION
        }

        fun show(ctx: Context) {
            // Without the overlay permission Android blocks activity starts from the background.
            if (!Settings.canDrawOverlays(ctx)) return
            if (Prefs.pausedUntil > System.currentTimeMillis()) return
            if (isInCall(ctx)) return
            ctx.startActivity(
                Intent(ctx, LockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        }
    }
}
