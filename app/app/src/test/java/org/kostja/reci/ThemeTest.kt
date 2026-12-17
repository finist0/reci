package org.kostja.reci

import android.content.Context
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Season
import org.kostja.reci.ui.CustomTheme
import org.kostja.reci.ui.DarkSwatches
import org.kostja.reci.ui.LightSwatches
import org.kostja.reci.ui.Palettes
import org.kostja.reci.ui.WinterPalette
import org.kostja.reci.ui.WinterTheme
import org.kostja.reci.ui.contrast
import org.kostja.reci.ui.luminance
import org.kostja.reci.ui.rgb
import org.kostja.reci.ui.themePalette
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

// Авто and Своя тема by tests/themes.json, which web/tests/themes.test.mjs and
// ReciCore/Tests/ThemeTests.swift run too, and how the choice travels to the versions before it.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemeTest {
    private val fixture = JSONObject(File("../../tests/themes.json").readText())
    private val sp get() = RuntimeEnvironment.getApplication().getSharedPreferences("prefs", Context.MODE_PRIVATE)

    private fun hex(c: Int) = "#%06X".format(c)
    private fun hex(s: String) = s.drop(1).toInt(16)
    private fun list(a: JSONArray) = (0 until a.length()).map { a.get(it) }

    private fun custom(o: JSONObject) =
        CustomTheme(o.getBoolean("dark"), hex(o.getString("bg")), hex(o.getString("card")), hex(o.getString("accent")), hex(o.getString("word")))

    @Before
    fun fresh() {
        sp.edit().clear().commit()
    }

    @Test
    fun swatchesAreTheSharedOnes() {
        for ((base, sw) in listOf("light" to LightSwatches, "dark" to DarkSwatches)) {
            val o = fixture.getJSONObject("swatches").getJSONObject(base)
            assertEquals(base, list(o.getJSONArray("bg")), sw.bg.map(::hex))
            assertEquals(base, list(o.getJSONArray("card")), sw.card.map(::hex))
            assertEquals(base, list(o.getJSONArray("accent")), sw.accent.map(::hex))
            assertEquals(base, list(o.getJSONArray("word")), sw.word.map(::hex))
        }
    }

    // Every palette can be rebuilt in the editor, which starts from the one on screen.
    @Test
    fun everyPaletteIsAmongTheSwatchesOfItsBase() {
        for (p in Palettes) {
            val sw = if (p.dark) DarkSwatches else LightSwatches
            assertTrue(p.name, p.bg.rgb in sw.bg && p.card.rgb in sw.card && p.accent.rgb in sw.accent && p.word.rgb in sw.word)
        }
    }

    // A swatch twice would be two circles picked at once.
    @Test
    fun noSwatchRepeats() {
        for (sw in listOf(LightSwatches, DarkSwatches)) for (colors in listOf(sw.bg, sw.card, sw.accent, sw.word)) {
            assertEquals(colors.map(::hex).toString(), colors.size, colors.toSet().size)
        }
    }

    // A dark card stands out of the background in the same place of its row.
    @Test
    fun aDarkCardIsLighterThanItsBackground() {
        assertEquals(DarkSwatches.bg.size, DarkSwatches.card.size)
        for ((bg, card) in DarkSwatches.bg.zip(DarkSwatches.card)) assertTrue(hex(card), luminance(card) > luminance(bg))
    }

    @Test
    fun theEditorOffersTheColoursAppliedBefore() {
        val cases = fixture.getJSONArray("offers")
        for (i in 0 until cases.length()) {
            val o = cases.getJSONObject(i)
            val dark = o.getBoolean("dark")
            val kept = if (o.isNull("kept")) null else custom(o.getJSONObject("kept"))
            val sw = if (dark) DarkSwatches else LightSwatches
            val extra = o.getJSONObject("extra")
            val want = listOf("bg" to sw.bg, "card" to sw.card, "accent" to sw.accent, "word" to sw.word).map { (role, colors) ->
                listOfNotNull(extra.optString(role).takeIf { it.isNotEmpty() }) + colors.map(::hex)
            }
            val start = CustomTheme.from(Palettes[if (dark) 7 else 2])
            assertEquals(o.getString("why"), want, start.offers(kept).map { it.map(::hex) })
        }
    }

    @Test
    fun derivedColoursAreTheSharedOnes() {
        val cases = fixture.getJSONArray("custom")
        for (i in 0 until cases.length()) {
            val o = cases.getJSONObject(i)
            val c = custom(o)
            val p = c.palette
            assertEquals("$o", o.getString("highlight"), hex(p.highlight.rgb))
            assertEquals("$o", o.getString("link"), hex(p.link.rgb))
            assertEquals("$o", o.getInt("nearest"), c.nearest)
            assertEquals("$o", list(o.getJSONArray("warnings")), c.warnings)
        }
    }

    // Any choice of swatches keeps every text but the word readable, a link at 4.5:1 on all its
    // backgrounds as web/tests/palettes.test.mjs asks of the palettes, a speaker icon at 3:1.
    @Test
    fun everyChoiceOfSwatchesReads() {
        for (sw in listOf(LightSwatches, DarkSwatches)) {
            val dark = sw === DarkSwatches
            for (bg in sw.bg) for (card in sw.card) for (accent in sw.accent) {
                val p = CustomTheme(dark, bg, card, accent, sw.word[0]).palette
                for (back in listOf(p.bg, p.card, p.panel, p.highlight)) {
                    val name = "${hex(bg)} ${hex(card)} ${hex(accent)} on ${hex(back.rgb)}"
                    assertTrue(name, contrast(p.link.rgb, back.rgb) >= 4.5)
                    assertTrue(name, contrast(p.text.rgb, back.rgb) >= 4.5)
                    assertTrue(name, contrast(p.secondary.rgb, back.rgb) >= 3.0)
                }
            }
        }
    }

    // The settings as a progress file carries them, read the way Backup.import reads them.
    @Test
    fun choiceOfAFile() {
        val cases = fixture.getJSONArray("choice")
        for (i in 0 until cases.length()) {
            val o = cases.getJSONObject(i)
            sp.edit().clear().commit()
            Prefs.importJson(o.getJSONObject("prefs"))
            val shown = themePalette(o.getBoolean("systemDark"))
            val want = when (val p = o.get("palette")) {
                "custom" -> CustomTheme.stored!!.palette
                else -> Palettes[p as Int]
            }
            assertEquals(o.getString("why"), want, shown)
        }
    }

    // In the season of snow a phone that never picked a theme gets the fir branch; a theme picked
    // is kept, and with «Сезонное оформление» off or the snow gone it follows the system again.
    @Test
    fun aPhoneThatNeverPickedGetsTheFirBranchInWinter() {
        val today = Season.today
        try {
            Season.today = { LocalDate.of(2026, 12, 20) }
            assertEquals("winter-fir", Prefs.themeMode)
            assertEquals(WinterTheme.FIR, WinterTheme.from(Prefs.themeMode))
            assertEquals(WinterPalette, themePalette(false))
            Prefs.seasonal = false
            assertEquals("auto", Prefs.themeMode)
            Prefs.seasonal = true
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
    fun winterAccentsReadOnCardsAndWhiteLabelsOnButtons() {
        assertTrue(contrast(0xFFFFFF, WinterPalette.buttonFill.rgb) >= 4.5)
        assertTrue(contrast(WinterPalette.accent.rgb, WinterPalette.card.rgb) >= 4.5)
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

    @Test
    fun customThemeIsSavedWithTheNearestPalette() {
        val c = CustomTheme(true, 0x000000, 0x1E1E1E, 0xF2B84B, 0xFFFFFF)
        Prefs.saveCustomTheme(c.dark, c.hex, c.nearest)
        assertEquals("custom", Prefs.themeMode)
        assertEquals(c, CustomTheme.stored)
        assertEquals(c.nearest, Prefs.theme)
        assertTrue(Palettes[Prefs.theme].dark)
        assertEquals(c.palette, themePalette(false))
    }

    // What any version reads from a file this one saves: theme, a number of one of the eight
    // palettes. A string there would break the import of the iPhone app and every later start
    // of the Android one, which reads it with getInt.
    @Test
    fun aSavedFileGivesOlderVersionsAPalette() {
        val picks = listOf(
            { Prefs.pickTheme("auto", 2) } to 2,
            { Prefs.pickTheme("palette", 4) } to 4,
            { Prefs.saveCustomTheme(false, listOf("#E9EEF6", "#FFFFFF", "#2F5DA8", "#1F3A5F"), 1) } to 1,
        )
        for ((pick, theme) in picks) {
            pick()
            val prefs = JSONObject(Backup.export()).getJSONObject("prefs")
            assertTrue(prefs.get("theme") is Int)
            assertEquals(theme, prefs.getInt("theme"))
            assertTrue(prefs.getInt("theme") in Palettes.indices)
        }
    }

    @Test
    fun aSavedFileBringsTheChoiceBack() {
        val c = CustomTheme(false, 0xE9EEF6, 0xFFFFFF, 0x2F5DA8, 0x1F3A5F)
        Prefs.saveCustomTheme(c.dark, c.hex, c.nearest)
        val file = Backup.export()
        sp.edit().clear().commit()
        Backup.import(file)
        assertEquals("custom", Prefs.themeMode)
        assertEquals(c, CustomTheme.stored)
        assertEquals(c.palette, themePalette(true))
    }

    // tests/progress-sample.json, saved before there were modes, picks Ноћ: it replaces Своя.
    @Test
    fun anOldFileReplacesTheChoice() {
        Prefs.saveCustomTheme(false, listOf("#E9EEF6", "#FFFFFF", "#2F5DA8", "#1F3A5F"), 1)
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

    @Test
    fun brokenColoursAreNoTheme() {
        assertNull(CustomTheme.of(false, listOf("#FFFFFF", "#FFFFFF", "#2F5DA8", null)))
        assertNull(CustomTheme.of(false, listOf("#FFFFFF", "white", "#2F5DA8", "#000000")))
        assertNull(CustomTheme.of(false, listOf("#FFFFFF", "#FFFFFFF", "#2F5DA8", "#000000")))
    }
}
