package com.mackandall.jdvr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mackandall.jdvr.BuildConfig
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Library
import com.mackandall.jdvr.data.Prefs
import com.mackandall.jdvr.data.attempt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Settings: things set once for the whole app. Actions that belong to what's on screen (Record,
 * Keep, Skip…) stay on the screens. OK on a row steps through its choices.
 */
@Composable
fun SettingsScreen(
    entry: FocusRequester,
    libraries: List<Library> = emptyList(),
    // Straight to the menu's page (SageTV's Setup › Menu order).
    openMenuPage: Boolean = false,
    onSwitchServer: () -> Unit = {},
    // Settings › Problems › the list.
    onOpenProblems: () -> Unit = {},
) {
    val prefs = Jdvr.prefs
    var menuPage by remember { mutableStateOf(openMenuPage) }
    var cameBack by remember { mutableStateOf(false) }
    val menuButton = remember { FocusRequester() }
    var rowsPage by remember { mutableStateOf(false) }
    var rowsBack by remember { mutableStateOf(false) }
    val rowsButton = remember { FocusRequester() }
    if (rowsPage) {
        androidx.activity.compose.BackHandler {
            rowsPage = false
            rowsBack = true
        }
        HomeRowsSettings(libraries)
        return
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (rowsBack) rowsButton.tryFocus() }
    if (menuPage) {
        androidx.activity.compose.BackHandler {
            menuPage = false
            cameBack = true
        }
        MenuSettings(libraries)
        return
    }
    // Back from the Menu page: focus where it was opened from.
    androidx.compose.runtime.LaunchedEffect(Unit) { if (cameBack) menuButton.tryFocus() }
    // Sections by use, most-used first, with related ones as sub-headings. The jump row stays at
    // the top: ◄ ► along it, OK goes to that section's first option, ▲ from a section's first option
    // comes back to it, and Back from the list goes to it (Back again leaves Settings).
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val chips = remember { JumpSections.associate { it.first to FocusRequester() } }
    val firsts = remember { JumpSections.associate { it.first to FocusRequester() } }
    val tops = remember { mutableStateMapOf<String, Int>() }
    var viewport by remember { mutableStateOf(0) }
    var inRow by remember { mutableStateOf(false) }
    var jumpedTo by remember { mutableStateOf<String?>(null) }
    // The section on screen: the last whose heading is above the top third. At the page's end
    // (where a short section's heading can't reach the top): the one jumped to if its heading
    // shows, else About.
    val here by remember {
        derivedStateOf {
            if (scroll.maxValue in 1..scroll.value) {
                jumpedTo?.takeIf { (tops[it] ?: -1) >= scroll.value } ?: JumpSections.last().first
            } else {
                JumpSections.lastOrNull { (tops[it.first] ?: Int.MAX_VALUE) <= scroll.value + viewport / 3 }?.first ?: JumpSections.first().first
            }
        }
    }

    fun first(key: String): Modifier = Modifier.focusRequester(firsts.getValue(key)).focusProperties { up = chips.getValue(key) }

    fun jump(key: String) {
        jumpedTo = key
        scope.launch {
            // About has nothing to focus: the end of the page, the row keeps focus.
            if (key == "about") {
                scroll.animateScrollTo(scroll.maxValue)
            } else {
                // Focus first: the TV scrolls a focused row a third of the way down, so once that
                // has settled, bring the section's heading up under the row.
                firsts.getValue(key).tryFocus()
                delay(32)
                snapshotFlow { scroll.isScrollInProgress }.first { !it }
                scroll.animateScrollTo(tops[key] ?: 0)
            }
        }
    }
    androidx.activity.compose.BackHandler(enabled = !inRow) { chips.getValue(here).tryFocus() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp, top = 20.dp, end = 28.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Settings", color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Row(
                Modifier
                    .weight(1f)
                    .onFocusChanged { inRow = it.hasFocus }
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                JumpSections.forEachIndexed { i, (key, name) ->
                    JumpChip(
                        name = name,
                        marked = key == here,
                        modifier = Modifier.focusRequester(chips.getValue(key)).then(if (i == 0) Modifier.focusRequester(entry) else Modifier),
                    ) { jump(key) }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .onSizeChanged { viewport = it.height }
                .verticalScroll(scroll)
                .padding(start = 28.dp, top = 4.dp, end = 28.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            fun at(key: String): (Int) -> Unit = { tops[key] = it }
            Section("Home", at("home"))
            // Home's tiles: a preset, or each one On, Off or (two of them) Auto.
            val preset = prefs.homePreset()
            Options(
                label = "Home layout",
                help = "Calm: the last channel, what records next and new recordings, plus what's recording or needs attention only when there is some. Standard adds the weather. Everything shows every tile, the tuners too.",
                options =
                    Prefs.HOME_PRESETS.keys.map { k ->
                        Opt(
                            k,
                            when (k) {
                                Prefs.CALM -> "Calm"
                                Prefs.STANDARD -> "Standard"
                                Prefs.EVERYTHING -> "Everything"
                                else -> k
                            },
                        )
                    },
                selected = preset,
                otherLabel = "Your own",
                modifier = first("home"),
            ) { it?.let(prefs::applyHomePreset) }
            val webRows = !Jdvr.isNextPvr && prefs.homeRows == Prefs.ROWS_WEB
            if (!Jdvr.isNextPvr) {
                Options(
                    label = "Rows under the tiles",
                    help = "Like Jellyfin's web Home: its sections in the order set in the web client's Settings › Home (My media, Continue watching, Next up, Recently added in each library), less libraries left out of Latest there; new recordings get \"N new\" on the Recordings row. JDVR's own: New recordings under the tiles, then a Recently added row per library.",
                    options = listOf(Opt(Prefs.ROWS_WEB, "Like the web"), Opt(Prefs.ROWS_OWN, "JDVR's own")),
                    selected = prefs.homeRows,
                ) { prefs.changeHomeRows(it) }
            }
            if (webRows) {
                Choice(
                    label = "Home rows",
                    help = "Which of the web Home's rows show under the tiles (My media, Continue watching, Next up, Recently added in each library), and New recordings.",
                    value = "Choose…",
                    modifier = Modifier.focusRequester(rowsButton),
                ) { rowsPage = true }
            }
            Options(
                label = "Lists on Home",
                help = "Recording now, Recording next and Needs attention. Open with OK: each tile is one stop on the way down Home, outlined like the weather tile; OK goes into its list, Back (or moving off it) comes out. Move through lines: ▼ goes through every line of each list.",
                options = listOf(Opt(true, "Open with OK"), Opt(false, "Move through lines")),
                selected = prefs.homeListsWithOk,
            ) { prefs.changeHomeListsWithOk(it) }
            listOf(
                Triple("live", "Back to live", false),
                Triple("weather", "Weather tile", false),
                Triple("now", "Recording now", true),
                Triple("next", "Recording next", false),
                Triple("attention", "Needs attention", true),
                Triple("tuners", "Tuners and recordings drive", false),
            ).plus(
                // Following the web, New recordings and the rows are on their own page (Home rows…).
                if (webRows) emptyList() else listOf(Triple("fresh", "New recordings", false), Triple("libraries", "Recently added in each library", false)),
            ).forEach { (key, label, auto) ->
                val v = prefs.homeTile(key)
                Options(
                    label = label,
                    help =
                        if (key == "libraries") {
                            "A row per library under Home, newest first, like the web client's home page (▼ from New recordings). Choose which libraries below (a library holding the recordings folder repeats New recordings); ones hidden from the menu are left out."
                        } else if (auto) {
                            "Auto: only while there is something to show. The other tiles grow into the room it leaves."
                        } else {
                            "Turned off, the other tiles grow into the room it leaves."
                        },
                    options = if (auto) listOf(Opt(Prefs.ON, "On"), Opt(Prefs.AUTO, "Auto"), Opt(Prefs.OFF, "Off")) else listOf(Opt(Prefs.ON, "On"), Opt(Prefs.OFF, "Off")),
                    selected = if (v == Prefs.AUTO || v == Prefs.OFF) v else Prefs.ON,
                ) { prefs.changeHomeTile(key, it) }
                // Under the library rows' switch: which libraries get one.
                if (key == "libraries" && v != Prefs.OFF) {
                    libraries.filter { it.id.toString() !in prefs.hiddenLibraries }.inMenuOrder().forEach { lib ->
                        val id = lib.id.toString()
                        Options(
                            label = "   ${lib.name}",
                            help = "Its Recently added row on Home.",
                            options = listOf(Opt(true, "Row"), Opt(false, "No row")),
                            selected = id !in prefs.homeHiddenLibraries,
                        ) { if (it != (id !in prefs.homeHiddenLibraries)) prefs.toggleHomeLibrary(id) }
                    }
                }
            }
            // Music: only with a music library on the server.
            if (com.mackandall.jdvr.data.Music.available) {
                Options(
                    label = "Now playing (music)",
                    help = "A tile under the top row while music is queued: the cover (OK: the Music player), Previous, Play/Pause, Next, Stop, a bar to move through the song (OK, then ◄ ►), List (the queue, to pick a track) and Exit. Stop only stops; the tile goes when you press Exit or the last track ends.",
                    options = listOf(Opt(Prefs.AUTO, "Auto"), Opt(Prefs.OFF, "Off")),
                    selected = if (prefs.homeTile("music") == Prefs.OFF) Prefs.OFF else Prefs.AUTO,
                ) { prefs.changeHomeTile("music", it) }
                if (prefs.homeTile("music") != Prefs.OFF) {
                    Options(
                        label = "   Equalizer",
                        help = "The Now playing tile's LED bars: moving while the music plays, or still. Still uses less of the TV's processor.",
                        options = listOf(Opt(true, "Moving"), Opt(false, "Still")),
                        selected = prefs.musicEqualizer,
                    ) { prefs.changeMusicEqualizer(it) }
                    Options(
                        label = "   Queue on Home",
                        help = "List on the Now playing tile opens the queue under it: in one column with bigger text, or two with smaller. Auto: two, unless the TV's text size is large.",
                        options = listOf(Opt(Prefs.AUTO, "Auto"), Opt("1", "One column"), Opt("2", "Two columns")),
                        selected = prefs.musicQueueColumns,
                    ) { prefs.changeMusicQueueColumns(it) }
                    Options(
                        label = "   Close the queue after",
                        help = "The queue opened with List goes back to the slim tile by itself after this long with no key pressed in the tile (List or Back close it any time).",
                        options = listOf(Opt(60, "1 min"), Opt(120, "2 min"), Opt(0, "Never")),
                        selected = prefs.musicQueueClose,
                    ) { prefs.changeMusicQueueClose(it) }
                }
            }
            SubSection("Weather and calendar")
            Options(
                label = "Weather",
                help = "Today's weather and a sky to match behind Home (from Open-Meteo: only your town is sent).",
                options = listOf(Opt(true, "Shown"), Opt(false, "Off")),
                selected = prefs.weatherOn,
            ) { prefs.changeWeatherOn(it) }
            Options(
                label = "Temperature",
                help = "Degrees Fahrenheit or Celsius.",
                options = listOf(Opt(true, "°F"), Opt(false, "°C")),
                selected = prefs.fahrenheit,
            ) { prefs.changeFahrenheit(it) }
            TownRow()
            CalendarRows()
            Section("Guide", at("guide"))
            Options(
                label = "Programme details",
                help = "Below or above the guide (a band with the programme's picture, so the guide uses the full width), or beside it.",
                options = listOf(Opt(Prefs.BOTTOM, "Below the guide"), Opt(Prefs.TOP, "Above the guide"), Opt(Prefs.SIDE, "Beside the guide")),
                selected = prefs.guideInfo,
                modifier = first("guide"),
            ) { prefs.changeGuideInfo(it) }
            if (prefs.guideInfo == Prefs.SIDE) {
                Options(
                    label = "Details beside the guide",
                    help = "Which side of the grid the details go.",
                    options = listOf(Opt(Prefs.RIGHT, "On the right"), Opt(Prefs.LEFT, "On the left")),
                    selected = prefs.guideSide,
                ) { prefs.changeGuideSide(it) }
            }
            Options(
                label = "CH+ / CH− in the guide",
                help = "How far one press of Channel up or down (or Page up or down) moves through the channels. A screenful keeps the last row of the old page in sight.",
                options = Prefs.GUIDE_PAGE_ROWS.map { Opt(it, if (it == 0) "A screenful" else "$it channels") },
                selected = prefs.guidePageRows,
            ) { prefs.changeGuidePageRows(it) }
            Options(
                label = "Holding CH+ / CH−",
                help = "Speeds up: held down, it moves twice as far after about a second and four times as far after about two, for long channel lists.",
                options = listOf(Opt(false, "Steady"), Opt(true, "Speeds up")),
                selected = prefs.guideFastHold,
            ) { prefs.changeGuideFastHold(it) }
            Options(
                label = "Back in the guide",
                help = "Scrolled down the channels, Back first goes to the top channel at what's on now; Back again leaves the guide.",
                options = listOf(Opt(true, "To the top first"), Opt(false, "Leaves the guide")),
                selected = prefs.guideBackTop,
            ) { prefs.changeGuideBackTop(it) }
            Options(
                label = "OK on a programme on now",
                help = "Watch the channel: one press tunes it; hold OK (or press Menu) for its actions. Programmes later on still open their actions.",
                options = listOf(Opt(false, "Show its actions"), Opt(true, "Watch the channel")),
                selected = prefs.guideOkWatch,
            ) { prefs.changeGuideOkWatch(it) }
            Options(
                label = "Keep playing in the guide",
                help = "Back from live TV opens the guide with the channel still playing in the details picture. Off: the player stops, as before.",
                options = listOf(Opt(true, "On"), Opt(false, "Off")),
                selected = prefs.guideKeepPlaying,
            ) { prefs.changeGuideKeepPlaying(it) }
            if (prefs.guideKeepPlaying) {
                Options(
                    label = "Sound in the guide",
                    help = "While the channel plays in the guide's picture.",
                    options = listOf(Opt(Prefs.ON, "On"), Opt(Prefs.LOWER, "Lower"), Opt(Prefs.MUTE, "Mute")),
                    selected = prefs.guideSound,
                ) { prefs.changeGuideSound(it) }
                Options(
                    label = "Back in the guide while playing",
                    help = "Stop playing: the picture goes back to the programme's art and the tuner is freed. Full screen again: back to the channel (Back there stops it).",
                    options = listOf(Opt(Prefs.STOP, "Stop playing"), Opt(Prefs.FULL, "Full screen again")),
                    selected = prefs.guideBack,
                ) { prefs.changeGuideBack(it) }
            }
            Options(
                label = "Hours shown",
                help = "How much of the evening the guide spans. Wider guides fit more on screen with narrower cells; ⏪/⏩ or the Hours button in the guide change it too.",
                options = Prefs.GUIDE_HOURS.map { Opt(it, if (it == 2) "2 hours" else "$it hours") },
                selected = prefs.guideHours,
            ) { prefs.changeGuideHours(it) }
            Options(
                label = "Programme names",
                help = "In narrow cells: shortened to fit (“Law & Order: Special Victims Unit” → “L&O: SVU”), or cut off with “…”. The details always show the full title.",
                options = listOf(Opt(true, "Shorten to fit"), Opt(false, "Full names")),
                selected = prefs.guideShortNames,
            ) { prefs.changeGuideShortNames(it) }
            Options(
                label = "Rows",
                help = "How many channels fit on screen. Standard: about 4, each programme's title with its episode below. Medium: about 6, the same in shorter rows with a slimmer details band. Compact: about 8, the title alone. More of each when the details are beside the guide.",
                options = listOf(Opt(Prefs.ROWS_STANDARD, "Standard"), Opt(Prefs.ROWS_MEDIUM, "Medium"), Opt(Prefs.ROWS_COMPACT, "Compact")),
                selected = prefs.guideRows,
            ) { prefs.changeGuideRows(it) }
            Options(
                label = "Channel column",
                help = "What stands for each channel at the left of the guide. Number or logo alone makes the column narrower, with more room for programmes. A channel without a logo shows its name.",
                options = listOf(Opt(Prefs.CH_BOTH, "Number and logo"), Opt(Prefs.CH_NUMBER, "Number"), Opt(Prefs.CH_LOGO, "Logo")),
                selected = prefs.guideChannels,
            ) { prefs.changeGuideChannels(it) }
            Options(
                label = "New programmes",
                help = "A small green NEW on first-run programmes in the guide: a series episode the guide doesn't mark as a repeat, as Jellyfin's web guide shows New. How reliable it is depends on the guide data.",
                options = listOf(Opt(true, "Show NEW"), Opt(false, "Hide")),
                selected = prefs.guideNewBadge,
            ) { prefs.changeGuideNewBadge(it) }
            Options(
                label = "“[NEW]” in titles",
                help = "Some guide sources write “[NEW]” or “(New)” into programme titles. Remove takes the text out and marks the programme new instead. Takes effect as the guide loads again.",
                options = listOf(Opt(true, "Remove"), Opt(false, "Keep")),
                selected = prefs.guideRemoveNewText,
            ) { prefs.changeGuideRemoveNewText(it) }
            Options(
                label = "Recordings later",
                help = "A red tab at the end of a channel's row: how many of its recordings come after the hours shown, and when the next starts.",
                options = listOf(Opt(true, "Show"), Opt(false, "Hide")),
                selected = prefs.guideLaterTabs,
            ) { prefs.changeGuideLaterTabs(it) }
            Options(
                label = "Channel schedule",
                help = "◄ from what's on now stops on the channel's logo first (◄ again for the menu); OK there lists everything coming up on that channel, day by day. Off: ◄ from now goes straight to the menu.",
                options = listOf(Opt(true, "On the channel logo"), Opt(false, "Off")),
                selected = prefs.guideChannelSchedule,
            ) { prefs.changeGuideChannelSchedule(it) }
            Options(
                label = "Programme actions",
                help = "What OK on a programme opens (in the guide and in search): a panel on the right, ◄ back to the guide; or a card in the middle over the dimmed guide, like the other menus.",
                options = listOf(Opt(Prefs.DOCKED, "Docked on the right"), Opt(Prefs.FLOATING, "Floating")),
                selected = if (prefs.programActions == Prefs.FLOATING) Prefs.FLOATING else Prefs.DOCKED,
            ) { prefs.changeProgramActions(it) }
            Options(
                label = "Background art",
                help = "Rest on a programme and its picture fades in behind the guide, which turns see-through. Off keeps the plain dark guide.",
                options = listOf(Opt(0, "Off")) + (2..5).map { Opt(it, "After $it s") },
                selected = prefs.guideArtSeconds,
            ) { prefs.changeGuideArtSeconds(it) }
            Section("Live TV", at("live"))
            LiveTvSettings(first("live"))
            SubSection("Picture in picture")
            Options(
                label = "Corner",
                help = "Where the second picture sits over live TV (OK › Picture in the player).",
                options = listOf(Opt("br", "Bottom right"), Opt("tr", "Top right"), Opt("bl", "Bottom left"), Opt("tl", "Top left")),
                selected = prefs.pipCorner,
            ) { prefs.changePipCorner(it) }
            Options(
                label = "Size",
                help = "How big the second picture is.",
                options = listOf(Opt(Prefs.SMALL, "Small"), Opt(Prefs.MEDIUM, "Medium"), Opt(Prefs.LARGE, "Large")),
                selected = prefs.pipSize,
            ) { prefs.changePipSize(it) }
            Options(
                label = "Border",
                help = "A light border round the small live pictures: the second picture here and the channel playing on in the guide.",
                options = listOf(Opt(Prefs.OFF_BORDER, "Off"), Opt(Prefs.THIN_BORDER, "Thin"), Opt(Prefs.MEDIUM_BORDER, "Medium")),
                selected = prefs.pictureBorder,
            ) { prefs.changePictureBorder(it) }
            Options(
                label = "Hold OK in live TV",
                help = "With a second picture open, holding OK swaps the two pictures; the sound follows the big one. Off: holding OK is just a press.",
                options = listOf(Opt(true, "Swap the pictures"), Opt(false, "Off")),
                selected = prefs.holdOkSwap,
            ) { prefs.changeHoldOkSwap(it) }
            SubSection("Multiview")
            Options(
                label = "Pictures made by",
                help = "Several channels at once (OK › Multiview in live TV). This TV: a player per picture, for TVs strong enough (a Shield plays 4). Server: JellyDVR Live combines the channels on the server's GPU into one stream, so even a small stick shows 4. Automatic: the server for every TV but a Shield, when the server can.",
                options = listOf(Opt(Prefs.MV_AUTO, "Automatic"), Opt(Prefs.MV_TV, "This TV"), Opt(Prefs.MV_SERVER, "Server")),
                selected = prefs.multiviewMode,
            ) { prefs.changeMultiviewMode(it) }
            Options(
                label = "Most pictures on this TV",
                help = "When this TV makes the pictures itself. Automatic: 4 on a Shield, 2 on other TVs (an onn stick can't decode more). Raise it if your TV keeps up; lower it if pictures stutter.",
                options = listOf(Opt(0, "Automatic"), Opt(2, "2"), Opt(3, "3"), Opt(4, "4")),
                selected = prefs.multiviewMax,
            ) { prefs.changeMultiviewMax(it) }
            Section("Recordings", at("recordings"))
            Options(
                label = "Record series",
                help = "Show the series options first (which episodes, which channel, padding, how many to keep), or set it up straight away with the server's defaults.",
                options = listOf(Opt(true, "Show the options first"), Opt(false, "Set it up straight away")),
                selected = prefs.seriesOptionsFirst,
                modifier = first("recordings"),
            ) { prefs.changeSeriesOptionsFirst(it) }
            Options(
                label = "More seasons on the server",
                help = "On a recorded show's page, below its recordings: every season of the show on the server (TV library included). OK opens the show at that season.",
                options = listOf(Opt(true, "On"), Opt(false, "Off")),
                selected = prefs.moreSeasons,
            ) { prefs.changeMoreSeasons(it) }
            Options(
                label = "Banner view: beside the list",
                help = "Recorded Shows' Banner view (View: Banners): the focused show's wide picture with its facts in a grid, or its poster with the facts beside it.",
                options = listOf(Opt(Prefs.WIDE, "Wide picture"), Opt(Prefs.POSTER, "Poster")),
                selected = prefs.bannerPanel,
            ) { prefs.changeBannerPanel(it) }
            Options(
                label = "Banner view: focus",
                help = "Moves down the list as you go, or stays in the middle of the screen while the list scrolls past it.",
                options = listOf(Opt(Prefs.MOVES, "Moves"), Opt(Prefs.MIDDLE, "Stays in the middle")),
                selected = prefs.bannerFocus,
            ) { prefs.changeBannerFocus(it) }
            Options(
                label = "Banner view: focus outline",
                help = "The line around the focused banner. None: the focused banner is shown only by being taller and brighter than the others.",
                options = listOf(Opt(3, "Thick"), Opt(1, "Thin"), Opt(0, "None")),
                selected = prefs.bannerOutline,
            ) { prefs.changeBannerOutline(it) }
            Options(
                label = "Banner view: motion",
                help = "How banners grow as focus moves. Quick: a short grow and no zoom. None: instant, the fastest on a slow TV (an onn stick). Smooth: a longer grow, a slight zoom and a slow fade of the background.",
                options = listOf(Opt(Prefs.QUICK, "Quick"), Opt(Prefs.NONE_MOTION, "None"), Opt(Prefs.SMOOTH, "Smooth")),
                selected = prefs.bannerMotion,
            ) { prefs.changeBannerMotion(it) }
            Options(
                label = "Banner view: pictures",
                help = "Each banner is made from the show's backdrop with its logo on top, which every show with artwork has and stays sharp. Or use the show's own banner picture where it has one (fewer shows have one, and it's smaller).",
                options = listOf(Opt(false, "Backdrop and logo"), Opt(true, "Show's own banner")),
                selected = prefs.bannerOwnArt,
            ) { prefs.changeBannerOwnArt(it) }
            Options(
                label = "Commercials",
                help = "Found by Comskip, also while a programme is still recording.",
                options = SkipOptions,
                selected = prefs.commercialSkip,
            ) { prefs.changeCommercialSkip(it) }
            Options(
                label = "Intros, recaps and previews",
                help = "Found by Intro Skipper.",
                options = SkipOptions,
                selected = prefs.introSkip,
            ) { prefs.changeIntroSkip(it) }
            Options(
                label = "Progress bar",
                help = "The watched part of the player's bar. Silver keeps it apart from the amber commercial marks; a white tick shows where you are.",
                options = listOf(Opt(true, "Silver"), Opt(false, "Theme colour")),
                selected = prefs.progressSilver,
            ) { prefs.changeProgressSilver(it) }
            // NextPVR has no problems list (JellyDVR Schedule's alerts), so nothing to set there.
            if (!Jdvr.isNextPvr) {
                SubSection("Problems")
                // Failed or short recordings, a stuck tuner, a full drive: how they reach this TV.
                val serverWay = if (OpenProblems.serverPopup) "pop up" else "quiet"
                Options(
                    label = "Show problems",
                    help =
                        "Pop up: a window when the app opens or wakes. Quiet: no window; a count on Problems in the menu, " +
                            "a mark on the left edge of the screen and the Needs attention tile on Home. Silent: nothing shows; " +
                            "they're still listed below. Each TV keeps its own choice.",
                    options =
                        listOf(
                            Opt("", "As the server says ($serverWay)"),
                            Opt(Prefs.PROBLEMS_POPUP, "Pop up"),
                            Opt(Prefs.PROBLEMS_QUIET, "Quiet"),
                            Opt(Prefs.PROBLEMS_SILENT, "Silent"),
                        ),
                    selected = prefs.problemsShow,
                ) { prefs.changeProblemsShow(it) }
                if (OpenProblems.mode == Prefs.PROBLEMS_QUIET) {
                    Options(
                        label = "Failed recordings",
                        help = "When nothing at all was recorded: still pop up a window (and a banner while watching, if the server allows it), or only count it like the rest.",
                        options = listOf(Opt(false, "Count only"), Opt(true, "Still pop up")),
                        selected = prefs.problemsPopupFailed,
                    ) { prefs.changeProblemsPopupFailed(it) }
                }
                Choice(
                    label = "Problems list",
                    help = "Every open problem and what cleared this week.",
                    value = if (OpenProblems.count > 0) "${OpenProblems.count} open · Open…" else "Open…",
                ) { onOpenProblems() }
            }
            Section("Playback", at("playback"))
            Options(
                label = "Playback bar",
                help = "The bar under live TV and recordings: edge to edge, or floating in the middle. Small and Medium keep the main buttons and put the rest (stop, picture in picture, Multiview…) behind ⋯ More; Large keeps them all.",
                options = listOf(Opt(Prefs.FULL, "Full width"), Opt(Prefs.LARGE, "Large"), Opt(Prefs.MEDIUM, "Medium"), Opt(Prefs.SMALL, "Small")),
                selected = prefs.playbackBar,
                modifier = first("playback"),
            ) { prefs.changePlaybackBar(it) }
            Options(
                label = "Subtitles",
                help = "Closed captions or subtitles when something starts, if it has any. The player's Subtitles button switches them any time.",
                options = listOf(Opt(Prefs.ON, "On when available"), Opt(Prefs.OFF, "Off")),
                selected = if (prefs.subtitles == Prefs.ON) Prefs.ON else Prefs.OFF,
            ) { prefs.changeSubtitles(it) }
            Options(
                label = "Teletext colours",
                help = "Teletext subtitles (Australia, Europe) can put each speaker in a colour; yellow and green are hard to read on a bright picture. White shows every line white on a black box.",
                options = listOf(Opt(false, "White"), Opt(true, "Broadcast colours")),
                selected = prefs.teletextColours,
            ) { prefs.changeTeletextColours(it) }
            Options(
                label = "Info box at the top",
                help = "While live TV, a recording, a show or a movie plays: what it is, when it aired, and what's next, at the top whenever the info bar shows. The player's Info button opens the full details either way.",
                options = listOf(Opt(true, "On"), Opt(false, "Off")),
                selected = prefs.infoBoxTop,
            ) { prefs.changeInfoBoxTop(it) }
            Options(
                label = "Up next",
                help = "Near the end of a show's recording or archive episode, a card in the bottom right names the next one: from the credits mark if there is one, else from just before the last commercial break, else from near the end of the file.",
                options = listOf(Opt(true, "On"), Opt(false, "Off")),
                selected = prefs.upNext,
            ) { prefs.changeUpNext(it) }
            if (prefs.upNext) {
                Options(
                    label = "   Play next automatically",
                    help = "The card counts down, then plays the next episode, skipping the last commercials and the padding. OK plays it now, Back hides the card.",
                    options = listOf(5, 10, 15, 20, 30).map { Opt(it, "After $it s") } + Opt(0, "No, wait for OK"),
                    selected = prefs.upNextCountdown,
                ) { prefs.changeUpNextCountdown(it) }
                Options(
                    label = "   Show it before the last break",
                    help = "A recording's credits run just before its last commercial break: the card shows this long before the break.",
                    options = listOf(20, 30, 40, 60, 90).map { Opt(it, "$it s") },
                    selected = prefs.upNextBeforeBreak,
                ) { prefs.changeUpNextBeforeBreak(it) }
                Options(
                    label = "   Show it before the end",
                    help = "For a file without commercial marks (a cut archive, or one never scanned): this long before its end.",
                    options = listOf(30, 45, 60, 90, 120).map { Opt(it, "$it s") },
                    selected = prefs.upNextBeforeEnd,
                ) { prefs.changeUpNextBeforeEnd(it) }
                Options(
                    label = "   Missing episodes",
                    help = "When the next recorded episode isn't the next one (S4:E13 never recorded), the card says so. Play on counts down to it anyway; Wait asks for OK.",
                    options = listOf(Opt(true, "Play on"), Opt(false, "Wait for OK")),
                    selected = prefs.upNextSkipGaps,
                ) { prefs.changeUpNextSkipGaps(it) }
                Options(
                    label = "   Still watching?",
                    help = "After this many episodes in a row played with no key pressed, ask before playing another, so a show doesn't play all night.",
                    options = listOf(2, 3, 4, 5).map { Opt(it, "After $it episodes") } + Opt(0, "Never ask"),
                    selected = prefs.stillWatchingAfter,
                ) { prefs.changeStillWatchingAfter(it) }
            }
            Options(
                label = "Keep the screen on while paused",
                help = "How long this TV stays awake with live TV, a recording or a movie paused. After that it follows the TV's own screensaver and sleep settings, and live TV stops when the TV sleeps. Always: a still picture stays up for as long as it's paused.",
                options = listOf(Opt(0, "Off"), Opt(60, "1 hour"), Opt(240, "4 hours"), Opt(Prefs.AWAKE_ALWAYS, "Always")),
                selected = prefs.pauseAwakeMinutes,
            ) { prefs.changePauseAwakeMinutes(it) }
            Options(
                label = "Keep a speaker on",
                help = "Some Bluetooth speakers and soundbars switch themselves off after a while with no sound. Play a faint low sound for a second after this long without any, to keep them on.",
                options = listOf(Opt(0, "Off"), Opt(5, "Every 5 minutes"), Opt(10, "Every 10 minutes")),
                selected = prefs.speakerNudgeMinutes,
            ) { prefs.changeSpeakerNudgeMinutes(it) }
            if (prefs.speakerNudgeMinutes > 0) {
                Options(
                    label = "Speaker sound plays",
                    help = "While paused: only with something paused and the screen on. Whenever JDVR is open: also in menus, the guide and anywhere else nothing is playing, as long as JDVR is on screen.",
                    options = listOf(Opt(false, "While paused"), Opt(true, "Whenever JDVR is open")),
                    selected = prefs.speakerNudgeAnywhere,
                ) { prefs.changeSpeakerNudgeAnywhere(it) }
            }
            if (com.mackandall.jdvr.data.Music.available) {
                SubSection("Music")
                Options(
                    label = "Music backgrounds",
                    help = "Behind an album, an artist and Now playing: the artist's picture from Jellyfin (fanart, faded in at the top right; their name logo on their page), else the cover blurred. Blurred cover only, or Off for the plain page.",
                    options = listOf(Opt("fanart", "Artist fanart"), Opt("cover", "Blurred cover only"), Opt("off", "Off")),
                    selected = prefs.musicBackgrounds,
                ) { prefs.changeMusicBackgrounds(it) }
                Options(
                    label = "Recently played: a track picked plays",
                    help = "OK on a track in Music's Recently played: its album from that track (a single: then more by the same artist), or the Recently played list from that track down. Play all and Shuffle always play the list.",
                    options = listOf(Opt("album", "Its album"), Opt("list", "The list from there")),
                    selected = prefs.musicPickPlays,
                ) { prefs.changeMusicPickPlays(it) }
                Options(
                    label = "Recently played shows",
                    help = "How far back Music's Recently played goes. Nothing played that recently: the latest 50 tracks.",
                    options = listOf(Opt(7, "1 week"), Opt(14, "2 weeks"), Opt(30, "1 month"), Opt(0, "Everything")),
                    selected = prefs.musicPlayedDays,
                ) { prefs.changeMusicPlayedDays(it) }
                Options(
                    label = "When the queue ends",
                    help = "Keep going: on the last track, Jellyfin's Instant Mix from it is added (songs with the same genres and artist), like a radio. Stop: the music and Home's Now playing tile end with the last track.",
                    options = listOf(Opt(false, "Stop"), Opt(true, "Keep going")),
                    selected = prefs.musicKeepPlaying,
                ) { prefs.changeMusicKeepPlaying(it) }
            }
            Section("Menu", at("menu"))
            Choice(
                label = "Menu entries",
                help = "Their order, which are shown, the Libraries group, where Settings, Sign out and Exit go, and the icons beside them.",
                value = "Arrange…",
                modifier = first("menu").focusRequester(menuButton),
            ) { menuPage = true }
            Options(
                label = "Open on",
                help = "The screen JDVR shows when it starts. Home if the one picked is hidden from the menu.",
                options = listOf(Opt("home", "Home"), Opt("guide", "Guide"), Opt("livetv", "Live TV"), Opt("recorded", "Recorded Shows")),
                selected = prefs.startScreen,
            ) { prefs.changeStartScreen(it) }
            Options(
                label = "Navigation sounds",
                help = "Android TV's own ticks as you move and press OK, as on the TV's home screen. They follow the TV's System sounds (Settings › Device preferences › Sound on the TV); never over a picture.",
                options = listOf(Opt(true, "Follow the TV"), Opt(false, "Off")),
                selected = prefs.navSounds,
            ) { prefs.changeNavSounds(it) }
            Options(
                label = "Hold OK on a poster or episode",
                help = "Off: holding OK is just a press. Quick actions: play, from the start, details, mark watched, and for recordings favourites, archive and delete. The Menu key, where the remote has one, does the same.",
                options = listOf(Opt(Prefs.HOLD_OFF, "Off"), Opt(Prefs.HOLD_MENU, "Quick actions menu"), Opt(Prefs.HOLD_DETAILS, "Details page")),
                selected = if (prefs.holdOk == Prefs.HOLD_MENU || prefs.holdOk == Prefs.HOLD_DETAILS) prefs.holdOk else Prefs.HOLD_OFF,
            ) { prefs.changeHoldOk(it) }
            Section("Appearance", at("appearance"))
            // OK on Theme opens the gallery (Gemstone's colours are on its card there).
            var gallery by remember { mutableStateOf(false) }
            Options(
                label = "Theme",
                help = "The colours of the whole app. Ode to Emby's Apple is light: frosted panels on a soft backdrop. Paper and Daylight are light and plain. SageTV keeps SageTV's navy glow and glossy blue selection; Gemstone Glass has see-through glass panels and selection.",
                options = Palettes.map { Opt(it.key, it.name + if (it.style == UiStyle.Gem) " · ${gemFor(prefs.gem).name}" else "") },
                selected = paletteFor(prefs.theme).key,
                modifier = first("appearance"),
                onOpen = { gallery = true },
            ) { prefs.changeTheme(it) }
            if (gallery) ThemeGallery(onDismiss = { gallery = false })
            // Also under Menu: the same setting, kept per theme.
            IconStripOption()
            if (paletteFor(prefs.theme).let { it.light && it.wash }) {
                Options(
                    label = "Backdrop",
                    help = "The soft colour behind the screens.",
                    options = Washes.map { Opt(it.key, it.name) },
                    selected = washFor(prefs.wash).key,
                ) { prefs.changeWash(it) }
            }
            Options(
                label = "See-through pop-ups",
                help = "How much of the picture shows through what opens over it: the programme panel, the live TV and recording bars and their questions, Up Next, the mini guide and favourites. Strong is as far as it goes, so text stays readable over a busy picture.",
                options = listOf(Opt(Prefs.OFF, "Off"), Opt(Prefs.LIGHT, "Light"), Opt(Prefs.MEDIUM, "Medium"), Opt(Prefs.STRONG, "Strong")),
                selected = prefs.seeThrough,
            ) { prefs.changeSeeThrough(it) }
            Options(
                label = "Programme panel",
                help = "How a programme's panel is laid out (the guide, search and live TV's info). Picture on top: its picture above the titles, as tall as the buttons leave room for. Picture beside: the picture with the channel, time and description beside one column of buttons.",
                options = listOf(Opt(Prefs.CLASSIC, "Titles and buttons"), Opt(Prefs.TOP, "Picture on top"), Opt(Prefs.SIDE, "Picture beside")),
                selected = prefs.panelLayout,
            ) { prefs.changePanelLayout(it) }
            Options(
                label = "Details page buttons",
                help = "The buttons on a recording's or a movie's details page (Play, Re-record, Other airings…). Icons: one size, the icon alone; the focused button's name shows over it, so you can see what it does before pressing OK.",
                options = listOf(Opt(false, "Icons and names"), Opt(true, "Icons only")),
                selected = prefs.iconButtons,
            ) { prefs.changeIconButtons(it) }
            Section("Server", at("server"))
            Choice(
                label = "Server",
                help = "The servers signed in to before are remembered: pick one to go back to it without signing in, or add another.",
                value = (if (Jdvr.isNextPvr) "NextPVR – " else "Jellyfin – ") + (Jdvr.servers.firstOrNull { Jdvr.isCurrent(it) }?.name ?: Jdvr.session.serverUrl ?: "?") + " · Switch…",
                modifier = first("server"),
            ) { onSwitchServer() }
            // The server features are Jellyfin plugins; NextPVR has none of them.
            if (!Jdvr.isNextPvr) {
                SubSection("Server features")
                ServerFeaturesList()
            }
            Section("About", at("about"))
            Text(
                "JDVR ${BuildConfig.VERSION_NAME} · " +
                    if (Jdvr.isNextPvr) {
                        "signed in with the PIN to NextPVR at ${Jdvr.session.serverUrl ?: "?"}"
                    } else {
                        "signed in as ${Jdvr.session.userName ?: "?"} on ${Jdvr.session.serverUrl ?: "?"}"
                    },
                color = Jc.Muted,
                fontSize = 15.sp,
            )
        }
    }
}

/** Settings › Live TV: what ▲ and OK do over the picture, and the favourites bar. */
@Composable
private fun LiveTvSettings(firstModifier: Modifier) {
    val prefs = Jdvr.prefs
    Options(
        label = "▲ over live TV",
        help = "Next channel: ▲ goes up a channel, as CH+ does. Favourites bar: ▲ opens a row of your favourite channels across the top, with what's on now (also on the Favourites button under OK); ▲ again changes between favourites and recent channels. Nothing: ▲ only shows the info bar. CH+ and CH− change channel whatever this says.",
        options = listOf(Opt(Prefs.UP_CHANNEL, "Next channel"), Opt(Prefs.UP_FAVOURITES, "Favourites bar"), Opt(Prefs.UP_NOTHING, "Nothing")),
        selected = prefs.liveUp,
        modifier = firstModifier,
    ) { prefs.changeLiveUp(it) }
    Options(
        label = "Changing channel behind live",
        help = "When you've paused or rewound more than a minute, changing channel first asks whether to leave that place behind. Change at once: no question.",
        options = listOf(Opt(true, "Ask first"), Opt(false, "Change at once")),
        selected = prefs.askBehindLive,
    ) { prefs.changeAskBehindLive(it) }
    Options(
        label = "OK while watching",
        help = "What OK does over live TV. Pauses: one press pauses, another resumes, and holding OK opens the controls (with Full or Slim with buttons they open when you pause). With a second picture open and Hold OK swapping them, OK opens the controls.",
        options = listOf(Opt(false, "Opens the controls"), Opt(true, "Pauses")),
        selected = prefs.okPauses,
    ) { prefs.changeOkPauses(it) }
    Options(
        label = "OK twice",
        help = "Two quick presses of OK go back to the channel watched before; twice again comes back. With this on, one press waits a moment (less than half a second) before it acts, to be sure it isn't two.",
        options = listOf(Opt(false, "Off"), Opt(true, "Last channel")),
        selected = prefs.okTwiceLast,
    ) { prefs.changeOkTwiceLast(it) }
    Options(
        label = "Pause and seek display",
        help = "What shows when you pause, rewind or skip ahead in live TV. Full: the whole info bar. Slim: one strip, so more of the picture shows; OK while it plays opens the full controls. Slim with buttons: OK opens the strip with the controls in one row, and pausing there keeps it small (for remotes without a Pause key).",
        options = listOf(Opt(Prefs.PAUSE_FULL, "Full"), Opt(Prefs.PAUSE_SLIM, "Slim"), Opt(Prefs.PAUSE_BUTTONS, "Slim with buttons")),
        selected = prefs.pauseDisplay,
    ) { prefs.changePauseDisplay(it) }
    Options(
        label = "Still watching?",
        help = "On this TV, after this long with no button pressed while live TV plays (full screen, in the guide or Multiview), JDVR asks “Still watching?” as the next programme starts, never in the middle of one (at most an hour later). Any button keeps watching; with no answer in 2 minutes it stops, so a TV switched off with JDVR still playing frees its tuner. Recordings carry on either way. Never: for a TV meant to play nonstop.",
        options = listOf(2, 3, 4, 6).map { Opt(it, "After $it hours") } + Opt(0, "Never ask"),
        selected = prefs.liveStillWatchingHours,
    ) { prefs.changeLiveStillWatchingHours(it) }
    if (!Jdvr.isNextPvr) {
        Options(
            label = "How channels start",
            help = "Quickest: the channel plays straight from the server's stream while the server makes a copy for pause and rewind. When the server can't share a channel's stream (an IPTV tuner without “Allow stream sharing”, or a source it can't share), that would open the source twice, so those channels play the server's copy alone, as Jellyfin's own apps do; so does a channel whose stream this TV couldn't read. Through the server: every channel plays the server's copy alone. Slower to tune; try it if a source's channels won't start.",
            options = listOf(Opt(false, "Quickest"), Opt(true, "Through the server")),
            selected = prefs.liveViaServerCopy,
        ) { prefs.changeLiveViaServerCopy(it) }
    }
    Options(
        label = "Favourites bar, no favourites yet",
        help = "Until there are favourite channels, the bar shows the channels watched lately, or only the place to add the channel playing.",
        options = listOf(Opt(Prefs.RECENT, "Recent channels"), Opt(Prefs.NONE, "Nothing")),
        selected = if (prefs.favouritesFallback == Prefs.NONE) Prefs.NONE else Prefs.RECENT,
    ) { prefs.changeFavouritesFallback(it) }
    if (Jdvr.isNextPvr) {
        // NextPVR has no favourite channels: a channel group holds them.
        var groups by remember { mutableStateOf<List<String>>(emptyList()) }
        var canChange by remember { mutableStateOf<Boolean?>(null) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            groups = com.mackandall.jdvr.data.attempt { Jdvr.backend.channelGroups() } ?: emptyList()
            canChange = com.mackandall.jdvr.data.attempt { Jdvr.backend.canChangeFavourites() } ?: false
        }
        val group = prefs.favouritesGroup
        // Not "All Channels": every channel isn't a favourite.
        val choices = (listOf(Prefs.FAVOURITES_GROUP) + groups.filterNot { it.startsWith("All", ignoreCase = true) } + group).distinct()
        val status =
            when (canChange) {
                null -> ""
                true -> " JDVR can add and take out favourites on this server (the bar's last place, or a channel's schedule in the guide); a group not there yet is made with the first one."
                false -> " This server lets JDVR read the group but not change it: add channels to it in NextPVR's web page (channel groups). To change favourites from JDVR, stop NextPVR, change <PinLoginAllowSettings>false</PinLoginAllowSettings> to true in its config.xml (under <WebServer>), start it again and sign in to it again here. That lets every PIN sign-in change NextPVR's settings."
            }
        Options(
            label = "Favourites group",
            help = "NextPVR has no favourite channels of its own: the channels in this channel group are the favourites." + (if (group !in groups) " There's no “$group” group on the server yet." else "") + status,
            options = choices.map { Opt(it, if (it in groups) it else "$it (not made yet)") },
            selected = group,
        ) { prefs.changeFavouritesGroup(it) }
    }
}

private val SkipOptions = listOf(Opt(Prefs.ASK, "Ask (show a Skip button)"), Opt(Prefs.AUTO, "Skip automatically"), Opt(Prefs.OFF, "Don't skip"))

/** Settings' sections, in the jump row's order: key and name. */
private val JumpSections =
    listOf(
        "home" to "Home",
        "guide" to "Guide",
        "live" to "Live TV",
        "recordings" to "Recordings",
        "playback" to "Playback",
        "menu" to "Menu",
        "appearance" to "Appearance",
        "server" to "Server",
        "about" to "About",
    )

/** A section's heading; [onTop] hears where it sits on the page (for the jump row). */
@Composable
private fun Section(
    title: String,
    onTop: ((Int) -> Unit)? = null,
) {
    Text(
        title.uppercase(),
        color = Jc.Muted,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        modifier =
            Modifier
                .padding(top = 12.dp)
                .then(if (onTop != null) Modifier.onGloballyPositioned { onTop(it.positionInParent().y.toInt()) } else Modifier),
    )
}

/** A group inside a section (Weather and calendar under Home, Problems under Recordings…). */
@Composable
private fun SubSection(title: String) {
    Text(title, color = Jc.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
}

/** One name in the jump row; [marked] is the section on screen. */
@Composable
private fun JumpChip(
    name: String,
    marked: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Jc.Panel,
                focusedContainerColor = Jc.FocusFill,
                contentColor = if (marked) Jc.Text else Jc.Muted,
                focusedContentColor = Jc.Text,
            ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Column(Modifier.padding(start = 11.dp, end = 11.dp, top = 6.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Box(
                Modifier
                    .padding(top = 3.dp)
                    .width(18.dp)
                    .height(3.dp)
                    .background(if (marked) Jc.Focus else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(2.dp)),
            )
        }
    }
}

@Composable
private fun Choice(
    label: String,
    help: String,
    value: String,
    modifier: Modifier = Modifier,
    // Shown before the value (the menu icons' sample).
    preview: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(0.8f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel, focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(help, color = Jc.Muted, fontSize = 14.sp)
            }
            preview?.let {
                Row(Modifier.padding(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { it() }
            }
            Text(value, color = Jc.Focus, fontSize = 16.sp, modifier = Modifier.width(260.dp))
        }
    }
}

/**
 * The weather's town: OK on the box opens the on-screen keyboard to type it, Find (or the
 * keyboard's Done) looks it up and keeps the best match. The box only takes typing after OK, so
 * moving past it doesn't pop the keyboard up (which would then take the arrow keys).
 */
@Composable
private fun TownRow() {
    val prefs = Jdvr.prefs
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    // Typing ends when the box loses focus, but only once it has had it (it starts unfocused).
    var hadFocus by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val field = remember { FocusRequester() }
    val box = remember { FocusRequester() }

    fun find() {
        val q = text.trim()
        if (q.isEmpty()) return
        scope.launch {
            note =
                attempt {
                    com.mackandall.jdvr.data.Weather
                        .find(q)
                }?.let {
                    prefs.changeWeatherPlace(it)
                    text = ""
                    "Weather for ${it.name}"
                } ?: "Couldn't find \"$q\" (check the spelling, or add the state: Springfield, IL)"
        }
    }
    Column(Modifier.fillMaxWidth(0.8f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Town: " + (prefs.weatherPlace?.name ?: "not set"), color = Jc.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val boxLook =
                Modifier
                    .border(BorderStroke(2.dp, if (editing) Jc.Focus else Jc.Line), RoundedCornerShape(10.dp))
                    .background(Jc.Panel2, RoundedCornerShape(10.dp))
            if (!editing) {
                Surface(
                    onClick = {
                        hadFocus = false
                        editing = true
                    },
                    modifier = Modifier.weight(1f).focusRequester(box),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel2, focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
                    border = ClickableSurfaceDefaults.border(border = Border(BorderStroke(2.dp, Jc.Line)), focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                ) {
                    Text(text.ifEmpty { "Town, e.g. Atlanta or Springfield, IL (OK to type)" }, color = if (text.isEmpty()) Jc.Muted else Jc.Text, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp))
                }
            } else {
                androidx.compose.foundation.text.BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle =
                        androidx.compose.ui.text
                            .TextStyle(color = Jc.Text, fontSize = 16.sp),
                    cursorBrush =
                        androidx.compose.ui.graphics
                            .SolidColor(Jc.Focus),
                    keyboardOptions =
                        androidx.compose.foundation.text
                            .KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions =
                        androidx.compose.foundation.text.KeyboardActions(onSearch = {
                            find()
                            editing = false
                        }),
                    modifier =
                        Modifier
                            .weight(1f)
                            .focusRequester(field)
                            // Leaving the box (Back, or ▲▼ out of it) ends typing.
                            .onFocusChanged {
                                if (it.isFocused) {
                                    hadFocus = true
                                } else if (hadFocus && editing) {
                                    editing = false
                                }
                            }.onPreviewKeyEvent { e ->
                                val dir =
                                    when (e.key) {
                                        Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                                        Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                                        else -> null
                                    }
                                if (dir != null && e.type == KeyEventType.KeyDown) {
                                    focusManager.moveFocus(dir)
                                    true
                                } else {
                                    false
                                }
                            }.then(boxLook)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    decorationBox = { inner ->
                        if (text.isEmpty()) Text("Town, e.g. Atlanta or Springfield, IL", color = Jc.Muted, fontSize = 16.sp)
                        inner()
                    },
                )
                LaunchedEffect(Unit) {
                    field.focusSoon()
                }
            }
            Button("Find", primary = true) { find() }
        }
        note?.let { Text(it, color = Jc.Muted, fontSize = 14.sp) }
    }
}

/**
 * Settings › Menu: the menu's entries in order. OK picks one up, ▲▼ move it, OK puts it down (Back
 * puts it back where it was); the button beside each shows or hides it. Libraries move as a group,
 * and each library within it.
 */
@Composable
private fun MenuSettings(libraries: List<Library>) {
    val prefs = Jdvr.prefs
    val libs = libraries.inMenuOrder()

    data class MRow(
        val key: String,
        val label: String,
        val child: Boolean,
    )
    val rows =
        prefs.menuOrder.filter { (it != "problems" || !Jdvr.isNextPvr) && (it != "music" || com.mackandall.jdvr.data.Music.available) }.flatMap { k ->
            if (k == "libraries") {
                listOf(MRow(k, if (prefs.librariesGrouped) "Libraries" else "Libraries (each on its own line)", false)) +
                    libs.map { MRow("lib:${it.id}", it.name, true) }
            } else {
                listOf(
                    MRow(
                        k,
                        if (k == "problems") {
                            "Problems (only while open)"
                        } else {
                            com.mackandall.jdvr.Screen.entries
                                .first { s -> s.key == k }
                                .label
                        },
                        false,
                    ),
                )
            }
        }
    var lifted by remember { mutableStateOf<String?>(null) }
    // The order before the pick-up, for Back.
    var before by remember { mutableStateOf<Pair<List<String>, List<String>>?>(null) }
    val first = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { first.tryFocus() }

    fun move(
        key: String,
        by: Int,
    ) {
        if (key.startsWith("lib:")) {
            val ids = libs.map { it.id.toString() }.toMutableList()
            val i = ids.indexOf(key.removePrefix("lib:"))
            val j = i + by
            if (i < 0 || j !in ids.indices) return
            ids.add(j, ids.removeAt(i))
            prefs.changeLibraryOrder(ids)
        } else {
            val order = prefs.menuOrder.toMutableList()
            val i = order.indexOf(key)
            val j = i + by
            if (i < 0 || j !in order.indices) return
            order.add(j, order.removeAt(i))
            prefs.changeMenuOrder(order)
        }
    }
    androidx.activity.compose.BackHandler(enabled = lifted != null) {
        before?.let { (order, libOrder) ->
            prefs.changeMenuOrder(order)
            prefs.changeLibraryOrder(libOrder)
        }
        lifted = null
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 28.dp, top = 24.dp, end = 28.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Settings", color = Jc.Title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Text("› Menu", color = Jc.Muted, fontSize = 20.sp, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(
            "OK picks an entry up, ▲▼ move it, OK puts it down (Back puts it back). The button on the right shows or hides it.",
            color = Jc.Muted,
            fontSize = 15.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        rows.forEachIndexed { i, r ->
            androidx.compose.runtime.key(r.key) {
                val isLifted = lifted == r.key
                // A picked-up entry keeps focus while it moves, so the page wouldn't follow it: after each
                // move, scroll it into view with a row's room above and below for where it goes next.
                val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                var rowHeight by remember { mutableStateOf(0) }
                LaunchedEffect(isLifted, i) {
                    if (isLifted && rowHeight > 0) {
                        val h = rowHeight.toFloat()
                        bring.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -h * 1.5f, 1f, h * 2.5f))
                    }
                }
                val hidden =
                    when {
                        r.key == "home" -> false
                        r.child -> r.key.removePrefix("lib:") in prefs.hiddenLibraries
                        else -> r.key in prefs.hiddenMenu
                    }
                Row(
                    Modifier
                        .fillMaxWidth(0.7f)
                        .padding(start = if (r.child) 36.dp else 0.dp)
                        .bringIntoViewRequester(bring)
                        .onSizeChanged { rowHeight = it.height },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = {
                            if (lifted == null) {
                                before = prefs.menuOrder to libs.map { it.id.toString() }
                                lifted = r.key
                            } else if (isLifted) {
                                lifted = null
                            }
                        },
                        modifier =
                            Modifier
                                .weight(1f)
                                .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                                .onPreviewKeyEvent { e ->
                                    // While picked up: ▲▼ move it; nothing else moves focus away.
                                    if (!isLifted || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (e.key) {
                                        Key.DirectionUp -> {
                                            move(r.key, -1)
                                            true
                                        }

                                        Key.DirectionDown -> {
                                            move(r.key, 1)
                                            true
                                        }

                                        Key.DirectionLeft, Key.DirectionRight -> {
                                            true
                                        }

                                        else -> {
                                            false
                                        }
                                    }
                                },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors =
                            ClickableSurfaceDefaults.colors(
                                containerColor = if (isLifted) Jc.FocusFill else Jc.Panel,
                                focusedContainerColor = Jc.FocusFill,
                                contentColor = if (hidden) Jc.Muted else Jc.Text,
                                focusedContentColor = Jc.Text,
                            ),
                        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(if (isLifted) 3.dp else 2.dp, Jc.Focus))),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = if (isLifted) 1.03f else 1.01f),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isLifted) "▲▼" else "⋮⋮", color = if (isLifted) Jc.Focus else Jc.Line, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp))
                            Text(r.label, fontSize = 18.sp, modifier = Modifier.weight(1f))
                            if (isLifted) Text("Moving · OK to place", color = Jc.Focus, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (r.key == "home") {
                        Text("Always shown", color = Jc.Muted, fontSize = 15.sp, modifier = Modifier.width(150.dp).padding(start = 14.dp))
                    } else {
                        Surface(
                            onClick = {
                                if (lifted != null) return@Surface
                                if (r.child) prefs.toggleLibrary(r.key.removePrefix("lib:")) else prefs.toggleMenu(r.key)
                            },
                            modifier = Modifier.width(150.dp),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel, focusedContainerColor = Jc.FocusFill, contentColor = if (hidden) Jc.Muted else Jc.Focus, focusedContentColor = Jc.Text),
                            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
                        ) {
                            Text(if (hidden) "Hidden" else "Shown", fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp))
                        }
                    }
                }
            }
        }
        Section("Options")
        Options(
            label = "Libraries in the menu",
            help = "One Libraries entry that opens and closes (OK or ►; ◄ closes it), or each library on its own line.",
            options = listOf(Opt(true, "Grouped"), Opt(false, "Each on its own line")),
            selected = prefs.librariesGrouped,
        ) { prefs.changeLibrariesGrouped(it) }
        if (prefs.librariesGrouped) {
            Options(
                label = "Libraries group starts",
                help = "How the group is when the menu opens.",
                options = listOf(Opt(Prefs.LAST, "As last left"), Opt(Prefs.CLOSED, "Closed"), Opt(Prefs.OPEN, "Open")),
                selected = if (prefs.librariesStart == Prefs.OPEN || prefs.librariesStart == Prefs.CLOSED) prefs.librariesStart else Prefs.LAST,
            ) { prefs.changeLibrariesStart(it) }
        }
        Options(
            label = "Settings, Sign out and Exit",
            help = "A row of icons under the menu (▼ from the last entry), or the last three entries.",
            options = listOf(Opt(true, "Icons under the menu"), Opt(false, "Last in the list")),
            selected = prefs.menuIcons,
        ) { prefs.changeMenuIcons(it) }
        IconStripOption()
        // Icons beside the entries: a set (ui/MenuIcons.kt), how they move with focus, how big.
        val set = iconSetFor(prefs.menuIconSet)
        Options(
            label = "Menu icons",
            help = "An icon beside each entry. Line: thin outlines. Solid: filled shapes. Tile: outlines on a soft square.",
            options = IconSets.map { Opt(it.key, it.name) } + Opt(Prefs.OFF, "Off"),
            selected = if (set != null) prefs.menuIconSet else Prefs.OFF,
            preview =
                set?.let { st ->
                    {
                        listOf(MenuIcon.Home, MenuIcon.Guide, MenuIcon.LiveTv, MenuIcon.Recorded, MenuIcon.Scheduled).forEach {
                            MenuGlyph(it, st, 22.dp, Jc.Text, Jc.Focus)
                        }
                    }
                },
        ) { prefs.changeMenuIconSet(it) }
        if (set != null) {
            Options(
                label = "Icon animation",
                help = "As you move through the menu. Magnify: the focused entry's icon grows. Wave: it grows most, the ones beside it a little.",
                options = listOf(Opt(Prefs.MAGNIFY, "Magnify"), Opt(Prefs.WAVE, "Wave"), Opt(Prefs.OFF, "Off")),
                selected = if (prefs.menuIconMotion == Prefs.MAGNIFY || prefs.menuIconMotion == Prefs.WAVE) prefs.menuIconMotion else Prefs.OFF,
            ) { prefs.changeMenuIconMotion(it) }
            if (prefs.menuIconMotion != Prefs.OFF) {
                Options(
                    label = "Focused icon size",
                    help = "How big the focused icon grows. It always stays inside its entry, so it is never cut off.",
                    options = listOf(Opt(Prefs.SMALL, "Small"), Opt(Prefs.MEDIUM, "Medium"), Opt(Prefs.LARGE, "Large")),
                    selected = if (prefs.menuIconSize == Prefs.SMALL || prefs.menuIconSize == Prefs.LARGE) prefs.menuIconSize else Prefs.MEDIUM,
                    preview = {
                        val k = menuIconGrowth(prefs.menuIconSize)
                        MenuGlyph(MenuIcon.Home, set, 22.dp, Jc.Muted, Jc.Focus)
                        MenuGlyph(
                            MenuIcon.Home,
                            set,
                            22.dp,
                            Jc.Focus,
                            Jc.Focus,
                            Modifier.graphicsLayer {
                                scaleX = k
                                scaleY = k
                            },
                        )
                    },
                ) { prefs.changeMenuIconSize(it) }
            }
        }
        val confirmClear = rememberConfirm<Unit>()
        Choice(
            label = "Reset the menu",
            help = "The standard order, with every entry and library shown.",
            value = if (confirmClear.isArmed) "Press again to reset" else "Reset",
        ) {
            confirmClear.press { prefs.resetMenu() }
        }
    }
}

/**
 * The server plugins JDVR does more with: ✓ installed, ○ not installed (with where to get it), or
 * "ask an administrator" when this user can't tell.
 */
@Composable
private fun ServerFeaturesList() {
    var state by remember { mutableStateOf<Map<java.util.UUID, Boolean?>?>(null) }
    LaunchedEffect(Unit) {
        state =
            com.mackandall.jdvr.data.ServerFeatures
                .check()
    }
    Text(
        "JDVR works with any Jellyfin server; these optional plugins on the server add more. Add one in Jellyfin's dashboard: Plugins › Repositories (the address below), then Plugins › Catalog.",
        color = Jc.Muted,
        fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth(0.8f),
    )
    val s = state
    if (s == null) {
        Text("Checking the server…", color = Jc.Muted, fontSize = 15.sp)
        return
    }
    com.mackandall.jdvr.data.ServerFeatures.plugins.forEach { p ->
        val has = s[p.id]
        // Focusable, so the list scrolls with the remote like the rest of Settings.
        Surface(
            onClick = {},
            modifier = Modifier.fillMaxWidth(0.8f),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel, focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    when (has) {
                        true -> "✓"
                        false -> "○"
                        null -> "?"
                    },
                    color = if (has == true) Jc.Green else Jc.Muted,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(22.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(p.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(p.adds, color = Jc.Muted, fontSize = 14.sp)
                    when (has) {
                        true -> {
                            Text("Installed", color = Jc.Green, fontSize = 13.sp)
                        }

                        null -> {
                            Text("Only an administrator's account can tell whether the server has it.", color = Jc.Muted, fontSize = 13.sp)
                        }

                        false -> {
                            Text(
                                p.repository?.let { "Not installed. Repository: $it" } ?: "Not installed. Not published yet.",
                                color = if (p.repository != null) Jc.Focus else Jc.Muted,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The icon strip, hidden until ◄, always shown, or off, for the current theme: under Appearance and under Menu. */
@Composable
private fun IconStripOption() {
    val prefs = Jdvr.prefs
    Options(
        label = "Icon strip down the left",
        help =
            "The menu's places as icons, in the menu's order. Hidden until ◄: ◄ from a screen's left edge brings the strip out over the " +
                "screen, ◄ again opens the menu with the names, and ► or Back puts it away. Always shown: it stays down the left of every " +
                "screen. Kept for each theme (this is ${Jc.palette.name}'s): Channels JDVR starts Always shown, the others Off.",
        options = listOf(Opt(Prefs.STRIP_HIDDEN, "Hidden until ◄"), Opt(Prefs.STRIP_SHOWN, "Always shown"), Opt(Prefs.STRIP_OFF, "Off")),
        selected = prefs.iconStripMode,
    ) { prefs.changeIconStripMode(it) }
}

/**
 * Your week's calendar: the calendars the TV's Google account syncs (Android's calendar store),
 * each on or off. Hidden on a TV without that store (Fire TV); "Allow…" when the permission
 * wasn't given.
 */
@Composable
private fun CalendarRows() {
    val prefs = Jdvr.prefs
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!com.mackandall.jdvr.data.TvCalendars.available(context)) return
    var tick by remember { mutableStateOf(0) }
    val permitted = remember(tick) { com.mackandall.jdvr.data.TvCalendars.permitted(context) }
    var calendars by remember { mutableStateOf<List<com.mackandall.jdvr.data.TvCalendar>?>(null) }
    LaunchedEffect(tick) { calendars = com.mackandall.jdvr.data.TvCalendars.calendars(context) }
    val ask =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .RequestPermission(),
        ) { tick++ }
    Options(
        label = "Your week days",
        help = "Short: each day up to 4 lines (calendar events first, then recordings; \"+N more\" for the rest), the sky showing above. Tall: each day as many lines as fit. OK on a day shows all of it either way.",
        options = listOf(Opt(true, "Short"), Opt(false, "Tall")),
        selected = prefs.weekShortDays,
    ) { prefs.changeWeekShortDays(it) }
    Options(
        label = "Calendar",
        help = "Events from this TV's Google account beside the recordings on Your week (OK on the weather tile). Nothing leaves the TV.",
        options = listOf(Opt(true, "Shown"), Opt(false, "Off")),
        selected = prefs.calendarOn,
    ) {
        prefs.changeCalendarOn(it)
        if (it && !permitted) ask.launch(android.Manifest.permission.READ_CALENDAR)
    }
    if (!prefs.calendarOn) return
    if (!permitted) {
        Choice(
            label = "   Calendar access",
            help = "Android asks once whether JDVR may read this TV's calendars.",
            value = "Allow…",
        ) {
            prefs.markCalendarAsked()
            ask.launch(android.Manifest.permission.READ_CALENDAR)
        }
        return
    }
    Options(
        label = "   Event reminders",
        help = "A card at the top of the screen before an event starts, over whatever is on. Chosen: the events you set Remind me on (OK on an event in Your week).",
        options = listOf(Opt(Prefs.REMIND_CHOSEN, "Chosen events"), Opt(Prefs.REMIND_ALL, "All events"), Opt(Prefs.OFF, "Off")),
        selected = prefs.eventReminders,
    ) { prefs.changeEventReminders(it) }
    Options(
        label = "   Weather tile",
        help = "Home's weather tile with today's next two events under the weather (once they're over, tomorrow's first), or the weather and the next hours alone. OK on it opens Your week either way.",
        options = listOf(Opt(true, "Weather and calendar"), Opt(false, "Weather only")),
        selected = prefs.weatherTileEvents,
    ) { prefs.changeWeatherTileEvents(it) }
    Options(
        label = "   Event colours",
        help = "On Your week. By time: green while an event is ahead, red from its reminder time until it ends, grey once it's over. By calendar: each in its calendar's colour.",
        options = listOf(Opt(true, "By time"), Opt(false, "By calendar")),
        selected = prefs.eventTimeColours,
    ) { prefs.changeEventTimeColours(it) }
    if (prefs.eventReminders != Prefs.OFF || prefs.eventTimeColours) {
        Options(
            label = "   Remind",
            help = "How long before an event starts its reminder comes up (and, with colours by time, it turns red).",
            options = listOf(Opt(10, "10 min before"), Opt(15, "15 min"), Opt(30, "30 min"), Opt(60, "1 hour")),
            selected = prefs.reminderMinutes,
        ) { prefs.changeReminderMinutes(it) }
    }
    if (prefs.hiddenEvents.isNotEmpty()) {
        Choice(
            label = "   Hidden events",
            help = "Events hidden on this TV (OK on an event, Hide on this TV). They're still in Google Calendar.",
            value = "Show all ${prefs.hiddenEvents.size} again",
        ) { prefs.unhideAllEvents() }
    }
    val list = calendars ?: return
    if (list.isEmpty()) {
        Text("   No calendars on this TV (it isn't signed in to a Google account).", color = Jc.Muted, fontSize = 15.sp, modifier = Modifier.padding(vertical = 6.dp))
        return
    }
    list.forEach { c ->
        Options(
            label = "   " + (if (c.primary) "Main calendar" else c.name.trim()),
            help = c.account.ifBlank { "This TV's calendar." } + if (c.holidays) " (holidays: off unless chosen)" else "",
            options = listOf(Opt(true, "Shown"), Opt(false, "Hidden")),
            selected = prefs.calendarShown(c),
        ) { prefs.changeCalendarShown(c, it) }
    }
}

/**
 * Settings › Home › Home rows (following the web): each of the web Home's rows, in its order, shown
 * or off, and the New recordings strip. New sections go here, not on Settings' own long list.
 */
@Composable
private fun HomeRowsSettings(libraries: List<Library>) {
    val prefs = Jdvr.prefs
    var sections by remember { mutableStateOf<List<String>?>(null) }
    var excluded by remember { mutableStateOf<Set<java.util.UUID>>(emptySet()) }
    // Episode History's row (null: no plugin, or the row is off there).
    var recorded by remember { mutableStateOf<com.mackandall.jdvr.data.RecordingsRowSettings?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        excluded = Jdvr.backend.latestExcluded()
        recorded = Jdvr.backend.recordingsRow()?.settings?.takeIf { it.enabled }
        sections = (Jdvr.backend.homeSections() ?: listOf("smalllibrarytiles", "resume", "nextup", "latestmedia")).distinct()
    }
    val first = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(sections != null) { if (sections != null) first.tryFocus() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 28.dp, top = 24.dp, end = 28.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Settings", color = Jc.Title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Text("› Home rows", color = Jc.Muted, fontSize = 20.sp, modifier = Modifier.padding(bottom = 3.dp))
        }
        Text(
            "The rows under Home's tiles, in the order set in the Jellyfin web client's Settings › Home. Libraries left out of Latest there, or hidden from the menu here, have no row.",
            color = Jc.Muted,
            fontSize = 15.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        var firstUsed = false

        fun firstMod(): Modifier =
            if (firstUsed) {
                Modifier
            } else {
                firstUsed = true
                Modifier.focusRequester(first)
            }
        val shownOff = listOf(Opt(true, "Shown"), Opt(false, "Off"))
        val fresh = prefs.freshKey(false)
        Options(
            label = "New recordings",
            help = "A strip of new recordings straight under the tiles. Off to begin with: the recordings' rows mark new ones \"N new\".",
            options = shownOff,
            selected = prefs.homeTile(fresh) != Prefs.OFF,
            modifier = firstMod(),
        ) { prefs.changeHomeTile(fresh, if (it) Prefs.ON else Prefs.OFF) }
        // The rows as Home lists them: one key each ("latest-<id>" per library), Recorded Shows where Episode History puts it.
        val keys =
            sections.orEmpty().flatMap { s ->
                when (s) {
                    "smalllibrarytiles", "librarybuttons" -> listOf("media")
                    "resume", "nextup" -> listOf(s)
                    "latestmedia" -> libraries.filter { it.id.toString() !in prefs.hiddenLibraries && it.id !in excluded }.inMenuOrder().map { "latest-${it.id}" }
                    else -> emptyList()
                }
            }.distinct().toMutableList()
        recorded?.let { r -> keys.add(recordedRowIndex(keys, r.position), "recorded") }
        keys.forEach { s ->
            when {
                s == "recorded" -> {
                    val r = recorded
                    Options(
                        label = (r?.title?.takeIf { it.isNotBlank() } ?: "Recorded Shows") + "  ·  Episode History",
                        help = "What the DVR recorded, newest first, \"N new\" on what's unwatched. Its title, place and what it holds follow Episode History's Recordings row settings (Dashboard › Plugins › Episode History), as on the web.",
                        options = shownOff,
                        selected = prefs.homeRowShown("recorded"),
                    ) { prefs.changeHomeRow("recorded", it) }
                }
                s.startsWith("latest-") -> {
                    val lib = libraries.firstOrNull { "latest-${it.id}" == s } ?: return@forEach
                    val id = lib.id.toString()
                    Options(
                        label = "Recently added in ${lib.name}",
                        help = "Its newest additions; a library holding recordings marks new ones \"N new\".",
                        options = shownOff,
                        selected = id !in prefs.homeHiddenLibraries,
                    ) { if (it != (id !in prefs.homeHiddenLibraries)) prefs.toggleHomeLibrary(id) }
                }
            }
            when (s) {
                "media" ->
                    Options(label = "My media", help = "Your libraries as tiles (the menu has them too).", options = shownOff, selected = prefs.homeRowShown("media")) { prefs.changeHomeRow("media", it) }
                "resume" ->
                    Options(label = "Continue watching", help = "What you started and didn't finish, with how far in.", options = shownOff, selected = prefs.homeRowShown("resume")) { prefs.changeHomeRow("resume", it) }
                "nextup" ->
                    Options(label = "Next up", help = "The next episode of each show you're watching.", options = shownOff, selected = prefs.homeRowShown("nextup")) { prefs.changeHomeRow("nextup", it) }
            }
        }
        if (sections == null) Text("Loading…", color = Jc.Muted, fontSize = 15.sp)
    }
}
