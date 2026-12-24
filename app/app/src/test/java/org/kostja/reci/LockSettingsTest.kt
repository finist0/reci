package org.kostja.reci

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Looper
import android.provider.Settings
import android.telecom.TelecomManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMapping
import org.kostja.reci.data.AnkiReader
import org.kostja.reci.data.AnkiText
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.State
import org.kostja.reci.data.Telemetry
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.lock.LockService
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.afterCallsRequest
import org.kostja.reci.ui.countAnswer
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowTextToSpeech
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList

// The lock screen settings, which act when the screen goes off: the card, the pause, calls,
// a new word each time, review words in the notification, speech on the lock card.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LockSettingsTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun waitIo() = awaitLoad(idleMain = false)

    @Before
    fun freshStart() {
        Telemetry.post = { _, _ -> 204 }
        DictUpdate.get = { null }
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        Repo.step(1)
        ShadowSettings.setCanDrawOverlays(true)
        // Each test is a new install, whose first start screens would cover the cards.
        Prefs.intro = Intro.State(pairAsked = true, offerLeft = 0, offerAt = 0)
        Intro.showing.value = Intro.Show.NONE
    }

    @After
    fun restoreSpeech() {
        Speaker.say = Speaker::speak
    }

    // What the service does when the screen goes off.
    private fun cardStarts(): Boolean {
        LockActivity.show(app)
        return shadowOf(app).nextStartedActivity?.component?.className == LockActivity::class.java.name
    }

    // The manifest, not the code, makes a phone start upright: no relaunch when it is held sideways.
    @Test
    fun theAppAndTheLockCardStartUpright() {
        for (activity in listOf(LockActivity::class.java, AppActivity::class.java)) {
            val info = app.packageManager.getActivityInfo(ComponentName(app, activity), 0)
            assertEquals(activity.simpleName, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, info.screenOrientation)
        }
    }

    @Test
    @Config(qualifiers = "+sw411dp-w411dp-h891dp-port")
    fun aPhoneStaysUpright() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Robolectric.buildActivity(LockActivity::class.java).setup().get().requestedOrientation)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Robolectric.buildActivity(AppActivity::class.java).setup().get().requestedOrientation)
    }

    @Test
    @Config(qualifiers = "+sw800dp-w1280dp-h800dp-land")
    fun aTabletTurnsFreely() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, Robolectric.buildActivity(LockActivity::class.java).setup().get().requestedOrientation)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, Robolectric.buildActivity(AppActivity::class.java).setup().get().requestedOrientation)
    }

    @Test
    @Config(qualifiers = "+sw411dp-w411dp-h891dp-port")
    fun aFoldingPhoneTurnsOpenedAndStaysUprightFolded() {
        val main = Robolectric.buildActivity(AppActivity::class.java).setup()
        RuntimeEnvironment.setQualifiers("+sw673dp-w841dp-h673dp-land")
        main.recreate()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, main.get().requestedOrientation)
        RuntimeEnvironment.setQualifiers("+sw411dp-w411dp-h891dp-port")
        main.recreate()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, main.get().requestedOrientation)
    }

    @Test
    fun theCardStartsWhenTheScreenGoesOff() {
        assertTrue(cardStarts())
    }

    @Test
    fun noCardWithoutTheOverlayPermission() {
        ShadowSettings.setCanDrawOverlays(false)
        assertFalse(cardStarts())
    }

    @Test
    fun noCardDuringAPause() {
        Prefs.pausedUntil = System.currentTimeMillis() + 60 * 60_000L
        assertFalse(cardStarts())
        Prefs.pausedUntil = 0
        assertTrue(cardStarts())
    }

    private fun audioMode(mode: Int) {
        app.getSystemService(AudioManager::class.java).mode = mode
    }

    private fun telecomInCall(on: Boolean) = shadowOf(app.getSystemService(TelecomManager::class.java)).setIsInCall(on)

    private fun grantPhone() = shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)

    @Test
    fun noCardDuringACallUnlessAllowed() {
        audioMode(AudioManager.MODE_IN_CALL)
        assertFalse(cardStarts())
        Prefs.skipDuringCalls = false
        assertTrue(cardStarts())
    }

    @Test
    fun withoutThePhonePermissionTheAudioModeTellsACall() {
        audioMode(AudioManager.MODE_IN_CALL)
        assertFalse(cardStarts())
        audioMode(AudioManager.MODE_NORMAL)
        assertTrue(cardStarts())
    }

    @Test
    fun withoutThePhonePermissionAModeLeftByAnAppKeepsTheCardAway() {
        // A messenger set the ringing mode for its call and never reset it; no call is going on.
        audioMode(AudioManager.MODE_RINGTONE)
        telecomInCall(false)
        assertFalse(cardStarts())
    }

    @Test
    fun withThePhonePermissionAPhoneCallKeepsTheCardAway() {
        grantPhone()
        telecomInCall(true)
        audioMode(AudioManager.MODE_IN_CALL)
        assertFalse(cardStarts())
        audioMode(AudioManager.MODE_RINGTONE)
        assertFalse(cardStarts())
        telecomInCall(false)
        audioMode(AudioManager.MODE_NORMAL)
        assertTrue(cardStarts())
    }

    @Test
    fun withThePhonePermissionTelecomAloneTellsACall() {
        grantPhone()
        telecomInCall(true)
        audioMode(AudioManager.MODE_NORMAL)
        assertFalse(cardStarts())
    }

    @Test
    fun withThePhonePermissionAModeLeftByAnAppDoesNotKeepTheCardAway() {
        grantPhone()
        audioMode(AudioManager.MODE_RINGTONE)
        telecomInCall(false)
        assertTrue(cardStarts())
    }

    @Test
    fun withThePhonePermissionATalkInAMessengerStillKeepsTheCardAway() {
        grantPhone()
        audioMode(AudioManager.MODE_IN_COMMUNICATION)
        telecomInCall(false)
        assertFalse(cardStarts())
    }

    @Test
    fun aRefusedCallsPermissionLeadsToTheAppSettingsOnceAndroidStopsAsking() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val pm = shadowOf(app.packageManager)
        pm.setShouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE, true)
        afterCallsRequest(activity, granted = false)
        assertNull(shadowOf(activity).nextStartedActivity)
        pm.setShouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE, false)
        afterCallsRequest(activity, granted = true)
        assertNull(shadowOf(activity).nextStartedActivity)
        afterCallsRequest(activity, granted = false)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(activity).nextStartedActivity?.action)
    }

    @Test
    fun theLockToggleStartsAndStopsTheService() {
        Prefs.lockEnabled = true
        LockService.sync(app)
        assertEquals(LockService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
        Prefs.lockEnabled = false
        LockService.sync(app)
        assertEquals(LockService::class.java.name, shadowOf(app).nextStoppedService?.component?.className)
    }

    @Test
    fun aNewWordEachTimeTheScreenTurnsOn() {
        val card = Robolectric.buildActivity(LockActivity::class.java).setup()
        val first = Repo.current()!!.key
        card.newIntent(Intent(app, LockActivity::class.java))
        assertEquals(first, Repo.current()!!.key)
        Prefs.newWordEachTime = true
        card.newIntent(Intent(app, LockActivity::class.java))
        assertNotEquals(first, Repo.current()!!.key)
    }

    @Test
    fun reviewWordsInTheNotification() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val w = Repo.current()!!
        Repo.answer(w, State.DONT_KNOW)
        val nm = app.getSystemService(NotificationManager::class.java)
        val title = { shadowOf(nm).allNotifications.last().extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

        Robolectric.buildService(LockService::class.java).create()
        waitIo()
        assertEquals("Слова на экране блокировки", title())

        Prefs.reviewNotification = true
        Robolectric.buildService(LockService::class.java, Intent().setAction("refresh")).create().startCommand(0, 1)
        waitIo()
        assertEquals(Prefs.primary(w.cyr), title())
    }

    @Test
    fun theLockCardAndTheAppCountACardOnce() {
        Robolectric.buildActivity(LockActivity::class.java).setup()
        val w = Repo.current()!!
        assertEquals(1, Repo.progress(w).seen)
        Robolectric.buildActivity(AppActivity::class.java).setup()
        assertEquals(w.key, Repo.current()!!.key)
        assertEquals(1, Repo.progress(w).seen)
        assertEquals(1, Prefs.shownOn(Repo.today()))
    }

    // Runs the ping on the network thread and its result on the main one.
    private fun waitPing(sent: () -> Boolean) {
        for (i in 0 until 500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (sent()) return
            Thread.sleep(10)
        }
        error("no ping")
    }

    @Test
    fun theLockCardSendsTheDailyPingOnceADayWithoutTheAppOpened() {
        val pings = CopyOnWriteArrayList<JSONObject>()
        Telemetry.post = { url, body ->
            if (url.endsWith("/ping")) pings += JSONObject(body)
            204
        }
        Telemetry.markNoticeShown()
        Robolectric.buildActivity(LockActivity::class.java).setup()
        waitPing { Telemetry.sentDay.isNotEmpty() }
        assertEquals(1, pings.size)
        assertTrue(pings[0].getBoolean("overlay"))
        Robolectric.buildActivity(LockActivity::class.java).setup()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertEquals(1, pings.size)
    }

    @Test
    fun noPingFromTheLockCardWithStatisticsOff() {
        var sent = 0
        Telemetry.post = { _, _ ->
            sent++
            204
        }
        Telemetry.markNoticeShown()
        Telemetry.enabled = false
        Robolectric.buildActivity(LockActivity::class.java).setup()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertEquals(0, sent)
    }

    @Test
    fun answersOnTheLockCardAreCountedApartFromThoseInTheApp() {
        val w = Repo.current()!!
        countAnswer(w, State.KNOWN, false, onLockScreen = true)
        countAnswer(w, State.DONT_KNOW, false, onLockScreen = true)
        countAnswer(w, State.KNOWN, true, onLockScreen = true)
        countAnswer(w, State.DONT_KNOW, false)
        val c = Telemetry.counts()
        assertEquals("""{"know":1,"dontknow":1,"long":1}""", c.getJSONObject("lockans").toString())
        assertEquals("""{"dontknow":1}""", c.getJSONObject("answers").toString())
    }

    @Test
    fun theLockCardSpeaksANewWordButNotAWordToRecall() {
        val spoken = ArrayList<String>()
        Speaker.say = { spoken += it }
        Robolectric.buildActivity(LockActivity::class.java).setup().destroy()
        assertEquals(emptyList<String>(), spoken)

        Prefs.autoSpeak = true
        Robolectric.buildActivity(LockActivity::class.java).setup().destroy()
        assertEquals(listOf(Repo.current()!!.cyr), spoken)

        Prefs.cardMode = 1
        Robolectric.buildActivity(LockActivity::class.java).setup().destroy()
        assertEquals(1, spoken.size)
    }

    // The voice of the device may go while the phone lies locked. The engine asked for it would
    // take another one, maybe of a server.
    @Test
    fun theLockCardDoesNotAskForAVoiceRemovedFromTheDevice() {
        val preview = AnkiReader.map(AnkiText.read("#columns:Word\tMeaning\nvoda\tвода\n".toByteArray()), mapOf("Text" to AnkiMapping(0, 1)))
        val key = ImportLibrary(app).use { it.commit("Voda", "sr", "ru", preview, expected = it.revision); it.cards("sr").single().id }
        Repo.refreshLibrary()
        waitIo()
        Prefs.setCurrent(0, key, null)
        Prefs.autoSpeak = true
        Prefs.cardMode = 2
        val tts = engine(voice("sr-rs-x-abc-local", "sr-RS", false))
        Robolectric.buildActivity(LockActivity::class.java).setup().destroy()
        assertEquals("voda", tts.lastSpokenText)

        tts.clearLastSpokenText()
        ShadowTextToSpeech.reset()
        Robolectric.buildActivity(LockActivity::class.java).setup().destroy()
        assertNull(tts.lastSpokenText)
    }
}
