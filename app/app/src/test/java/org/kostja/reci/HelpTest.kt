package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Tutorial
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The help, Settings → How to use, by tests/tutorial.json, which the iPhone app and the web run
// too: where a line applies, and which sections, questions, lines and links to the tours a page
// shows; and assets/tutorial.json itself as this app reads it:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.HelpTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HelpTest {
    private val fixture = JSONObject(File("../../tests/tutorial.json").readText())
    private val content = Tutorial.parse(File("src/main/assets/tutorial.json").readText())

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    private fun ctx(o: JSONObject) = Tutorial.Context(
        platform = o.getString("platform"),
        target = o.getString("target"),
        has = strings(o.optJSONArray("has")).toSet(),
        reader = o.optBoolean("reader"),
    )

    @Test
    fun aLineAppliesByItsFilters() {
        val filters = fixture.getJSONArray("filters")
        for (i in 0 until filters.length()) {
            val f = filters.getJSONObject(i)
            val help = JSONObject().put("help", JSONArray().put(JSONObject().put("cards", JSONArray().put(
                JSONObject().put("title", "q?").put("lines", JSONArray().put(f.getJSONObject("item"))),
            ))))
            val line = Tutorial.parse(help.toString()).help[0].cards[0].lines[0]
            assertEquals(f.getString("name"), if (f.isNull("expect")) null else f.getString("expect"), Tutorial.visible(line, ctx(f.getJSONObject("ctx"))))
        }
    }

    @Test
    fun aPageShowsTheCardsAndLinksThatApplyHere() {
        val help = fixture.getJSONObject("help")
        val sections = Tutorial.parse(JSONObject().put("help", help.getJSONArray("content")).toString()).help
        val pages = help.getJSONArray("pages")
        assertTrue(pages.length() >= 4)
        for (i in 0 until pages.length()) {
            val c = pages.getJSONObject(i)
            val expect = c.getJSONArray("expect").let { a ->
                List(a.length()) { j ->
                    val s = a.getJSONObject(j)
                    val cards = s.getJSONArray("cards")
                    Tutorial.Shown(
                        s.getString("title"),
                        if (s.isNull("show")) null else s.getString("show"),
                        List(cards.length()) { k ->
                            val card = cards.getJSONObject(k)
                            Tutorial.ShownCard(card.getString("title"), strings(card.getJSONArray("lines")))
                        },
                    )
                }
            }
            assertEquals(c.getString("name"), expect, Tutorial.page(sections, ctx(c.getJSONObject("ctx"))))
        }
    }

    // The help of this app as a user of a Serbian deck sees it: the card tour first, a link to a
    // tour in the sections that have one, no line of the iPhone app or the web.
    @Test
    fun theHelpOfThisAppHasItsLinksAndKeepsToAndroid() {
        val page = Tutorial.page(content.help, Tutorial.Context("android", "sr", setOf("marks", "review", "reference", "forms", "lock", "favs")))
        assertEquals("card", page.first().show)
        assertEquals(
            setOf("card", "categories", "list", "favourites", "search", "reference", "settings"),
            page.mapNotNull { it.show }.toSet(),
        )
        val text = page.flatMap { s -> s.cards.flatMap { listOf(it.title) + it.lines } }.joinToString("\n")
        assertTrue(text.contains("Показать туры заново"))
        assertFalse(text.contains("Shift+F10"))
        assertFalse(text.contains("«Скопировать»"))
        assertFalse(text.contains("Виджеты"))
        // Each question once.
        val titles = page.flatMap { s -> s.cards.map { it.title } }
        assertEquals(titles.size, titles.toSet().size)
    }

    // The reference tells what the deck has in it: the rules and the phrases only where they are.
    @Test
    fun theHelpNamesWhatTheReferenceOfTheDeckHas() {
        val lines = { target: String, has: Set<String> ->
            Tutorial.page(content.help, Tutorial.Context("android", target, has))
                .flatMap { it.cards }.first { it.title == "Что есть в справочнике?" }.lines
        }
        val rules = "Правила грамматики."
        val articles = "Разборы похожих слов и заметки."
        assertEquals(listOf(rules, articles, "Выражения."), lines("sr", setOf("reference", "phrases")))
        assertEquals(listOf(rules, articles, "Выражения."), lines("ru", setOf("reference", "phrases")))
        assertEquals(listOf(rules, articles), lines("ru", setOf("reference")))
        assertEquals(listOf(articles), lines("ru", emptySet()))
    }

    // A deck without a grammar reference has no link to the reference tour, which has nothing to
    // show there; and with no starred card there is no link to the favourites.
    @Test
    fun aLinkGoesWhereItsTourHasNothingToShow() {
        val page = Tutorial.page(content.help, Tutorial.Context("android", "ru", setOf("marks", "lock")))
        val shows = page.mapNotNull { it.show }.toSet()
        assertFalse("reference" in shows)
        assertFalse("favourites" in shows)
        assertTrue("card" in shows)
    }
}
