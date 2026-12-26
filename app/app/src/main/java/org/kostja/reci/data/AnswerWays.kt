package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject

// The ways of answering a card that asks for its word, «Как отвечать»: which are on, and which of
// them the next card takes. Without the screen and the storage; the port of web/v226/answer-ways.js,
// tests/answer-ways.json holds the cases of all ports.
object AnswerWays {
    // In the order of the plates in the settings, which is the order of the turns. In the setting
    // and in a backup each goes by its name in small letters.
    enum class Way {
        BUTTONS, TILES, SNAKE, TYPING;

        val id get() = name.lowercase()
    }

    // The setting holds the names of the ways that are on, parted by commas. What is no way, or none
    // at all, as in a broken file, leaves the buttons.
    fun chosen(setting: String?): List<Way> {
        val names = setting.orEmpty().split(',')
        return Way.entries.filter { it.id in names }.ifEmpty { listOf(Way.BUTTONS) }
    }

    private fun stored(ways: List<Way>) = ways.joinToString(",") { it.id }

    // The setting after a tap on a plate; the last one stays on.
    fun tapped(setting: String?, way: Way): String {
        val was = chosen(setting)
        return stored(Way.entries.filter { (it in was) != (it == way) }.ifEmpty { was })
    }

    // The setting for one who chose a way in 2.25 or before. The keyboard won over the snake there,
    // and the snake over the tiles.
    fun upgraded(typeAnswer: Boolean, letterTiles: Boolean, letterSnake: Boolean): String =
        (if (typeAnswer) Way.TYPING else if (letterSnake) Way.SNAKE else if (letterTiles) Way.TILES else Way.BUTTONS).id

    // How many showings keep their way: the one on the screen, and those of other languages,
    // whose card is there again when one switches back.
    private const val KEPT = 10

    // The state of the turns, to be stored before the next one.
    //   used: the ways that had their turn in this round; a round is over when all that are on had it
    //   cards: the last showings and their ways, so that one shown already keeps its way
    data class Turns(val used: List<Way> = emptyList(), val cards: List<Pair<String, Way>> = emptyList()) {
        fun wayOf(id: String): Way? = cards.find { it.first == id }?.second

        fun toJson(): String = JSONObject()
            .put("used", JSONArray(used.map { it.id }))
            .put("cards", JSONArray(cards.map { (id, way) -> JSONArray(listOf(id, way.id)) })).toString()

        companion object {
            private fun way(id: String) = Way.entries.first { it.id == id }

            fun fromJson(text: String): Turns {
                val o = JSONObject(text)
                val used = o.getJSONArray("used")
                val cards = o.getJSONArray("cards")
                return Turns(
                    List(used.length()) { way(used.getString(it)) },
                    List(cards.length()) { i -> cards.getJSONArray(i).let { it.getString(0) to way(it.getString(1)) } },
                )
            }
        }
    }

    // The way a showing of a card is answered. fits tells whether the word suits a way; the buttons
    // suit any.
    // A way the word does not suit is passed over and keeps its turn. When all that are left are
    // passed over, a new round begins without them. A round does not begin with the way of the card
    // before where another suits. When the word suits none that is on, the snake gives way to the
    // tiles, else there are the buttons, and nobody's turn is used.
    fun turn(state: Turns, id: String, setting: String?, fits: (Way) -> Boolean): Pair<Turns, Way> {
        val on = chosen(setting)
        val suits = { way: Way -> way == Way.BUTTONS || fits(way) }
        val kept = state.wayOf(id)
        if (kept != null && kept in on && suits(kept)) return state to kept
        val used = state.used.filter { it in on }
        val last = state.cards.lastOrNull()?.second
        fun first(ways: List<Way>) = ways.find { it != last && suits(it) } ?: ways.find(suits)
        val left = first(on.filter { it !in used })
        val way = left ?: first(on) ?: return state to if (Way.SNAKE in on && suits(Way.TILES)) Way.TILES else Way.BUTTONS
        val round = if (left != null) used + way else listOf(way)
        val cards = (state.cards.filter { it.first != id } + (id to way)).takeLast(KEPT)
        return Turns(if (round.size == on.size) emptyList() else round, cards) to way
    }
}
