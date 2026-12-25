package org.kostja.reci.ui

import android.app.ActivityManager
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import org.json.JSONObject
import org.kostja.reci.R
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Labels
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Season
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Tours
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.data.Word
import org.kostja.reci.lock.LockService

sealed interface Screen {
    data object Card : Screen
    data object Categories : Screen
    data object Search : Screen
    // From the lock screen offer, the settings show the steps to set up the card.
    data class Settings(val lockGuide: Boolean = false, val page: SettingsPage = if (lockGuide) SettingsPage.Lock else SettingsPage.Root) : Screen
    data object Schools : Screen
    // deck: a card of another deck, only looked at (ui/Shown.kt). found: what the search that
    // opened it looked for, marked on it.
    data class Detail(val key: String, val report: Boolean = false, val deck: String? = null, val found: String? = null) : Screen
    data class Words(val category: String) : Screen
    data object GrammarIndex : Screen
    data class GrammarTopic(val id: String, val found: String? = null) : Screen
    // The table of forms of a word, by its key.
    data class Forms(val key: String) : Screen
    // Settings → How to use: every trick that is easy to miss.
    data object Help : Screen
    // Settings → Поделиться: the tiles, then the QR code of one of them.
    data object ShareApp : Screen
    data class ShareQr(val id: String) : Screen
    // A private deck in columns, by the id of its family.
    data class Columns(val family: String) : Screen
    // The exercises over that deck, then one of them (SchoolExercises.TYPES).
    data class Drills(val family: String) : Screen
    data class Drill(val type: String, val family: String) : Screen

    // The screen's name in the statistics of opened screens; none for a screen the statistics do
    // not count: the server knows only the names it was given.
    val statName: String?
        get() = when (this) {
            Card -> "card"
            Categories -> "categories"
            Search -> "search"
            is Settings -> if (page == SettingsPage.Root || lockGuide) "settings" else null
            Schools -> "schools"
            is Detail -> "detail"
            is Words -> "list"
            GrammarIndex -> "grammar"
            is GrammarTopic -> "topic"
            is Forms -> "forms"
            Help -> null
            ShareApp -> "shareapp"
            is ShareQr -> "qr"
            is Columns, is Drills, is Drill -> null
        }

    // The route back to this screen, which fromSaved reads: a recreated activity keeps the stack.
    val route: String
        get() = when (this) {
            Card -> "card"
            Categories -> "categories"
            Search -> "search"
            is Settings -> when {
                lockGuide -> "settings:guide"
                page == SettingsPage.Root -> "settings"
                else -> "settings:${page.name}"
            }
            Schools -> "schools"
            is Detail -> when {
                report -> "report:$key"
                deck != null || found != null -> "detail:" + JSONObject().put("key", key).put("deck", deck).put("found", found)
                else -> "grammar:w:$key"
            }
            is Words -> "list:$category"
            GrammarIndex -> "grammar"
            is GrammarTopic -> if (found != null) "topic:" + JSONObject().put("id", id).put("found", found) else "grammar:$id"
            is Forms -> "grammar:forms:$key"
            Help -> "help"
            ShareApp -> "share"
            is ShareQr -> "share:$id"
            is Columns -> "columns:$family"
            is Drills -> "drills:$family"
            is Drill -> "drill:$type:$family"
        }

    companion object {
        // The routes the lock card sends; an intent from another app may carry them too.
        fun fromRoute(route: String?): Screen? = when (route) {
            "categories" -> Categories
            "search" -> Search
            "settings" -> Settings()
            "schools" -> Schools
            "grammar" -> GrammarIndex
            "favorites" -> Words("M:fav")
            else -> when {
                route?.startsWith("report:") == true -> Detail(route.removePrefix("report:"), report = true)
                route?.startsWith("grammar:") == true -> fromGrammar(route.substringAfter(':'))
                else -> null
            }
        }

        // A link from a card or a grammar topic: a comparison, a word, a word of another deck, the
        // forms of a word or another topic.
        fun fromGrammar(id: String): Screen = when {
            id.startsWith("cmp:") -> Detail(id)
            id.startsWith("w:") -> Detail(id.drop(2))
            // A card of another deck, only looked at: "o:deck:key"; one of the current deck is a
            // card of it as any other.
            id.startsWith("o:") -> id.drop(2).let { Detail(it.substringAfter(':'), deck = it.substringBefore(':').takeIf { d -> d != Decks.current.id }) }
            id.startsWith("forms:") -> Forms(id.removePrefix("forms:"))
            else -> GrammarTopic(id)
        }

        // Also the screens that only the app itself opens.
        fun fromSaved(route: String): Screen? = when {
            route == "card" -> Card
            route == "settings:guide" -> Settings(lockGuide = true)
            route.startsWith("settings:") -> SettingsPage.entries.find { it.name == route.substringAfter(':') }?.let { Settings(page = it) }
            route == "help" -> Help
            route == "share" -> ShareApp
            route.startsWith("share:") -> ShareQr(route.removePrefix("share:"))
            route.startsWith("columns:") -> Columns(route.removePrefix("columns:"))
            route.startsWith("drills:") -> Drills(route.removePrefix("drills:"))
            route.startsWith("drill:") -> route.split(':', limit = 3).let { Drill(it[1], it[2]) }
            route.startsWith("list:") -> Words(route.removePrefix("list:"))
            route.startsWith("detail:") -> JSONObject(route.removePrefix("detail:")).let {
                Detail(it.getString("key"), deck = it.optString("deck").ifEmpty { null }, found = it.optString("found").ifEmpty { null })
            }
            route.startsWith("topic:") -> JSONObject(route.removePrefix("topic:")).let {
                GrammarTopic(it.getString("id"), found = it.optString("found").ifEmpty { null })
            }
            else -> fromRoute(route)
        }
    }
}

class AppActivity : ComponentActivity() {
    private val stack = mutableStateListOf<Screen>(Screen.Card)

    // Counts the times the lock card opened the starred cards over themselves: each time the
    // list starts afresh, without the rows unstarred the time before.
    private val favouritesReopened = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uprightOnPhonesOnly()
        enableEdgeToEdge()
        // The activity label is the short one for the launcher; recents get the full name.
        @Suppress("DEPRECATION")
        setTaskDescription(ActivityManager.TaskDescription(getString(R.string.app_name)))
        LockService.sync(this)
        WhatsNew.checkOnce(this)
        // A recreated activity (a turned screen, a new theme) has handled its intent already.
        if (savedInstanceState == null) {
            // A new stack, on the card. A tour the process kept from an activity gone before (its
            // task swept away while the service of the lock card kept the process) goes, not
            // done: left running, it would hold every other tour and the lock screen offer, and
            // come up over the next screen opened at its depth.
            Tours.close()
            Tours.disarm()
            handle(intent)
        } else {
            stack.clear()
            // A screen of an older version that this one has no more, the editor of Своя тема
            // ("theme") up to 2.14, is left out.
            stack.addAll(savedInstanceState.getStringArrayList(STACK)!!.mapNotNull { Screen.fromSaved(it) }.ifEmpty { listOf(Screen.Card) })
            favouritesReopened.intValue = savedInstanceState.getInt(REOPENED)
        }
        setContent {
            Prefs.version.intValue
            // A tour runs over the screen it came on, at the top of the stack: a route of the lock
            // card that puts another screen over it ends it first.
            ReciTheme(
                overlay = {
                    if (Tours.running.value?.depth == stack.size && Intro.showing.value != Intro.Show.PAIR) {
                        val top = stack.last()
                        val extra = remember(top, Repo.version.intValue, Repo.isLoaded) { tourExtra(top) }
                        TourOverlay(tourWord(), extra)
                    }
                },
            ) {
                if (!Repo.isLoaded) {
                    androidx.compose.material3.CircularProgressIndicator()
                    return@ReciTheme
                }
                if (Intro.showing.value == Intro.Show.PAIR) {
                    PairScreen({ startActivity(Intent(this, ImportActivity::class.java)) }) { Intro.choose(applicationContext, it) }
                    return@ReciTheme
                }
                // Each screen in the stack keeps its saveable state (tab, query, scroll)
                // until it is popped, so coming back from a card restores it.
                val holder = rememberSaveableStateHolder()
                val stateKey = { i: Int -> "$i:${stack[i]}" }
                // A screen the user opens gets its tour the first time.
                val go = { s: Screen ->
                    s.statName?.let { Telemetry.count("opened", it) }
                    stack.add(s)
                    Tours.open(tourOf(s), stack.size)
                }
                val back = {
                    Tours.disarm()
                    if (stack.size > 1) {
                        holder.removeState(stateKey(stack.lastIndex))
                        stack.removeAt(stack.lastIndex)
                    }
                    Unit
                }
                val home = { while (stack.size > 1) back() }
                BackHandler(enabled = stack.size > 1) { back() }
                val s = stack.last()
                // The decks other than the one learned are held while the search that looks in them
                // is on the stack, those of any direction, so that a change of it loads none again;
                // the deck of a card only looked at, while that card is: one the search found or a
                // tap on a word of the user's language opened (Lemmas.otherDeck).
                val held = buildSet<String> {
                    if (Screen.Search in stack) SearchCore.searchedDecks(Decks.searched, "", Decks.all).mapTo(this) { it.id }
                    stack.mapNotNullTo(this) { (it as? Screen.Detail)?.deck }
                    remove(Decks.current.id)
                }
                for (id in held) key(id) {
                    DisposableEffect(Unit) {
                        OtherDecks.hold(id, "search")
                        onDispose { OtherDecks.release(id, "search") }
                    }
                }
                val touring = Tours.running.value?.depth == stack.size
                TourTrigger(stack.size == 1, Repo.current(), busy = Intro.showing.value == Intro.Show.OFFER)
                // Under a tour the screen is a picture: TalkBack reads the tips only.
                CompositionLocalProvider(LocalTour provides true) {
                Box(Modifier.fillMaxSize().then(if (touring) Modifier.semantics { hideFromAccessibility() } else Modifier)) {
                holder.SaveableStateProvider(stateKey(stack.lastIndex)) {
                when (s) {
                    Screen.Card -> {
                        // The card tour shows its own card, as a new word, and leaves the
                        // user's where it was.
                        val demo = if (Tours.running.value?.id == Tours.CARD) Tours.demoWord() else null
                        val w = demo ?: Repo.current()
                        // Once per word shown: not again on the way back from a topic or the
                        // settings, and not under a tour or before the card tour.
                        var heard by rememberSaveable { mutableStateOf<String?>(null) }
                        // The card tour waits or runs: the card speaks after it.
                        val quiet = touring || Tours.holdsOffer(Prefs.tours, Tours.off)
                        LaunchedEffect(w?.key, quiet) {
                            if (w != null && w.key != heard && !quiet) {
                                heard = w.key
                                Speaker.autoSpeak(w)
                            }
                        }
                        CardScreen(
                            demo = demo,
                            // The strip on the statistics moves the card: it waits until the
                            // card tour is over.
                            quiet = quiet,
                            onNext = { Repo.step(1) },
                            onSearch = { go(Screen.Search) },
                            onSettings = { go(Screen.Settings()) },
                            onCategories = { go(Screen.Categories) },
                            onFavorites = { go(Screen.Words("M:fav")) },
                            onSchools = { go(Screen.Schools) },
                            onGrammar = { id -> go(if (id == null) Screen.GrammarIndex else Screen.fromGrammar(id)) },
                        )
                    }
                    Screen.Categories -> CategoriesScreen(openList = { go(Screen.Words(it)) }, back = back)
                    // The starred cards are a list of one's own: it is learnt on its own straight from the list.
                    is Screen.Words -> key(if (s.category == "M:fav") favouritesReopened.intValue else 0) {
                        WordListScreen(
                            s.category, open = { go(Screen.Detail(it)) }, back = back,
                            home = if (s.category == "M:fav") ({ home() }) else null,
                            choose = { go(Screen.Categories) },
                        )
                    }
                    Screen.Search -> SearchScreen(
                        open = { key, deck, q -> go(Screen.Detail(key, deck = deck, found = q)) },
                        openTopic = { id, q -> go(Screen.GrammarTopic(id, found = q)) },
                        back = back,
                    )
                    is Screen.Settings -> SettingsScreen(
                        lockGuide = s.lockGuide,
                        page = s.page,
                        openPage = { go(Screen.Settings(page = it)) },
                        openWord = { go(Screen.Detail(it)) },
                        openCategories = { go(Screen.Categories) },
                        openSchools = { go(Screen.Schools) },
                        openHelp = { go(Screen.Help) },
                        openShare = { go(Screen.ShareApp) },
                        showTours = {
                            Tours.showAgain()
                            home()
                        },
                        back = back,
                    )
                    Screen.Help -> HelpScreen(
                        showTours = {
                            Tours.showAgain()
                            home()
                        },
                        // «Показать на экране ›» of a section: its screen with its tour, done or
                        // not, asked for. The card is the one at the bottom of the stack.
                        show = { tour ->
                            if (tour == Tours.CARD) {
                                home()
                                Tours.start(Tours.CARD)
                            } else {
                                screenOf(tour)?.let {
                                    go(it)
                                    Tours.start(tour, stack.size)
                                }
                            }
                        },
                        back = back,
                    )
                    Screen.ShareApp -> ShareAppScreen(open = { go(Screen.ShareQr(it)) }, back = back)
                    is Screen.ShareQr -> ShareQrScreen(s.id, back)
                    is Screen.Columns -> ColumnsScreen(s.family, open = { go(Screen.Detail(it)) }, drills = { go(Screen.Drills(s.family)) }, back = back)
                    is Screen.Drills -> DrillsScreen(s.family, open = { go(Screen.Drill(it, s.family)) }, back = back)
                    is Screen.Drill -> DrillScreen(s.type, s.family, back)
                    Screen.Schools -> SchoolsScreen(back)
                    // A card of another deck links to cards of that deck, unless the link names
                    // the deck ("o:"): a word of the current deck's language on it.
                    is Screen.Detail -> DetailScreen(s.key, back, s.report, onFavorites = { go(Screen.Words("M:fav")) }, onSchools = { go(Screen.Schools) }, deck = s.deck, found = s.found) {
                        val next = Screen.fromGrammar(it)
                        go(if (s.deck != null && next is Screen.Detail && !it.startsWith("o:")) next.copy(deck = s.deck) else next)
                    }
                    Screen.GrammarIndex -> GrammarIndexScreen(
                        open = { go(Screen.GrammarTopic(it)) },
                        openCard = { go(Screen.Detail(it)) },
                        back = back,
                    )
                    // A topic the reference of this deck lacks (a route saved in another deck, a
                    // lock card of another reference) opens the index instead of an empty page.
                    is Screen.GrammarTopic -> if (Grammar.lacks(s.id)) {
                        LaunchedEffect(s) {
                            if (stack.last() == s) {
                                holder.removeState(stateKey(stack.lastIndex))
                                stack[stack.lastIndex] = Screen.GrammarIndex
                            }
                        }
                    } else {
                        GrammarTopicScreen(s.id, open = { go(Screen.GrammarTopic(it)) }, back = back, found = s.found)
                    }
                    is Screen.Forms -> FormsScreen(s.key, open = { go(Screen.GrammarTopic(it)) }, back = back)
                }
                }
                }
                }
                if (Intro.showing.value == Intro.Show.OFFER) {
                    LockOffer(onLater = Intro::later, onSetUp = {
                        Intro.setUp()
                        go(Screen.Settings(lockGuide = true))
                    })
                }
                WhatsNewDialog()
                CrashDialog()
            }
        }
    }

    // The tour of a screen, if it has one: not the settings that show the steps of the lock card.
    // The tour of the forms tells a tap on a case, which only the table of a noun has: on an
    // adjective or a verb it would wait for a target that never comes and end as missed.
    private fun tourOf(s: Screen): String? = when (s) {
        Screen.Categories -> Tours.CATEGORIES
        is Screen.Words -> if (s.category == "M:fav") Tours.FAVOURITES else Tours.LIST
        Screen.Search -> Tours.SEARCH
        Screen.GrammarIndex -> Tours.REFERENCE
        is Screen.GrammarTopic -> Tours.TOPIC
        is Screen.Forms -> if (Repo.word(s.key)?.let { Forms.of(it) } != null) Tours.FORMS else null
        is Screen.Settings -> if (s.page == SettingsPage.Root) Tours.SETTINGS else null
        else -> null
    }

    // The screen the help shows a tour on: for the tour of a list, the list of the first level,
    // which always has words with ticks.
    private fun screenOf(tour: String): Screen? = when (tour) {
        Tours.CATEGORIES -> Screen.Categories
        Tours.LIST -> Screen.Words("L" + Labels.levels.keys.first())
        Tours.FAVOURITES -> Screen.Words("M:fav")
        Tours.SEARCH -> Screen.Search
        Tours.REFERENCE -> Screen.GrammarIndex
        Tours.SETTINGS -> Screen.Settings()
        else -> null
    }

    // What a screen under a tour has, for the needs of its tips.
    private fun tourExtra(s: Screen): Set<String> = if (s is Screen.Words) listHas(s.category) else emptySet()

    // The card the tour of the card speaks of.
    private fun tourWord(): Word? {
        val current = Repo.current()
        return if (Tours.running.value?.id == Tours.CARD) Tours.demoWord() ?: current else current
    }

    override fun onStart() {
        super.onStart()
        // The icon of the season goes up each time the app comes on the screen: the process,
        // which the lock card keeps, may hold the activity for weeks. A switch that would close
        // this screen, opened through the launcher entry that goes off, waits till the user
        // leaves the app (onStop).
        if (!Season.closes(this, componentName)) Season.showIcon(this)
        Intro.check(this)
        sendStats()
        DictUpdate.check()
    }

    // Whether the app has started an activity since it came on the screen: a share sheet, a
    // browser, a picker of files, the settings of the phone. The user leaves the app for it, but
    // comes back to this screen.
    private var startedOwn = false

    @Deprecated("Deprecated in ComponentActivity")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        // Each start goes through here: startActivity, the launchers of activity results.
        startedOwn = true
        try {
            super.startActivityForResult(intent, requestCode, options)
        } catch (e: RuntimeException) {
            startedOwn = false
            throw e
        }
    }

    override fun onResume() {
        super.onResume()
        Repo.refreshLibrary()
        Speaker.refresh()
        startedOwn = false
    }

    // Whether the user has left the app as the screen stops: for the home screen (also by Back
    // on the card, of which the app hears nothing), the recent apps or another app. Not as the
    // screen of the phone goes off, as a call comes over the app, or under an activity the app
    // started (startActivityForResult) or one of another app in the same task, as the system
    // asks for a permission there.
    private fun userLeft(): Boolean {
        if (isChangingConfigurations || startedOwn) return false
        if (!getSystemService(PowerManager::class.java).isInteractive) return false
        if (getSystemService(AudioManager::class.java).mode > AudioManager.MODE_NORMAL) return false
        val tasks = getSystemService(ActivityManager::class.java).appTasks.mapNotNull { runCatching { it.taskInfo }.getOrNull() }
        @Suppress("DEPRECATION")
        val task = tasks.firstOrNull { (if (Build.VERSION.SDK_INT >= 29) it.taskId else it.id) == taskId } ?: return true
        return task.topActivity?.packageName.let { it == null || it == packageName }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            Intro.leftScreen()
        }
        // The user has left the app: now the icon of the season goes up also where that closes
        // this screen. Its task goes from the recent apps, and the app opens on the card next
        // time. Never while an activity the app started is over the screen: it would go with the
        // task, and Back would no longer come back to the app.
        if (userLeft()) Season.showIcon(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STACK, ArrayList(stack.map { it.route }))
        outState.putInt(REOPENED, favouritesReopened.intValue)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        // Before Android 12, Back on the card finishes the activity, and the recent apps start it
        // again with the intent that first opened it.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.getBooleanExtra("importStudy",false)) {
            Tours.close()
            Tours.disarm()
            stack.clear()
            stack.add(Screen.Card)
            return
        }
        val s = intent.getStringExtra(EXTRA_COLUMNS)?.let { Screen.Columns(it) } ?: Screen.fromRoute(intent.getStringExtra(EXTRA_ROUTE)) ?: return
        // A tour under way goes, not done: the screen the lock card asks for is not the one the
        // tour speaks of. It comes again on the card, or on the next visit to its screen.
        Tours.close()
        Tours.disarm()
        // The same word reported again from the lock card needs its form up again.
        if (stack.last() != s || (s is Screen.Detail && s.report)) stack.add(s)
        else if (s == Screen.Words("M:fav")) favouritesReopened.intValue++
    }

    companion object {
        const val EXTRA_ROUTE = "route"
        // From My decks: the family to study in columns.
        const val EXTRA_COLUMNS = "importColumns"
        private const val STACK = "stack"
        private const val REOPENED = "favouritesReopened"
    }
}
