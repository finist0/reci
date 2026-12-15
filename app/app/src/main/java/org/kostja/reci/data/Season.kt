package org.kostja.reci.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import java.time.LocalDate

// The seasonal look: snow on the card in winter, a garland over it at New Year, and the icon of
// the season. The counterpart of web/js/season.js and ReciCore's Season.swift; the dates are
// checked against tests/seasons.json on all three.
object Season {
    const val NONE = ""
    const val SNOW = "snow"
    const val GARLAND = "garland"
    val ALL = listOf(NONE, SNOW, GARLAND)

    // The season of a date: none, snow from 1 December to the end of February, the garland on
    // top of the snow from 15 December to 15 January, both days counted. Spring, summer and
    // autumn come here later, under the same setting.
    fun of(date: LocalDate): String {
        val m = date.monthValue
        val d = date.dayOfMonth
        return when {
            (m == 12 && d >= 15) || (m == 1 && d <= 15) -> GARLAND
            m == 12 || m <= 2 -> SNOW
            else -> NONE
        }
    }

    // The date of the device. The tests put a summer day here (ReciTestRunner, TestApp), and a
    // test of the seasonal look the day it needs, so that none depends on the day it runs.
    @Volatile
    var today: () -> LocalDate = { LocalDate.now() }

    // The season shown now: none with «Сезонное оформление» off.
    fun current(): String = if (Prefs.seasonal) of(today()) else NONE

    // The launcher entries, one activity-alias of AppActivity per icon (AndroidManifest.xml).
    // The usual one keeps the name the activity had, which an icon on the home screen points
    // at, and is the one enabled by the manifest.
    fun launcher(ctx: Context, season: String): ComponentName =
        ComponentName(ctx, "org.kostja.reci.ui.MainActivity" + season.replaceFirstChar { it.uppercase() })

    // The tests leave the icon as it is: changing it may stop the app.
    @Volatile
    var switchIcon = true

    private fun enabled(pm: PackageManager, ctx: Context, season: String) =
        when (pm.getComponentEnabledSetting(launcher(ctx, season))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> season == NONE
            else -> false
        }

    // The icon the launcher shows.
    fun icon(ctx: Context): String = ALL.firstOrNull { enabled(ctx.packageManager, ctx, it) } ?: NONE

    // How each entry is to stand for the icon of a season: the entry of the season on (the usual
    // one as the manifest has it), the others back to the manifest, the usual one off.
    private fun states(season: String) = ALL.associateWith {
        when {
            it == season -> if (it == NONE) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            it == NONE -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            else -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
    }

    private fun due(ctx: Context, season: String) =
        switchIcon && !ALL.all { enabled(ctx.packageManager, ctx, it) == (it == season) }

    // Whether putting up the icon of the season would close the screen opened through `opened`.
    // Android closes a screen as the entry it was opened through is turned off, not as an entry
    // goes back to the default of the manifest: on the emulator (Android 17, Pixel Launcher) the
    // usual entry going off at the start of winter closed it, also at the first start of a fresh
    // install, and no other switch did. Such a switch waits till the user leaves the app
    // (AppActivity.onStop); a screen opened through AppActivity itself no entry going off closes.
    fun closes(ctx: Context, opened: ComponentName?, season: String = current()): Boolean {
        if (opened == null || !due(ctx, season)) return false
        val entry = ALL.firstOrNull { launcher(ctx, it).className == opened.className } ?: return false
        return enabled(ctx.packageManager, ctx, entry) && states(season)[entry] == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    // Puts up the icon of the season, if the launcher shows another: the new entry first, so
    // that the launcher always has one, then the others. A screen that this would close goes with
    // it (closes).
    fun showIcon(ctx: Context, season: String = current()) {
        if (!due(ctx, season)) return
        val pm = ctx.packageManager
        val to = states(season)
        for (entry in listOf(season) + (ALL - season)) {
            pm.setComponentEnabledSetting(launcher(ctx, entry), to.getValue(entry), PackageManager.DONT_KILL_APP)
        }
    }
}
