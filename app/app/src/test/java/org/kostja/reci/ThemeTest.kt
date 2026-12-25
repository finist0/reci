package org.kostja.reci

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Season
import org.kostja.reci.ui.Palettes
import org.kostja.reci.ui.WinterPalette
import org.kostja.reci.ui.WinterTheme
import org.kostja.reci.ui.chosenEdge
import org.kostja.reci.ui.finishedEdge
import org.kostja.reci.ui.known
import org.kostja.reci.ui.scheme
import org.kostja.reci.ui.themePalette
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

// Авто and the palettes by tests/themes.json, which web/tests/themes.test.mjs and
// ReciCore/Tests/ThemeTests.swift run too, and how the choice travels to the versions before it.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeTest {
    private val fixture = JSONObject(File("../../tests/themes.json").readText())
    private val sp get() = RuntimeEnvironment.getApplication().getSharedPreferences("prefs", Context.MODE_PRIVATE)

    private fun hex(c: Int) = "#%06X".format(c)
    private fun list(a: JSONArray) = (0 until a.length()).map { a.get(it) }
    private val Color.rgb get() = toArgb() and 0xFFFFFF

    // WCAG 2 contrast ratio of two colours 0xRRGGBB.
    private fun luminance(c: Int): Double {
        val (r, g, b) = listOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF).map { it / 255.0 }
            .map { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrast(a: Int, b: Int): Double {
        val (x, y) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (x + 0.05) / (y + 0.05)
    }

    @Before
    fun fresh() {
        sp.edit().clear().commit()
    }

    @Test
    fun choiceOfAFile() {
        val cases = fixture.getJSONArray("choice")
        for (i in 0 until cases.length()) {
            val o = cases.getJSONObject(i)
            sp.edit().clear().commit()
            Prefs.importJson(o.getJSONObject("prefs"))
            assertEquals(o.getString("why"), Palettes[o.getInt("palette")], themePalette(o.getBoolean("systemDark")))
        }
    }

    // In the season of snow a phone that never picked a theme gets the fir branch; a theme picked
    // is kept, and with the snow gone it follows the system again.
    @Test
    fun aPhoneThatNeverPickedGetsTheFirBranchInWinter() {
        val today = Season.today
        try {
            Season.today = { LocalDate.of(2026, 12, 20) }
            assertEquals("winter-fir", Prefs.themeMode)
            assertEquals(WinterTheme.FIR, WinterTheme.from(Prefs.themeMode))
            assertEquals(WinterPalette, themePalette(false))
            Season.today = { LocalDate.of(2027, 3, 1) }
            assertEquals("auto", Prefs.themeMode)
            Season.today = { LocalDate.of(2027, 2, 1) }
            Prefs.pickTheme("auto", 2)
            assertEquals("auto", Prefs.themeMode)
        } finally {
            Season.today = today
        }
    }

    @Test
    fun aNewInstallFollowsTheSystem() {
        assertEquals("auto", Prefs.themeMode)
        assertEquals(Palettes[2], themePalette(false))
        assertEquals(Palettes[7], themePalette(true))
    }

    @Test
    fun winterAccentsReadOnCards() {
        assertTrue(contrast(WinterPalette.accent.rgb, WinterPalette.card.rgb) >= 4.5)
    }

    // The dimmed screen under a tip, as SCRIM in ui/Tour.kt leaves it.
    private fun dimmed(c: Int): Int = listOf(16 to 0x0C, 8 to 0x11, 0 to 0x0E)
        .sumOf { (shift, scrim) -> Math.round(0.42 * (c shr shift and 0xFF) + 0.58 * scrim).toInt() shl shift }

    @Test
    fun aLabelReadsOnTheButtonsAndTheMarksInEveryThemeAndTheEdgeOfATipStandsOutInTheDarkOnes() {
        val all = Palettes + WinterPalette
        val tour = fixture.getJSONArray("tour")
        assertEquals(all.size, tour.length())
        all.forEachIndexed { i, p ->
            val o = tour.getJSONObject(i)
            assertEquals(o.getString("name"), p.name)
            assertEquals(p.name, listOf("fill", "label", "edge").map(o::getString), listOf(p.buttonFill, p.buttonLabel, p.tourEdge).map { hex(it.rgb) })
            val scheme = p.scheme()
            for ((label, fill) in listOf(p.buttonLabel to p.buttonFill, p.markLabel to p.known, p.markLabel to p.secondary, scheme.onPrimary to scheme.primary))
                assertTrue("${p.name}: ${hex(label.rgb)} on ${hex(fill.rgb)}", contrast(label.rgb, fill.rgb) >= 4.5)
            if (p.dark) for (under in listOf(p.bg, p.card)) assertTrue(p.name, contrast(p.tourEdge.rgb, dimmed(under.rgb)) >= 3.0)
        }
    }

    @Test
    fun theEdgesOfTheCellsOfTheSnakeAreTheSharedOnesAndStandOut() {
        val all = Palettes + WinterPalette
        val snake = fixture.getJSONArray("snake")
        assertEquals(all.size, snake.length())
        all.forEachIndexed { i, p ->
            val o = snake.getJSONObject(i)
            assertEquals(o.getString("name"), p.name)
            assertEquals(p.name, listOf(o.getString("chosen"), o.getString("finished")), listOf(p.chosenEdge, p.finishedEdge).map { hex(it.rgb) })
            for ((edge, fill) in listOf(p.chosenEdge to p.buttonFill, p.finishedEdge to p.known)) assertTrue(p.name, contrast(edge.rgb, fill.rgb) >= 1.5)
        }
    }

    // The faint text (a mark that is off, a hint) on the dark card of the winter themes.
    @Test
    fun winterFaintTextReadsOnTheCard() {
        assertTrue(contrast(WinterPalette.faint.rgb, WinterPalette.card.rgb) >= 3.0)
    }

    @Test
    fun winterPaletteAndTitlesAreTheSharedOnes() {
        val winter = JSONObject(File("../../tests/winter-themes.json").readText())
        assertEquals(list(winter.getJSONArray("titles")), WinterTheme.entries.map { it.title })
        val focus = winter.getJSONArray("glassFocus")
        assertEquals((0 until focus.length()).map { focus.getInt(it) }, WinterTheme.entries.map { it.glassFocus })
        val tile = winter.getJSONObject("tile")
        assertEquals(tile.getDouble("share").toFloat(), WinterTheme.TILE_SHARE, 0f)
        assertEquals(list(tile.getJSONArray("bottom")), WinterTheme.entries.filter { it.tileBottom }.map { it.mode })
        val o = winter.getJSONObject("palette")
        assertEquals(o.getString("name"), WinterPalette.name)
        assertEquals(o.getString("bg"), hex(WinterPalette.bg.rgb))
        assertEquals(o.getString("card"), hex(WinterPalette.card.rgb))
        assertEquals(o.getString("accent"), hex(WinterPalette.accent.rgb))
        assertEquals(o.getString("word"), hex(WinterPalette.word.rgb))
        assertEquals(o.getString("highlight"), hex(WinterPalette.highlight.rgb))
        assertEquals(o.getBoolean("dark"), WinterPalette.dark)
        assertEquals(o.getString("button"), hex(WinterPalette.buttonFill.rgb))
    }

    @Test
    fun winterChoicesTravelWithTheProgressFile() {
        val winter = JSONObject(File("../../tests/winter-themes.json").readText())
        assertEquals(list(winter.getJSONArray("modes")), WinterTheme.entries.map { it.mode })
        assertEquals(winter.getInt("fallback"), WinterTheme.FALLBACK)
        for (theme in WinterTheme.entries) {
            Prefs.pickTheme(theme.mode, WinterTheme.FALLBACK)
            val saved = Prefs.exportJson()
            Prefs.pickTheme("auto", 2)
            Prefs.importJson(saved)
            assertEquals(theme, WinterTheme.from(Prefs.themeMode))
            assertEquals(WinterPalette, themePalette(false))
            assertEquals(WinterPalette, themePalette(true))
            assertTrue(File("src/main/assets/winter/${theme.mode}.webp").isFile)
        }
        Prefs.pickTheme("winter-future", WinterTheme.FALLBACK)
        assertEquals(Palettes[WinterTheme.FALLBACK], themePalette(false))
    }

    // On the phone itself a stored theme tells a pick from the default: Липа picked stays.
    @Test
    fun aPalettePickedBeforeModesStays() {
        for (i in Palettes.indices) {
            sp.edit().clear().putInt("theme", i).commit()
            assertEquals("palette", Prefs.themeMode)
            assertEquals(Palettes[i], themePalette(true))
            assertEquals(Palettes[i], themePalette(false))
        }
    }

    @Test
    fun aPickedPaletteStaysWhateverTheSystem() {
        Prefs.pickTheme("palette", 2)
        assertEquals(Palettes[2], themePalette(true))
        Prefs.pickTheme("palette", 6)
        assertEquals(Palettes[6], themePalette(false))
        Prefs.pickTheme("auto", 2)
        assertEquals(Palettes[7], themePalette(true))
    }

    // What any version reads from a file this one saves: theme, a number of one of the eight
    // palettes. A string there would break the import of the iPhone app and every later start
    // of the Android one, which reads it with getInt.
    @Test
    fun aSavedFileGivesOlderVersionsAPalette() {
        for ((mode, theme) in listOf("auto" to 2, "palette" to 4)) {
            Prefs.pickTheme(mode, theme)
            val prefs = JSONObject(Backup.export()).getJSONObject("prefs")
            assertTrue(prefs.get("theme") is Int)
            assertEquals(theme, prefs.getInt("theme"))
            assertTrue(prefs.getInt("theme") in Palettes.indices)
        }
    }

    // Своя тема, gone after 2.14: a phone or a file that kept it shows the palette stored with it
    // for older versions, the one nearest to its colours, and counts it so in the statistics; its
    // colours go into no file.
    @Test
    fun ownThemeOfAnOlderVersionGivesThePaletteNearestToIt() {
        val own = """{"theme": 5, "themeMode": "custom", "customDark": true, "customBg": "#000000", "customCard": "#1E1E1E",
            "customAccent": "#F2B84B", "customWord": "#FFFFFF"}"""
        Backup.import("""{"app": "reci", "format": 1, "prefs": $own, "progress": {}}""")
        assertEquals(Palettes[5], themePalette(false))
        assertEquals(Palettes[5], themePalette(true))
        assertEquals(5, WinterTheme.stat(Prefs.themeMode, Prefs.theme))
        val saved = JSONObject(Backup.export()).getJSONObject("prefs")
        assertEquals(5, saved.getInt("theme"))
        assertEquals("custom", saved.getString("themeMode"))
        assertEquals(listOf<String>(), saved.keys().asSequence().filter { it.startsWith("custom") }.toList())
        // Kept on this phone by 2.14.
        sp.edit().clear().putString("theme_mode", "custom").putInt("theme", 6).putBoolean("custom_dark", false)
            .putString("custom_bg", "#E9EEF6").putString("custom_card", "#FFFFFF").putString("custom_accent", "#2F5DA8")
            .putString("custom_word", "#1F3A5F").commit()
        assertEquals(Palettes[6], themePalette(false))
        assertEquals(6, WinterTheme.stat(Prefs.themeMode, Prefs.theme))
    }

    // tests/progress-sample.json, saved before there were modes, picks Ноћ.
    @Test
    fun anOldFileReplacesTheChoice() {
        Prefs.pickTheme("palette", 1)
        Backup.import(File("../../tests/progress-sample.json").readText())
        assertEquals("palette", Prefs.themeMode)
        assertEquals(Palettes[5], themePalette(false))
    }

    // An old Android export of a phone that never picked a theme has none: it is Авто.
    @Test
    fun anOldFileWithoutATheme() {
        Prefs.pickTheme("palette", 3)
        Prefs.importJson(JSONObject().put("wordSize", 40))
        assertEquals("auto", Prefs.themeMode)
        assertEquals(2, Prefs.theme)
        assertEquals(Palettes[7], themePalette(true))
    }
}
