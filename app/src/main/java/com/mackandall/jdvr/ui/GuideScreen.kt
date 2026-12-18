package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mackandall.jdvr.data.Channel
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.MarkSymbols
import com.mackandall.jdvr.data.OverrunMarks
import com.mackandall.jdvr.data.Program
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.plainId
import com.mackandall.jdvr.player.pictureBorder
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

// The span shown (Settings › Guide › Hours shown; ⏪/⏩ in the guide). A state read, so it redraws.
private val windowMinutes: Long get() = Jdvr.prefs.guideHours * 60L
private const val STEP_MINUTES = 30L

// Programmes are fetched in blocks reaching well past the window, so moving it never shows empty
// rows. Each fetch is for every channel and takes a moment; with only the window loaded, quick
// presses at the right edge kept cancelling it, the focused programme scrolled out of a row with
// nothing new in it, and focus fell to another channel.
private const val BLOCK_HOURS = 3L
private val fetchHours: Long get() = maxOf(9L, Jdvr.prefs.guideHours + BLOCK_HOURS + 1)

private fun blockStart(t: LocalDateTime): LocalDateTime = t.truncatedTo(ChronoUnit.HOURS).let { it.minusHours(it.hour % BLOCK_HOURS) }

// Settings › Guide › Channel column: narrower with the number or the logo alone.
private val ChannelColumn get() =
    when (Jdvr.prefs.guideChannels) {
        com.mackandall.jdvr.data.Prefs.CH_NUMBER -> 76.dp
        com.mackandall.jdvr.data.Prefs.CH_LOGO -> 108.dp
        else -> 150.dp
    }

// Settings › Guide › Rows: compact is one line per programme; medium is two, closer together.
private val RowHeight get() =
    when {
        compact -> 40.dp
        medium -> 50.dp
        else -> 62.dp
    }

private val compact get() = Jdvr.prefs.guideRows == com.mackandall.jdvr.data.Prefs.ROWS_COMPACT
private val medium get() = Jdvr.prefs.guideRows == com.mackandall.jdvr.data.Prefs.ROWS_MEDIUM

/** Marks the guide adds from our plugins: unkept live TV buffers (faint) and live Comskip scans (CS). */
internal data class GuideExtras(
    val buffers: Set<String> = emptySet(),
    val scanning: Map<String, Int?> = emptyMap(),
    // Programmes a Recording Favourite will record (JellyDVR Schedule): SageTV's green cells.
    val favourites: Set<String> = emptySet(),
) {
    fun isBuffer(p: Program) = p.id.toString().plainId() in buffers

    fun isFavourite(p: Program) = p.id.toString().plainId() in favourites

    fun realRecording(p: Program) = p.isRecording && !isBuffer(p)

    fun scanning(p: Program) = p.id.toString().plainId() in scanning
}

internal val LocalGuideExtras = androidx.compose.runtime.compositionLocalOf { GuideExtras() }

/** The channel last focused in the guide (this run): where the guide opens next time. */
private var lastGuideChannel: Pair<String, UUID>? = null

/** Each programme cell's own focus handle, by programme id: to put focus back on exactly that cell. */
internal val LocalCellFocus = androidx.compose.runtime.staticCompositionLocalOf { mutableMapOf<UUID, FocusRequester>() }

/**
 * The time ▲▼ keep to from a programme: now when it's on now (the next channel's programme on now too,
 * never one that ended since the window's half hour began), else its start, or the window's.
 */
internal fun guideAnchor(
    start: LocalDateTime,
    end: LocalDateTime,
    windowStart: LocalDateTime,
    now: LocalDateTime,
): LocalDateTime = maxOf(if (!start.isAfter(now) && end.isAfter(now)) now else start, windowStart)

private fun floorToHalfHour(t: LocalDateTime): LocalDateTime = t.truncatedTo(ChronoUnit.HOURS).plusMinutes(if (t.minute >= 30) 30 else 0)

/**
 * The guide: channels down, a 2-hour window of programmes across. Right past the end of a row moves
 * the window 30 minutes later (left moves it back, not before now); select a programme for its
 * panel (watch, record, record series, record this instead, Recording Favourite).
 */
@Composable
internal fun GuideScreen(
    entry: FocusRequester,
    onPlay: (UUID) -> Unit,
    onPlayRecording: (com.mackandall.jdvr.PlayRecording) -> Unit,
    // The channel the live player is on (null when it's closed).
    watching: UUID? = null,
    // Opened at a later time (SageTV's "Tonight") or on a chosen channel ("Jump to a channel").
    startAt: LocalDateTime? = null,
    startChannel: UUID? = null,
    // The channel playing on in the guide's picture after Back from live TV (null: none).
    livePicture: com.mackandall.jdvr.player.MainPicture? = null,
    // Watch here: that channel in the guide's picture, staying in the guide.
    onWatchHere: (UUID) -> Unit = {},
) {
    val infoOnTop = Jdvr.prefs.guideInfo == com.mackandall.jdvr.data.Prefs.TOP
    val infoBelow = Jdvr.prefs.guideInfo == com.mackandall.jdvr.data.Prefs.BOTTOM
    // Above or below: the details on a band, the grid at full width.
    val infoBand = infoOnTop || infoBelow
    val sideLeft = !infoBand && Jdvr.prefs.guideSide == com.mackandall.jdvr.data.Prefs.LEFT
    var channels by remember { mutableStateOf<List<Channel>?>(null) }
    var windowStart by remember { mutableStateOf(floorToHalfHour(maxOf(startAt ?: LocalDateTime.now(), LocalDateTime.now()))) }
    var programs by remember { mutableStateOf<Map<UUID, List<Program>>>(emptyMap()) }
    // The span `programs` covers for every channel (null until the first fetch lands).
    var loaded by remember { mutableStateOf<Pair<LocalDateTime, LocalDateTime>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Program?>(null) }
    var focused by remember { mutableStateOf<Program?>(null) }
    // Resting on a programme fetches what its menu needs, so OK opens it complete. Moving on
    // before the pause is up fetches nothing (scrolling through the guide asks the server nothing).
    LaunchedEffect(focused?.id) {
        val p = focused ?: return@LaunchedEffect
        delay(350)
        Answers.prefetch(ProgramAsk.panel(p))
    }
    // The programme picked to watch: where focus goes back to when the player closes. Kept apart
    // from `focused`, because as the panel and then the player go away, focus falls on whatever
    // cell is at that spot on screen (rows above), and the guide scrolls to it.
    var returnTo by remember { mutableStateOf<Program?>(null) }

    // How long the key now pressed has been held (its repeats), for CH+/CH− speeding up.
    var keyRepeats by remember { mutableStateOf(0) }
    // The last key pressed in the guide, and when: whether focus on the top buttons was put there.
    var lastKey by remember { mutableStateOf<Key?>(null) }
    var lastKeyAt by remember { mutableStateOf(0L) }

    // Actions opened by holding OK: the held press's repeats and release are swallowed, or they would
    // press the panel's first button (Watch live) and tune the channel. A fresh OK press works again.
    var okHeld by remember { mutableStateOf(false) }
    // The channel whose schedule is open (◄ from now to its logo, OK): shown in place of the grid.
    var scheduleFor by remember { mutableStateOf<Channel?>(null) }
    // Its programmes (for the menu's "more on this channel"), and one picked there to bring on screen.
    var scheduleList by remember { mutableStateOf<List<Program>>(emptyList()) }
    var scheduleScrollTo by remember { mutableStateOf<UUID?>(null) }
    // The channel logos' focus handles (Settings › Guide › Channel schedule), and which one has focus.
    val channelSchedule = Jdvr.prefs.guideChannelSchedule
    val tileFocus = remember { mutableMapOf<UUID, FocusRequester>() }
    var tileFocused by remember { mutableStateOf<UUID?>(null) }
    // Back from a channel's schedule is putting focus on this channel's logo: focus passing
    // through the title row's buttons meanwhile mustn't scroll the guide to the top.
    var restoringTo by remember { mutableStateOf<UUID?>(null) }
    val listState =
        androidx.compose.foundation.lazy
            .rememberLazyListState()
    // After the window moves: which channel and moment should take focus.
    var pendingFocus by remember { mutableStateOf<Pair<UUID, LocalDateTime>?>(null) }
    val symbols = rememberMarkSymbols()
    var extras by remember { mutableStateOf(GuideExtras()) }
    val cellFocus = remember { mutableMapOf<UUID, FocusRequester>() }
    val guideScope = androidx.compose.runtime.rememberCoroutineScope()
    // What the last action did, shown briefly once its panel has closed.
    var guideNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(guideNote) {
        if (guideNote != null) {
            delay(3500)
            guideNote = null
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            val favourites =
                if (Jc.Style == UiStyle.Sage) {
                    Jdvr.backend
                        .upcoming()
                        .orEmpty()
                        .filter { it.kind == "favourite" }
                        .mapNotNull { it.programId?.plainId() }
                        .toSet()
                } else {
                    emptySet()
                }
            extras = GuideExtras(Jdvr.backend.bufferPrograms(), Jdvr.backend.guideScanning(), favourites)
            // Sports overruns: late games and the recordings given extra time for them.
            OverrunMarks.refresh(force = true)
            delay(60_000)
        }
    }

    // Channel groups (NextPVR's; on Jellyfin all channels / favourites): a button by the title picks the one shown, and it's kept.
    var groups by remember { mutableStateOf<List<String>>(emptyList()) }
    val groupFocus = remember { FocusRequester() }
    val hoursFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { groups = attempt { Jdvr.backend.channelGroups() } ?: emptyList() }
    val group = Jdvr.prefs.channelGroup
    LaunchedEffect(group) {
        try {
            channels = Jdvr.backend.channels()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Loading channels failed")
            error = "Couldn't load channels: ${e.message}"
        }
    }

    val block = blockStart(windowStart)
    LaunchedEffect(channels, block, reload, Jdvr.prefs.guideHours) {
        val list = channels ?: return@LaunchedEffect
        val from = block
        val to = block.plusHours(fetchHours)
        try {
            // The first screenful of channels first, then the rest: decoding a whole block (~600
            // programmes, ~670 KB) takes an onn stick ~3.5 s; the server answers in ~40 ms.
            val keepAfter = floorToHalfHour(LocalDateTime.now()).minusHours(1)
            val batches = if (list.size > FIRST_BATCH) listOf(list.take(FIRST_BATCH), list.drop(FIRST_BATCH)) else listOf(list)
            for (batch in batches) {
                val fetched = Jdvr.backend.programs(batch.map { it.id }, from, to).groupBy { it.channelId }
                val asked = batch.map { it.id }.toSet()
                // Keep what was loaded outside this block (moving back shows it at once); drop what has ended.
                // What a channel has no listings for in this block (all of it on an IPTV channel without
                // any) gets "No guide data" entries, to land on and watch.
                programs =
                    (programs.keys + fetched.keys + asked).associateWith { id ->
                        val old = programs[id].orEmpty()
                        val got = fetched[id].orEmpty()
                        val fresh = if (id in asked) Program.fillGaps(got, id, from, to) else got
                        (fresh + if (id in asked) old.filter { !it.end.isAfter(from) || !it.start.isBefore(to) } else old)
                            .filter { it.end.isAfter(keepAfter) }
                            .distinctBy { it.id }
                            .sortedBy { it.start }
                    }
            }
            focused?.let { f -> programs[f.channelId]?.firstOrNull { it.id == f.id }?.let { focused = it } }
            loaded =
                loaded?.takeIf { (f, t) -> !from.isAfter(t) && !to.isBefore(f) }?.let { (f, t) -> minOf(f, from) to maxOf(t, to) }
                    ?: (from to to)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Loading programmes failed")
            error = "Couldn't load the guide: ${e.message}"
        }
    }

    // A channel's tuner was let go (Stop, or leaving live TV): its buffer's recording mark goes as
    // soon as the server has answered, not at the next refresh.
    val stopsAnswered = com.mackandall.jdvr.data.BufferEvents.answered
    LaunchedEffect(stopsAnswered) {
        if (stopsAnswered == 0) return@LaunchedEffect
        reload++
        attempt { Jdvr.backend.bufferPrograms() }?.let { extras = extras.copy(buffers = it) }
    }

    // Keep "now" honest: refresh dots and the window's start every couple of minutes.
    LaunchedEffect(Unit) {
        while (true) {
            delay(120_000)
            val floor = floorToHalfHour(LocalDateTime.now())
            if (windowStart.isBefore(floor)) windowStart = floor
            reload++
        }
    }

    // Closing the panel: focus goes back to the programme it was opened on (else it lands on
    // whatever comes first in the grid, channels away).
    fun closePanel() {
        val id = selected?.id
        // Focus to the cell first, while the panel is still up: taking the panel away with its
        // button focused let Android hand focus to the first thing on the page, Hours, which shows
        // the top rows, and the guide jumped there (on a slower box the cell was gone by then).
        if (id != null && cellFocus[id]?.tryFocus() == true) {
            selected = null
            return
        }
        selected = null
        if (id != null) {
            guideScope.launch {
                // Once the panel is gone and the grid has redrawn, focus that exact cell.
                repeat(10) {
                    delay(60)
                    val r = cellFocus[id] ?: return@repeat
                    if (r.tryFocus()) return@launch
                }
            }
        }
    }

    // The channel group or Hours button took focus. Moved up there: the top rows show. Given it by
    // Android, as the first thing on the page when what had focus went away (the player closing,
    // Back to the guide with the picture): focus goes back to the programme, and the guide stays.
    fun headerFocused() {
        if (restoringTo != null) return
        val put = lastKey != null && lastKey != Key.Back && System.currentTimeMillis() - lastKeyAt < 1500
        val p = returnTo ?: focused
        if (put || p == null) {
            guideScope.launch { listState.scrollToItem(0) }
            return
        }
        guideScope.launch {
            repeat(10) {
                if (cellFocus[p.id]?.tryFocus() == true) return@launch
                delay(60)
            }
        }
    }

    // "Other airings" of a programme, opened from its panel (which closes as the dialog takes focus).
    var airingsFor by remember { mutableStateOf<Program?>(null) }
    // The panel Other airings was opened from: closing them opens it again.
    var panelBehindAirings by remember { mutableStateOf<Program?>(null) }

    // Focus gone from the actions panel (◄ to the menu, or back into the grid): it closes. After a
    // moment, so a button the panel swaps for another (Record → Cancel recording) doesn't close it.
    var panelHasFocus by remember { mutableStateOf(false) }
    var panelHadFocus by remember(selected?.id) { mutableStateOf(false) }
    LaunchedEffect(panelHasFocus, selected?.id) {
        if (panelHasFocus) {
            panelHadFocus = true
        } else if (panelHadFocus && selected != null) {
            delay(200)
            selected = null
        }
    }

    @Composable
    fun Actions(p: Program) {
        BackHandler { closePanel() }
        ProgramPanel(
            program = p,
            channel = channels?.firstOrNull { it.id == p.channelId },
            symbols = symbols,
            onWatch = {
                returnTo = p
                selected = null
                onPlay(p.channelId)
            },
            onWatchHere =
                if (livePicture != null && p.channelId != livePicture.channelId) {
                    {
                        closePanel()
                        onWatchHere(p.channelId)
                    }
                } else {
                    null
                },
            onPlayItem = {
                returnTo = p
                selected = null
                onPlayRecording(it)
            },
            onWatchFromStart = { itemId ->
                returnTo = p
                selected = null
                onPlayRecording(com.mackandall.jdvr.PlayRecording(itemId, startMs = 0L))
            },
            onChanged = { reload++ },
            onClose = { closePanel() },
            onOtherAirings = {
                panelBehindAirings = p
                airingsFor = it
            },
            // The channel schedule has no details band: its menu shows the picture and every tag,
            // and the show's next airings on the channel.
            rich = scheduleFor != null,
            extra =
                if (scheduleFor != null) {
                    {
                        MoreOnChannel(p, scheduleList, symbols) { o ->
                            scheduleScrollTo = o.id
                            focused = o
                            selected = o
                        }
                    }
                } else {
                    null
                },
            onProgramChanged = { np ->
                programs = programs + (np.channelId to programs[np.channelId].orEmpty().map { if (it.id == np.id) np else it })
                if (focused?.id == np.id) focused = np
            },
            // An action that worked: close the panel, say what happened, refresh the guide.
            onActed = { msg ->
                guideNote = msg
                closePanel()
                guideScope.launch {
                    delay(1500) // the server schedules in the background
                    reload++
                    // A favourite's airings are scheduled after it's saved: look again once they're in.
                    delay(4500)
                    reload++
                }
            },
            modifier = Modifier.onFocusChanged { panelHasFocus = it.hasFocus },
        )
    }

    // ▲▼ keep to the time picked with ◄► (a guide's "column"): from a long programme, Compose's own
    // focus search aims at the middle of the cell and lands an hour or more ahead, then drifts on.
    var anchor by remember { mutableStateOf<LocalDateTime?>(null) }
    // The cell a ▲▼ is moving to: its focus mustn't reset the anchor.
    var verticalTo by remember { mutableStateOf<UUID?>(null) }
    var gridHasFocus by remember { mutableStateOf(false) }

    // Where a row starts: what's on now, not what ended since the window's half hour began.
    fun onAt(): LocalDateTime = maxOf(windowStart, LocalDateTime.now())

    fun onCellFocused(p: Program) {
        focused = p
        lastGuideChannel = Jdvr.serverKey to p.channelId
        if (p.id == verticalTo) verticalTo = null else anchor = guideAnchor(p.start, p.end, windowStart, LocalDateTime.now())
    }

    // ▲▼: the programme on at the anchor time in the next channel with guide data that way.
    fun moveVertical(
        dir: Int,
        rows: Int = 1,
    ): Boolean {
        val list = channels ?: return false
        val from = focused ?: return false
        val at = maxOf(anchor ?: from.start, windowStart)
        val windowEnd = windowStart.plusMinutes(windowMinutes)
        var t = list.indexOfFirst { it.id == from.channelId }
        if (t < 0) return false
        // A page (CH+/CH−): straight to the row a page away (the last row at most), then on as for ▲▼.
        if (rows > 1) {
            val goal = (t + dir * rows).coerceIn(0, list.lastIndex)
            if (goal == t) return true
            t = goal - dir
        }
        var target: Program? = null
        while (target == null) {
            t += dir
            // The edge: stay put (▲ off the top goes to the channel group button, else the Hours button).
            if (t !in list.indices) return true.also { if (t < 0) (if (groups.size > 1) groupFocus else hoursFocus).tryFocus() }
            val row = programs[list[t].id].orEmpty().filter { it.end.isAfter(windowStart) && it.start.isBefore(windowEnd) }.sortedBy { it.start }
            target = row.firstOrNull { !it.start.isAfter(at) && it.end.isAfter(at) } ?: row.firstOrNull { it.start.isAfter(at) } ?: row.lastOrNull()
        }
        val goal = target
        val index = t
        verticalTo = goal.id
        if (cellFocus[goal.id]?.let { it.tryFocus() } == true && focused?.id == goal.id) return true
        // Its row isn't laid out yet (fast scrolling): bring it on screen, then focus it.
        guideScope.launch {
            val visible = listState.layoutInfo.visibleItemsInfo
            val shown = visible.size.coerceAtLeast(1)
            if (visible.none { it.index == index }) listState.scrollToItem(if (dir > 0) (index - shown + 2).coerceAtLeast(0) else index)
            repeat(20) {
                if (cellFocus[goal.id]?.let { it.tryFocus() } == true && focused?.id == goal.id) return@launch
                kotlinx.coroutines.delay(16)
            }
        }
        return true
    }

    // A channel's logo (its row scrolled on screen first when it isn't laid out).
    fun focusTile(
        index: Int,
        dir: Int = 0,
    ): Boolean {
        val ch = channels?.getOrNull(index) ?: return false
        if (tileFocus[ch.id]?.tryFocus() == true && tileFocused == ch.id) return true
        guideScope.launch {
            val visible = listState.layoutInfo.visibleItemsInfo
            val shown = visible.size.coerceAtLeast(1)
            if (visible.none { it.index == index }) listState.scrollToItem(if (dir > 0) (index - shown + 2).coerceAtLeast(0) else index)
            repeat(20) {
                if (tileFocus[ch.id]?.tryFocus() == true && tileFocused == ch.id) return@launch
                delay(16)
            }
        }
        return true
    }

    // A CH+/CH− step (Settings › Guide): a screenful (the rows on screen less one, so the last row stays
    // in sight) or a set number of channels; held down with "Speeds up", ×2 after ~1 s and ×4 after ~2 s.
    fun pageRows(): Int {
        val step = Jdvr.prefs.guidePageRows.takeIf { it > 0 } ?: (listState.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
        val boost = if (!Jdvr.prefs.guideFastHold) 1 else when {
            keyRepeats >= 30 -> 4
            keyRepeats >= 10 -> 2
            else -> 1
        }
        return step * boost
    }

    // ▲▼ go logo to logo; CH+/CH− a page; ► back to what's on now; ◄ isn't used, so it opens the menu.
    fun onTileKey(
        ch: Channel,
        key: Key,
    ): Boolean {
        val list = channels ?: return false
        val i = list.indexOfFirst { it.id == ch.id }
        return when (key) {
            Key.DirectionUp -> {
                if (i <= 0) true.also { (if (groups.size > 1) groupFocus else hoursFocus).tryFocus() } else focusTile(i - 1, -1)
            }

            Key.DirectionDown -> {
                if (i >= list.lastIndex) true else focusTile(i + 1, 1)
            }

            Key.ChannelUp, Key.PageUp -> {
                if (i <= 0) true else focusTile((i - pageRows()).coerceAtLeast(0), -1)
            }

            Key.ChannelDown, Key.PageDown -> {
                if (i >= list.lastIndex) true else focusTile((i + pageRows()).coerceAtMost(list.lastIndex), 1)
            }

            Key.DirectionRight -> {
                val windowEnd = windowStart.plusMinutes(windowMinutes)
                val p = programs[ch.id].orEmpty().firstOrNull { it.end.isAfter(onAt()) && it.start.isBefore(windowEnd) }
                p != null && cellFocus[p.id]?.tryFocus() == true
            }

            else -> {
                false
            }
        }
    }

    // Back, scrolled down (Settings › Guide › Back in the guide): to the top channel, at what's on now.
    // Not while a channel plays in the guide's picture: then Back is for that (stop it, or full
    // screen), and the guide stays on the channel.
    val backRow =
        channels?.indexOfFirst { it.id == (tileFocused ?: focused?.channelId?.takeIf { gridHasFocus }) } ?: -1
    val pictureUp = com.mackandall.jdvr.player.LivePictures.main != null
    BackHandler(enabled = Jdvr.prefs.guideBackTop && selected == null && scheduleFor == null && backRow > 0 && !pictureUp) {
        if (tileFocused != null) {
            focusTile(0, -1)
        } else {
            anchor = onAt()
            moveVertical(-1, backRow)
        }
    }

    fun onTileFocused(ch: Channel) {
        tileFocused = ch.id
        lastGuideChannel = Jdvr.serverKey to ch.id
        // The details show what's on it now; ▲▼ after ► keep to now.
        programs[ch.id].orEmpty().firstOrNull { it.end.isAfter(onAt()) }?.let { focused = it }
        anchor = onAt()
    }

    // Back from a channel's schedule: the guide, on that channel's logo.
    fun closeSchedule() {
        val ch = scheduleFor ?: return
        scheduleFor = null
        scheduleList = emptyList()
        scheduleScrollTo = null
        returnTo = null
        programs[ch.id].orEmpty().firstOrNull { it.end.isAfter(onAt()) }?.let { focused = it }
        restoringTo = ch.id
        guideScope.launch {
            try {
                // Its row on screen first (the logo can't take focus until it's drawn).
                channels?.indexOfFirst { it.id == ch.id }?.takeIf { it >= 0 }?.let { i ->
                    delay(16)
                    listState.scrollToItem((i - 2).coerceAtLeast(0))
                }
                repeat(20) {
                    delay(50)
                    if (tileFocus[ch.id]?.tryFocus() == true && tileFocused == ch.id) return@launch
                }
            } finally {
                restoringTo = null
            }
        }
    }

    // Moves the window; false when it can't (already at now), so Left can open the rail instead.
    fun shift(
        minutes: Long,
        channelId: UUID,
    ): Boolean {
        val floor = floorToHalfHour(LocalDateTime.now())
        val next = windowStart.plusMinutes(minutes).let { if (it.isBefore(floor)) floor else it }
        if (next == windowStart) return false
        // Not past what's loaded: wait for the next block rather than show rows with nothing to focus.
        val end = loaded?.second
        if (minutes > 0 && (end == null || next.plusMinutes(windowMinutes).isAfter(end))) return true
        windowStart = next
        pendingFocus = channelId to (if (minutes > 0) next.plusMinutes(windowMinutes - STEP_MINUTES) else maxOf(next, LocalDateTime.now()))
        return true
    }

    // Wider or narrower (⏪/⏩, the Hours button): the focused programme stays focused, or, when the
    // narrower window no longer reaches it, its channel's last programme in the window takes focus.
    fun zoom(dir: Int) {
        val options = com.mackandall.jdvr.data.Prefs.GUIDE_HOURS
        val i = options.indexOf(Jdvr.prefs.guideHours).coerceAtLeast(0)
        val next = options[(i + dir).coerceIn(0, options.lastIndex)]
        if (next == Jdvr.prefs.guideHours) return
        Jdvr.prefs.changeGuideHours(next)
        val f = focused ?: return
        if (!f.start.isBefore(windowStart.plusMinutes(next * 60L))) pendingFocus = f.channelId to windowStart.plusMinutes(next * 60L - STEP_MINUTES)
    }

    // Opening: the channel last focused in the guide, else the one last watched; its row scrolled
    // near the top so it's there to take focus.
    val openingOn =
        remember {
            startChannel ?: lastGuideChannel?.takeIf { it.first == Jdvr.serverKey }?.second ?: runCatching { UUID.fromString(Jdvr.session.lastChannelId) }.getOrNull()
        }
    // Where the opening programme is looked for: now, or the time asked for.
    val openingAt = remember { maxOf(startAt ?: LocalDateTime.now(), LocalDateTime.now()) }
    LaunchedEffect(channels) {
        val list = channels ?: return@LaunchedEffect
        if (focused != null || returnTo != null) return@LaunchedEffect
        val index = list.indexOfFirst { it.id == openingOn }.takeIf { it >= 0 } ?: return@LaunchedEffect
        listState.scrollToItem((index - 2).coerceAtLeast(0))
    }

    // Channels changed in the player (▲▼, CH±, digits, mini guide): Back lands on the one last
    // watched, so its row is scrolled on screen while the player is up, ready to take focus.
    LaunchedEffect(watching) {
        val ch = watching ?: return@LaunchedEffect
        val picked = returnTo ?: return@LaunchedEffect
        if (picked.channelId == ch) return@LaunchedEffect
        val index = channels?.indexOfFirst { it.id == ch }?.takeIf { it >= 0 } ?: return@LaunchedEffect
        val now = LocalDateTime.now()
        returnTo = programs[ch].orEmpty().firstOrNull { it.end.isAfter(now) } ?: return@LaunchedEffect
        listState.scrollToItem((index - 2).coerceAtLeast(0))
    }

    // Background art: the programme the cursor has rested on for the set time (Settings).
    val artSeconds = Jdvr.prefs.guideArtSeconds
    var art by remember { mutableStateOf<Program?>(null) }
    LaunchedEffect(focused?.id, artSeconds) {
        if (artSeconds <= 0) {
            art = null
        } else {
            val p = focused ?: return@LaunchedEffect
            kotlinx.coroutines.delay(artSeconds * 1000L)
            art = p
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalGuideExtras provides extras, LocalCellFocus provides cellFocus) {
        // A key pressed in the guide means focus is where the user put it: the way back in follows it again.
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                if (okHeld && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        okHeld = false
                    } else {
                        return@onPreviewKeyEvent true
                    }
                }
                if (e.type == KeyEventType.KeyDown) {
                    returnTo = null
                    keyRepeats = e.nativeKeyEvent.repeatCount
                    lastKey = e.key
                    lastKeyAt = System.currentTimeMillis()
                }
                // ⏩ shows more hours, ⏪ fewer (not while a programme's actions are open; in a channel's schedule they page).
                if (e.type == KeyEventType.KeyDown && selected == null && scheduleFor == null) {
                    when (e.key) {
                        Key.MediaFastForward -> return@onPreviewKeyEvent true.also { zoom(1) }
                        Key.MediaRewind -> return@onPreviewKeyEvent true.also { zoom(-1) }
                    }
                }
                // ▲▼ in the grid (not in the actions panel over it).
                if (e.type == KeyEventType.KeyDown && gridHasFocus && selected == null && tileFocused == null && scheduleFor == null) {
                    when (e.key) {
                        Key.DirectionDown -> return@onPreviewKeyEvent moveVertical(1)
                        Key.DirectionUp -> return@onPreviewKeyEvent moveVertical(-1)
                        // CH+/CH− (and Page keys): a page at a time, for long channel lists.
                        Key.ChannelDown, Key.PageDown -> return@onPreviewKeyEvent moveVertical(1, pageRows())
                        Key.ChannelUp, Key.PageUp -> return@onPreviewKeyEvent moveVertical(-1, pageRows())
                    }
                }
                false
            },
        ) {
            GuideArt(art)
            Column(Modifier.fillMaxSize()) {
                // "Beside the guide": a quarter of the width shows the programme the cursor is on, or its
                // actions after OK; on the right, or the left (Settings › Guide).
                @Composable
                fun RowScope.sidePanel() {
                    if (!infoBand && scheduleFor == null) {
                        Box(Modifier.weight(0.26f).fillMaxHeight().background(guidePanel(0.6f))) {
                            val p = selected
                            if (p == null) {
                                focused?.let { InfoPanel(it, channels?.firstOrNull { c -> c.id == it.channelId }, symbols, hint = if (tileFocused != null) TILE_HINT else liveHint(it, livePicture), live = livePicture, liveChannel = channels?.firstOrNull { c -> c.id == livePicture?.channelId }) }
                                    ?: if (channels?.isEmpty() != true) Text("Move through the guide to see a programme here; OK for what you can do with it.", color = Jc.Muted, fontSize = 15.sp, modifier = Modifier.padding(22.dp)) else Unit
                            } else {
                                // Its actions open over the guide (below), docked or floating.
                                InfoPanel(p, channels?.firstOrNull { c -> c.id == p.channelId }, symbols, live = livePicture, liveChannel = channels?.firstOrNull { c -> c.id == livePicture?.channelId })
                            }
                        }
                    }
                }

                // "Above the guide" / "Below the guide" (Settings): the details on a band, the grid at full width.
                @Composable
                fun band() =
                    // Light: the picture sits behind the details.
                    Box(Modifier.fillMaxWidth().height(BandHeight).background(guidePanel(0.3f))) {
                        focused?.let { InfoBand(it, channels?.firstOrNull { c -> c.id == it.channelId }, symbols, hint = if (tileFocused != null) TILE_HINT else liveHint(it, livePicture), live = livePicture, liveChannel = channels?.firstOrNull { c -> c.id == livePicture?.channelId }) }
                            ?: if (channels?.isEmpty() != true) Text("Move through the guide to see a programme here; OK for what you can do with it.", color = Jc.Muted, fontSize = 15.sp, modifier = Modifier.padding(22.dp)) else Unit
                    }
                // Not in a channel's schedule: its list takes the whole height, its menu the details.
                if (infoOnTop && scheduleFor == null) band()
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (sideLeft) sidePanel()
                    val sched = scheduleFor
                    if (sched != null) {
                        ChannelSchedule(
                            channel = sched,
                            symbols = symbols,
                            reload = reload,
                            entry = entry,
                            home = (returnTo ?: focused)?.id,
                            actionsOpen = selected != null || airingsFor != null,
                            onFocused = { focused = it },
                            onSelect = { selected = it },
                            onClose = { closeSchedule() },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onLoaded = { scheduleList = it },
                            scrollTo = scheduleScrollTo,
                            onWatch = { onPlay(sched.id) },
                        )
                    } else {
                        Column(Modifier.weight(if (infoBand) 1f else 0.74f).fillMaxHeight().padding(start = 20.dp, top = if (infoOnTop) 8.dp else 20.dp)) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text("Guide", color = Jc.Title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                                Text(windowStart.day(), color = Jc.Muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 4.dp))
                                error?.let { Text(it, color = Jc.Amber, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                                guideNote?.let { Text(it, color = Jc.Focus, fontSize = 15.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                                // ▼ from the title row's buttons: the first channel's programme on now (Compose's own search lands rows lower).
                                val downToFirstRow =
                                    Modifier.onPreviewKeyEvent { e ->
                                        if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                                        val first = channels?.firstOrNull() ?: return@onPreviewKeyEvent false
                                        val p = programs[first.id].orEmpty().firstOrNull { it.end.isAfter(onAt()) } ?: return@onPreviewKeyEvent false
                                        cellFocus[p.id]?.let { it.tryFocus() } == true
                                    }
                                if (groups.size > 1) {
                                    val shown = group.takeIf { it in groups } ?: groups.first()
                                    // OK steps to the next group.
                                    // The way in from the menu too, when the group has no channels to focus.
                                    val way = if (channels?.isEmpty() == true) Modifier.focusRequester(entry) else Modifier
                                    Button(
                                        "Channels: $shown",
                                        compact = true,
                                        // Up here, the top rows are shown (▲ came from the first channel).
                                        modifier =
                                            Modifier
                                                .padding(bottom = 2.dp)
                                                .focusRequester(groupFocus)
                                                .then(way)
                                                .onFocusChanged { if (it.isFocused) headerFocused() }
                                                .then(downToFirstRow),
                                    ) {
                                        Jdvr.prefs.changeChannelGroup(groups[(groups.indexOf(shown) + 1) % groups.size])
                                    }
                                }
                                // OK: the next width (wider, then back to the narrowest). ⏪/⏩ do the same from anywhere in the guide.
                                Button(
                                    "Hours: ${Jdvr.prefs.guideHours}",
                                    compact = true,
                                    modifier =
                                        Modifier
                                            .padding(bottom = 2.dp)
                                            .focusRequester(hoursFocus)
                                            // Not until the programmes are in: opening, focus is for the grid (it took this button, drawn unfocused).
                                            .focusProperties { canFocus = loaded != null }
                                            .onFocusChanged { if (it.isFocused) headerFocused() }
                                            .then(downToFirstRow),
                                ) {
                                    val options = com.mackandall.jdvr.data.Prefs.GUIDE_HOURS
                                    Jdvr.prefs.changeGuideHours(options[(options.indexOf(Jdvr.prefs.guideHours) + 1) % options.size])
                                }
                                // JDVR Estuary: what the cell colours mean, and the recording dots.
                                if (Jc.Style == UiStyle.Estuary) EstuaryLegend(channels?.size, Modifier.padding(start = 10.dp, bottom = 6.dp))
                            }
                            val list = channels
                            if (list == null) {
                                Spacer(12)
                                if (error == null) Text("Loading the guide…", color = Jc.Muted, fontSize = 16.sp)
                                return@Column
                            }
                            if (list.isEmpty() && groups.size > 1 && group in groups) {
                                Spacer(12)
                                Text(
                                    if (Jdvr.isNextPvr) {
                                        "No channels in “$group”. Its channels are set in NextPVR's Channels settings."
                                    } else {
                                        "No channels in “$group”. Mark channels as favourites in Jellyfin's web client."
                                    },
                                    color = Jc.Muted,
                                    fontSize = 16.sp,
                                    modifier = Modifier.fillMaxWidth(0.8f),
                                )
                                return@Column
                            }
                            if (list.isEmpty()) {
                                Spacer(12)
                                Text(NO_LIVE_TV, color = Jc.Muted, fontSize = 16.sp, modifier = Modifier.fillMaxWidth(0.8f))
                                return@Column
                            }
                            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                                val gridWidth = maxWidth - ChannelColumn - 12.dp
                                val perMinute = gridWidth / windowMinutes.toFloat()
                                Column {
                                    TimeRuler(windowStart, perMinute)
                                    Box {
                                        // Behind the cells: shows in the gaps between them, never over the titles.
                                        NowLine(windowStart, perMinute)
                                        // The way back in (after the rail or a player): the programme picked to watch, else the last one on;
                                        // opening the guide, what's on now on the channel last focused in it (else the one last watched).
                                        val home =
                                            (returnTo ?: focused ?: (openingOn?.takeIf { on -> list.any { it.id == on } } ?: list.first().id).let { ch -> programs[ch].orEmpty().firstOrNull { it.end.isAfter(openingAt) } })
                                                ?.takeIf { p -> list.any { it.id == p.channelId } }
                                        LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 40.dp), modifier = Modifier.onFocusChanged { gridHasFocus = it.hasFocus }) {
                                            items(list, key = { it.id }) { ch ->
                                                GuideRow(
                                                    channel = ch,
                                                    programs = programs[ch.id].orEmpty(),
                                                    loading = loaded == null,
                                                    windowStart = windowStart,
                                                    perMinute = perMinute,
                                                    gridWidth = gridWidth,
                                                    symbols = symbols,
                                                    pendingFocus = pendingFocus?.takeIf { it.first == ch.id }?.second,
                                                    onFocusTaken = { pendingFocus = null },
                                                    onSelect = { p ->
                                                        // No guide data: nothing to act on but watching the channel.
                                                        if (p.noGuide || p.isOn() && (Jdvr.prefs.guideOkWatch || (livePicture != null && p.channelId == livePicture.channelId))) {
                                                            returnTo = p
                                                            onPlay(p.channelId)
                                                        } else {
                                                            selected = p
                                                        }
                                                    },
                                                    // OK watches: holding OK (or Menu) opens the actions.
                                                    onHold = if (Jdvr.prefs.guideOkWatch) ({ p ->
                                                        okHeld = true
                                                        if (p.noGuide) onPlay(p.channelId) else selected = p
                                                    }) else null,
                                                    onFocused = { onCellFocused(it) },
                                                    playing = livePicture?.channelId == ch.id,
                                                    entry = if (ch.id == (home?.channelId ?: list.first().id)) entry else null,
                                                    entryProgram = home?.id,
                                                    onShift = { minutes -> shift(minutes, ch.id) },
                                                    tile =
                                                        if (channelSchedule) {
                                                            ChannelTile(
                                                                registry = tileFocus,
                                                                onFocus = { has ->
                                                                    if (has) {
                                                                        onTileFocused(ch)
                                                                    } else if (tileFocused == ch.id) {
                                                                        tileFocused = null
                                                                    }
                                                                },
                                                                onOpen = {
                                                                    tileFocused = null
                                                                    scheduleFor = ch
                                                                },
                                                                onKey = { key -> onTileKey(ch, key) },
                                                                fromNow = { focusTile(list.indexOfFirst { it.id == ch.id }) },
                                                                ready = loaded != null,
                                                            )
                                                        } else {
                                                            null
                                                        },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!sideLeft) sidePanel()
                }
                if (infoBelow && scheduleFor == null) band()
            }
            // A programme's actions: a panel over the right of the grid, its buttons in two columns.
            selected?.let { p ->
                ProgramActionsHost(onDismiss = { closePanel() }) { Actions(p) }
            }
            airingsFor?.let { p ->
                AiringsDialog(
                    programId = p.id,
                    onNote = { msg ->
                        guideNote = msg
                        guideScope.launch {
                            delay(1500) // the server schedules in the background
                            reload++
                        }
                    },
                    onDismiss = {
                        airingsFor = null
                        // Back to the panel it was opened from (its programme may have changed there).
                        panelBehindAirings?.let { from ->
                            panelBehindAirings = null
                            selected = programs[from.channelId]?.firstOrNull { it.id == from.id } ?: from
                            return@AiringsDialog
                        }
                        // Back to the programme it was opened from.
                        guideScope.launch {
                            repeat(10) {
                                delay(60)
                                val r = cellFocus[p.id] ?: return@repeat
                                if (r.tryFocus()) return@launch
                            }
                        }
                    },
                )
            }
        }
    }
}

/** The guide's panels: see-through when background art is on (Settings), so the picture shows. */
@Composable
internal fun guidePanel(alpha: Float = 0.78f): Color = if (Jdvr.prefs.guideArtSeconds > 0) Jc.Panel.seeThrough(alpha) else Jc.Panel

/**
 * Behind the guide: the rested-on programme's picture, faded in at the top right behind the
 * details; a portrait poster (no wide picture) fills the screen blurred instead.
 */
@Composable
private fun GuideArt(program: Program?) {
    // Its picture (NextPVR: fanart; Jellyfin: the guide's own, blurred when it's a poster).
    val url = program?.takeIf { !it.noGuide }?.let { Jdvr.backend.imageUrl(it.id, 1080) }
    FadingBackdrop(program?.id, url, null)
}

/** Recording / buffer / live-scan chips for the programme in the info area. */
@Composable
private fun GuideChips(p: Program) {
    val x = LocalGuideExtras.current
    if (x.realRecording(p)) Chip(if (p.seriesTimerId != null) "● series recording" else "● recording", Jc.Recording)
    if (x.isBuffer(p)) Chip("live TV buffer", Jc.Muted)
    if (x.scanning(p)) Chip("CS · finding commercials" + (x.scanning[p.id.toString().plainId()]?.let { " · ${it}m" } ?: ""), Jc.Amber)
    OverrunChips(p.id.toString().plainId())
    StillRecordingChip(p)
}

/** A recording before this programme still running into its extra time: "● still recording SNL until 1:17 AM". */
@Composable
internal fun StillRecordingChip(p: Program) {
    val om = OverrunMarks.latest ?: return
    val plain = p.id.toString().plainId()
    val r =
        om.tails(p.channelId.toString().plainId()).firstOrNull { r ->
            r.programId != plain && r.listedEnd?.isBefore(p.end) == true && r.tailUntil?.isAfter(p.start) == true
        } ?: return
    val until = r.tailUntil ?: return
    Chip("● still recording ${r.title.ifBlank { "the show before" }} until ${until.time()}" + (if (r.gameTitle.isNotBlank()) " · game ran late" else ""), Jc.Recording)
}

/** Sports overruns: the game's clock ("LIVE · 4th 2:10"), and a recording's extra time ("+22 min · game ran late"). */
@Composable
internal fun OverrunChips(programId: String) {
    val om = OverrunMarks.latest ?: return
    om.game(programId)?.let { g ->
        Chip(g.label + if (g.late && !g.final) (g.estimatedEnd?.let { " · ends ≈ ${it.time()}" } ?: "") else "", if (g.final) Jc.Muted else Jc.Recording)
    }
    om.recording(programId)?.sentence?.let { Chip(it, Jc.Amber) }
    om.shift(programId)?.let { Chip("≈ ${it.shiftMinutes} min late · game before it", Jc.Amber) }
}

// Settings › Guide › Rows: a slimmer band with shorter rows, so about 4, 6 or 8 channels fit.
private val BandHeight get() =
    when {
        compact -> 128.dp
        medium -> 152.dp
        else -> 200.dp
    }
private val PictureWidth get() =
    when {
        compact -> 160.dp
        medium -> 184.dp
        else -> 240.dp
    }

/** Nothing for today (the band's times are today's unless it says), "Tomorrow", else the date. */
private fun relativeDay(t: LocalDateTime): String? =
    when (
        java.time.temporal.ChronoUnit.DAYS
            .between(java.time.LocalDate.now(), t.toLocalDate())
    ) {
        0L -> null
        1L -> "Tomorrow"
        -1L -> "Yesterday"
        else -> t.day()
    }

/**
 * The programme under the cursor on a band above or below the guide, laid out like Recorded Shows'
 * By date details: its picture (with how far along it is, when it's on now), the titles, the
 * channel's logo beside the when, the chips, and the description with what OK does.
 */
@Composable
private fun InfoBand(
    p: Program,
    channel: Channel?,
    symbols: MarkSymbols?,
    hint: String? = null,
    live: com.mackandall.jdvr.player.MainPicture? = null,
    liveChannel: Channel? = null,
) {
    val marks = Marks.parse(p.rawEpisodeTitle, symbols)
    val now = LocalDateTime.now()
    val on = p.isOn(now)
    // The picture once the cursor has rested a moment: NextPVR fetches each show it hasn't seen from
    // Schedules Direct, so scrolling past shouldn't ask for every one.
    var pictureFor by remember { mutableStateOf<UUID?>(null) }
    LaunchedEffect(p.id) {
        delay(400)
        pictureFor = p.id
    }
    val small = compact || medium
    Row(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = if (small) 10.dp else 14.dp), horizontalArrangement = Arrangement.spacedBy(if (small) 18.dp else 22.dp)) {
        Column(Modifier.width(PictureWidth), verticalArrangement = Arrangement.spacedBy(if (small) 6.dp else 8.dp)) {
            // A channel playing on in the guide (Back from live TV): its picture instead of the art.
            if (live != null) {
                LiveBox(live)
                if (p.channelId != live.channelId || !on) {
                    LiveCaption(liveChannel)
                    return@Column
                }
            } else
            // The channel's logo underneath: it shows when the programme has no picture.
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Jc.Panel2, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                channel?.logoUrl?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(0.5f)) }
                AsyncImage(
                    model = if (pictureFor == p.id && !p.noGuide) Jdvr.backend.wideImageUrl(p.id, 300) else null,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                )
            }
            if (on && !p.noGuide) {
                val total = Duration.between(p.start, p.end).toMinutes().coerceAtLeast(1)
                val done = Duration.between(p.start, now).toMinutes().coerceIn(0, total)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(p.start.time(), color = Jc.Muted, fontSize = 12.sp, maxLines = 1, softWrap = false)
                    Box(Modifier.weight(1f).height(4.dp).background(Jc.Line, RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(done.toFloat() / total).background(Jc.Focus, RoundedCornerShape(2.dp)))
                    }
                    Text(p.end.time(), color = Jc.Muted, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }
        }
        // The programme in the middle: title (and episode), its facts, the description, then chips and what OK does.
        val minutes = Duration.between(p.start, p.end).toMinutes()
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (small) 3.dp else 6.dp)) {
            val episodeTitle = marks.title?.takeIf { it.isNotBlank() }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(p.name, color = Jc.Title, fontSize = if (small) 20.sp else 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                episodeTitle?.let { Text(it, color = Jc.Text, fontSize = if (small) 15.sp else 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 2.dp)) }
            }
            val facts = listOfNotNull(p.seasonEpisode?.replace(":", " "), p.year?.toString(), p.rating, "$minutes min".takeUnless { p.noGuide }).joinToString(" · ")
            Text(facts, color = Jc.Muted, fontSize = if (small) 13.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.overview ?: "", color = Jc.Text.copy(alpha = 0.85f), fontSize = if (small) 13.sp else 16.sp, lineHeight = if (small) 17.sp else 22.sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val storedIn = rememberStoredIn(p.id, p.isMovie)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GuideChips(p)
                if (p.isNew && Jdvr.prefs.guideNewBadge) Chip("new", Jc.Green)
                if (p.isRepeat) Chip("repeat", Jc.Muted)
                if (p.isMovie) Chip("movie", Jc.Muted)
                MarkChips(marks)
                storedIn?.let { Chip("stored in $it", Jc.Focus) }
                Spacer(Modifier.weight(1f))
                Text(
                    hint ?: panelHint(p, store = deviceRights().archive && !p.isMovie),
                    color = Jc.Muted,
                    fontSize = if (small) 12.sp else 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        // The channel on the right: logo, number, name, and when (or how long is left).
        Row(Modifier.fillMaxHeight()) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(Jc.Line))
            Column(
                Modifier.width(if (small) 112.dp else 150.dp).fillMaxHeight().padding(start = 16.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(if (small) 2.dp else 4.dp),
            ) {
                channel?.let { c ->
                    Box(
                        Modifier
                            .width(if (small) 64.dp else 84.dp)
                            .height(if (small) 32.dp else 44.dp)
                            .background(Jc.Panel2, RoundedCornerShape(7.dp))
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (c.logoUrl != null) {
                            AsyncImage(model = c.logoUrl, contentDescription = c.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        } else {
                            Text(c.name, color = Jc.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(c.number, color = Jc.Text, fontSize = if (small) 17.sp else 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (!small) Text(c.name, color = Jc.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                }
                val left = Duration.between(now, p.end).toMinutes().coerceAtLeast(1)
                val whenText = if (on) "$left min left" else listOfNotNull(relativeDay(p.start), p.start.time()).joinToString(" ")
                if (!p.noGuide) Text(whenText, color = Jc.Muted, fontSize = if (small) 12.sp else 14.sp, maxLines = 2, textAlign = TextAlign.End)
            }
        }
    }
}

/** The programme under the cursor: what it is, when, and what's planned for it. */
@Composable
private fun InfoPanel(
    p: Program,
    channel: Channel?,
    symbols: MarkSymbols?,
    hint: String? = null,
    live: com.mackandall.jdvr.player.MainPicture? = null,
    liveChannel: Channel? = null,
) {
    val marks = Marks.parse(p.rawEpisodeTitle, symbols)
    Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (live != null) {
            LiveBox(live)
            if (p.channelId != live.channelId || !p.isOn()) LiveCaption(liveChannel)
        }
        Text(p.name, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 3)
        val episode = listOfNotNull(p.seasonEpisode, marks.title).joinToString(" · ")
        if (episode.isNotEmpty()) Text(episode, color = Jc.Text, fontSize = 17.sp)
        Text("${p.start.day()} · ${p.start.time()} – ${p.end.time()}", color = Jc.Muted, fontSize = 15.sp)
        channel?.let { Text("${it.number} ${it.name}", color = Jc.Muted, fontSize = 15.sp) }
        programFacts(p)?.let { Text(it, color = Jc.Text, fontSize = 15.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GuideChips(p)
            if (p.isNew && Jdvr.prefs.guideNewBadge) Chip("new", Jc.Green)
            if (p.isRepeat) Chip("repeat", Jc.Muted)
            if (p.isMovie) Chip("movie", Jc.Muted)
        }
        MarkChips(marks)
        p.overview?.let { Text(it, color = Jc.Muted, fontSize = 15.sp, maxLines = 10, overflow = TextOverflow.Ellipsis) }
        androidx.compose.foundation.layout
            .Spacer(Modifier.weight(1f))
        Text(hint ?: panelHint(p), color = Jc.Muted, fontSize = 13.sp)
    }
}

@Composable
private fun TimeRuler(
    windowStart: LocalDateTime,
    perMinute: Dp,
) {
    Box(Modifier.fillMaxWidth().height(30.dp)) {
        // Every half hour up to 3 hours; on the hour when wider, or the labels run together.
        val step = if (windowMinutes <= 180) STEP_MINUTES else 60L
        var t = if (step == 60L && windowStart.minute != 0) windowStart.plusMinutes(60L - windowStart.minute) else windowStart
        while (t.isBefore(windowStart.plusMinutes(windowMinutes))) {
            val x = ChannelColumn + perMinute * Duration.between(windowStart, t).toMinutes().toFloat()
            Text(t.time(), color = Jc.Muted, fontSize = 14.sp, modifier = Modifier.offset(x = x + 6.dp))
            t = t.plusMinutes(step)
        }
    }
}

@Composable
private fun NowLine(
    windowStart: LocalDateTime,
    perMinute: Dp,
) {
    // Its own clock: "now" read once stayed where it was when the guide opened (nothing
    // else redraws the line until the window moves on at the half hour).
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = LocalDateTime.now()
        }
    }
    val minutes = Duration.between(windowStart, now).seconds / 60f
    if (minutes < 0 || minutes > windowMinutes) return
    Box(
        Modifier
            .offset(x = ChannelColumn + perMinute * minutes)
            .width(2.dp)
            .fillMaxHeight()
            .background(Jc.Focus.copy(alpha = 0.7f)),
    )
}

@Composable
private fun GuideRow(
    channel: Channel,
    programs: List<Program>,
    // Nothing loaded yet: an empty row is still coming, not missing.
    loading: Boolean,
    windowStart: LocalDateTime,
    perMinute: Dp,
    gridWidth: Dp,
    symbols: MarkSymbols?,
    pendingFocus: LocalDateTime?,
    onFocusTaken: () -> Unit,
    onSelect: (Program) -> Unit,
    onFocused: (Program) -> Unit,
    entry: FocusRequester?,
    entryProgram: UUID? = null,
    onHold: ((Program) -> Unit)? = null,
    onShift: (Long) -> Boolean,
    // The channel's logo as a button (opens its schedule); null: just a label.
    tile: ChannelTile? = null,
    // Playing in the guide's picture: marked beside its logo.
    playing: Boolean = false,
) {
    val windowEnd = windowStart.plusMinutes(windowMinutes)
    val visible = programs.filter { it.end.isAfter(windowStart) && it.start.isBefore(windowEnd) }.sortedBy { it.start }
    // Recordings past the window (as far as the guide has loaded): counted on a tab at the row's end.
    val extras = LocalGuideExtras.current
    val later = if (Jdvr.prefs.guideLaterTabs) programs.filter { !it.start.isBefore(windowEnd) && extras.realRecording(it) }.sortedBy { it.start } else emptyList()
    Box(Modifier.height(RowHeight).fillMaxWidth()) {
        if (playing) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 4.dp)
                    .background(Jc.Focus, RoundedCornerShape(3.dp))
                    .padding(horizontal = 3.dp),
            ) { Text("▶", color = Jc.OnFocus, fontSize = 8.sp) }
        }
        Row(Modifier.fillMaxSize().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (tile == null) {
                Row(Modifier.width(ChannelColumn).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) { ChannelLabel(channel) }
            } else {
                ChannelTileCell(channel, tile)
            }
            if (visible.isEmpty()) {
                Box(Modifier.width(gridWidth).fillMaxHeight().background(Jc.Panel, RoundedCornerShape(8.dp)), contentAlignment = Alignment.CenterStart) {
                    Text(if (loading) "Loading…" else "No guide data", color = Jc.Muted, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                }
                return@Row
            }
            visible.forEachIndexed { i, p ->
                val from = if (p.start.isBefore(windowStart)) windowStart else p.start
                val to = if (p.end.isAfter(windowEnd)) windowEnd else p.end
                val width = perMinute * Duration.between(from, to).toMinutes().toFloat()
                // A gap before the first programme (missing guide data).
                if (i == 0 && from.isAfter(windowStart)) {
                    androidx.compose.foundation.layout
                        .Spacer(Modifier.width(perMinute * Duration.between(windowStart, from).toMinutes().toFloat()))
                }
                val wantFocus = pendingFocus != null && !p.start.isAfter(pendingFocus) && p.end.isAfter(pendingFocus)
                // Keyed by programme: without it, moving the window reused the focused cell for another
                // programme, so focus never moved and the info panel kept showing the old one.
                androidx.compose.runtime.key(p.id) {
                    ProgramCell(
                        program = p,
                        width = width,
                        symbols = symbols,
                        requestFocus = wantFocus,
                        onFocusTaken = onFocusTaken,
                        onClick = { onSelect(p) },
                        onHold = onHold?.let { h -> { h(p) } },
                        onFocused = { onFocused(p) },
                        entry = if (p.id == entryProgram || (i == 0 && visible.none { it.id == entryProgram })) entry else null,
                        onEdgeRight = if (i == visible.lastIndex) ({ onShift(STEP_MINUTES) }) else null,
                        // At now: the channel's logo, when it's a button.
                        onEdgeLeft = if (i == 0) ({ onShift(-STEP_MINUTES) || tile?.fromNow?.invoke() == true }) else null,
                    )
                }
            }
        }
        // Sports overruns: a strip along the top from a late game's listed end to when it should end.
        OverrunMarks.latest?.let { om ->
            val left = if (tile == null) ChannelColumn else ChannelColumn - 6.dp
            visible.forEach { p ->
                val g = om.game(p.id.toString().plainId()) ?: return@forEach
                val from = g.listedEnd ?: return@forEach
                val until = g.estimatedEnd ?: return@forEach
                if (!g.late || g.final) return@forEach
                val a = if (from.isBefore(windowStart)) windowStart else from
                val b = if (until.isAfter(windowEnd)) windowEnd else until
                if (!b.isAfter(a)) return@forEach
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .offset(x = left + perMinute * Duration.between(windowStart, a).toMinutes().toFloat())
                        .padding(top = 1.dp)
                        .width(perMinute * Duration.between(a, b).toMinutes().toFloat())
                        .height(4.dp)
                        .background(Jc.Amber, RoundedCornerShape(2.dp)),
                )
            }
            // A recording still running into extra time (a game before it ran late): a red strip along
            // the bottom from its listed end to when it stops, over the programmes it still takes.
            om.tails(channel.id.toString().plainId()).forEach { r ->
                val from = r.listedEnd ?: return@forEach
                val until = r.tailUntil ?: return@forEach
                val a = if (from.isBefore(windowStart)) windowStart else from
                val b = if (until.isAfter(windowEnd)) windowEnd else until
                if (!b.isAfter(a)) return@forEach
                val x = left + perMinute * Duration.between(windowStart, a).toMinutes().toFloat()
                val w = perMinute * Duration.between(a, b).toMinutes().toFloat()
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = x)
                        .padding(bottom = 1.dp)
                        .width(w)
                        .height(4.dp)
                        .background(Jc.Recording, RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)),
                )
                // A tick where it stops (not when that's past the window's end).
                if (!until.isAfter(windowEnd)) {
                    Box(Modifier.align(Alignment.BottomStart).offset(x = x + w - 2.dp).width(2.dp).height(12.dp).background(Jc.Recording))
                }
            }
        }
        later.firstOrNull()?.let { next ->
            Text(
                "● ${later.size} later · ${next.start.time()}",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .background(Jc.Recording.copy(alpha = 0.85f), RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp))
                        .padding(start = 8.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            )
        }
    }
}

/** Channels whose programmes the guide asks for first (about a screenful). */
private const val FIRST_BATCH = 12

private const val TILE_HINT = "OK  This channel's schedule"

/** What a guide row's channel logo does as a button. */
private class ChannelTile(
    val registry: MutableMap<UUID, FocusRequester>,
    val onFocus: (Boolean) -> Unit,
    val onOpen: () -> Unit,
    val onKey: (Key) -> Boolean,
    // ◄ from what's on now: focus this logo (false if it couldn't).
    val fromNow: () -> Boolean,
    // Not until the programmes are in: opening, focus is for the grid (it took the first logo).
    val ready: Boolean,
)

@Composable
private fun RowScope.ChannelLabel(channel: Channel) {
    // Settings › Guide › Channel column. A channel without a number shows its logo or name instead.
    val shows = Jdvr.prefs.guideChannels
    val number = shows != com.mackandall.jdvr.data.Prefs.CH_LOGO && channel.number.isNotBlank()
    val logo = shows != com.mackandall.jdvr.data.Prefs.CH_NUMBER || !number
    // Channels JDVR: a lavender plate with the logo (or name), the number in a darker block at its end.
    if (Jc.Style == UiStyle.Channels) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(vertical = 3.dp, horizontal = 2.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            // Logos are mostly made for dark backgrounds (white CBS): a mid purple under them, lavender for the number.
            if (logo) Box(Modifier.weight(1f).fillMaxHeight().background(ChannelsPlate), contentAlignment = Alignment.Center) {
                if (channel.logoUrl != null) {
                    AsyncImage(model = channel.logoUrl, contentDescription = channel.name, modifier = Modifier.height(if (compact) 24.dp else 30.dp).width(78.dp))
                } else {
                    Text(channel.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
            if (number) Box((if (logo) Modifier.width(44.dp) else Modifier.weight(1f)).fillMaxHeight().background(ChannelsLavender), contentAlignment = Alignment.Center) {
                Text(channel.number, color = ChannelsInk, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        return
    }
    if (number) Text(channel.number, color = if (Jc.Style == UiStyle.Estuary) Jc.Focus else Jc.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = if (logo) Modifier.width(48.dp) else Modifier)
    if (!logo) return
    if (channel.logoUrl != null) {
        AsyncImage(model = channel.logoUrl, contentDescription = channel.name, modifier = Modifier.height(if (compact) 26.dp else 34.dp).width(84.dp))
    } else {
        Text(channel.name, color = Jc.Muted, fontSize = 12.sp, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 90.dp))
    }
}

@Composable
private fun ChannelTileCell(
    channel: Channel,
    tile: ChannelTile,
) {
    val focus = remember(channel.id) { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(channel.id) {
        tile.registry[channel.id] = focus
        onDispose { if (tile.registry[channel.id] === focus) tile.registry.remove(channel.id) }
    }
    val npvr = Jc.Style == UiStyle.NextPvr
    Surface(
        onClick = tile.onOpen,
        modifier =
            Modifier
                .width(ChannelColumn - 6.dp)
                .padding(end = 6.dp)
                .fillMaxHeight()
                .focusRequester(focus)
                .focusProperties { canFocus = tile.ready }
                .onFocusChangedCompat { tile.onFocus(it) }
                .onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && tile.onKey(e.key) },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = if (npvr) Jc.Green else Jc.FocusFill,
                contentColor = Jc.Text,
                focusedContentColor = if (npvr) NextPvrInk else Jc.Text,
            ),
        border = ClickableSurfaceDefaults.border(focusedBorder = if (npvr) Border.None else Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.fillMaxSize().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) { ChannelLabel(channel) }
    }
}

@Composable
private fun ProgramCell(
    program: Program,
    width: Dp,
    symbols: MarkSymbols?,
    requestFocus: Boolean,
    onFocusTaken: () -> Unit,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    entry: FocusRequester?,
    onEdgeRight: (() -> Boolean)?,
    onHold: (() -> Unit)? = null,
    onEdgeLeft: (() -> Boolean)?,
) {
    // Its own handle (stable), registered so the guide can refocus it; plus the screen's entry when
    // it's the way back in.
    val focus = remember(program.id) { FocusRequester() }
    val registry = LocalCellFocus.current
    androidx.compose.runtime.DisposableEffect(program.id) {
        registry[program.id] = focus
        onDispose { if (registry[program.id] === focus) registry.remove(program.id) }
    }
    LaunchedEffect(requestFocus) {
        if (requestFocus) {
            focus.tryFocus()
            onFocusTaken()
        }
    }
    val marks = Marks.parse(program.rawEpisodeTitle, symbols)
    val extras = LocalGuideExtras.current
    // Sports overruns: the game's clock, a recording's extra time, a show pushed back.
    val overruns = OverrunMarks.latest
    val plain = program.id.toString().plainId()
    val ovGame = overruns?.game(plain)
    val ovRec = overruns?.recording(plain)
    val ovTag = ovRec?.tag
    val ovShift = overruns?.shift(plain)
    // The name that fits the cell (wider guides make cells narrow): its room is the cell less the
    // padding, the recording dot and the CS tag.
    val measurer =
        androidx.compose.ui.text
            .rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shortNames = Jdvr.prefs.guideShortNames
    val pad = if (width < 60.dp) 4.dp else 8.dp
    val newBadge = program.isNew && Jdvr.prefs.guideNewBadge && width >= 120.dp
    val room = width - 4.dp - pad * 2 - (if (program.isRecording) 14.dp else 0.dp) - (if (newBadge) 38.dp else 0.dp) - (if (extras.scanning(program)) 28.dp else 0.dp) - (if (ovTag != null) (ovTag.length * 7 + 12).dp else 0.dp)
    val name =
        remember(program.name, room, shortNames) {
            if (!shortNames) {
                program.name
            } else {
                val style =
                    androidx.compose.ui.text
                        .TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                val roomPx = with(density) { room.toPx() }
                GuideNames.pick(program.name) { measurer.measure(it, style, maxLines = 1).size.width <= roomPx }
            }
        }
    // SageTV: red cells will record, green ones a Recording Favourite will; the focused one is glossy.
    val sage = Jc.Style == UiStyle.Sage
    // NextPVR: deep red cells will record; the focused cell turns green, or bright red if it records.
    val npvr = Jc.Style == UiStyle.NextPvr
    // Channels JDVR: purple cells, gold ones will record; the focused cell goes pale lavender with dark type.
    val chan = Jc.Style == UiStyle.Channels
    // JDVR Estuary: cells in their genre's colour; the focused one cyan.
    val estuary = Jc.Style == UiStyle.Estuary
    var cellFocused by remember { mutableStateOf(false) }
    val idle =
        when {
            chan && extras.realRecording(program) -> Color(0xFF8A7623)
            chan -> Color(0xFF3B2B63)
            estuary -> estuaryGenreColour(program)
            sage && extras.isFavourite(program) -> Jc.Green.copy(alpha = 0.55f)
            sage && extras.realRecording(program) -> Jc.Recording.copy(alpha = 0.45f)
            npvr && extras.realRecording(program) -> Color(0xFF8F0A00)
            extras.realRecording(program) -> Jc.Recording.copy(alpha = 0.14f)
            else -> guidePanel()
        }
    val npvrFocus = if (extras.realRecording(program)) Color(0xFFD60E00) else Jc.Green
    // Dark type on the green, white on red and everywhere else.
    val darkType = (npvr && cellFocused && !extras.realRecording(program)) || (chan && cellFocused)
    val darkInk = if (chan) ChannelsInk else NextPvrInk
    val titleColor = if (darkType) darkInk else Jc.Text
    val subColor =
        if (darkType) {
            darkInk.copy(alpha = 0.75f)
        } else if (estuary) {
            Color.White.copy(alpha = 0.78f)
        } else if (npvr && cellFocused) {
            Color.White.copy(alpha = 0.8f)
        } else {
            Jc.Muted
        }
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier =
            Modifier
                .width((width - 4.dp).coerceAtLeast(8.dp))
                .padding(end = 4.dp)
                .fillMaxHeight()
                .focusRequester(focus)
                .then(if (entry != null) Modifier.focusRequester(entry) else Modifier)
                .onFocusChangedCompat {
                    cellFocused = it
                    if (it) onFocused()
                }.onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        e.key == Key.DirectionRight && onEdgeRight != null -> onEdgeRight()

                        // At now already: not used, so it reaches the screen and opens the rail.
                        e.key == Key.DirectionLeft && onEdgeLeft != null -> onEdgeLeft()

                        // OK watches: Menu (or Info) opens the actions, as holding OK does.
                        onHold != null && (e.key == Key.Menu || e.key == Key.Info) -> true.also { onHold() }

                        else -> false
                    }
                },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(if (estuary) 0.dp else if (chan) 4.dp else 8.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = idle,
                focusedContainerColor =
                    if (npvr) {
                        npvrFocus
                    } else if (chan) {
                        Color(0xFFE4D9FF)
                    } else {
                        Jc.FocusFill
                    },
                contentColor = Jc.Text,
                focusedContentColor = titleColor,
            ),
        border = ClickableSurfaceDefaults.border(focusedBorder = if (npvr || chan || estuary) Border.None else Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Box(Modifier.fillMaxSize()) {
        ovShift?.let { s ->
            // Where it will really start: a thin amber bar from the shifted start.
            val minutes = Duration.between(program.start, program.end).toMinutes().coerceAtLeast(1)
            val inset = (width - 4.dp) * (s.shiftMinutes.toFloat() / minutes).coerceIn(0f, 0.95f)
            Box(Modifier.align(Alignment.BottomStart).padding(start = inset, bottom = 2.dp).fillMaxWidth().height(3.dp).background(Jc.Amber.copy(alpha = 0.85f), RoundedCornerShape(2.dp)))
        }
        Column((if (sage && cellFocused) Modifier.sageGloss() else Modifier).fillMaxSize().padding(horizontal = pad, vertical = if (compact || medium) 2.dp else 5.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Red for a recording, two dots when a series records it; faint for a live TV buffer
                // (only kept if someone presses Record).
                if (program.isRecording) {
                    if (program.seriesTimerId != null && !extras.isBuffer(program)) {
                        SeriesDots(height = 8.dp)
                    } else {
                        Box(Modifier.size(8.dp).background(Jc.Recording.copy(alpha = if (extras.isBuffer(program)) 0.35f else 1f), CircleShape))
                    }
                }
                // Compact rows: a size smaller and lighter, so names sit in the shorter cells and more of them fit.
                Text(name, color = titleColor, fontSize = if (compact) 13.sp else 14.sp, fontWeight = if (compact) FontWeight.Medium else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                // Compact: the marks after the title, the episode line left to the details.
                if (compact) CellMarks(marks, ovGame, subColor)
                if (newBadge) NewBadge(cellFocused)
                if (extras.scanning(program)) Text("CS", color = Jc.OnAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.background(Jc.Amber, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
                if (ovTag != null) {
                    val follow = ovRec.role == "followup"
                    val faint = ovRec.isEstimate || ovRec.kept
                    Text(
                        ovTag,
                        color = if (faint) Jc.Amber else if (follow) Jc.Text else Jc.OnAmber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier =
                            (if (faint) Modifier.border(1.dp, Jc.Amber, RoundedCornerShape(4.dp)) else Modifier.background(if (follow) Jc.Focus.copy(alpha = 0.5f) else Jc.Amber, RoundedCornerShape(4.dp)))
                                .padding(horizontal = 4.dp),
                    )
                }
            }
            val sub = marks.title ?: if (program.isMovie) "Movie" else null
            if (!compact) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CellMarks(marks, ovGame, subColor)
                    if (sub != null) Text(sub, color = subColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        }
    }
}

/**
 * First run (Settings › Guide › New programmes): a small green NEW after the title, as the web
 * guide's New. On the focused cell dark with green type, so it shows on a green focus too.
 */
@Composable
private fun NewBadge(focused: Boolean) {
    Text(
        "NEW",
        color = if (focused) Jc.Green else Jc.Ink,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.background(if (focused) Jc.Ink else Jc.Green, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
    )
}

/** A guide cell's marks: skipped, another airing, in the library, watched, and a late game's clock. */
@Composable
private fun CellMarks(
    marks: Marks,
    ovGame: com.mackandall.jdvr.data.OverrunGame?,
    subColor: Color,
) {
    if (marks.skipped) Text("■", color = Jc.Amber, fontSize = 12.sp)
    if (marks.otherAiring) Text("↪", color = Jc.Focus, fontSize = 12.sp)
    if (marks.inLibrary) Text("●", color = Jc.Green, fontSize = 12.sp)
    if (marks.watched) Text("✓", color = Jc.Green, fontSize = 12.sp)
    ovGame?.let { g -> Text(g.label, color = if (g.final) subColor else Jc.Recording, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
}

// Channels JDVR's guide colours.
internal val ChannelsInk = Color(0xFF1D1631)
internal val ChannelsLavender = Color(0xFFCDBDF2)
internal val ChannelsPlate = Color(0xFF5B4694)

/** JDVR Estuary's guide legend: a swatch per genre colour, then the red recording dot. */
@Composable
private fun EstuaryLegend(
    channelCount: Int?,
    modifier: Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(
            "News" to EstuaryNews,
            "Movies" to EstuaryMovie,
            "Sports" to EstuarySport,
            "Drama" to EstuaryDrama,
            "Comedy" to EstuaryComedy,
            "Kids" to EstuaryKids,
            "Other" to EstuaryOther,
        ).forEach { (name, c) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(width = 11.dp, height = 8.dp).background(c))
                Text(name, color = Color(0xFFDCE7EC), fontSize = 11.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(7.dp).background(Jc.Recording, CircleShape))
            Text("Will record", color = Color(0xFFDCE7EC), fontSize = 11.sp)
        }
        // Estuary's footer count.
        channelCount?.let { Text("Channels: $it", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp)) }
    }
}

private val EstuaryNews = Color(0xFF2D5F86)
private val EstuaryMovie = Color(0xFF7A4A2A)
private val EstuarySport = Color(0xFF3D6B2E)
private val EstuaryDrama = Color(0xFF5B3D70)
private val EstuaryComedy = Color(0xFF6E6326)
private val EstuaryKids = Color(0xFF2E6A6A)
private val EstuaryOther = Color(0xFF33505C)

/** JDVR Estuary: a guide cell's colour by its genre (news, movie, sport, drama, comedy, other). */
internal fun estuaryGenreColour(p: Program): Color {
    val g = p.genres.joinToString(" ").lowercase()
    return when {
        p.isMovie || "movie" in g || "film" in g -> EstuaryMovie
        "news" in g || "weather" in g -> EstuaryNews
        "sport" in g || "football" in g || "basketball" in g || "baseball" in g || "hockey" in g || "soccer" in g -> EstuarySport
        "comedy" in g || "sitcom" in g -> EstuaryComedy
        "drama" in g || "crime" in g || "mystery" in g || "thriller" in g || "suspense" in g -> EstuaryDrama
        "children" in g || "kids" in g || "animat" in g || "anime" in g -> EstuaryKids
        else -> EstuaryOther
    }
}

/** What OK opens on [p] when it doesn't watch: the programme panel, and its main choices (Watch only while on). */
private fun panelHint(p: Program, store: Boolean = false): String =
    // NextPVR's panel has no Recording Favourites and no archive ("store").
    "OK: " + listOfNotNull(if (p.isOn()) "watch" else null, "record", if (p.isOn()) null else "other airings", if (Jdvr.isNextPvr) null else "favourites", if (store && !Jdvr.isNextPvr) "store" else null)
        .joinToString(", ")

/** What OK does on [p] while a channel plays in the guide's picture, or when OK watches (null: the usual hint). */
private fun liveHint(
    p: Program,
    live: com.mackandall.jdvr.player.MainPicture?,
): String? {
    // Nothing to record or look up: OK only watches.
    if (p.noGuide) return if (p.channelId == live?.channelId) "OK  Full screen" else "OK  Watch"
    // Settings › Guide › OK on a programme on now: Watch the channel (hold OK for its actions).
    val okWatch = Jdvr.prefs.guideOkWatch && p.isOn()
    if (live == null) return if (okWatch) "OK  Watch · hold OK  record" + (if (Jdvr.isNextPvr) "" else " · favourites") else null
    return when {
        p.channelId == live.channelId && p.isOn() -> "OK  Full screen · " + (if (okWatch) "hold OK  record · " else "") + "Back  " + if (Jdvr.prefs.guideBack == com.mackandall.jdvr.data.Prefs.FULL) "Full screen" else "Stop playing"
        okWatch -> "OK  Watch · hold OK  watch here · record"
        p.isOn() -> "OK  Watch here · full screen · record"
        else -> null
    }
}

/** The channel playing on in the guide: its video, LIVE, and whether its sound is on. */
@Composable
private fun LiveBox(live: com.mackandall.jdvr.player.MainPicture) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black)
            .pictureBorder(RoundedCornerShape(10.dp)),
    ) {
        com.mackandall.jdvr.player.LivePictureView(live.player, Modifier.fillMaxSize())
        if (live.stream.tuning) {
            Text("Tuning…", color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
        }
        Text(
            "LIVE",
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .background(Jc.Recording, RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
        )
        val sound =
            when (Jdvr.prefs.guideSound) {
                com.mackandall.jdvr.data.Prefs.MUTE -> "muted"
                com.mackandall.jdvr.data.Prefs.ON -> "sound on"
                else -> "sound low"
            }
        Text(
            sound,
            color = Color.White,
            fontSize = 10.sp,
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

/** Under the guide's picture when the cursor is elsewhere: which channel is playing in it. */
@Composable
private fun LiveCaption(channel: Channel?) {
    val now = channel?.now
    Text(
        listOfNotNull("In the picture", channel?.let { "${it.number} ${it.name}" }, now?.name).joinToString(" · "),
        color = Jc.Focus,
        fontSize = 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
