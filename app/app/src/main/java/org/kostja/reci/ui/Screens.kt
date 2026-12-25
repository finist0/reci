package org.kostja.reci.ui

import android.content.Context
import android.content.res.Configuration
import android.view.inputmethod.InputMethodManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.kostja.reci.R
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.GrammarTopic
import org.kostja.reci.data.Ijekavian
import org.kostja.reci.data.Labels
import org.kostja.reci.data.LemmaCache
import org.kostja.reci.data.Order
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.State
import org.kostja.reci.data.Stem
import org.kostja.reci.data.Translit
import org.kostja.reci.data.Word
import org.kostja.reci.data.plural
import org.kostja.reci.data.t

@Composable
fun Header(title: String, onBack: () -> Unit, wrap: Boolean = false, action: (@Composable () -> Unit)? = null) =
    Header(AnnotatedString(title), onBack, wrap = wrap, action = action)

// `action`, if any, sits at the right end: a round icon like the one of the way back. A title
// that may `wrap` takes a second line, and shrinks where even two lines are too narrow for it
// (a narrow phone with a large font), rather than lose its end.
@Composable
fun Header(
    title: AnnotatedString,
    onBack: () -> Unit,
    fontFamily: FontFamily? = Serif,
    wrap: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(R.drawable.ic_back, t("Назад"), onBack)
        Spacer(Modifier.width(12.dp))
        val modifier = if (action != null) Modifier.weight(1f) else Modifier
        if (wrap) {
            // No smaller than 12 sp at the default font scale: 12 sp at a font scale of 2 is still
            // too large for a long word on a narrow phone, and the title lost its last letter.
            val smallest = with(LocalDensity.current) { 12.dp.toSp() }
            BasicText(
                title,
                modifier.testTag("headerTitle"),
                style = LocalTextStyle.current.merge(
                    TextStyle(fontFamily = fontFamily, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = p.word),
                ),
                maxLines = 2,
                autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = 24.sp),
            )
        } else {
            Text(
                title,
                modifier,
                fontFamily = fontFamily,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.word,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (action != null) {
            Spacer(Modifier.width(12.dp))
            action()
        }
    }
}

@Composable
fun RoundIcon(icon: Int, description: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(p.card)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, tint = p.text, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun GroupTitle(title: String) {
    Text(
        title.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = LocalPalette.current.accent,
        modifier = Modifier.padding(start = 26.dp, end = 26.dp, top = 22.dp, bottom = 8.dp),
    )
}

// [margin] is 0 on a page that has margins of its own.
@Composable
fun Panel(modifier: Modifier = Modifier, margin: Dp = 14.dp, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = margin)
            .then(modifier)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(LocalPalette.current.card)
    ) { content() }
}

// A chip lit when [selected]. A screen reader hears its state by [role]: a radio button or a tab
// is selected or not, a check box of a choice of several on or off; a button is an action, its
// light only marks it.
@Composable
fun SelectChip(
    text: String,
    selected: Boolean,
    dot: Color? = null,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) p.buttonFill else p.card)
            .border(1.dp, if (selected) p.buttonFill else p.divider, RoundedCornerShape(50))
            .combinedClickable(role = role, onLongClickLabel = onLongClick?.let { t("Список слов") }, onLongClick = onLongClick, onClick = onClick)
            .semantics {
                when (role) {
                    Role.Checkbox -> toggleableState = ToggleableState(selected)
                    Role.Button -> {}
                    else -> this.selected = selected
                }
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected) p.buttonLabel else dot))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (selected) p.buttonLabel else p.text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        Modifier.padding(horizontal = 14.dp).then(modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
fun CategoriesScreen(openList: (String) -> Unit, back: () -> Unit) {
    Repo.version.intValue
    val p = LocalPalette.current
    var sel by remember { mutableStateOf(Repo.categories) }
    var order by remember { mutableStateOf(Prefs.order) }
    val toggle = { id: String -> sel = if (id in sel) sel - id else sel + id }
    val withKnown = "M:known" in sel
    val total = Repo.words.count { w ->
        sel.any { Repo.inCategory(w, it) } && (withKnown || Repo.progress(w).state != State.KNOWN)
    }
    val counts = remember(Repo.version.intValue) { Repo.counts() }
    val count = { id: String -> counts[id]?.get(0) ?: 0 }
    val known = { id: String -> counts[id]?.get(1) ?: 0 }
    val dots = mapOf("M:dontknow" to MarkDontKnow, "M:known" to p.known, "M:fav" to MarkUnsure)

    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Что учим"), back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val context = LocalContext.current
            androidx.compose.material3.TextButton(onClick = {
                context.startActivity(android.content.Intent(context, ImportActivity::class.java))
            }) { Text(t("Мои колоды")) }
            if (Decks.current.words.isNotEmpty()) {
                GroupTitle(t("Уровни"))
                Panel {
                    Labels.levels.entries.forEachIndexed { i, (level, name) ->
                        if (i > 0) HorizontalDivider(color = p.divider)
                        val id = "L$level"
                        LevelRow(name, known(id), count(id), id in sel, onList = { openList(id) }, first = i == 0) { toggle(id) }
                    }
                }
            }
            GroupTitle(t("Разделы"))
            Text(
                t("Удерживайте раздел, тему или отметку — откроется список слов"),
                fontSize = 12.sp,
                color = p.secondary,
                modifier = Modifier.padding(start = 26.dp, end = 26.dp, bottom = 8.dp),
            )
            ChipFlow {
                // The tour points at the first section: a hold opens its list.
                val first = Labels.sections.keys.firstOrNull { count(it) > 0 }
                for ((id, name) in Labels.sections) {
                    if (count(id) > 0) {
                        SelectChip(
                            "$name · ${count(id)}", id in sel, onLongClick = { openList(id) },
                            modifier = if (id == first) Modifier.tourAnchor("cats.section") else Modifier, role = Role.Checkbox,
                        ) { toggle(id) }
                    }
                }
            }
            for ((family,rows) in Repo.deckSections.groupBy { it.family }) {
                var expanded by remember(family) { mutableStateOf(false) }
                val ids = rows.map { it.id }.toSet()
                val picked = sel.containsAll(ids)
                val cards = Repo.words.count { word -> word.importedSections.any(ids::contains) }
                Row(Modifier.padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                    SelectChip(rows.first().familyName + " · " + cards,picked, modifier=Modifier.weight(1f,fill=false), role=Role.Checkbox) {
                        sel = if (picked) sel - ids else sel + ids
                    }
                    androidx.compose.material3.IconButton(onClick={ expanded = !expanded },modifier=Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_chevron_right), t("Разделы"), tint=p.text,
                            modifier=Modifier.size(24.dp).rotate(if (expanded) 90f else 0f))
                    }
                }
                if (expanded) Column(Modifier.padding(start=32.dp)) {
                    for (row in rows) {
                        val label = row.name.substringAfter("::").replace("::"," › ").replace('_',' ').trim().replace(Regex("\\s+")," ")
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            androidx.compose.material3.Switch(row.id in sel,{ toggle(row.id) },modifier=Modifier.testTag(row.id))
                            Text("$label · ${count(row.id)}", Modifier.combinedClickable(
                                onLongClickLabel = t("Список слов"), onLongClick = { openList(row.id) },
                                onClick = { toggle(row.id) }
                            ).padding(start=8.dp),color=p.text)
                        }
                    }
                }
            }
            GroupTitle(t("Мои отметки"))
            ChipFlow(Modifier.tourAnchor("cats.marks")) {
                for ((id, name) in Labels.lists) SelectChip("$name · ${count(id)}", id in sel, dots[id], onLongClick = { openList(id) }, role = Role.Checkbox) { toggle(id) }
            }
            GroupTitle(t("Темы"))
            ChipFlow {
                for ((code, name) in Labels.topics) {
                    val id = "T:$code"
                    if (count(id) > 0) SelectChip("$name · ${count(id)}", id in sel, onLongClick = { openList(id) }, role = Role.Checkbox) { toggle(id) }
                }
            }
            GroupTitle(t("Порядок"))
            ChipFlow {
                for (o in Order.entries) SelectChip(o.label, order == o) { order = o }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(
            Modifier
                .padding(14.dp)
                .tourAnchor("cats.learn")
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(27.dp))
                .background(if (sel.isNotEmpty()) p.buttonFill else p.faint)
                .clickable(enabled = sel.isNotEmpty()) {
                    Prefs.order = order
                    Repo.setCategories(sel)
                    back()
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t("Учить %d %s", total, plural(total, "карточку", "карточки", "карточек")), color = if (sel.isNotEmpty()) p.buttonLabel else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LevelRow(name: String, known: Int, total: Int, selected: Boolean, onList: () -> Unit, first: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            // A check box: a screen reader says whether the level is chosen.
            .toggleable(selected, role = Role.Checkbox) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) p.buttonFill else p.highlight),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.substringBefore(' '),
                fontFamily = Serif,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) p.buttonLabel else p.accent,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name.substringAfter("· "), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = p.text)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(p.panel)) {
                if (total > 0) {
                    Box(Modifier.fillMaxWidth(known.toFloat() / total).fillMaxHeight().background(p.known))
                }
            }
            Text(t("знаю %d из %d", known, total), fontSize = 12.sp, color = p.secondary, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .then(if (first) Modifier.tourAnchor("cats.levelList") else Modifier)
                .size(40.dp)
                .clip(CircleShape)
                .background(p.panel)
                .clickable(onClick = onList),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_chevron_right), t("Список слов"), tint = p.text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .then(if (first) Modifier.tourAnchor("cats.levelCheck") else Modifier)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) p.buttonFill else Color.Transparent)
                .border(2.dp, if (selected) p.buttonFill else p.divider, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(painterResource(R.drawable.ic_check), null, tint = p.buttonLabel, modifier = Modifier.size(16.dp))
        }
    }
}

// A place for Serbian language schools to tell about themselves; empty for now.
@Composable
fun SchoolsScreen(back: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Куда пойти учиться?"), back)
        Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                t("Здесь могла быть реклама вашей школы сербского языка"),
                fontSize = 17.sp,
                lineHeight = 24.sp,
                color = p.secondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// The search index of the deck learned, made once for its cards and its reference, off the main
// thread: a deck has tens of thousands of headwords.
internal object SearchCache {
    @Volatile
    private var last: Triple<List<Word>, List<GrammarTopic>, SearchCore.Index>? = null

    // The index made already, if any: a search opened again searches at once.
    fun peek(deck: Deck, words: List<Word>, topics: List<GrammarTopic>) =
        last?.let { (w, g, ix) -> if (w === words && g === topics && ix.deck == deck) ix else null }

    fun of(deck: Deck, words: List<Word>, topics: List<GrammarTopic>): SearchCore.Index =
        peek(deck, words, topics) ?: SearchCore.index(deck, words, topics, LemmaCache.searchForms(deck), Stem.of(deck.target)).also { last = Triple(words, topics, it) }

    // The last hits, with those of every deck searched: a search left for a card, or turned with
    // the phone, comes back with them, and so to its place in the list.
    var hits: TextHits? = null

    // How many rows were opened with More in each section, and for what search.
    var more: Pair<Any, SnapshotStateMap<String, Int>>? = null
}

// The rows a section shows before "More", and how many more each press shows.
private const val SECTION_ROWS = 50
private const val MORE_ROWS = 100

// The room of a row whose deck is being read again, after a turn of the phone.
private val ROW_HEIGHT = 64.dp

// The hits: the indexes, query and settings they were found with, and what of these the user
// asked for. Kept without the key, whose indexes go with their decks.
internal class TextHits(val key: Any?, val asked: Any, val sections: List<SearchCore.Section>)

private val TYPE_NAMES = mapOf("words" to "Слова и выражения", "compare" to "Похожие слова", "articles" to "Статьи")

@Composable
fun SearchScreen(open: (key: String, deck: String?, query: String) -> Unit, openTopic: (id: String, query: String) -> Unit, back: () -> Unit) {
    val p = LocalPalette.current
    // The keyboard, a tap in the field, the clear button and the letters all edit this one state;
    // see SearchInput. Kept over a turn of the screen.
    val query = rememberTextFieldState()
    // The text alone: a move of the cursor changes nothing below.
    val text by remember { derivedStateOf { query.text.toString() } }
    val d = Decks.searched
    val dir = SearchCore.effectiveDir(Prefs.searchDir, Prefs.searchByMeaning, d.target, d.native)
    val off = SearchCore.offTypes(Prefs.searchOff)
    val inText = Prefs.searchInText
    val focus = remember { FocusRequester() }
    // The keyboard would cover half the screen under a tour: it comes once the tour is over, and
    // only if the user did not put it away the last time.
    val touring = touring()
    val context = LocalContext.current
    LaunchedEffect(touring) { if (!touring && (Prefs.searchIme || KeyboardLanguage.hardware(context))) focus.requestFocus() }
    if (!touring) RememberKeyboard()
    val keyboard = LocalSoftwareKeyboardController.current
    val refocus = rememberFocusLater(focus)
    val typed = text.trim()

    val words = Repo.words
    val topics = Grammar.topics
    val own = Decks.current
    val ix by produceState(SearchCache.peek(own, words, topics), own, words, topics) {
        value = withContext(Dispatchers.Default) { SearchCache.of(own, words, topics) }
    }
    // The decks the direction looks in, that of the pair searched first. One that is not learned
    // (AppActivity holds it) is searched once its cards and its index are in; its index, of its
    // cards only, goes with its cards.
    val searched = SearchCore.searchedDecks(d, dir, Decks.all)
    val held = searched.filter { it.id != own.id }.mapNotNull { OtherDecks.held(it.id) }
    val made = remember { mutableStateMapOf<OtherDecks.Held, SearchCore.Index>() }
    LaunchedEffect(held) {
        // The decks of a pair picked before go with their cards.
        made.keys.retainAll(held.toSet())
        for (h in held) if (h !in made) made[h] = withContext(Dispatchers.Default) { h.index() }
    }
    val indexOf = { s: Deck -> if (s.id == own.id) ix else OtherDecks.held(s.id)?.let { made[it] ?: it.searchIndex } }
    val onItsWay = { s: Deck -> indexOf(s) == null && (s.id == own.id || OtherDecks.loading(s.id) || OtherDecks.held(s.id) != null) }
    val indexes = if (onItsWay(d)) emptyList() else searched.mapNotNull(indexOf)
    val ijekavian by produceState(Ijekavian.shipped) { value = withContext(Dispatchers.Default) { Ijekavian.load() } }
    // The headwords and, with «Перевод», the translations are searched at once; the text, after
    // a pause and off the main thread, its hits replacing these when they come. A newer query or
    // setting cancels an older search.
    val settings = SearchCore.Settings(learn = d.target, dir = dir, off = off.toSet(), ijekavian = ijekavian)
    val heads = remember(indexes, typed, settings, inText) {
        if (indexes.isEmpty() || typed.isEmpty()) emptyList() else SearchCore.run(indexes, settings.copy(inText = inText, skipText = true), typed)
    }
    // What the user asked for, without what only comes in: an index, the Ijekavian spellings.
    val asked = listOf(own.id, d.id, typed, dir, off, inText)
    var texts by remember { mutableStateOf(SearchCache.hits) }
    val textKey = listOf(indexes, typed, settings)
    val waiting = searched.any(onItsWay)
    LaunchedEffect(textKey, inText, waiting) {
        if (indexes.isEmpty() || !inText || typed.isEmpty()) return@LaunchedEffect
        // A turn of the phone reads the second deck again: its hits kept from before stay meanwhile.
        if (waiting && texts?.asked == asked) return@LaunchedEffect
        delay(150)
        val found = withContext(Dispatchers.Default) { SearchCore.run(indexes, settings.copy(inText = true), typed) { ensureActive() } }
        texts = TextHits(textKey, asked, found)
        SearchCache.hits = TextHits(null, asked, found)
    }
    // The hits found before another deck came in stay until those with it are found: the
    // headwords alone would take the rows of the text away for a while, and with them the place
    // in the list.
    // As the screen is first drawn after a turn, the second deck is missing but not loading yet.
    // Once it was on its way, only that counts: a deck that failed to load is not waited for.
    var waited by remember { mutableStateOf(false) }
    val missing = waiting || !waited && searched.any { indexOf(it) == null }
    val late = (if (inText) texts else SearchCache.hits.takeIf { missing })?.takeIf { it.asked == asked }
    val textReady = late?.key == textKey
    val sections = late?.sections ?: heads
    SideEffect {
        if (waiting) waited = true
        if (!inText && !missing && typed.isNotEmpty()) SearchCache.hits = TextHits(null, asked, heads)
    }
    // Nothing is told while the text is still being searched, nor while a deck is loading or
    // being indexed: its hits may be all there is.
    val pending = typed.isNotEmpty() && (waiting || inText && indexes.isNotEmpty() && !textReady)
    val more = remember(asked) {
        SearchCache.more?.takeIf { it.first == asked }?.second ?: mutableStateMapOf<String, Int>().also { SearchCache.more = asked to it }
    }

    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIcon(R.drawable.ic_back, t("Назад"), back)
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier.weight(1f).searchPill(p.card, 48.dp, text.isEmpty()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_search), null, tint = p.faint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) {
                        Text(
                            when (dir) {
                                d.target -> Decks.wordHint
                                d.native -> Decks.meaningHint
                                else -> "${Decks.wordHint} / ${Decks.meaningHint}"
                            },
                            color = p.faint,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SearchInput(query, Modifier.fillMaxWidth().focusRequester(focus))
                }
                if (text.isNotEmpty()) {
                    ClearButton {
                        query.clearText()
                        refocus()
                    }
                }
            }
        }
        // The letters a keyboard lacks are of no use for a query in the native language.
        val letters = dir != d.native && Decks.searchLetters.isNotEmpty()
        // The paddings make room for the 48dp target of the icon, so its circle keeps to the edge.
        // The row keeps that height without the icon too, so the chips stay put when it goes.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = if (letters) 8.dp else 14.dp, top = 7.dp, bottom = 3.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // With a large font the chips scroll: the icon keeps its size, or hidden letters
            // could not come back. A screen reader hears them as one choice of three.
            val dirs = rememberScrollState()
            Row(
                Modifier
                    .weight(1f)
                    .edgeFade(dirs)
                    .horizontalScroll(dirs)
                    .selectableGroup()
                    .semantics { contentDescription = t("Направление поиска") },
            ) {
                // The tour rings the chips, not the empty end of the row on a wide screen.
                Row(
                    Modifier.tourAnchor("search.dir", "${d.target} ⇄ ${d.native}", bring = false),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val name = { code: String -> Decks.name(code) }
                    DirChip("${d.target} ⇄ ${d.native}", t("Оба направления"), dir == "") { Prefs.searchDir = "" }
                    DirChip("${d.target} → ${d.native}", "${name(d.target)} → ${name(d.native)}", dir == d.target) { Prefs.searchDir = d.target }
                    DirChip("${d.native} → ${d.target}", "${name(d.native)} → ${name(d.target)}", dir == d.native) { Prefs.searchDir = d.native }
                }
            }
            if (letters) {
                Spacer(Modifier.width(2.dp))
                KeysToggle(Prefs.searchKeys, Modifier.tourAnchor("search.keys")) {
                    Prefs.searchKeys = !Prefs.searchKeys
                    // A keyboard put away with the cursor left in the field comes back only when
                    // told to.
                    focus.requestFocus()
                    keyboard?.show()
                }
            }
        }
        val types = rememberScrollState()
        Row(Modifier.fillMaxWidth().edgeFade(types).horizontalScroll(types).padding(start = 14.dp, end = 14.dp, bottom = 6.dp).testTag("searchTypes")) {
            PairChip(d)
            Spacer(Modifier.width(8.dp))
            Row(Modifier.tourAnchor("search.types", bring = false), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (type in SearchCore.TYPES) {
                    ToggleChip(t(TYPE_NAMES.getValue(type)), null, type !in off) {
                        val now = off.toMutableSet().apply { if (!remove(type)) add(type) }
                        Prefs.searchOff = SearchCore.TYPES.filter { it in now }.joinToString(",")
                    }
                }
                ToggleChip(t("Перевод"), t("Перевод: искать и в переводах, примерах и тексте статей"), inText) {
                    Prefs.searchInText = !inText
                }
            }
        }
        // One row of letters: the alphabet of the last letter typed; in an empty field that of the
        // keyboard, read again at each change of the text; with a keyboard of unknown language,
        // the row shown last.
        val layout = remember(text) { KeyboardLanguage.of(context) }
        val alphabet = SearchCore.keyAlphabet(layout, text, KeyboardLanguage.last)
        SideEffect { KeyboardLanguage.last = alphabet }
        // How many were found, shown and told by TalkBack once typing has paused, not at each
        // letter: each query or setting puts it off, the same count too.
        val total = sections.sumOf { it.total }
        val live = when {
            typed.isEmpty() || pending -> ""
            total == 0 -> t("Ничего не найдено")
            else -> t("Найдено: %d", total)
        }
        var told by remember { mutableStateOf("") }
        LaunchedEffect(typed, settings, inText, live) {
            told = ""
            if (live.isNotEmpty()) {
                delay(800)
                told = live
            }
        }
        // The line stays, empty while there is nothing to tell, so the list below does not move.
        Text(
            told,
            fontSize = 12.sp,
            color = p.secondary,
            modifier = Modifier
                .padding(start = 26.dp, end = 26.dp, top = 2.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .testTag("searchLive"),
        )
        val many = sections.map { it.lang }.distinct().size > 1
        // Another query or setting starts at the top. Hits that only come in later, of the text or
        // of another deck, leave the list where it was scrolled to: it holds on to the row it
        // shows first. Not scrolled, that is the row of the letters, and they come in below it.
        val list = rememberSaveable(asked, saver = LazyListState.Saver) { LazyListState() }
        // Hits may come in above that row and push it past the rows its section shows: it stays
        // open, not under More, and the list goes to it, as it finds a row by itself only nearby.
        val pushed = remember(asked, sections) {
            Snapshot.withoutReadObservation {
                val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.key
                var index = 1
                sections.firstNotNullOfOrNull { s ->
                    val id = "${s.lang}:${s.type}"
                    val at = s.hits.indexOfFirst { "$id|$it" == row }
                    val shown = SECTION_ROWS + (more[id] ?: 0)
                    if (at >= shown) {
                        more[id] = at + 1 - SECTION_ROWS
                        index + 1 + at
                    } else {
                        index += 1 + minOf(s.total, shown) + if (s.total > shown) 1 else 0
                        null
                    }
                }
            }
        }
        DisposableEffect(asked, sections) {
            if (pushed != null) list.requestScrollToItem(pushed, list.firstVisibleItemScrollOffset)
            onDispose {}
        }
        LazyColumn(Modifier.weight(1f), state = list) {
            // The letters slide in from the right over the results and stay at the top while the
            // results scroll under them. At the top of the list the results start below them, so
            // none is covered for good; the room they leave grows and shrinks as they slide.
            // Hidden, they keep a pixel: a list passes over a first item without height, and the
            // letters would come back over the first result.
            stickyHeader(key = "searchKeys") { _ ->
                Box(Modifier.heightIn(min = with(LocalDensity.current) { 1.toDp() })) {
                    SearchKeys(letters && Prefs.searchKeys, alphabet, list.canScrollBackward) { letter ->
                        query.typeAtCursor(letter)
                        // A keyboard put away stays away: the letters can be typed without it.
                        if (Prefs.searchIme) focus.requestFocus()
                    }
                }
            }
            for (s in sections) {
                val id = "${s.lang}:${s.type}"
                val type = t(TYPE_NAMES.getValue(s.type))
                item(key = "h:$id") {
                    Text(
                        "${if (many) "${Decks.name(s.lang)} · $type" else type} · ${s.total}".uppercase(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp,
                        color = p.accent,
                        modifier = Modifier.padding(start = 26.dp, end = 26.dp, top = 18.dp, bottom = 6.dp).semantics { heading() },
                    )
                }
                val shown = SECTION_ROWS + (more[id] ?: 0)
                // A card can be in two sections, one per language: the key names the section too.
                items(s.hits.take(shown), key = { "$id|$it" }) { hit -> HitRow(hit, typed, open, openTopic) }
                if (s.total > shown) {
                    item(key = "m:$id") {
                        Text(
                            t("Ещё %d", s.total - shown),
                            color = p.accent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { more[id] = (more[id] ?: 0) + MORE_ROWS }
                                .padding(horizontal = 26.dp, vertical = 14.dp),
                        )
                    }
                }
            }
        }
    }
}

// In most fonts the ink of → and ⇄ stands a pixel or two above the middle of the small letters
// of the languages around it, at the axis of the plus. The arrows move by the difference,
// measured once per arrow and weight in the font of the text, as a share of its ascent, which a
// BaselineShift takes.
private val arrowShifts = HashMap<String, Float>()

internal fun arrowShift(arrow: String, weight: Int): Float = arrowShifts.getOrPut("$arrow/$weight") {
    val paint = android.graphics.Paint().apply {
        textSize = 100f
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, weight, false)
    }
    val x = android.graphics.Rect().also { paint.getTextBounds("x", 0, 1, it) }
    val a = android.graphics.Rect().also { paint.getTextBounds(arrow, 0, arrow.length, it) }
    ((a.top + a.bottom) / 2f - (x.top + x.bottom) / 2f) / -paint.ascent()
}

// A text with the arrow of a direction at the middle of its small letters, in the default font.
internal fun arrowed(text: String, fontWeight: FontWeight) = buildAnnotatedString {
    for (c in text) {
        val a = c.toString()
        if (a == "→" || a == "⇄") withStyle(SpanStyle(baselineShift = BaselineShift(arrowShift(a, fontWeight.weight)))) { append(a) } else append(a)
    }
}

@Composable
internal fun ArrowText(text: String, fontSize: TextUnit, color: Color, fontWeight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    val shown = remember(text, fontWeight) { arrowed(text, fontWeight) }
    Text(shown, fontSize = fontSize, fontWeight = fontWeight, color = color, modifier = modifier, textAlign = textAlign)
}

// A choice of direction: one of three, for TalkBack too.
@Composable
internal fun DirChip(text: String, label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) p.buttonFill else p.card)
            .border(1.dp, if (selected) p.buttonFill else p.divider, RoundedCornerShape(50))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        ArrowText(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (selected) p.buttonLabel else p.text)
    }
}

// The pair of languages searched: a choice of all, the deck learned when none is picked. In the
// accent colour while another pair is searched than the one learned.
@Composable
private fun PairChip(d: Deck) {
    val name = { x: Deck -> "${Decks.name(x.target)} → ${Decks.name(x.native)}" }
    val title = t("Словарь поиска")
    val pairs = Decks.searchPairs
    ChoiceChip(
        title, "searchPair", pairs.map { it.id }, d.id, { id -> name(pairs.first { it.id == id }) }, R.drawable.ic_language, on = d.id != Decks.current.id,
        modifier = Modifier.semantics {
            contentDescription = title
            stateDescription = name(d)
        }.testTag("searchPair"),
    ) { id ->
        // The deck learned is no choice of a pair: the search follows it again.
        Prefs.searchPair = id.takeIf { it != Decks.current.id }
    }
}

// A type of cards, or the text, looked in or not: a check box for TalkBack. No chip has a tick:
// the one of the text looks as the others do.
@Composable
internal fun ToggleChip(text: String, label: String?, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) p.buttonFill else p.card)
            .border(1.dp, if (on) p.buttonFill else p.divider, RoundedCornerShape(50))
            .toggleable(on, role = Role.Checkbox) { onClick() }
            .semantics { if (label != null) contentDescription = label }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) p.buttonLabel else p.text)
    }
}

// A row that scrolls sideways fades out at an edge with more of it beyond, or a chip cut off by
// the screen edge would not tell that the row scrolls. It masks the row rather than paint over
// it, so it fades into whatever the row stands on in any theme, and takes no taps, no room and
// no place with TalkBack. It goes before horizontalScroll with the same state: after it, it would
// mask the content, which moves, not the edges of the row. The fade grows over the first FADE of
// the scroll, so it comes and goes with the row instead of popping up.
fun Modifier.edgeFade(scroll: ScrollState): Modifier = this then EdgeFadeElement(scroll)

// The edges an edgeFade row fades at, for the tests: "start", "end", "start end" or "".
val EdgeFade = SemanticsPropertyKey<String>("EdgeFade")

private val FADE = 24.dp

private fun edgesOf(scroll: ScrollState) =
    listOfNotNull("start".takeIf { scroll.value > 0 }, "end".takeIf { scroll.value < scroll.maxValue }).joinToString(" ")

private data class EdgeFadeElement(val scroll: ScrollState) : ModifierNodeElement<EdgeFadeNode>() {
    override fun create() = EdgeFadeNode(scroll)

    override fun update(node: EdgeFadeNode) {
        node.scroll = scroll
        node.watch()
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "edgeFade"
    }
}

private class EdgeFadeNode(var scroll: ScrollState) : Modifier.Node(), DrawModifierNode, SemanticsModifierNode, ObserverModifierNode {
    private var edges = ""

    override fun onAttach() = watch()

    override fun onObservedReadsChanged() = watch()

    fun watch() = observeReads {
        val now = edgesOf(scroll)
        if (now != edges) {
            edges = now
            invalidateSemantics()
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        this[EdgeFade] = edges
    }

    override fun ContentDrawScope.draw() {
        val fade = FADE.toPx()
        val before = minOf(fade, scroll.value.toFloat())
        val after = minOf(fade, (scroll.maxValue - scroll.value).toFloat().coerceAtLeast(0f))
        if (before <= 0f && after <= 0f) return drawContent()
        // The start of the row is on its right in a right-to-left layout.
        val (left, right) = if (layoutDirection == LayoutDirection.Rtl) after to before else before to after
        drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), Paint()) }
        drawContent()
        if (left > 0f) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, left), size = Size(left, size.height), blendMode = BlendMode.DstIn)
        }
        if (right > 0f) {
            val x = size.width - right
            drawRect(
                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), x, size.width),
                topLeft = Offset(x, 0f),
                size = Size(right, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
        drawIntoCanvas { it.restore() }
    }
}

// A hit of the search: a word with its translations, a comparison or a note by its title, a
// section of the reference with its group. What is typed is marked in it as on the card it opens
// (markFound): in the language and the direction searched, a headword or a title by any number of
// letters.
// A hit is "deck:key": a card of a deck not learned is put in its languages, with the direction
// of its deck after it, and opens for a look.
@Composable
private fun HitRow(
    hit: String,
    typed: String,
    open: (key: String, deck: String?, query: String) -> Unit,
    openTopic: (id: String, query: String) -> Unit,
) {
    val p = LocalPalette.current
    val deckId = hit.substringBefore(':')
    val key = hit.substringAfter(':')
    val foreign = deckId != Decks.current.id
    val sh = if (foreign) OtherDecks.held(deckId)?.let { Shown(it.deck, it) } ?: return Spacer(Modifier.height(ROW_HEIGHT)) else Shown()
    val highlight = p.highlight
    val dir = foundDir()
    // A text of the row in the language own, from the card's text raw with its parts in { }.
    val mark = @Composable { raw: String, own: String, head: Boolean ->
        val native = own != sh.deck.target
        remember(raw, own, head, typed, highlight, dir, sh.deck.id) {
            val text = if (native) sh.native(raw) else sh.primary(raw)
            buildAnnotatedString {
                append(text)
                markFound(typed, sh.deck.langsOf(own), highlight, head, if (native) sh.native(raw, true) else sh.primary(raw, true))
            }
        }
    }
    val tp = if (key.startsWith("topic:") && !foreign) Grammar.topic(key.removePrefix("topic:")) else null
    val w = if (tp == null) sh.word(key) else null
    if (tp == null && w == null) return
    val tag: @Composable () -> Unit = {
        if (foreign) {
            Spacer(Modifier.width(8.dp))
            ArrowText("${sh.deck.target} → ${sh.deck.native}", fontSize = 11.sp, color = p.secondary)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { if (tp != null) openTopic(tp.id, typed) else open(key, if (foreign) deckId else null, typed) }
            .padding(horizontal = 26.dp, vertical = 11.dp)
    ) {
        when {
            tp != null -> {
                val title = remember(tp.id, typed, highlight, dir) {
                    markedGrammar(AnnotatedString(Grammar.shownTitle(tp)), tp.title, false, typed, highlight, head = true)
                }
                Text(title, fontSize = 17.sp, color = p.word, fontWeight = FontWeight.SemiBold)
                Text(Grammar.shownTitle(tp.group), fontSize = 14.sp, color = p.secondary)
            }
            w!!.pos == "compare" || w.pos == "note" -> {
                val meaning = w.meanings.firstOrNull().orEmpty()
                val title = when {
                    w.pos == "note" -> mark(w.cyr, sh.deck.native, true)
                    sh.native(meaning).isNotBlank() -> mark(meaning, sh.deck.native, true)
                    else -> mark(w.cyr, sh.deck.target, true)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontFamily = Serif, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.word, modifier = Modifier.weight(1f, fill = false).testTag("hitWord"))
                    tag()
                }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        mark(w.cyr, sh.deck.target, true),
                        fontFamily = Serif,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = p.word,
                        modifier = Modifier.weight(1f).testTag("hitWord"),
                    )
                    tag()
                    Spacer(Modifier.width(if (foreign) 8.dp else 0.dp))
                    Text(Labels.levels[w.level]?.substringBefore(' ') ?: "", fontSize = 11.sp, color = p.faint)
                }
                Text(
                    mark(w.meanings.joinToString(" · "), sh.deck.native, false),
                    fontSize = 14.sp,
                    color = p.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 26.dp), color = p.divider)
}

// The letters a phone keyboard lacks. They grow in height as they slide, so the results below
// glide down and up with them. Their ground hides the results scrolled under them, with a line
// below it then (over), and keeps a tap beside the letters from reaching one.
@Composable
private fun SearchKeys(visible: Boolean, shown: String, over: Boolean, type: (String) -> Unit) {
    val p = LocalPalette.current
    AnimatedVisibility(
        visible,
        enter = slideInHorizontally { it } + expandVertically(expandFrom = Alignment.Top),
        exit = slideOutHorizontally { it } + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        // The rows stand on a card of their own with a shadow, which the padding leaves room for;
        // its colours are mixed from those of the theme.
        Column(
            Modifier
                .fillMaxWidth()
                .testTag("searchKeys")
                .background(p.bg)
                .drawBehind { if (over) drawLine(p.divider, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp)
                .shadow(3.dp, RoundedCornerShape(16.dp))
                .background(lerp(p.bg, p.card, 0.45f), RoundedCornerShape(16.dp))
                .padding(top = 5.dp, bottom = 3.dp),
        ) {
            // A single row is not one of two alphabets to choose from: it stays.
            val rows = Decks.searchLetters
            for ((alphabet, letters) in rows) {
                if (rows.size > 1 && shown.isNotEmpty() && ROW_ALPHABET[alphabet] != shown) continue
                // A Cyrillic row is wider than a 360dp phone: it scrolls there.
                val scroll = rememberScrollState()
                Row(
                    Modifier.edgeFade(scroll).horizontalScroll(scroll).padding(horizontal = 10.dp, vertical = 3.dp).testTag("letters:$alphabet"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(alphabet, fontSize = 12.sp, color = p.secondary, modifier = Modifier.width(64.dp))
                    for (letter in letters) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(lerp(p.bg, p.text, 0.04f))
                                .clickable { type(letter) }
                                .testTag("letter:$letter"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(letter, fontSize = 18.sp, color = p.text)
                        }
                    }
                }
            }
        }
    }
}

// Remembers whether the user put the keyboard away in the search (Prefs.searchIme). It also goes
// when the search is left for a card or the home screen, or a menu takes the window: what counts
// is one gone while the search stays in front, so it is asked a moment later, when the search
// that was left is no longer composed.
@Composable
private fun RememberKeyboard() {
    val up = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val window = LocalWindowInfo.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(up) {
        if (up) {
            seen = true
            if (!Prefs.searchIme) Prefs.searchIme = true
        } else if (seen) {
            delay(300)
            if (window.isWindowFocused && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) Prefs.searchIme = false
        }
    }
}

private val ROW_ALPHABET = mapOf("ћирилица" to "cyr", "latinica" to "lat")

// The language of the keyboard on screen, as a tag such as "sr-Latn" or "ru", "" when unknown
// (SearchCore.keyAlphabet), and the alphabet of the letters shown last; whether a keyboard of keys
// is attached, which covers nothing and types only into a field with the focus. Tests set source
// and hardware.
internal object KeyboardLanguage {
    var source: (Context) -> String = { c ->
        c.getSystemService(InputMethodManager::class.java)?.currentInputMethodSubtype?.let { st ->
            st.languageTag.ifEmpty { @Suppress("DEPRECATION") st.locale }
        }.orEmpty()
    }

    var hardware: (Context) -> Boolean = { c ->
        c.resources.configuration.run { keyboard == Configuration.KEYBOARD_QWERTY && hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO }
    }

    var last = ""

    fun of(c: Context): String = runCatching { source(c) }.getOrDefault("")
}

// The pill of a search field, drawn inside a row 48dp high: a 44dp pill still holds the 48dp target
// of its clear button, which takes the place of the end padding while it is there. The pill is
// drawn, not clipped, so nothing cuts the corners of that target.
internal fun Modifier.searchPill(color: Color, height: Dp, empty: Boolean) = this
    .height(48.dp)
    .drawBehind {
        val h = height.toPx()
        drawRoundRect(color, Offset(0f, (size.height - h) / 2), Size(size.width, h), CornerRadius(h / 2))
    }
    .padding(start = 16.dp, end = if (empty) 16.dp else 0.dp)

// Gives the focus to a field only once it has composed the text just set. Focused in the same
// step, as by the clear button pressed from a hardware keyboard, the field would start the
// keyboard on the text it still shows, and a keyboard that takes the word at the cursor back for
// composing would bring that text back.
@Composable
internal fun rememberFocusLater(focus: FocusRequester): () -> Unit {
    var asked by remember { mutableIntStateOf(0) }
    LaunchedEffect(asked) { if (asked > 0) focus.requestFocus() }
    return { asked++ }
}

// The field of the search. It holds a TextFieldState, and every edit is made on that one state:
// the keyboard's, a tap that moves the cursor, the clear button and the letters. A field of a
// TextFieldValue kept a buffer of its own for the keyboard and took a value the app gave it, a
// tap's new cursor too, into that buffer only when it next composed. An edit of the keyboard that
// came in before that frame was made on the buffer, with the old text and cursor: Gboard takes the
// word at the cursor back for composing after a change of the text, and coming just after a tap
// into the word it put the cursor back at the end, just after the clear button it brought the
// cleared word back. Here such an edit is made on the state as it is, and only marks the word.
@Composable
internal fun SearchInput(query: TextFieldState, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    BasicTextField(
        state = query,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = TextStyle(fontSize = 16.sp, color = p.text),
        cursorBrush = SolidColor(p.accent),
        modifier = modifier,
    )
}

// A letter tapped in the search goes in at the cursor, in place of the text selected, and the
// cursor stands after it.
internal fun TextFieldState.typeAtCursor(letter: String) = edit {
    val at = selection.min
    replace(at, selection.max, letter)
    selection = TextRange(at + letter.length)
}

// Empties a search field at once; shown only while the field has text. It takes no focus, so the
// field keeps it and the keyboard stays up. A 48dp target around the 20dp icon.
@Composable
internal fun ClearButton(onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(48.dp)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false, radius = 20.dp),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_clear), t("Очистить"), tint = p.secondary, modifier = Modifier.size(20.dp))
    }
}

// Pulls the letters of the search out and back; in the accent colour while they are out. A 48dp
// target around the 36dp circle; TalkBack hears whether the letters are out.
@Composable
private fun KeysToggle(open: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val state = if (open) t("Развёрнуто") else t("Свёрнуто")
    Box(
        modifier
            .size(48.dp)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false, radius = 18.dp),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { stateDescription = state },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(if (open) p.buttonFill else p.card),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_keyboard),
                if (open) t("Скрыть буквы") else t("Показать буквы"),
                tint = if (open) p.buttonLabel else p.secondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun DetailScreen(
    key: String,
    back: () -> Unit,
    report: Boolean = false,
    onFavorites: () -> Unit = {},
    onSchools: (() -> Unit)? = null,
    // A card of another deck, only looked at (Shown), and what the search that opened the card
    // looked for, marked on it.
    deck: String? = null,
    found: String? = null,
    onGrammar: ((String) -> Unit)? = null,
) {
    Repo.version.intValue
    Prefs.version.intValue
    // Until the deck is in, its card read alone: a tap opens it at once. Then the cards its rows
    // name, read alone too, found in the word index: the rows link at once, not once the deck is
    // in, and a link opens its card read alone.
    val held = deck?.let { OtherDecks.held(it) }
    val alone by produceState<OtherDecks.Held?>(null, deck, key) {
        if (deck == null || OtherDecks.held(deck) != null) return@produceState
        val card = withContext(Dispatchers.IO) { OtherDecks.peek(deck, listOf(key)) } ?: return@produceState
        value = card
        if (OtherDecks.held(deck) == null) value = withContext(Dispatchers.IO) { OtherDecks.peekNamed(deck, card, key) }
    }
    val other = held ?: alone
    val shown = remember(deck, other) { if (deck == null) Shown() else Shown(other?.deck, other) }
    CompositionLocalProvider(LocalShown provides shown, LocalFound provides found) {
        if (deck == null) DetailBody(key, back, report, onFavorites, onSchools, onGrammar) else LookBody(key, other, back, onSchools, onGrammar)
    }
}

// A card of another deck: no answers, no star, no progress; its header names its direction.
// Until its cards are in, the header alone.
@Composable
private fun LookBody(key: String, other: OtherDecks.Held?, back: () -> Unit, onSchools: (() -> Unit)?, onGrammar: ((String) -> Unit)?) {
    val p = LocalPalette.current
    val w = other?.byKey?.get(key)
    var reporting by rememberSaveable(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        // The direction of the deck of a card only looked at, its arrow centred as in the search.
        if (other != null) Header(arrowed("${other.deck.target} → ${other.deck.native}", FontWeight.SemiBold), back, fontFamily = null) else Header("", back)
        if (w == null) return@Column
        Box(
            Modifier
                .weight(1f)
                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(p.card)
        ) {
            CardText(top = 24.dp, onReport = { reporting = true }, onSchools = onSchools) {
                WordBody(w, slide = false, onGrammar = onGrammar)
            }
        }
    }
    if (reporting && w != null) ReportDialog(w, other.deck.id) { reporting = false }
}

@Composable
private fun DetailBody(key: String, back: () -> Unit, report: Boolean, onFavorites: () -> Unit, onSchools: (() -> Unit)?, onGrammar: ((String) -> Unit)?) {
    val p = LocalPalette.current
    val w = Repo.word(key)
    // Opened from the flag on the lock card: the report form is up at once.
    var reporting by rememberSaveable(key) { mutableStateOf(report) }
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header("", back)
        if (w == null) return@Column
        Box(
            Modifier
                .weight(1f)
                .padding(horizontal = 14.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(p.card)
        ) {
            CardText(top = 24.dp, onReport = { reporting = true }, onSchools = onSchools, star = { Star(w, onList = onFavorites) }) {
                WordBody(w, slide = false, onGrammar = onGrammar)
            }
        }
        var answered by remember(w.key) { mutableStateOf(Repo.answerOf(w)) }
        var learned by remember(w.key) { mutableStateOf(false) }
        if (learned) LearnedToast(Repo.isDue(Repo.shownProgress(w)), Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp))
        MarksRow(answered, Repo.isArticle(w), Modifier.padding(horizontal = 14.dp, vertical = 12.dp), check = Repo.isDue(Repo.shownProgress(w))) { a, learnedNow ->
            if (Repo.answer(w, a, learnedNow)) countAnswer(w, a, learnedNow)
            answered = a
            learned = learnedNow
        }
    }
    if (reporting && w != null) ReportDialog(w) { reporting = false }
}

@Composable
fun WordListScreen(category: String, open: (String) -> Unit, back: () -> Unit, home: (() -> Unit)? = null, choose: () -> Unit = {}) {
    Repo.version.intValue
    Prefs.version.intValue
    TicksOpened()
    val p = LocalPalette.current
    val field = rememberTextFieldState()
    // The text alone: a move of the cursor changes nothing below.
    val query by remember { derivedStateOf { field.text.toString() } }
    val focus = remember { FocusRequester() }
    val refocus = rememberFocusLater(focus)
    val favs = category == "M:fav"
    // The words starred when the list opened keep their rows until it is opened again, whatever
    // unstars them meanwhile, so a slip of the finger is undone in place. Taken once the
    // dictionary is in: the list may open before it. In the lists of «Знаю» and «Не знаю» only
    // the words ticked or unticked here keep theirs: the list of all words known would be too
    // much to save with the screen.
    val marks = category.startsWith("M:")
    var opened by rememberSaveable { mutableStateOf<Set<String>?>(null) }
    fun favourites() = Repo.words.filter(Repo::starred).mapTo(HashSet()) { it.key }
    LaunchedEffect(Repo.isLoaded) {
        if (favs && opened == null && Repo.isLoaded) {
            opened = favourites()
        }
    }
    // The cards «Очистить» asks about: they are cleared, whatever is starred meanwhile.
    var clearing by rememberSaveable { mutableStateOf<Set<String>?>(null) }
    val all = remember(Repo.version.intValue, category, opened) {
        Repo.words.filter { Repo.inCategory(it, category) || opened?.contains(it.key) == true }
    }
    val count = all.count { Repo.inCategory(it, category) }
    val q = query.trim().lowercase()
    val shown = if (q.isEmpty()) all else all.filter { w ->
        val cyr = Translit.plain(w.cyr).lowercase()
        cyr.contains(q) || Translit.toLatin(cyr).contains(q) || w.meanings.any { Translit.plain(it).lowercase().contains(q) }
    }

    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header("${Labels.category(category)} · $count", back)
        Row(
            Modifier.padding(horizontal = 14.dp).fillMaxWidth().searchPill(p.card, 44.dp, query.isEmpty()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_search), null, tint = p.faint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(t("найти в списке"), color = p.faint, fontSize = 15.sp)
                BasicTextField(
                    state = field,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = TextStyle(fontSize = 15.sp, color = p.text),
                    cursorBrush = SolidColor(p.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (query.isNotEmpty()) {
                ClearButton {
                    field.clearText()
                    refocus()
                }
            }
        }
        // An emptied query brings the list back from its top: left alone, it would keep in place
        // the first match, now somewhere down the whole list. Not on a return from a card.
        val list = rememberLazyListState()
        var filtered by remember { mutableStateOf(query.isNotEmpty()) }
        LaunchedEffect(query.isEmpty()) {
            if (query.isEmpty() && filtered) list.scrollToItem(0)
            filtered = query.isNotEmpty()
        }
        // The tour points at the tick of the first word and the star of the first row.
        val tickKey = shown.firstOrNull { !Repo.isArticle(it) }?.key
        val starKey = shown.firstOrNull()?.key
        // The pill stands 2dp inside its row: the gap from it to the list stays 8dp.
        LazyColumn(Modifier.weight(1f).padding(top = 6.dp), state = list) {
            items(shown, key = { it.key }) { w ->
                val state = Repo.progress(w).state
                val article = Repo.isArticle(w)
                val title = if (w.pos == "compare") Prefs.native(w.meanings.firstOrNull().orEmpty()).ifBlank { Prefs.primary(w.cyr) } else Prefs.headword(w)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open(w.key) }
                        .padding(start = 26.dp, end = if (article && !favs) 26.dp else 14.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            fontFamily = Serif,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.word,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (w.pos != "note" && w.pos != "compare") {
                            Text(
                                w.meanings.joinToString(" · ").let { if (w.imported) it else Prefs.native(it) },
                                fontSize = 14.sp,
                                color = p.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // An article has no mark: for it «learned» means «Не показывать», and a tick
                    // would read as a word learned.
                    if (!article) {
                        // The dot of «Не знаю» stays before the tick: it tells which words were not known.
                        if (state == State.DONT_KNOW || state == State.UNSURE) {
                            Spacer(Modifier.width(10.dp))
                            StateMark(state, Modifier.testTag("stateDot:${w.key}"))
                        }
                        LearnedTick(w, title, if (w.key == tickKey) Modifier.tourAnchor("list.tick") else Modifier) {
                            // A word ticked or unticked since the list opened keeps its row too.
                            if (marks) opened = opened.orEmpty() + w.key
                        }
                    }
                    if (favs) {
                        val fav = Repo.starred(w)
                        Box(
                            Modifier
                                .then(if (w.key == starKey) Modifier.tourAnchor("fav.star") else Modifier)
                                .size(48.dp)
                                .clip(CircleShape)
                                .toggleable(fav, role = Role.Checkbox) {
                                    Repo.toggleFav(w)
                                    // A word starred since the list opened keeps its row too.
                                    opened = opened.orEmpty() + w.key
                                }
                                .testTag("favStar:${w.key}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            // A screen reader comes to the stars one after another: each names its word.
                            StarIcon(fav, t("Избранное: %s", title))
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 26.dp), color = p.divider)
            }
            // After the last card, apart from it and quieter than the button under the list.
            if (favs && shown.any(Repo::starred)) item {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { clearing = shown.filter(Repo::starred).mapTo(HashSet()) { it.key } }, modifier = Modifier.heightIn(min = 48.dp).testTag("clearFav")) {
                        Text(t("Очистить"), color = p.accent, fontSize = 16.sp)
                    }
                }
            }
        }
        // While the favourites alone are learned, the button is the way back to the sections before
        // them, even with no favourite left. Chosen by hand they replaced nothing that was kept.
        if (home != null) {
            when {
                Repo.favSaved().isNotEmpty() -> LearnFavButton(t("Вернуть прежние слова")) {
                    Repo.learnFavSaved()
                    home()
                }
                count == 0 -> {}
                Repo.learnsFavOnly() -> LearnFavButton(t("Выбрать слова"), choose)
                else -> LearnFavButton(t("Учить только их")) {
                    Repo.learnFavOnly()
                    home()
                }
            }
        }
    }
    val view = LocalView.current
    clearing?.let { keys ->
        AlertDialog(
            onDismissRequest = { clearing = null },
            modifier = Modifier.dialogFrame(),
            // Smaller than other titles: its longest word fits a narrow phone with large letters.
            title = {
                Text(t("Убрать из избранного %d %s?", keys.size, plural(keys.size, "карточку", "карточки", "карточек")), fontSize = 20.sp, lineHeight = 26.sp)
            },
            text = { Text(t("Прогресс останется.")) },
            confirmButton = {
                TextButton(onClick = {
                    clearing = null
                    Repo.clearFavs(keys) {
                        // The rows go at once: a slip was asked about.
                        opened = favourites()
                        view.announceForAccessibility("${Labels.category(category)} · ${opened?.size}")
                    }
                }) { Text(t("Очистить")) }
            },
            dismissButton = { TextButton(onClick = { clearing = null }) { Text(t("Отмена")) } },
        )
    }
}

@Composable
private fun LearnFavButton(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(14.dp)
            .tourAnchor("fav.learn")
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(27.dp))
            .background(LocalPalette.current.buttonFill)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = LocalPalette.current.buttonLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

// A screen with ticks opened: a second tap on a tick takes back a slip of the first one only
// until the screen is opened again. Not on the way back from a card opened from it, nor when the
// activity is recreated.
@Composable
fun TicksOpened() {
    var done by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!done) {
            done = true
            Repo.listOpened()
        }
    }
}

// The tick of a word in a list, green when it is learnt and grey otherwise: a tap learns the
// word, or sends a learnt one back to be recalled. A screen reader comes to the ticks one after
// another: each names its word.
@Composable
fun LearnedTick(w: Word, title: String, modifier: Modifier = Modifier, changed: () -> Unit = {}) {
    val p = LocalPalette.current
    val on = Repo.progress(w).state == State.KNOWN
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .toggleable(on, role = Role.Checkbox) {
                Repo.setLearned(w, it)
                changed()
            }
            .testTag("learnedTick:${w.key}"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_check), t("Выучено: %s", title), tint = if (on) p.known else p.faint, modifier = Modifier.size(18.dp))
    }
}

// The dot of «Не знаю» of a word in a list, yellow for an answer of the removed «Почти».
@Composable
fun StateMark(state: State, modifier: Modifier = Modifier) {
    Box(modifier.size(9.dp).clip(CircleShape).background(if (state == State.UNSURE) MarkUnsure else MarkDontKnow))
}
