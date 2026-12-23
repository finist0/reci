package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.ui.Screen
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// A recreated activity rebuilds its screens from their routes: ./gradlew testDebugUnitTest. The
// routes of the screens the search opens are JSON, which needs Robolectric.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScreenRouteTest {
    @Test
    fun everyScreenComesBackFromItsRoute() {
        val all = listOf(
            Screen.Card, Screen.Categories, Screen.Search, Screen.Settings(), Screen.Settings(lockGuide = true),
            Screen.Schools, Screen.Detail("кућа"), Screen.Detail("cmp:pa-a"), Screen.Detail("кућа", report = true),
            Screen.Words("L3"), Screen.Words("M:моја: листа"), Screen.GrammarIndex, Screen.GrammarTopic("padezi"),
            Screen.Forms("кућа"), Screen.Help, Screen.ShareApp, Screen.ShareQr("apk"),
            Screen.Columns("5e8f"), Screen.Drills("5e8f"), Screen.Drill("snake", "5e8f"),
            // Opened from the search: a card of the deck searched along, what was searched.
            Screen.Detail("cmp:куча-дом", deck = "ru-sr", found = "дом: \"{a}\""), Screen.Detail("кућа", found = "kuc"),
            Screen.GrammarTopic("padezi", found = "падеж"),
        )
        for (page in org.kostja.reci.ui.SettingsPage.entries) {
            val screen = Screen.Settings(page = page)
            assertEquals(screen, Screen.fromSaved(screen.route))
        }
        for (s in all) assertEquals(s, Screen.fromSaved(s.route))
    }

    // The editor of Своя тема, gone after 2.14: its route names no screen, and the activity
    // recreated leaves it out of the stack.
    @Test
    fun theRouteOfTheThemeEditorIsGone() {
        assertEquals(null, Screen.fromSaved("theme"))
    }

    @Test
    fun theRoutesOfTheLockCardKeepTheirMeaning() {
        assertEquals(Screen.Settings(), Screen.fromRoute("settings"))
        assertEquals(Screen.Words("M:fav"), Screen.fromRoute("favorites"))
        assertEquals(Screen.Detail("кућа", report = true), Screen.fromRoute("report:кућа"))
        assertEquals(Screen.Detail("кућа"), Screen.fromRoute("grammar:w:кућа"))
        assertEquals(Screen.Detail("cmp:pa-a"), Screen.fromRoute("grammar:cmp:pa-a"))
        assertEquals(Screen.GrammarTopic("padezi"), Screen.fromRoute("grammar:padezi"))
        assertEquals(Screen.Forms("кућа"), Screen.fromRoute("grammar:forms:кућа"))
        assertEquals(null, Screen.fromRoute(null))
        // Only the app itself opens a card of another deck.
        assertEquals(null, Screen.fromRoute(Screen.Detail("помощь", deck = "ru-sr").route))
        assertEquals(null, Screen.fromRoute("card"))
        assertEquals(null, Screen.fromRoute("settings:guide"))
        assertEquals(null, Screen.fromRoute("list:L3"))
        assertEquals(null, Screen.fromRoute("theme"))
        assertEquals(null, Screen.fromRoute("help"))
        assertEquals(null, Screen.fromRoute("share"))
        assertEquals(null, Screen.fromRoute("share:apk"))
        assertEquals(null, Screen.fromRoute("tour:1"))
        assertEquals(null, Screen.fromRoute("columns:5e8f"))
        assertEquals(null, Screen.fromRoute("drill:snake:5e8f"))
    }

    // A link that names a deck opens a card of it for a look; one that names the current deck
    // opens a card of it as any other, with its answers.
    @Test
    fun aLinkToACardOfTheCurrentDeckOpensItAsACardOfIt() {
        val other = Decks.all.first { it.id != Decks.current.id }.id
        assertEquals(Screen.Detail("грязь", deck = other), Screen.fromGrammar("o:$other:грязь"))
        assertEquals(Screen.Detail("прљав"), Screen.fromGrammar("o:${Decks.current.id}:прљав"))
    }
}
