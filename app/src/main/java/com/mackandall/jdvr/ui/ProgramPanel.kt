package com.mackandall.jdvr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.plainId
import com.mackandall.jdvr.data.OverrunMarks
import com.mackandall.jdvr.data.Channel
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.MarkSymbols
import com.mackandall.jdvr.data.Program
import com.mackandall.jdvr.data.toUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** A recording just scheduled from the panel, before the guide's reload gives its id. */
internal const val PENDING_TIMER = "pending"

/** The selected programme: details and what can be done with it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ProgramPanel(
    program: Program,
    channel: Channel?,
    symbols: MarkSymbols?,
    onWatch: () -> Unit,
    onWatchFromStart: (UUID) -> Unit,
    onChanged: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onPlayItem: (com.mackandall.jdvr.PlayRecording) -> Unit = {},
    // When given, a successful action hands its message here (the caller closes the panel);
    // otherwise the panel shows it and stays open.
    onActed: ((String?) -> Unit)? = null,
    // "Other airings": the caller shows them (the guide, whose panel closes when focus leaves
    // it); without it the panel opens them itself.
    onOtherAirings: ((Program) -> Unit)? = null,
    // The channel schedule's fuller header: the programme's picture beside its titles, and all its
    // tags (the schedule has no details band).
    rich: Boolean = false,
    // Under the buttons (the channel schedule: more of the show on this channel).
    extra: (@Composable () -> Unit)? = null,
    // A channel plays in the guide's picture: "Watch here" puts this one there instead.
    onWatchHere: (() -> Unit)? = null,
    // Record or Cancel worked: the programme as it is now (the guide marks its cell at once,
    // before its reload brings the server's copy).
    onProgramChanged: ((Program) -> Unit)? = null,
) {
    var p by remember(program.id) { mutableStateOf(program) }
    var airingsHere by remember(program.id) { mutableStateOf(false) }
    // Record series' options (Settings › Record series), shown over the panel.
    var seriesOptions by remember(program.id) { mutableStateOf(false) }
    // The timer whose Recording options are open.
    var recordingOptions by remember(program.id) { mutableStateOf<String?>(null) }
    // What the guide fetched ahead for this programme (resting on it), so the menu opens complete.
    val known = remember(program.id) { Answers.peek(ProgramAsk.panel(program)) }
    // Whether the server's answers are in (cached or fresh); until then, buttons this server
    // usually offers hold their places.
    var loaded by remember(program.id) { mutableStateOf(known != null) }
    // Episode History (watched mark, a copy to play, forget) and JellyDVR Live (is this only a buffer).
    var eh by remember(program.id) { mutableStateOf(known?.eh) }
    // What "Forget this show" would forget (administrators, a show with history).
    var showForget by remember(program.id) { mutableStateOf(known?.showForget) }
    var buffer by remember(program.id) { mutableStateOf(known?.buffer) }
    var isBuffer by remember(program.id) { mutableStateOf(known?.isBuffer ?: false) }
    // "Press again" for removing a favourite, forgetting an episode or a show.
    val confirm = rememberConfirm<String>(program.id)
    // Being recorded now: the recording, to watch from the start (with commercial skipping).
    var recordingItem by remember(program.id) { mutableStateOf(known?.recordingItem) }
    var schedule by remember(program.id) { mutableStateOf(known?.schedule) }
    var note by remember(program.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var inside by remember(program.id) { mutableStateOf(false) }
    val marks = Marks.parse(p.rawEpisodeTitle, symbols)

    fun apply(i: PanelInfo) {
        schedule = i.schedule ?: schedule
        eh = i.eh
        showForget = i.showForget
        isBuffer = i.isBuffer
        buffer = i.buffer
        recordingItem = i.recordingItem
        loaded = true
    }

    suspend fun refresh() {
        Jdvr.backend.program(p.id)?.let { p = it }
        Answers.start(ProgramAsk.panel(p, allBuffers = true), fresh = true).await()?.let(::apply)
    }
    // Focus first: Watch live (or Record) is there from the start; the rest fills in around it.
    LaunchedEffect(program.id) {
        // Opened as a floating dialog, its window needs a frame or two before focus can land.
        repeat(20) {
            if (inside) return@LaunchedEffect
            first.tryFocus()
            delay(50)
        }
    }
    // Asked again on opening (the prefetch under way, or a new one): shown at once from what was
    // fetched ahead, then brought up to date.
    LaunchedEffect(program.id) { Answers.get(ProgramAsk.panel(program))?.let(::apply) }

    // NextPVR: a keyword rule or a manual recording, started from this programme.
    var nextPvrRule by remember { mutableStateOf<String?>(null) }

    // An action under way: said at once, and further presses wait for it (a slow server otherwise
    // looks like a missed press, and the next OK lands on whatever has focus after it).
    var busy by remember(program.id) { mutableStateOf(false) }

    fun act(
        working: String? = null,
        changed: ((Program) -> Program)? = null,
        block: suspend () -> String?,
    ) {
        if (busy) return
        busy = true
        note = working ?: "Working…"
        scope.launch {
            val t0 = System.currentTimeMillis()
            val msg =
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("JDVR", "guide action failed", e)
                    note = "Didn't work: ${e.message ?: e.javaClass.simpleName}"
                    return@launch
                } finally {
                    busy = false
                }
            android.util.Log.i("JDVR", "guide action done in ${System.currentTimeMillis() - t0} ms: $msg")
            // What was kept for this menu (watched, favourite, recording) is out of date now.
            Answers.forget(ProgramAsk.panel(p))
            changed?.let { c ->
                p = c(p)
                onProgramChanged?.invoke(p)
            }
            val done = onActed
            if (done != null) {
                done(msg)
                return@launch
            }
            note = msg
            delay(1500) // the server schedules in the background
            refresh()
            onChanged()
        }
    }

    if (seriesOptions) {
        if (Jdvr.isNextPvr) {
            NextPvrSeriesOptions(
                onDone = { msg ->
                    seriesOptions = false
                    if (msg != null) act { msg }
                },
                programId = program.id,
                programName = program.name,
                channelId = program.channelId,
                channelName = channel?.name,
                programStart = program.start,
            )
        } else {
            SeriesOptions(programId = program.id, programName = program.name) { msg ->
                seriesOptions = false
                if (msg != null) act { msg }
            }
        }
    }

    when (nextPvrRule) {
        "keyword" -> {
            NextPvrKeywordRule(onDone = { msg ->
                nextPvrRule = null
                if (msg != null) act { msg }
            }, keyword = program.name)
        }

        "manual" -> {
            NextPvrManualRecording(onDone = { msg ->
                nextPvrRule = null
                if (msg != null) act { msg }
            }, channelId = program.channelId, start = program.start, end = program.end)
        }
    }

    recordingOptions?.let { id ->
        RecordingOptions(timerId = id, programId = program.id, programName = program.name) { msg ->
            recordingOptions = null
            if (msg != null) act { msg }
        }
    }

    val layout = if (rich) com.mackandall.jdvr.data.Prefs.CLASSIC else Jdvr.prefs.panelLayout

    @Composable
    fun titles(withName: Boolean = true) {
        if (withName) Text(p.name, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        val episode = listOfNotNull(p.seasonEpisode, marks.title).joinToString(" · ")
        if (episode.isNotEmpty()) Text(episode, color = Jc.Text, fontSize = 16.sp)
        // Rich (the channel schedule, a narrower column beside the picture): "Today" or
        // "Tomorrow" for the date, and the length in place of the channel it's on.
        val day =
            if (!rich) {
                p.start.day()
            } else {
                when (java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.now(), p.start.toLocalDate())) {
                    0L -> "Today"
                    1L -> "Tomorrow"
                    else -> p.start.day()
                }
            }
        Text(
            (if (rich) "$day ${p.start.time()} – ${p.end.time()}" else "$day · ${p.start.time()} – ${p.end.time()}") +
                if (rich) " · ${java.time.Duration.between(p.start, p.end).toMinutes()} min" else (channel?.let { " · ${it.number} ${it.name}" } ?: ""),
            color = Jc.Muted,
            fontSize = 15.sp,
        )
        programFacts(p)?.let { Text(it, color = Jc.Text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }

    @Composable
    fun chips() {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (rich) {
                if (p.isRecording && !isBuffer) Chip(if (p.seriesTimerId != null) "● series recording" else "● recording", Jc.Recording)
                if (p.isNew && Jdvr.prefs.guideNewBadge) Chip("new", Jc.Green)
                if (p.isRepeat) Chip("repeat", Jc.Muted)
                if (p.isMovie) Chip("movie", Jc.Muted)
            }
            MarkChips(marks)
            if (isBuffer) Chip("Live TV buffer", Jc.Muted)
            if (eh?.markedWatched == true) Chip("marked watched", Jc.Green)
            if (rich) rememberStoredIn(p.id, p.isMovie)?.let { Chip("stored in $it", Jc.Focus) }
            OverrunChips(p.id.toString().plainId())
        }
    }

    // Sports overruns, the description and a schedule clash: under the titles, or under the
    // picture beside the buttons.
    @Composable
    fun notices(plainOverview: Boolean = false) {
        // Sports overruns: why this recording has extra time, and until when.
        OverrunMarks.latest?.recording(p.id.toString().plainId())?.let { r ->
            val lines =
                listOfNotNull(
                    when (r.role) {
                        "followup" -> "Follow-up recording: the rest of ${r.gameTitle}, joined onto the game's recording afterwards."
                        "game" -> "Game recording: extra time for overtime."
                        else -> "Pushed back by the game: ${r.gameTitle}."
                    },
                    r.gameStatus.takeIf { it.isNotEmpty() }?.let { "Game: $it" + (if (r.score.isNotEmpty()) " · ${r.score}" else "") },
                    when {
                        r.kept -> "Kept to its normal end by hand."
                        r.decided && r.total > 0 -> "Records until about ${r.newEnd?.time() ?: "?"} (+${r.total} min)."
                        r.estimateMinutes > 0 -> "So far about +${r.estimateMinutes} min; decided 3 minutes before it starts."
                        else -> null
                    },
                    if (r.recording) "Already recording: its end can't change now." else null,
                )
            Text(
                lines.joinToString("\n"),
                color = Jc.Amber,
                fontSize = 14.sp,
                modifier = Modifier.background(Jc.Amber.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(10.dp),
            )
        }
        p.overview?.let {
            if (plainOverview) {
                Text(it, color = Jc.Text, fontSize = 14.sp, lineHeight = 20.sp)
            } else {
                ScrollingOverview(it, lines = 6, below = first)
            }
        }
        schedule?.outcome?.let {
            Text(
                it.detail,
                color = Jc.Amber,
                fontSize = 14.sp,
                modifier = Modifier.background(Jc.Amber.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(10.dp),
            )
        }
    }

    // What this TV may not do (JellyDVR Space's device rights) is named, not offered; the line
    // keeps the panel's first focus.
    val rights = deviceRights()
    // Watching and recording first (the left column), the rest after.
    val leftButtons: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        if (p.isOn()) {
            if (rights.liveTv) {
                if (onWatchHere != null) {
                    Button("Watch here", modifier = Modifier.fillMaxWidth().focusRequester(first), onClick = onWatchHere)
                    Button("Watch full screen", modifier = Modifier.fillMaxWidth(), onClick = onWatch)
                } else {
                    Button("Watch live", modifier = Modifier.fillMaxWidth().focusRequester(first), onClick = onWatch)
                }
            } else {
                Button("Live TV is off for this TV", modifier = Modifier.fillMaxWidth().focusRequester(first)) {}
            }
        }
        recordingItem?.let { id -> Button("Watch from start", modifier = Modifier.fillMaxWidth(), leading = { Text("⏮", color = Jc.Text) }) { onWatchFromStart(id) } }
        // A copy Episode History knows about (recorded before, or in a library).
        eh?.libraryItemId?.toUuid()?.let { lib ->
            val resume = eh?.libraryItemPositionTicks?.div(10_000L) ?: 0L
            Button(if (resume > 60_000) "Play from library · ${resume / 60_000} min in" else "Play from library", modifier = Modifier.fillMaxWidth(), leading = { Text("▶", color = Jc.Text) }) {
                onPlayItem(com.mackandall.jdvr.PlayRecording(lib))
            }
        }
        val recordModifier = if (p.isOn()) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().focusRequester(first)
        val bufferNow = buffer
        if (!rights.record) {
            Button("Recording is off for this TV", modifier = recordModifier) {}
        } else if (isBuffer && bufferNow != null && !bufferNow.kept) {
            // Only a buffer so far: Record keeps it (recorded from when it started).
            Button("Record (keep the live buffer)", modifier = recordModifier, leading = { Dot(Jc.Recording) }) {
                act {
                    Jdvr.backend.keepBuffer(bufferNow.id, true)
                    "Recording: the live TV buffer is kept."
                }
            }
        } else if (p.isRecording && !isBuffer) {
            // Under way it stops (what's recorded so far is kept); later, it won't record.
            Button(if (p.isOn()) "Stop recording" else "Cancel recording", modifier = recordModifier, leading = { if (p.isOn()) Dot(Jc.Recording) else CancelDot() }) {
                act(if (p.isOn()) "Stopping…" else "Cancelling…", changed = { it.copy(timerId = null) }) {
                    // Just scheduled here (marked before the guide's reload): ask for its id.
                    val id =
                        p.timerId?.takeIf { it != PENDING_TIMER }
                            ?: Jdvr.backend.program(p.id)?.timerId
                            ?: error("It isn't scheduled any more.")
                    Jdvr.backend.cancelRecording(id)
                    if (p.isOn()) "Recording stopped: what was recorded so far is kept." else "Recording cancelled."
                }
            }
            // Start early / end late, and (JellyDVR Space) where this one is stored. Jellyfin only.
            if (!Jdvr.isNextPvr) Button("Recording options…", modifier = Modifier.fillMaxWidth()) { recordingOptions = p.timerId?.takeIf { it != PENDING_TIMER } }
            // Sports overruns: put the normal end back, or add time by hand.
            val om = OverrunMarks.latest
            val ov = om?.recording(p.id.toString().plainId())
            if (om != null && ov != null && om.buttons && !ov.recording && ov.role != "followup") {
                Button(if (ov.kept) "Follow the game again" else "Keep the normal end", modifier = Modifier.fillMaxWidth()) {
                    act {
                        Jdvr.backend.keepNormalEnd(ov.timerId, !ov.kept)?.let { error(it) }
                        OverrunMarks.refresh(force = true)
                        if (ov.kept) "It follows the game again." else "Kept to its normal end."
                    }
                }
                Button("Add 15 more minutes", modifier = Modifier.fillMaxWidth()) {
                    act {
                        Jdvr.backend.addFifteen(ov.timerId)?.let { error(it) }
                        OverrunMarks.refresh(force = true)
                        "15 minutes added to the end."
                    }
                }
            }
        } else {
            Button("Record", modifier = recordModifier, leading = { Dot(Jc.Recording) }) {
                act("Scheduling…", changed = { it.copy(timerId = it.timerId ?: PENDING_TIMER) }) {
                    Jdvr.backend.record(p.id, series = false)
                    "Recording scheduled."
                }
            }
        }
        if (p.isSeries && rights.record) {
            if (p.seriesTimerId != null) {
                Button("Cancel series recording", modifier = Modifier.fillMaxWidth(), leading = { SeriesDots(height = 14.dp, crossed = true) }) {
                    act {
                        Jdvr.backend.cancelSeries(p.seriesTimerId!!)
                        "Series recording cancelled."
                    }
                }
            } else {
                Button("Record series", modifier = Modifier.fillMaxWidth(), leading = { SeriesDots() }) {
                    // Its series options first (Settings › Record series).
                    if (Jdvr.prefs.seriesOptionsFirst) {
                        seriesOptions = true
                        return@Button
                    }
                    act {
                        Jdvr.backend.record(p.id, series = true)
                        "Series recording set up."
                    }
                }
            }
        }
        if (schedule?.outcome != null && rights.record) {
            Button("Record this instead", modifier = Modifier.fillMaxWidth(), leading = { Dot(Jc.Amber) }) {
                act { Jdvr.backend.recordInstead(p.id)?.message }
            }
        }
    }
    val rightButtons: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        // Every later airing of it, with tuner clashes and commercial-free channels (Episode
        // History); on NextPVR, from its own guide search.
        // (Until the first answer: where this server's Episode History buttons go.)
        val ehSoon = !loaded && ProgramAsk.ehAnswers
        if (eh != null || ehSoon || Jdvr.isNextPvr) {
            Button("Other airings", icon = ActionIcon.Airings, modifier = Modifier.fillMaxWidth()) {
                if (onOtherAirings != null) onOtherAirings(p) else airingsHere = true
            }
        }
        if (Jdvr.isNextPvr && rights.record) {
            Button("Keyword rule", modifier = Modifier.fillMaxWidth()) { nextPvrRule = "keyword" }
            Button("Manual recording", modifier = Modifier.fillMaxWidth()) { nextPvrRule = "manual" }
        }
        if (airingsHere) {
            AiringsDialog(programId = p.id, onNote = { msg -> if (onActed != null) onActed(msg) }, onDismiss = { airingsHere = false })
        }
        if ((schedule != null || (!loaded && ProgramAsk.scheduleAnswers)) && rights.record) {
            val fav = schedule?.favourite
            Button(
                if (fav == null) "Add to Recording Favourites" else "Remove from Recording Favourites",
                modifier = Modifier.fillMaxWidth(),
                icon = if (fav == null) ActionIcon.Favourite else ActionIcon.FavouriteOn,
            ) {
                // Not known yet whether it's a favourite: wait for the answer.
                if (schedule == null) return@Button
                if (fav == null) {
                    act { Jdvr.backend.addFavourite(p.id)?.message }
                } else {
                    confirm.press("fav") { act { Jdvr.backend.removeFavourite(fav.id)?.message } }
                }
            }
            if (confirm.armed == "fav") Text("Press again to remove it from Recording Favourites", color = Jc.Amber, fontSize = 13.sp)
        }
        if (eh == null && ehSoon) {
            Button("Mark watched", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.Watched) {}
        }
        eh?.let { info ->
            Button(if (info.markedWatched) "Unmark watched" else "Mark watched", modifier = Modifier.fillMaxWidth(), icon = if (info.markedWatched) ActionIcon.Unwatched else ActionIcon.Watched) {
                act {
                    Jdvr.backend.setProgramWatched(p.id, !info.markedWatched)
                    if (info.markedWatched) "No longer marked watched." else "Marked watched: every airing of this episode shows it."
                }
            }
            if (info.canForget) {
                Button(if (confirm.armed == "forget") "Press again to forget" else "Forget this episode", icon = ActionIcon.Forget, modifier = Modifier.fillMaxWidth()) {
                    confirm.press("forget") {
                        act {
                            Jdvr.backend.forgetProgram(p.id)
                            "Forgotten: it can be recorded again."
                        }
                    }
                }
            }
        }
        showForget?.takeIf { it.episodes > 0 }?.let { sf ->
            Button(icon = ActionIcon.Forget, label = if (confirm.armed == "forgetShow") "Press again: forget all of ${sf.show ?: "this show"}" else "Forget this show (${sf.episodes} episode${if (sf.episodes == 1) "" else "s"})", modifier = Modifier.fillMaxWidth()) {
                confirm.press("forgetShow") {
                    act {
                        val r = Jdvr.backend.forgetShow(p.id, dryRun = false)
                        if (r == null) "Couldn't forget it." else "Forgot ${sf.show ?: "the show"}: its episodes can be recorded again" + if (r.keptInLibrary > 0) " (copies still in the library still count)." else "."
                    }
                }
            }
        }
    }

    // The programme's picture, the channel's logo under it for when it has none.
    @Composable
    fun picture(m: Modifier, size: Int, channelTag: Boolean) {
        Box(m.clip(RoundedCornerShape(12.dp)).background(Jc.Panel2), contentAlignment = Alignment.Center) {
            channel?.logoUrl?.let { coil3.compose.AsyncImage(model = it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize(0.45f)) }
            coil3.compose.AsyncImage(
                model = Jdvr.backend.imageUrl(p.id, size),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (channelTag && channel != null) {
                Text(
                    "${channel.number} ${channel.name}",
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }

    // The panel is as wide as its two columns of buttons need; the header and note wrap to that.
    // Scrolled only as far as focus needs (the TV default puts the focused button a third of the
    // way down, which pushed the titles off the top of a tall panel).
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides MinimalScroll) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, propagateMinConstraints = true) {
    // The height there is (Settings › Programme panel › Picture on top fills what the rest leaves).
    val room = constraints.maxHeight
    Column(
        modifier =
            Modifier
                .onFocusChanged { inside = it.hasFocus }
                // ▲ never leaves the panel (it used to close it and move the guide up a row).
                .focusProperties {
                    onExit = { if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Up) cancelFocusChange() }
                }
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(22.dp),
    ) {
        if (layout == com.mackandall.jdvr.data.Prefs.SIDE) {
            // The picture beside one column of buttons: framed 16:9 like the art, and under it the
            // channel, how long until it starts or ends, and the description.
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                titles()
                chips()
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        picture(Modifier.fillMaxWidth().aspectRatio(16f / 9f), 400, channelTag = false)
                        val now = java.time.LocalDateTime.now()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            channel?.let { Text("${it.number} ${it.name}", color = Jc.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)) }
                            programWhen(p, now)?.let { Text(it, color = Jc.Muted, fontSize = 14.sp, maxLines = 1) }
                        }
                        if (p.isOn(now)) {
                            val done = java.time.Duration.between(p.start, now).seconds.toFloat() / java.time.Duration.between(p.start, p.end).seconds.coerceAtLeast(1)
                            Box(Modifier.fillMaxWidth().height(4.dp).background(Jc.Line, RoundedCornerShape(2.dp))) {
                                Box(Modifier.fillMaxWidth(done.coerceIn(0f, 1f)).height(4.dp).background(Jc.Focus, RoundedCornerShape(2.dp)))
                            }
                        }
                        notices()
                    }
                    MenuColumns(left = leftButtons, right = rightButtons, fit = true, single = true)
                }
            note?.let { Text(it, color = Jc.Muted, fontSize = 14.sp) }
            extra?.invoke()
            }
        } else {
            val top = layout == com.mackandall.jdvr.data.Prefs.TOP
            FitToButtons(
                header = {
                    if (rich) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            // The channel's logo underneath: it shows when the programme has no picture.
                            Box(Modifier.width(160.dp).aspectRatio(16f / 9f).background(Jc.Panel2, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                channel?.logoUrl?.let { coil3.compose.AsyncImage(model = it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize(0.5f)) }
                                coil3.compose.AsyncImage(
                                    model = Jdvr.backend.imageUrl(p.id, 300),
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                titles()
                                chips()
                            }
                        }
                    } else if (top) {
                        // Picture on top: the name stays; everything else scrolls in one box that
                        // takes the height the picture and buttons leave (▲ from the buttons).
                        Text(p.name, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        ScrollingInfo(below = first) {
                            titles(withName = false)
                            chips()
                            notices(plainOverview = true)
                        }
                    } else {
                        titles()
                        chips()
                    }
                    if (!top || rich) {
                        notices()
                        Spacer(4)
                    }
                },
                buttons = { MenuColumns(left = leftButtons, right = rightButtons, fit = true) },
                footer = {
                    note?.let { Text(it, color = Jc.Muted, fontSize = 14.sp) }
                    extra?.invoke()
                },
                picture = if (top) ({ picture(Modifier.fillMaxSize(), 640, channelTag = true) }) else null,
                room = room - with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.roundToPx() },
            )
        }
    }
    }
    }
}

/**
 * The header over two columns of buttons and a note under them, the header and note as wide as
 * the buttons (at least 360 dp), so the panel takes only the room its buttons need. With a
 * [picture] (Settings › Programme panel › Picture on top), the picture goes above it all, as tall
 * as [room] leaves once the rest is in (no taller than 4:3), and never under [minPicture]: the
 * header is held to what's left then (its info box scrolls), so the picture always shows.
 */
@Composable
private fun FitToButtons(
    header: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
    footer: @Composable () -> Unit,
    picture: (@Composable () -> Unit)? = null,
    room: Int = androidx.compose.ui.unit.Constraints.Infinity,
    minPicture: androidx.compose.ui.unit.Dp = 130.dp,
) {
    androidx.compose.ui.layout.Layout(content = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { header() }
        Box { buttons() }
        Column { footer() }
        if (picture != null) Box { picture() }
    }) { m, c ->
        val gap = 10.dp.roundToPx()
        val b =
            m[1].measure(
                androidx.compose.ui.unit
                    .Constraints(maxWidth = c.maxWidth),
            )
        val w = maxOf(b.width, 360.dp.roundToPx()).coerceAtMost(c.maxWidth)
        val fixed =
            androidx.compose.ui.unit
                .Constraints(minWidth = w, maxWidth = w)
        val f = m[2].measure(fixed)
        val bounded = m.size >= 4 && room != androidx.compose.ui.unit.Constraints.Infinity
        val h =
            if (bounded) {
                val left = room - b.height - (if (f.height > 0) gap + f.height else 0) - 2 * gap - minPicture.roundToPx()
                m[0].measure(fixed.copy(maxHeight = left.coerceAtLeast(120.dp.roundToPx())))
            } else {
                m[0].measure(fixed)
            }
        val rest = h.height + gap + b.height + (if (f.height > 0) gap + f.height else 0)
        val ph =
            if (m.size < 4 || room == androidx.compose.ui.unit.Constraints.Infinity) {
                0
            } else {
                (room - rest - gap).coerceAtMost(w * 3 / 4).let { if (it < 80.dp.roundToPx()) 0 else it }
            }
        val pic =
            if (ph > 0) {
                m[3].measure(
                    androidx.compose.ui.unit
                        .Constraints.fixed(w, ph),
                )
            } else {
                null
            }
        val y0 = if (pic != null) ph + gap else 0
        val footerAt = y0 + h.height + gap + b.height + gap
        layout(w, y0 + rest) {
            pic?.place(0, 0)
            h.place(0, y0)
            b.place(0, y0 + h.height + gap)
            if (f.height > 0) f.place(0, footerAt)
        }
    }
}

/** "12 min left", "starts in 18 min" (within two hours), else nothing. */
internal fun programWhen(
    p: Program,
    now: java.time.LocalDateTime,
): String? =
    when {
        p.isOn(now) -> "${java.time.Duration.between(now, p.end).toMinutes().coerceAtLeast(1)} min left"
        p.start.isAfter(now) && java.time.Duration.between(now, p.start).toMinutes() < 120 ->
            "starts in ${java.time.Duration.between(now, p.start).toMinutes().coerceAtLeast(1)} min"
        else -> null
    }

/**
 * Where a programme's actions open (Settings › Guide › Programme actions): docked on the right,
 * full height, or floating in the middle over the dimmed screen like the other menus. Back, or
 * focus leaving it, closes it ([onDismiss]).
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.ProgramActionsHost(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (Jdvr.prefs.programActions == com.mackandall.jdvr.data.Prefs.FLOATING) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = onDismiss,
            properties =
                androidx.compose.ui.window
                    .DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Jc.Sheet.overlay())
                    .padding(6.dp),
            ) { content() }
        }
    } else {
        // Back closes it in one press: Compose's own Back on the focused button only moved focus out
        // first, leaving the panel up with nothing focused. Its pop-ups (series options, rules, other
        // airings) are dialogs, their own windows, so their Back never comes this way.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .background(Jc.Sheet.overlay())
                .onPreviewKeyEvent { e ->
                    if (e.key.nativeKeyCode != android.view.KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onDismiss()
                    true
                },
        ) { content() }
    }
}

/** "2022 · TV-14 · Action · Thriller": whichever the guide has. */
internal fun programFacts(p: Program): String? =
    (listOfNotNull(p.year?.toString(), p.rating) + p.genres.take(3)).joinToString(" · ").ifEmpty { null }

/**
 * Picture on top's info (episode, time, details, description): as tall as the panel leaves it. When
 * it doesn't all fit it fades out and can take focus (▲ from the buttons): ▼ scrolls it, ▼ off the
 * end goes to [below]; ▲ at its top stays put, so the guide never moves by accident.
 */
@Composable
private fun ScrollingInfo(
    below: FocusRequester?,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val scroll = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    var focusedHere by remember { mutableStateOf(false) }
    val longer = scroll.maxValue > 0
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 60.dp.toPx() }
    Column {
        Box(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .border(2.dp, if (focusedHere) Jc.Focus else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(10.dp))
                .onFocusChanged {
                    focusedHere = it.isFocused
                    if (!it.isFocused) scope.launch { scroll.scrollTo(0) }
                }.focusProperties {
                    canFocus = longer
                    below?.let { down = it }
                }.onPreviewKeyEvent { e ->
                    if (!focusedHere || e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.DirectionDown ->
                            scroll.canScrollForward.also { if (it) scope.launch { scroll.animateScrollBy(step) } }
                        androidx.compose.ui.input.key.Key.DirectionUp -> {
                            if (scroll.canScrollBackward) scope.launch { scroll.animateScrollBy(-step) }
                            true
                        }
                        else -> false
                    }
                }.focusable(),
        ) {
            Column(
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp).verticalScroll(scroll, enabled = false),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
            // Fades where there's more: under the bottom edge, and over the top once scrolled.
            val ink = Jc.Sheet.copy(alpha = 1f)
            if (scroll.canScrollForward) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, ink.copy(alpha = 0.9f)))))
            }
            if (scroll.canScrollBackward) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(22.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(ink.copy(alpha = 0.9f), androidx.compose.ui.graphics.Color.Transparent))))
            }
        }
        if (longer) {
            val hint =
                when {
                    !focusedHere -> "▲ More about this programme"
                    scroll.canScrollForward -> "▼ More"
                    else -> "End · ▼ back to the buttons"
                }
            Text(hint, color = if (focusedHere) Jc.Focus else Jc.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
        }
    }
}

/**
 * The description, [lines] tall. One too long for that can take focus (▲ from the buttons): it
 * shows a frame, and ▲▼ scroll it a few lines at a time before focus moves on (▼ off the end goes
 * to [below]).
 */
@Composable
internal fun ScrollingOverview(
    text: String,
    lines: Int,
    below: FocusRequester? = null,
) {
    val scroll = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    var focusedHere by remember { mutableStateOf(false) }
    val lineHeight = 20
    val longer = scroll.maxValue > 0
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { (lineHeight * 3).dp.toPx() }
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = (lines * lineHeight).dp + 12.dp)
                .border(2.dp, if (focusedHere) Jc.Focus else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(8.dp))
                .onFocusChanged {
                    focusedHere = it.isFocused
                    // Left, it reads from the start again.
                    if (!it.isFocused) scope.launch { scroll.scrollTo(0) }
                }.focusProperties {
                    canFocus = longer
                    // Off the end: the panel's first button, not whichever sits nearest.
                    below?.let { down = it }
                }
                .onPreviewKeyEvent { e ->
                    if (!focusedHere || e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        androidx.compose.ui.input.key.Key.DirectionDown ->
                            scroll.canScrollForward.also { if (it) scope.launch { scroll.animateScrollBy(step) } }
                        androidx.compose.ui.input.key.Key.DirectionUp ->
                            scroll.canScrollBackward.also { if (it) scope.launch { scroll.animateScrollBy(-step) } }
                        else -> false
                    }
                }.focusable()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .verticalScroll(scroll, enabled = false),
        ) {
            Text(text, color = if (focusedHere) Jc.Text else Jc.Muted, fontSize = 14.sp, lineHeight = lineHeight.sp)
        }
        if (longer) {
            val hint =
                when {
                    !focusedHere -> "▲ More of the description"
                    scroll.canScrollForward -> "▼ More"
                    else -> "End · ▼ back to the buttons"
                }
            Text(hint, color = Jc.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}
