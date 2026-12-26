package org.kostja.reci.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.kostja.reci.data.AnswerWays
import org.kostja.reci.data.AnswerWays.Way
import org.kostja.reci.data.Decks
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.LetterTiles
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TypedAnswer
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

// «Буквами на экране» on the card: the word is put together from the tiles of LetterTiles. With what
// it shares with the snake of SnakeAnswer.kt.

// How long a tile that has come lets no tap through, and how long a taken one flies.
private const val FRESH_MS = 300
const val FLY_MS = 400

// Some words of the deck, for the letters of a language without a table of its own.
private var pool: Pair<List<Word>, List<String>> = emptyList<Word>() to emptyList()

internal fun poolOfTiles(): List<String> {
    val all = Repo.words
    if (pool.first !== all) {
        val words = all.filter(::typeable)
        val step = maxOf(1, (words.size + 299) / 300)
        pool = all to words.filterIndexed { i, _ -> i % step == 0 }.map { it.cyr }
    }
    return pool.second
}

// How much larger than usual the letters are: "Размер шрифта" times the font of the system.
@Composable
internal fun letterScale() = FontSize.scale(Prefs.wordSize) * LocalDensity.current.fontScale

@Composable
fun lying() = LocalConfiguration.current.screenHeightDp <= 480

// The word of one showing of a card as it is put together from letters.
interface LetterGame {
    val text: String
    val done: Boolean
    val slips: Int

    // How long the last letter is seen before the card opens.
    val landing: Int
    fun verdict(): TypedAnswer.Verdict
}

// What the screen has room for: how many tiles, or rows of the snake, and the most letters on one.
// Large letters and a small screen take fewer and shorter ones, not smaller buttons.
class LetterRoom(val count: Int, val longest: Int)

class LetterRooms(val tiles: LetterRoom, val snake: LetterRoom)

// How a card is answered, with the word where it is built of letters.
class Asked(val way: Way, val game: LetterGame?)

// The way of a showing (AnswerWays.turn), or null while the cards that tell it are still read. begun:
// the word of this showing, if a move was made on it; keep: told of each move.
fun askedWay(w: Word, showing: String, rooms: LetterRooms, begun: LetterGame?, keep: (LetterGame) -> Unit): Asked? {
    val turns = Prefs.answerTurns
    val on = AnswerWays.chosen(Prefs.answerWays)
    val was = turns.wayOf(showing)?.takeIf { it in on }
    val typeable = typeable(w)
    val needsDeck = on.any { it == Way.SNAKE || it == Way.TILES && typeable }
    if (needsDeck && !Repo.isLoaded && was != Way.BUTTONS && was != Way.TYPING) return null
    fun make(way: Way): LetterGame? = when {
        way == Way.TILES -> if (typeable) TileGame.of(w, showing, rooms.tiles, keep) else null
        // Made when the phone stood, the field may have more rows than there is room for now. The card
        // keeps its way still, and takes no other turn.
        else -> snakeOf(w, showing, rooms.snake, keep) ?: if (was == Way.SNAKE) snakeOf(w, showing, LetterRoom(MOST_ROWS, rooms.snake.longest), keep) else null
    }
    // Each is made only when the turn comes to it, and once.
    val made = HashMap<Way, LetterGame?>()
    if (begun != null) made[if (begun is SnakeBoard) Way.SNAKE else Way.TILES] = begun
    fun game(way: Way): LetterGame? {
        if (way !in made) made[way] = make(way)
        return made[way]
    }
    val (after, way) = AnswerWays.turn(turns, showing, Prefs.answerWays) { if (it == Way.TYPING) typeable else game(it) != null }
    if (after != turns) Prefs.answerTurns = after
    return Asked(way, if (way == Way.SNAKE || way == Way.TILES) game(way) else null)
}

// The words begun on a card and in an exercise, each with what tells it from any other, over another
// screen and a turn of the phone. Not the moves alone: the other words of the deck tell which letters
// are laid, and those may change in between.
class LetterKeep : ViewModel() {
    var card: Pair<Any, LetterGame>? = null
    var drill: Pair<Any, SnakeBoard>? = null
}

@Composable
fun letterKeep(): LetterKeep {
    val activity = LocalActivity.current as ComponentActivity
    return remember(activity) { ViewModelProvider(activity)[LetterKeep::class.java] }
}

internal fun asksLatin(w: Word) = !w.imported && Decks.current.target == "sr" && Prefs.latinFirst

@Composable
fun tileRoom(): LetterRoom {
    val scale = letterScale()
    val screen = LocalConfiguration.current
    return LetterRoom(
        if (scale > 1.25f || screen.screenHeightDp < 700) 6 else if (screen.screenWidthDp < 480) 9 else 8,
        if (scale > 1.25f) 2 else if (scale > 1.1f) 3 else 4,
    )
}

// keep: told of each move.
class TileGame private constructor(state: LetterTiles.State, private val keep: (TileGame) -> Unit) : LetterGame {
    var state by mutableStateOf(state)
        private set

    override val text get() = LetterTiles.built(state)
    override val done get() = state.done
    override val slips get() = state.slips
    override val landing get() = FLY_MS
    override fun verdict() = LetterTiles.verdict(state)

    // The tiles that came with the last tap.
    var arrived = emptySet<Int>()
        private set

    // Where the next letter goes and what the places are measured in, for the flight of a tile, and
    // the tiles in the air: the next one is taken without a wait for them.
    var slot: LayoutCoordinates? = null
    var home: LayoutCoordinates? = null
    val flights = mutableStateListOf<Flight>()

    class Flight(val text: String, val from: Rect, val to: Rect)

    fun tap(tile: LetterTiles.Tile, columns: Int, at: LayoutCoordinates?): LetterTiles.Tap? {
        val before = state
        val (after, how) = LetterTiles.tap(before, tile.id, columns)
        if (how == null || how == LetterTiles.Tap.AGAIN) return how
        state = after
        keep(this)
        if (how != LetterTiles.Tap.RIGHT) return how
        arrived = after.tiles.mapNotNull { it?.id }.toSet() - before.tiles.mapNotNull { it?.id }.toSet()
        val home = home
        val slot = slot
        if (home?.isAttached == true && slot?.isAttached == true && at?.isAttached == true) {
            flights += Flight(tile.text, home.localBoundingBoxOf(at), home.localBoundingBoxOf(slot))
        }
        return how
    }

    companion object {
        // The word from its start; null where there is nothing to choose from.
        fun of(w: Word, showing: String, room: LetterRoom, keep: (TileGame) -> Unit): TileGame? {
            val state = LetterTiles.start(
                w.cyr, w.learnedTag, LetterTiles.seedOf(showing), w.meanings, w.importedTranslation ?: Decks.current.native, asksLatin(w),
                TypedAnswer.synonyms(w, Repo.words), poolOfTiles(), room.count, room.longest,
            )
            return state?.let { TileGame(it, keep) }
        }
    }
}

// The word so far, where the hidden word stands. [game] is null while the words are still read.
@Composable
fun BuiltWord(game: LetterGame?, onGiveUp: () -> Unit) {
    val p = LocalPalette.current
    val k = minOf(letterScale(), 1.35f)
    val size = fixed(28f * k)
    val word = @Composable {
        Row(Modifier.heightIn(min = 38.dp * k), verticalAlignment = Alignment.Bottom) {
            Text(
                game?.text.orEmpty(), fontFamily = Serif, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.SemiBold, color = p.word,
                modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite }.testTag("built"),
            )
            if (game is SnakeBoard && game.trail.isEmpty()) {
                Text(t("Проведите по буквам"), Modifier.padding(bottom = 8.dp * k), fontSize = fixed(15f * k), color = p.secondary)
            } else if (game?.done != true) key(game) {
                Box(Modifier.padding(start = 2.dp, bottom = 8.dp * k).width(31.dp * k).height(25.dp * k).onGloballyPositioned { (game as? TileGame)?.slot = it }) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(p.accent))
                }
            }
        }
    }
    // Beside the snake the card is narrow.
    if (lying() && game !is SnakeBoard) Row(Modifier.fillMaxWidth().padding(end = 40.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { word() }
        DontRemember(onGiveUp)
    } else Column(Modifier.fillMaxWidth().padding(end = 40.dp, bottom = 6.dp)) {
        word()
        // The label starts where the word does.
        DontRemember(onGiveUp, Modifier.absoluteOffset { IntOffset(-14.dp.roundToPx(), 0) })
    }
}

// A size that already has the font of the system in it.
@Composable
internal fun fixed(dp: Float): TextUnit = with(LocalDensity.current) { dp.dp.toSp() }

// The tiles, at the bottom of the screen in place of the answer buttons.
@Composable
fun TileRows(game: TileGame, w: Word, modifier: Modifier) {
    val tiles = game.state.tiles
    val columns = if (lying()) tiles.size else if (tiles.size == 8) 4 else 3
    val label = t("Соберите слово из букв")
    Column(
        modifier.fillMaxWidth().semantics { contentDescription = label }.testTag("letterTiles"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (row in tiles.indices.chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (place in row) TileButton(game, tiles[place], columns, w.learnedTag)
        }
    }
}

internal val TILE = RoundedCornerShape(14.dp)

@Composable
internal fun Modifier.tileFace(): Modifier {
    val p = LocalPalette.current
    return (if (p.winter) this else shadow(2.dp, TILE)).clip(TILE).winterSurface(p, TILE)
}

@Composable
private fun RowScope.TileButton(game: TileGame, tile: LetterTiles.Tile?, columns: Int, tag: String) {
    val k = minOf(letterScale(), 1.35f)
    val height = 56.dp * maxOf(k, 1f)
    if (tile == null) {
        Spacer(Modifier.weight(1f).height(height))
        return
    }
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val new = remember(tile.id) { tile.id in game.arrived }
    // One that has just come lets no tap through that was meant for the one before it.
    var ready by remember(tile.id) { mutableStateOf(!new) }
    val here = remember(tile.id) { Animatable(if (new) 0f else 1f) }
    val shake = remember(tile.id) { Animatable(0f) }
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    if (new) LaunchedEffect(tile.id) {
        launch { here.animateTo(1f, tween(FRESH_MS)) }
        delay(FRESH_MS.toLong())
        ready = true
    }
    val tried = tile.id in game.state.tried
    val name = tileName(tile.text, tag) + if (tried) ": " + t("не подходит") else ""
    Box(
        Modifier
            .weight(1f)
            .onGloballyPositioned { at[0] = it }
            .graphicsLayer {
                alpha = here.value * if (tried) 0.5f else 1f
                scaleX = 0.85f + 0.15f * here.value
                scaleY = scaleX
                translationX = shake.value * density
            }
            .tileFace()
            .clickable(role = Role.Button) {
                if (!ready) return@clickable
                val how = game.tap(tile, columns, at[0])
                if (how == LetterTiles.Tap.WRONG || how == LetterTiles.Tap.AGAIN) scope.launch {
                    shake.animateTo(0f, keyframes {
                        durationMillis = 300
                        -6f at 60
                        6f at 120
                        -4f at 180
                        4f at 240
                    })
                }
            }
            .semantics {
                contentDescription = name
                if (tried) liveRegion = LiveRegionMode.Polite
                if (!ready) disabled()
            }
            .testTag("tile:${tile.id}")
            .height(height),
        contentAlignment = Alignment.Center,
    ) {
        TileText(tile.text, k, if (tried) MarkDontKnow else p.word)
    }
}

@Composable
private fun TileText(text: String, k: Float, color: Color) =
    Text(text, Modifier.clearAndSetSemantics {}, fontFamily = Serif, fontSize = fixed(22f * k), fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, softWrap = false)

// The tiles taken on their way to the word, over all the screen.
@Composable
fun FlyingTile(game: TileGame) = key(game) {
    // The game outlives a turn of the phone, and the places would hold the screen before it.
    DisposableEffect(Unit) {
        onDispose {
            game.home = null
            game.slot = null
            game.flights.clear()
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { game.home = it }) { for (flight in game.flights) key(flight) { Flying(game, flight) } }
}

// As the tile slows down on the web and on the iPhone.
private val SLOWING = CubicBezierEasing(0f, 0f, 0.58f, 1f)

@Composable
private fun Flying(game: TileGame, flight: TileGame.Flight) {
    val way = remember(flight) { Animatable(0f) }
    LaunchedEffect(flight) {
        way.animateTo(1f, tween(FLY_MS, easing = SLOWING))
        game.flights -= flight
    }
    val density = LocalDensity.current
    val from = flight.from
    Box(
        Modifier
            .absoluteOffset { IntOffset(from.left.toInt(), from.top.toInt()) }
            .size(with(density) { from.width.toDp() }, with(density) { from.height.toDp() })
            .graphicsLayer {
                translationX = (flight.to.center.x - from.center.x) * way.value
                translationY = (flight.to.center.y - from.center.y) * way.value
                scaleX = 1f - 0.2f * way.value
                scaleY = scaleX
                // It fades only at the word, to be seen on its way.
                alpha = 1f - 0.7f * ((way.value - 0.8f) / 0.2f).coerceAtLeast(0f)
            }
            .tileFace()
            .testTag("flying"),
        contentAlignment = Alignment.Center,
    ) {
        TileText(flight.text, minOf(letterScale(), 1.35f), LocalPalette.current.word)
    }
}

// The letters a voice may say alike are told apart.
private val SOFT = Regex("[ћђљњ]|ć|đ|lj|nj")
private val HARD = Regex("[чџ]|č|dž")

internal fun tileName(text: String, tag: String): String {
    val notes = when (TypedAnswer.primary(tag)) {
        "sr" -> SOFT.findAll(text).map { t("мягкое %s", it.value) } + HARD.findAll(text).map { t("твёрдое %s", it.value) }
        "ru" -> sequenceOf(if ('ь' in text) t("мягкий знак") else "", if ('ъ' in text) t("твёрдый знак") else "").filter { it.isNotEmpty() }
        else -> emptySequence()
    }
    return (sequenceOf(text) + notes).joinToString(", ")
}
