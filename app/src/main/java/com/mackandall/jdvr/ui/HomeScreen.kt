package com.mackandall.jdvr.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mackandall.jdvr.PlayRecording
import com.mackandall.jdvr.data.Channel
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.LibItem
import com.mackandall.jdvr.data.Library
import com.mackandall.jdvr.data.MarkSymbols
import com.mackandall.jdvr.data.RecordingCard
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.plainId
import com.mackandall.jdvr.data.toUuid
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home's panels: see-through over the weather sky, solid otherwise. */
private val LocalSeeThrough = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun homePanel() = if (LocalSeeThrough.current) Jc.Panel.copy(alpha = 0.62f) else Jc.Panel

@Composable
private fun homePanel2() = if (LocalSeeThrough.current) Jc.Panel2.copy(alpha = 0.72f) else Jc.Panel2

private fun localOf(iso: String?): LocalDateTime? = iso?.let { runCatching { LocalDateTime.ofInstant(Instant.parse(it), ZoneId.systemDefault()) }.getOrNull() }

/**
 * Home: back to the last channel (live, from the start, or the guide), what's recording now, new
 * recordings, and tonight's schedule. Refreshed every minute while it's open.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    entry: FocusRequester,
    onPlayChannel: (UUID) -> Unit,
    onPlayRecording: (PlayRecording) -> Unit,
    onOpenScreen: (com.mackandall.jdvr.Screen) -> Unit,
    onOpenShow: (String) -> Unit,
    onOpenLibraryItem: (UUID, LibItem) -> Unit = { _, _ -> },
    onOpenLibrary: (UUID) -> Unit = {},
    // A show from a Home row (Recorded Shows): Back puts focus on its poster again.
    // (Episode History's own id for the show, as Recorded Shows matches it.)
    onOpenRowShow: (String) -> Unit = onOpenShow,
    // The library poster opened from here: Back puts focus on it again, not on Watch live.
    returnPoster: UUID? = null,
    onReturned: () -> Unit = {},
) {
    val data = rememberHomeData()
    val last = data.lastChannel
    val hasLiveTv = data.channels?.isNotEmpty() ?: true
    val upcoming = data.schedule.orEmpty()
    val bufferIds = data.bufferIds
    val tuners = data.tuners
    val extras = data.extras
    val loaded = data.loaded

    // While Home first fills in, tiles take their places at once: one growing in from nothing (Needs
    // attention, when its list comes) was squashed while it grew.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(loaded, extras != null) {
        if (!loaded) return@LaunchedEffect
        // Without the extras (no Episode History, or the call failed): settled all the same.
        if (extras == null) delay(10_000)
        delay(300)
        settled = true
    }
    var fromStart by remember { mutableStateOf<UUID?>(null) }
    // Without Episode History, the new-recordings row is Jellyfin's "recently added" instead.
    val freshFromLibrary = loaded && data.shows == null
    var recentlyAdded by remember { mutableStateOf<List<RecordingCard>?>(null) }
    val fresh = data.shows?.filter { it.unplayedCount > 0 }?.take(6) ?: recentlyAdded
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    // Today's weather (Settings › Weather on Home), refreshed every 15 minutes.
    val prefs = Jdvr.prefs
    var weather by remember { mutableStateOf<com.mackandall.jdvr.data.WeatherNow?>(null) }
    LaunchedEffect(prefs.weatherOn, prefs.weatherPlace, prefs.fahrenheit) {
        weather = null
        val place = prefs.weatherPlace ?: return@LaunchedEffect
        if (!prefs.weatherOn) return@LaunchedEffect
        while (true) {
            attempt {
                com.mackandall.jdvr.data.Weather
                    .now(place, prefs.fahrenheit)
            }?.let { weather = it }
            delay(15 * 60_000L)
        }
    }
    val scope = rememberCoroutineScope()
    val symbols = rememberMarkSymbols()

    // The clock.
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(5_000)
        }
    }
    // Each round: the last channel's recording (to watch from the start), and the libraries' row
    // when there's no Recorded Shows.
    LaunchedEffect(data.round) {
        if (!loaded) return@LaunchedEffect
        // Asked together.
        launch { fromStart = last?.now?.takeIf { it.isRecording }?.let { Jdvr.backend.recordingOfProgram(it.id) } }
        if (data.shows == null) launch { recentlyAdded = Jdvr.backend.recentlyAdded(6) ?: recentlyAdded.orEmpty() }
    }

    // What each tile has to show.
    val recordingNow = upcoming.filter { it.recordingNow }.sortedBy { it.programId?.plainId() in bufferIds }
    val nowLines =
        recordingNow.map { r ->
            val buffer = r.programId?.plainId() in bufferIds
            TileLine(
                key = r.timerId,
                title = r.name + (r.episodeTitle?.let { " · $it" } ?: ""),
                detail = listOfNotNull(r.channelNumber, r.channelName, if (buffer) "live TV buffer" else null).joinToString(" "),
                side = if (buffer) "buffer" else localOf(r.end)?.let { "until ${it.time()}" },
                dot = if (buffer) Jc.Recording.copy(alpha = 0.4f) else Jc.Recording,
            ) {
                // Watch it from the start; Back to live in the player tunes its channel.
                scope.launch {
                    val pid = r.programId?.toUuid() ?: return@launch
                    val channel = attempt { Jdvr.backend.program(pid)?.channelId }
                    Jdvr.backend.recordingOfProgram(pid)?.let { onPlayRecording(PlayRecording(it, startMs = 0L, liveChannelId = channel)) }
                }
            }
        }
    // Channels whose only "recording" is a live TV buffer: their tuner shows a faint dot, not red.
    val bufferChannels =
        recordingNow
            .groupBy { it.channelNumber }
            .filterValues { rs -> rs.all { it.programId?.plainId() in bufferIds } }
            .keys
            .filterNotNull()
            .toSet()
    val nextLines =
        upcoming.filter { !it.recordingNow && it.programId?.plainId() !in bufferIds }.take(5).map { u ->
            val start = localOf(u.start)
            TileLine(
                key = u.timerId,
                title = u.name + (u.episodeTitle?.let { " · $it" } ?: ""),
                detail =
                    listOfNotNull(
                        listOfNotNull(u.channelNumber, u.channelName).joinToString(" ").ifEmpty { null },
                        if (u.kind == "series") {
                            "series"
                        } else if (u.kind == "favourite") {
                            "favourite"
                        } else {
                            "one-off"
                        },
                    ).joinToString(" · "),
                side =
                    start?.let {
                        if (it.toLocalDate() == now.toLocalDate()) {
                            it.time()
                        } else {
                            it.dayOfWeek.name
                                .take(3)
                                .lowercase()
                                .replaceFirstChar { c -> c.uppercase() } + " " + it.time()
                        }
                    },
                dot = null,
            ) { onOpenScreen(com.mackandall.jdvr.Screen.Scheduled) }
        }
    // The server's other problems (a stuck tuner, a full drive, an old guide) head the list;
    // failed and short recordings are already there from Episode History.
    val problemLines =
        data.alerts
            ?.takeIf { it.tv.problemsTile }
            ?.shownOpen
            .orEmpty()
            .filter { it.kind != "failed" && it.kind != "short" }
            .map { a ->
                TileLine(
                    key = "p${a.id}",
                    title = a.title,
                    detail = a.next ?: a.text,
                    side = null,
                    dot = Jc.Amber,
                ) { onOpenScreen(com.mackandall.jdvr.Screen.Problems) }
            }
    val attentionLines =
        problemLines +
            extras?.attention.orEmpty().mapIndexed { i, a ->
            TileLine(
                key = "a$i",
                title = a.title,
                detail = a.detail,
                side = null,
                dot = if (a.kind == "failed") Jc.Recording else Jc.Amber,
            ) {
                // The recording itself when there is one; else the schedule (where its re-record sits).
                a.itemId?.toUuid()?.let { onPlayRecording(PlayRecording(it)) } ?: onOpenScreen(com.mackandall.jdvr.Screen.Scheduled)
            }
        }

    // Which tiles show (Settings › Home): ON, OFF, or AUTO (only with something to show).
    fun shown(
        key: String,
        has: Boolean = true,
    ) = when (prefs.homeTile(key)) {
        com.mackandall.jdvr.data.Prefs.ON -> true
        com.mackandall.jdvr.data.Prefs.AUTO -> has
        else -> false
    }
    val showLive = shown("live")
    val showWeather = shown("weather") && prefs.weatherOn
    val showNow = shown("now", nowLines.isNotEmpty())
    val showNext = shown("next")
    // Without Episode History there is nothing to say here.
    val showAttention = (extras != null || problemLines.isNotEmpty()) && shown("attention", attentionLines.isNotEmpty())
    val showTuners = shown("tuners")
    // Jellyfin: the rows below follow the web client's Home, and New recordings has its own switch
    // (off by default: the Recordings row badges new recordings).
    val webRows = !Jdvr.isNextPvr && prefs.homeRows == com.mackandall.jdvr.data.Prefs.ROWS_WEB
    val showFresh = shown(prefs.freshKey(Jdvr.isNextPvr))
    // Following the web, its rows are chosen one by one (Settings › Home › Home rows).
    val showLibraries = webRows || shown("libraries")
    // Music queued (Settings › Home › Now playing): its tile under the top row.
    val showMusic = com.mackandall.jdvr.player.MusicPlayer.active && prefs.homeTile("music") != com.mackandall.jdvr.data.Prefs.OFF
    androidx.compose.runtime.DisposableEffect(showMusic) {
        MusicUi.homeTileShown = showMusic
        onDispose { MusicUi.homeTileShown = false }
    }
    var musicFocused by remember { mutableStateOf(false) }
    val row1 = showLive || showWeather || showNow
    val row2 = showNext || showAttention || showTuners
    val tileRows = (if (row1) 1 else 0) + (if (row2) 1 else 0)

    // Where focus starts: the first tile with something to press.
    val entryAt =
        when {
            showLive -> "live"
            showNow && nowLines.isNotEmpty() -> "now"
            showNext && nextLines.isNotEmpty() -> "next"
            showAttention && attentionLines.isNotEmpty() -> "attention"
            showFresh && !fresh.isNullOrEmpty() -> "fresh"
            else -> null
        }

    fun entryFor(key: String) = if (entryAt == key && returnPoster == null) Modifier.focusRequester(entry) else Modifier
    // Watch live holds the screen's entry, unless a library poster is getting focus back.
    val spare = remember { FocusRequester() }
    val liveEntry = if (returnPoster == null) entry else spare

    // The weather tile's calendar events (today's and tomorrow's), when the calendar is in use;
    // fresh when the TV's calendar store changes (a sync) and every 5 minutes.
    val context = androidx.compose.ui.platform.LocalContext.current
    val tileCalendar = prefs.calendarOn && prefs.weatherTileEvents
    var tileEvents by remember { mutableStateOf<List<com.mackandall.jdvr.data.CalendarEvent>?>(null) }
    var calendarStore by remember { mutableStateOf(0) }
    androidx.compose.runtime.DisposableEffect(tileCalendar) {
        val stop = if (tileCalendar) com.mackandall.jdvr.data.TvCalendars.watch(context) { calendarStore++ } else null
        onDispose { stop?.invoke() }
    }
    LaunchedEffect(tileCalendar, prefs.calendarChoices, prefs.hiddenEvents, calendarStore) {
        // A sync sends a burst of changes: one reload after it.
        if (calendarStore > 0) delay(1_000)
        while (true) {
            val cal = com.mackandall.jdvr.data.TvCalendars
            tileEvents =
                if (!tileCalendar || !cal.permitted(context)) {
                    null
                } else {
                    val ids = cal.calendars(context).filter { prefs.calendarShown(it) }.map { it.id }.toSet()
                    cal.events(context, ids, java.time.LocalDate.now(), 2).filter { it.eventId.toString() !in prefs.hiddenEvents }
                }
            delay(5 * 60_000L)
        }
    }

    // Your week (OK on the weather tile), over Home; Back puts focus on the tile again.
    var weekOpen by remember { mutableStateOf(false) }
    val weatherFocus = remember { FocusRequester() }
    var weekClosed by remember { mutableStateOf(false) }

    val w = weather
    androidx.compose.runtime.CompositionLocalProvider(LocalSeeThrough provides (w != null)) {
        Box(Modifier.fillMaxSize()) {
            if (w != null) {
                WeatherPicture(w.sky, w.isDay)
                // A light shade so text stays readable on bright skies; a light theme's dark text needs more
                // (the picture's dark ground, trees, night sky).
                Box(Modifier.fillMaxSize().background(Jc.Ink.copy(alpha = if (Jc.Light) 0.66f else 0.35f)))
            }
            // Home is one screen of tiles; the libraries' rows wait below it (▼ from New recordings), and
            // focus back in the tiles brings the whole page back up.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val pageHeight = maxHeight
                val density = androidx.compose.ui.platform.LocalDensity.current
                var headerHeight by remember { mutableStateOf(0.dp) }
                val page = rememberScrollState()
                // The page stays at the top unless focus is in the library rows: a focused tile's
                // bring-into-view, or focus going off to the menu, would otherwise nudge it up and cut off the clock.
                var inRows by remember { mutableStateOf(false) }
                LaunchedEffect(inRows) {
                    if (!inRows) {
                        androidx.compose.runtime
                            .snapshotFlow { page.value }
                            .collect { if (it > 0) page.animateScrollTo(0) }
                    }
                }
                // At the top, a tile already in view doesn't scroll the page (the TV's pivot moved it up, and the
                // effect above back down, at every move between buttons).
                val tvScroll = LocalBringIntoViewSpec.current
                val pageScroll = remember(tvScroll, page) { StillAtTop(page, tvScroll) }
                CompositionLocalProvider(LocalBringIntoViewSpec provides pageScroll) {
                Column(Modifier.fillMaxSize().verticalScroll(page)) {
                    // The tiles' own lists and the library rows scroll as ever.
                    CompositionLocalProvider(LocalBringIntoViewSpec provides tvScroll) {
                    // Following the web without New recordings: the first row shows under the tiles, as on the web.
                    val peek =
                        if (webRows && !showFresh && showLibraries) {
                            when (tileRows) {
                                0 -> pageHeight - 70.dp
                                1 -> 236.dp
                                else -> 132.dp
                            }
                        } else {
                            0.dp
                        }
                    // The Now playing tile adds its own height (and its queue's, open): the tiles keep theirs
                    // and what's below moves down.
                    val musicSpace by androidx.compose.animation.core.animateDpAsState(
                        when {
                            !showMusic -> 0.dp
                            MusicUi.homeQueueOpen -> NowPlayingTileHeight + NowPlayingQueueHeight + 12.dp
                            else -> NowPlayingTileHeight + 12.dp
                        },
                        if (settled) androidx.compose.animation.core.spring() else androidx.compose.animation.core.snap(),
                        label = "musicSpace",
                    )
                    // One row of tiles stretches down to the library rows; the music tile (its queue open
                    // above all) would then run off the screen. It borrows from that row instead, down to
                    // the row's height when both rows show.
                    val borrow =
                        if (showMusic && tileRows == 1 && !showFresh && headerHeight > 0.dp) {
                            val rowNow = pageHeight - peek - 24.dp - headerHeight
                            val peekTwo = if (peek > 0.dp) 132.dp else 0.dp
                            val rowTwo = (pageHeight - peekTwo - 24.dp - headerHeight) * (if (row1) 1.2f / 2.2f else 1f / 2.2f)
                            (musicSpace - peek + 16.dp).coerceIn(0.dp, (rowNow - rowTwo).coerceAtLeast(0.dp))
                        } else {
                            0.dp
                        }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(pageHeight - peek + musicSpace - borrow)
                            .padding(start = 28.dp, top = 16.dp, end = 28.dp, bottom = if (peek > 0.dp) 8.dp else 20.dp),
                    ) {
                        // The clock and date (and the drive's free space); the weather has a tile of its own.
                        Row(
                            Modifier.padding(bottom = 12.dp).onSizeChanged { headerHeight = with(density) { it.height.toDp() + 12.dp } },
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text("JDVR", color = Jc.Brand, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text("Home", color = Jc.Muted, fontSize = 18.sp)
                            Box(Modifier.weight(1f))
                            // The recordings drive (the Tuners tile shows it when that tile is on).
                            if (!showTuners) {
                                extras?.drive?.takeIf { it.totalBytes > 0 }?.let { d ->
                                    val gb = 1024.0 * 1024 * 1024
                                    val low = d.freeBytes.toDouble() / d.totalBytes < 0.1
                                    Text(
                                        String.format(java.util.Locale.US, "%.0f GB free · about %d h of HD", d.freeBytes / gb, (d.freeBytes / gb / 2.5).toInt()),
                                        color = if (low) Jc.Amber else Jc.Muted,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(bottom = 4.dp, end = 10.dp),
                                    )
                                }
                            }
                            Text(now.day(), color = Jc.Muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 3.dp))
                            Text(now.time(), color = Jc.Text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                        }

                        // The tiles: each row shares its width by the tiles' weights, the rows share the height;
                        // a tile turned off (or an Auto one with nothing to show) shrinks away and the others grow.
                        val r1 = animatedWeight(if (row1) 1.2f else 0f, instant = !settled)
                        if (r1 > 0.01f) {
                            Row(Modifier.weight(r1).fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val wl = animatedWeight(if (showLive) 3f else 0f, instant = !settled)
                                if (wl > 0.01f) {
                                    Box(Modifier.weight(wl).fillMaxHeight()) {
                                        if (loaded && !hasLiveTv) {
                                            NoLiveTvCard(liveEntry, Modifier.fillMaxSize(), onSearch = { onOpenScreen(com.mackandall.jdvr.Screen.Search) })
                                        } else {
                                            LiveCard(
                                                last,
                                                fromStart,
                                                last
                                                    ?.now
                                                    ?.id
                                                    ?.toString()
                                                    ?.plainId() in bufferIds,
                                                symbols,
                                                liveEntry,
                                                Modifier.fillMaxSize(),
                                                onPlayChannel,
                                                onPlayRecording,
                                                onGuide = { onOpenScreen(com.mackandall.jdvr.Screen.Guide) },
                                            )
                                        }
                                    }
                                }
                                val ww = animatedWeight(if (showWeather) 2f else 0f, instant = !settled)
                                if (ww > 0.01f) {
                                    WeatherTile(
                                        w,
                                        prefs.weatherPlace?.name?.substringBefore(','),
                                        Modifier.weight(ww).fillMaxHeight(),
                                        homePanel(),
                                        homePanel2(),
                                        onClick = { weekOpen = true },
                                        focus = weatherFocus,
                                        leftmost = !showLive,
                                        canFocus = loaded,
                                        events = tileEvents,
                                    )
                                }
                                val wn = animatedWeight(if (showNow) 2f else 0f, instant = !settled)
                                if (wn > 0.01f) {
                                    ListTile(
                                        "RECORDING NOW",
                                        nowLines,
                                        if (loaded) "Nothing is recording." else "Loading…",
                                        Modifier.weight(wn).fillMaxHeight(),
                                        homePanel(),
                                        homePanel2(),
                                        entryFor("now"),
                                        leftmost = !showLive && !showWeather,
                                        // The Tuners tile's count, when that tile is off.
                                        note = if (showTuners) null else tuners?.takeIf { it.capacity > 0 }?.let { "${it.busy.size} of ${it.capacity} tuners" },
                                        openWithOk = prefs.homeListsWithOk,
                                    )
                                }
                            }
                        }
                        // The music playing: a slim tile across the screen; the rows below make room for it.
                        // Gone (Exit, or the last track over) with focus in it: back to Home's first tile.
                        LaunchedEffect(showMusic) { if (!showMusic && musicFocused) entry.tryFocus() }
                        androidx.compose.animation.AnimatedVisibility(
                            showMusic,
                            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut(),
                        ) {
                            NowPlayingTile(
                                Modifier
                                    .padding(bottom = 12.dp)
                                    .fillMaxWidth()
                                    .animateContentSize()
                                    .onFocusChanged { musicFocused = it.hasFocus },
                                homePanel(),
                                homePanel2(),
                                onOpenMusic = {
                                    MusicUi.wantNowPlaying = true
                                    onOpenScreen(com.mackandall.jdvr.Screen.Music)
                                },
                                onExited = { entry.tryFocus() },
                            )
                        }
                        val r2 = animatedWeight(if (row2) 1f else 0f, instant = !settled)
                        if (r2 > 0.01f) {
                            Row(Modifier.weight(r2).fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val wx = animatedWeight(if (showNext) 3f else 0f, instant = !settled)
                                if (wx > 0.01f) {
                                    ListTile("RECORDING NEXT", nextLines, if (loaded) "Nothing more scheduled." else "Loading…", Modifier.weight(wx).fillMaxHeight(), homePanel(), homePanel2(), entryFor("next"), leftmost = true, openWithOk = prefs.homeListsWithOk)
                                }
                                val wa = animatedWeight(if (showAttention) 2f else 0f, instant = !settled)
                                if (wa > 0.01f) {
                                    ListTile("NEEDS ATTENTION", attentionLines, if (loaded) "All recordings are fine." else "Loading…", Modifier.weight(wa).fillMaxHeight(), homePanel(), homePanel2(), entryFor("attention"), leftmost = !showNext, openWithOk = prefs.homeListsWithOk)
                                }
                                val wt = animatedWeight(if (showTuners) 2f else 0f, instant = !settled)
                                if (wt > 0.01f) {
                                    TunersTile(tuners, extras?.drive, Modifier.weight(wt).fillMaxHeight(), homePanel(), homePanel2(), loaded = loaded, bufferChannels = bufferChannels)
                                }
                            }
                        }

                        // New recordings: a strip under the tiles, more room when there are fewer of them.
                        val rf =
                            animatedWeight(
                                if (showFresh) {
                                    (
                                        if (tileRows == 0) {
                                            3f
                                        } else if (tileRows == 1) {
                                            1.1f
                                        } else {
                                            0.78f
                                        }
                                    )
                                } else {
                                    0f
                                },
                                instant = !settled,
                            )
                        if (rf > 0.01f) {
                            Column(Modifier.weight(rf).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(if (freshFromLibrary) "Recently added" else "New recordings", color = Jc.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                    Text(if (freshFromLibrary) "unwatched · newest first · from your libraries" else "unwatched · newest first", color = Jc.Muted, fontSize = 13.sp)
                                }
                                val list = fresh
                                when {
                                    list == null || !loaded -> {
                                        Text("Loading…", color = Jc.Muted, fontSize = 14.sp)
                                    }

                                    list.isEmpty() -> {
                                        Text("All caught up.", color = Jc.Muted, fontSize = 14.sp)
                                    }

                                    else -> {
                                        // As tall as the strip allows: the pictures shrink (keeping their shape) so
                                        // the names under them always show.
                                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            list.forEachIndexed { i, c ->
                                                NewCard(c, Modifier.weight(1f), if (i == 0) entryFor("fresh") else Modifier) {
                                                    if (c.type == "Series") onOpenShow(c.id) else c.id.toUuid()?.let { onPlayRecording(PlayRecording(it)) }
                                                }
                                            }
                                            repeat(6 - list.size) { Box(Modifier.weight(1f)) }
                                        }
                                    }
                                }
                            }
                        }
                        if (!row1 && !row2 && !showFresh && peek == 0.dp) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Turn Home's tiles on in Settings › Home.", color = Jc.Muted, fontSize = 18.sp)
                            }
                        }
                    }
                    if (showLibraries && webRows) {
                        WebHomeRows(onOpenLibraryItem, onOpenLibrary, onOpenRowShow, returnPoster, entry, onReturned, Modifier.onFocusChanged { inRows = it.hasFocus })
                    } else if (showLibraries) {
                        LibraryRows(onOpenLibraryItem, returnPoster, entry, onReturned, Modifier.onFocusChanged { inRows = it.hasFocus })
                    } else if (returnPoster != null) {
                        LaunchedEffect(Unit) { onReturned() }
                    }
                    }
                }
                }
            }
            if (weekOpen) {
                YourWeek(
                    onClose = {
                        weekOpen = false
                        weekClosed = true
                    },
                    onPlayChannel = onPlayChannel,
                    onPlayRecording = onPlayRecording,
                )
            }
            if (weekClosed) {
                LaunchedEffect(Unit) {
                    weatherFocus.focusSoon(1000)
                    weekClosed = false
                }
            }
        }
    }
}

/** Home's page: still while it's at the top and the focused item is in view, else [other]. */
@OptIn(ExperimentalFoundationApi::class)
private class StillAtTop(
    private val page: ScrollState,
    private val other: BringIntoViewSpec,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = if (page.value == 0 && offset >= 0 && offset + size <= containerSize) 0f else other.calculateScrollDistance(offset, size, containerSize)
}

// With the server they came from (another server's rows aren't shown after switching).
private var libraryRowsCache: Pair<String, List<Pair<Library, List<LibItem>>>> = "" to emptyList()

/**
 * "Recently added in …", one row per library (menu order, hidden ones left out), as on the web
 * client's home page; refreshed every five minutes.
 */
@Composable
private fun LibraryRows(
    onOpen: (UUID, LibItem) -> Unit,
    returnPoster: UUID?,
    entry: FocusRequester,
    onReturned: () -> Unit,
    modifier: Modifier,
) {
    val prefs = Jdvr.prefs
    // Kept between visits, so the poster to return to is there at once.
    var rows by remember { mutableStateOf(libraryRowsCache.takeIf { it.first == Jdvr.serverKey }?.second.orEmpty()) }
    LaunchedEffect(prefs.hiddenLibraries, prefs.homeHiddenLibraries, prefs.libraryOrder) {
        while (true) {
            attempt { Jdvr.backend.libraries() }?.let { libs ->
                rows =
                    libs.filter { it.id.toString() !in prefs.hiddenLibraries && it.id.toString() !in prefs.homeHiddenLibraries }.inMenuOrder().mapNotNull { l ->
                        Jdvr.backend
                            .latestIn(l.id)
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { l to it }
                    }
                libraryRowsCache = Jdvr.serverKey to rows
                // The poster is gone (deleted, or no longer among the latest): focus goes to Watch live.
                if (returnPoster != null && rows.none { (_, items) -> items.any { it.id == returnPoster } }) onReturned()
            }
            delay(5 * 60_000L)
        }
    }
    Column(modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { (lib, items) ->
            Text("Recently added in ${lib.name}", color = Jc.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            // Starts at the poster to return to, so it's composed and can take focus.
            val start = items.indexOfFirst { it.id == returnPoster }.coerceAtLeast(0)
            LazyRow(
                state =
                    androidx.compose.foundation.lazy
                        .rememberLazyListState(initialFirstVisibleItemIndex = start),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
            ) {
                itemsIndexed(items, key = { _, it -> it.id }) { i, item ->
                    val back = item.id == returnPoster
                    val m =
                        Modifier
                            // ◄ from the first poster opens the menu.
                            .then(if (i == 0) Modifier.focusProperties { left = FocusRequester.Cancel } else Modifier)
                            .then(if (back) Modifier.focusRequester(entry).onFocusChanged { if (it.isFocused) onReturned() } else Modifier)
                    PosterCard(item, m) { onOpen(lib.id, item) }
                }
            }
        }
    }
}

/** One of the web Home's rows: library tiles ("My media") or posters. */
private data class WebRow(
    val key: String,
    val title: String,
    val items: List<LibItem> = emptyList(),
    // The library its posters are in; null for Continue watching / Next up (looked up on OK).
    val library: UUID? = null,
    val newBadges: Boolean = false,
    val libraries: List<Library> = emptyList(),
    // Episode History's Recorded Shows: its cards (a show with its count, or one recording).
    val cards: List<RecordingCard> = emptyList(),
)

/**
 * Where Episode History's row goes among the others (its Position setting, as on the web): before
 * the first Recently added row unless set otherwise; a row it should follow that isn't there puts
 * it before Recently added, then last.
 */
internal fun recordedRowIndex(
    keys: List<String>,
    position: String?,
): Int {
    val latest = keys.indexOfFirst { it.startsWith("latest-") }.takeIf { it >= 0 } ?: keys.size
    fun after(key: String) = keys.indexOf(key).takeIf { it >= 0 }?.plus(1) ?: latest
    return when (position) {
        "top" -> 0
        "after-continue-watching" -> after("resume")
        "after-next-up" -> after("nextup")
        "bottom" -> keys.size
        else -> latest
    }
}

/** A Recorded Shows card as a poster: the show's picture, its name and the newest one under it. */
private fun RecordingCard.asLibItem(): LibItem? {
    val uuid = id.toUuid() ?: return null
    return LibItem(
        id = uuid,
        name = name,
        type = type,
        year = null,
        overview = null,
        runtimeMin = null,
        played = unplayedCount == 0,
        resumeMs = 0,
        unplayed = unplayedCount,
        season = null,
        episode = null,
        seriesId = imageId?.toUuid(),
        seriesName = null,
        officialRating = null,
    )
}

private var webRowsCache: Pair<String, List<WebRow>> = "" to emptyList()

/**
 * Home's rows as the web client's Home has them, in the order chosen in its Settings › Home:
 * My media, Continue watching, Next up, and Recently added in each library (less those left out of
 * "Latest" there, or turned off here). Live TV's sections are the tiles above; music and books
 * aren't for this TV.
 */
@Composable
private fun WebHomeRows(
    onOpen: (UUID, LibItem) -> Unit,
    onOpenLibrary: (UUID) -> Unit,
    onOpenShow: (String) -> Unit,
    returnPoster: UUID?,
    entry: FocusRequester,
    onReturned: () -> Unit,
    modifier: Modifier,
) {
    val prefs = Jdvr.prefs
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf(webRowsCache.takeIf { it.first == Jdvr.serverKey }?.second.orEmpty()) }
    // The libraries shown in the menu (Continue watching / Next up open in one of them).
    var shownLibs by remember { mutableStateOf<List<Library>>(emptyList()) }
    LaunchedEffect(prefs.hiddenLibraries, prefs.homeHiddenLibraries, prefs.libraryOrder, prefs.homeRowsOff) {
        while (true) {
            val b = Jdvr.backend
            attempt { b.libraries() }?.let { all ->
                val libs = all.filter { it.id.toString() !in prefs.hiddenLibraries }.inMenuOrder()
                shownLibs = libs
                val sections = b.homeSections() ?: listOf("smalllibrarytiles", "resume", "nextup", "latestmedia")
                val excluded = b.latestExcluded()
                val recordings = b.recordingLibraries()
                val out = mutableListOf<WebRow>()
                sections.distinct().forEach { section ->
                    when (section) {
                        "smalllibrarytiles", "librarybuttons" -> if (prefs.homeRowShown("media") && libs.isNotEmpty()) out += WebRow("media", "My media", libraries = libs)
                        "resume" -> if (prefs.homeRowShown("resume")) b.resumeItems(16)?.takeIf { it.isNotEmpty() }?.let { out += WebRow("resume", "Continue watching", it) } else Unit
                        "nextup" -> if (prefs.homeRowShown("nextup")) b.nextUp(16)?.takeIf { it.isNotEmpty() }?.let { out += WebRow("nextup", "Next up", it) } else Unit
                        "latestmedia" ->
                            libs.filter { it.id !in excluded && it.id.toString() !in prefs.homeHiddenLibraries }.forEach { l ->
                                b.latestIn(l.id)?.takeIf { it.isNotEmpty() }?.let { out += WebRow("latest-${l.id}", "Recently added in ${l.name}", it, l.id, newBadges = l.id in recordings) }
                            }
                    }
                }
                // Episode History's row (the web's "Recorded Shows"), where its settings put it.
                if (prefs.homeRowShown("recorded")) {
                    b.recordingsRow()?.takeIf { it.settings.enabled && it.cards.isNotEmpty() }?.let { r ->
                        val row = WebRow("recorded", r.settings.title?.takeIf { it.isNotBlank() } ?: "Recorded Shows", r.cards.mapNotNull { it.asLibItem() }, newBadges = true, cards = r.cards)
                        out.add(recordedRowIndex(out.map { it.key }, r.settings.position), row)
                    }
                }
                rows = out
                webRowsCache = Jdvr.serverKey to out
                // The poster is gone (deleted, or no longer in a row): focus goes to Watch live.
                if (returnPoster != null && out.none { r -> r.items.any { it.id == returnPoster } }) onReturned()
            }
            delay(5 * 60_000L)
        }
    }
    // The same poster can be in two rows (Continue watching and its library's): focus goes back to the first.
    val backRow = rows.indexOfFirst { r -> r.items.any { it.id == returnPoster } }
    Column(modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEachIndexed { ri, row ->
            key(row.key) {
                if (row.key == "recorded") {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(row.title, color = Jc.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text("newest first · from Episode History", color = Jc.Muted, fontSize = 13.sp)
                    }
                } else {
                    Text(row.title, color = Jc.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                if (row.key == "media") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) {
                        itemsIndexed(row.libraries, key = { _, it -> it.id }) { i, lib ->
                            LibraryTile(lib, if (i == 0) Modifier.focusProperties { left = FocusRequester.Cancel } else Modifier) { onOpenLibrary(lib.id) }
                        }
                    }
                } else {
                    val start = if (ri == backRow) row.items.indexOfFirst { it.id == returnPoster }.coerceAtLeast(0) else 0
                    LazyRow(
                        state =
                            androidx.compose.foundation.lazy
                                .rememberLazyListState(initialFirstVisibleItemIndex = start),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        itemsIndexed(row.items, key = { _, it -> it.id }) { i, item ->
                            val back = ri == backRow && item.id == returnPoster
                            val m =
                                Modifier
                                    .then(if (i == 0) Modifier.focusProperties { left = FocusRequester.Cancel } else Modifier)
                                    .then(if (back) Modifier.focusRequester(entry).onFocusChanged { if (it.isFocused) onReturned() } else Modifier)
                            val card = row.cards.getOrNull(i)
                            PosterCard(item, m, newBadge = row.newBadges, sub = card?.subtitle, recording = (card?.recordingCount ?: 0) > 0) {
                                val lib = row.library
                                if (card != null && card.type == "Series") {
                                    // A show: its recordings (Recorded Shows' page for it).
                                    onOpenShow(card.id)
                                } else if (card != null) {
                                    // One recording: its details, in the library it's in.
                                    scope.launch {
                                        val full = attempt { Jdvr.backend.libItem(item.id) } ?: return@launch
                                        val found = Jdvr.backend.libraryOf(item.id)
                                        val target = found?.takeIf { f -> shownLibs.any { it.id == f } } ?: shownLibs.firstOrNull()?.id ?: found
                                        target?.let { onOpen(it, full) }
                                    }
                                } else if (lib != null) {
                                    onOpen(lib, item)
                                } else {
                                    // Continue watching / Next up: the library it's in (any shown one if that's hidden).
                                    scope.launch {
                                        val shown = shownLibs
                                        val found = Jdvr.backend.libraryOf(item.seriesId ?: item.id)
                                        val target = found?.takeIf { f -> shown.isEmpty() || shown.any { it.id == f } } ?: shown.firstOrNull()?.id ?: found
                                        target?.let { onOpen(it, item) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A library in My media: its picture, its name under it. */
@Composable
private fun LibraryTile(
    lib: Library,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(Modifier.width(196.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = homePanel2(), focusedContainerColor = homePanel2()),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(lib.name, color = Jc.Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AsyncImage(model = Jdvr.backend.imageUrl(lib.id, 240), contentDescription = lib.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Text(lib.name, color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A library poster: the show's for an episode; its name, and the episode or year under it. */
@Composable
private fun PosterCard(
    item: LibItem,
    modifier: Modifier,
    // The recordings' row: "N new" / "New" on what's unwatched, as New recordings had.
    newBadge: Boolean = false,
    // The line under the name, where the item's own wouldn't say it (Recorded Shows' newest recording).
    sub: String? = null,
    // Still being recorded: a red "Recording" tag.
    recording: Boolean = false,
    onClick: () -> Unit,
) {
    Column(Modifier.width(132.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().aspectRatio(2f / 3f),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = homePanel2(), focusedContainerColor = homePanel2()),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Its name shows where there's no picture (a recording still in progress, say).
                Text(item.seriesName ?: item.name, color = Jc.Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(10.dp))
                AsyncImage(model = Jdvr.backend.imageUrl(item.seriesId ?: item.id, 330), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (newBadge) {
                    val n = if (item.type == "Series") item.unplayed ?: 0 else if (item.played) 0 else 1
                    if (n > 0) {
                        Text(
                            if (n > 1) "$n new" else "New",
                            color = Jc.Text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .background(Jc.Ink.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                if (recording) {
                    Row(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .background(Jc.Ink.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(Jc.Recording, CircleShape))
                        Text("Recording", color = Jc.Text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                // Started, not finished (Continue watching): how far in.
                val total = (item.runtimeMin ?: 0) * 60_000
                if (item.resumeMs > 0 && total > 0) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(Jc.Ink.copy(alpha = 0.7f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((item.resumeMs.toFloat() / total).coerceIn(0.03f, 1f)).background(Jc.Focus))
                    }
                }
                val badge = item.unplayed?.takeIf { it > 0 && item.type == "Series" && !newBadge }?.toString()
                badge?.let {
                    Text(
                        it,
                        color = Jc.Text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .background(Jc.Ink.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Text(item.seriesName ?: item.name, color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val line = sub ?: if (item.seriesName != null) listOfNotNull(item.seasonEpisode, item.name).joinToString(" · ") else item.year?.toString()
        line?.let { Text(it, color = Jc.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun LiveCard(
    channel: Channel?,
    fromStart: UUID?,
    // The programme's "recording" is only JellyDVR Live's buffer (kept from when someone tuned in).
    buffer: Boolean,
    symbols: MarkSymbols?,
    entry: FocusRequester,
    modifier: Modifier,
    onPlayChannel: (UUID) -> Unit,
    onPlayRecording: (PlayRecording) -> Unit,
    onGuide: () -> Unit,
) {
    val p = channel?.now
    Column(
        modifier.background(homePanel(), RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("BACK TO LIVE · LAST CHANNEL", color = Jc.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(listOfNotNull(channel?.number, channel?.name).joinToString(" "), color = Jc.Muted, fontSize = 16.sp)
            Text(p?.name ?: channel?.name ?: "…", color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val sub = listOfNotNull(p?.let { listOfNotNull(it.season?.let { s -> "S$s" }, it.episode?.let { e -> "E$e" }).joinToString("").ifEmpty { null } }, p?.rawEpisodeTitle?.let { Marks.parse(it, symbols).title }).joinToString(" · ")
        if (sub.isNotEmpty()) Text(sub, color = Jc.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p != null) {
            val total = Duration.between(p.start, p.end).toMinutes().coerceAtLeast(1)
            val done = Duration.between(p.start, LocalDateTime.now()).toMinutes().coerceIn(0, total)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.start.time(), color = Jc.Muted, fontSize = 13.sp)
                Box(Modifier.weight(1f).height(5.dp).background(Jc.Line, RoundedCornerShape(3.dp))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(done.toFloat() / total).background(Jc.Focus, RoundedCornerShape(3.dp)))
                }
                Text(p.end.time(), color = Jc.Muted, fontSize = 13.sp)
                if (p.isRecording && buffer) {
                    Text("● Buffer", color = Jc.Muted, fontSize = 13.sp)
                } else if (p.isRecording) {
                    Text("● Recording", color = Jc.Recording, fontSize = 13.sp)
                }
            }
        }
        Box(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // A TV not allowed live TV (JellyDVR Space's device rights) keeps the button for focus, and says so.
            val live = deviceRights().liveTv
            // ◄ from here opens the menu (focus search would jump down to the first poster).
            Button(if (live) "Watch live" else "Live TV is off for this TV", primary = live, modifier = Modifier.focusRequester(entry).focusProperties { left = FocusRequester.Cancel }) { if (live) channel?.let { onPlayChannel(it.id) } }
            // Short labels: with all three, "Watch from start" left Guide squeezed to one letter.
            if (fromStart != null) {
                Button(if (buffer) "From tune-in" else "From start") { onPlayRecording(PlayRecording(fromStart, startMs = 0L, liveChannelId = channel?.id)) }
            }
            Button("Guide", onClick = onGuide)
        }
    }
}

/** Home's first card on a server with no Live TV: says so, and offers Search (focus starts here). */
@Composable
private fun NoLiveTvCard(
    entry: FocusRequester,
    modifier: Modifier,
    onSearch: () -> Unit,
) {
    Column(
        modifier.background(homePanel(), RoundedCornerShape(14.dp)).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("LIVE TV", color = Jc.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(NO_LIVE_TV, color = Jc.Text, fontSize = 16.sp)
        Box(Modifier.weight(1f))
        Button("Search your libraries", primary = true, modifier = Modifier.focusRequester(entry), onClick = onSearch)
        // This card replaces the live card once Home knows there's no Live TV; the focus that was
        // on its Watch live button went with it, so it comes here.
        LaunchedEffect(Unit) {
            entry.focusSoon()
        }
    }
}

@Composable
private fun NewCard(
    c: RecordingCard,
    modifier: Modifier,
    surfaceModifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            onClick = onClick,
            modifier = surfaceModifier.weight(1f, fill = false).aspectRatio(16f / 9f),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = homePanel2(), focusedContainerColor = homePanel2()),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Box(Modifier.fillMaxSize()) {
                Jdvr.backend.wideImageUrl(c.imageId ?: c.id, 300)?.let { AsyncImage(model = it, contentDescription = c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Text(
                    if (c.count > 1) "${c.unplayedCount} new" else "New",
                    color = Jc.Text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .background(Jc.Ink.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Text(c.name, color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        c.subtitle?.let { Text(it, color = Jc.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}
