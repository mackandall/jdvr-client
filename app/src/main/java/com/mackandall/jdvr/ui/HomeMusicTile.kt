package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.player.MusicPlayer
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Home's Now playing tile is this tall (it sits between the top row and the second)... */
val NowPlayingTileHeight: Dp = 84.dp

/** ...and this much taller with its queue open (List): four lines, so it stays on screen under Home's top row. */
val NowPlayingQueueHeight: Dp = 180.dp

/**
 * Home's Now playing tile, while music is queued: the cover (OK: the Music player's Now playing),
 * the track, Previous · Play/Pause · Next · Stop, an LED equalizer over the song's bar, then List
 * and Exit. The bar is a stop of its own: OK starts moving through the song (◄ ► 10 s, held 30 s),
 * OK again plays from there, Back leaves it where it was. Stop only stops (the queue stays); Exit
 * clears the queue and the tile goes. List opens the queue under the tile, to pick tracks from; it
 * closes with List again, Back, or by itself after a while with no key pressed.
 */
@Composable
fun NowPlayingTile(
    modifier: Modifier,
    background: Color,
    cell: Color,
    onOpenMusic: () -> Unit,
    // Exit pressed (focus is about to lose its place: the tile goes).
    onExited: () -> Unit,
) {
    val t = MusicPlayer.current ?: return
    var scrubbing by remember { mutableStateOf(false) }
    var target by remember { mutableLongStateOf(0L) }
    var barFocused by remember { mutableStateOf(false) }
    var focusedButton by remember { mutableStateOf<String?>(null) }
    // Another track: whatever spot was being picked belonged to the last one.
    LaunchedEffect(MusicPlayer.index) { scrubbing = false }
    BackHandler(enabled = scrubbing) { scrubbing = false }

    val open = MusicUi.homeQueueOpen
    val listReq = remember { FocusRequester() }
    val currentReq = remember { FocusRequester() }
    var queueFocused by remember { mutableStateOf(false) }
    var refocusList by remember { mutableIntStateOf(0) }
    var lastKey by remember { mutableLongStateOf(0L) }
    DisposableEffect(Unit) { onDispose { MusicUi.homeQueueOpen = false } }

    fun closeQueue() {
        if (queueFocused) refocusList++
        MusicUi.homeQueueOpen = false
    }
    LaunchedEffect(refocusList) { if (refocusList > 0) listReq.tryFocus() }
    // Left open with no key pressed in the tile for a while: back to the slim tile.
    val closeAfter = Jdvr.prefs.musicQueueClose
    LaunchedEffect(open, lastKey, closeAfter) {
        if (!open || closeAfter <= 0) return@LaunchedEffect
        delay(closeAfter * 1000L)
        closeQueue()
    }
    BackHandler(enabled = open && !scrubbing) { closeQueue() }

    Column(
        modifier
            .background(background, RoundedCornerShape(14.dp))
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) lastKey = android.os.SystemClock.uptimeMillis()
                false
            },
    ) {
        Row(
            Modifier.fillMaxWidth().height(NowPlayingTileHeight).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = onOpenMusic,
                modifier = Modifier.size(64.dp).focusProperties { left = FocusRequester.Cancel },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                colors = ClickableSurfaceDefaults.colors(containerColor = cell, focusedContainerColor = cell),
                border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
            ) { Cover(t.coverId, t.coverId != null, Modifier.fillMaxSize(), 200) }

            Column(Modifier.width(186.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                val state =
                    when {
                        MusicPlayer.buffering -> "LOADING"
                        MusicPlayer.playing -> "NOW PLAYING"
                        MusicPlayer.stopped -> "STOPPED"
                        else -> "PAUSED"
                    }
                Text(
                    "$state · ${MusicPlayer.index + 1} of ${MusicPlayer.queue.size}",
                    color = if (MusicPlayer.stopped) Jc.Amber else Jc.Muted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                )
                Text(t.name, color = Jc.Title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(t.artist, t.album).joinToString(" · "),
                    color = Jc.Text,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                TileIconButton(TileIcon.Previous, "Previous", cell) { MusicPlayer.previous() }
                TileIconButton(if (MusicPlayer.playing) TileIcon.Pause else TileIcon.Play, if (MusicPlayer.playing) "Pause" else "Play", cell, wide = true) {
                    MusicPlayer.toggle()
                }
                TileIconButton(TileIcon.Next, "Next", cell) { MusicPlayer.next() }
                TileIconButton(
                    TileIcon.Stop,
                    "Stop",
                    cell,
                    modifier = Modifier.onFocusChanged { if (it.isFocused) focusedButton = "stop" else if (focusedButton == "stop") focusedButton = null },
                ) { MusicPlayer.stop() }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LedEqualizer(
                    Modifier.fillMaxWidth().height(32.dp),
                    moving = MusicPlayer.playing && Jdvr.prefs.musicEqualizer,
                    unlit = cell,
                )
                val duration = MusicPlayer.durationMs
                Surface(
                    onClick = {
                        if (duration <= 0) return@Surface
                        if (scrubbing) {
                            MusicPlayer.seekTo(target)
                            scrubbing = false
                        } else {
                            target = MusicPlayer.positionMs
                            scrubbing = true
                        }
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .onFocusChanged {
                                barFocused = it.isFocused
                                if (!it.isFocused) scrubbing = false
                            }
                            // Picking a spot: ◄ ► move it and ▲ ▼ stay put (OK or Back finish).
                            .onPreviewKeyEvent { e ->
                                if (!scrubbing) return@onPreviewKeyEvent false
                                when (e.key) {
                                    Key.DirectionLeft, Key.DirectionRight -> {
                                        if (e.type == KeyEventType.KeyDown) {
                                            val step = if (e.nativeKeyEvent.repeatCount >= 6) 30_000L else 10_000L
                                            val by = if (e.key == Key.DirectionLeft) -step else step
                                            target = (target + by).coerceIn(0L, duration)
                                        }
                                        true
                                    }
                                    Key.DirectionUp, Key.DirectionDown -> true
                                    else -> false
                                }
                            },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = cell),
                    border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                ) {
                    SongBar(MusicPlayer.positionMs, duration, if (scrubbing) target else null, barFocused)
                }
                val hint =
                    when {
                        // Paused, OK only moves the spot (Play starts it).
                        scrubbing -> "◄ ► 10 s · OK: ${if (MusicPlayer.playing) "play from" else "go to"} ${trackTime(target).ifEmpty { "0:00" }} · Back: leave it"
                        barFocused -> "OK: move through the song"
                        focusedButton == "stop" -> "Stop: the queue stays · ✕ closes the music"
                        focusedButton == "list" -> if (open) "List: close the queue" else "List: the queue, to pick a track"
                        focusedButton == "exit" -> "Exit: stop the music and close it"
                        else -> null
                    }
                Box(Modifier.height(14.dp)) {
                    when {
                        hint != null -> Text(hint, color = Jc.Focus, fontSize = 11.sp, maxLines = 1)
                        MusicPlayer.problem != null -> Text(MusicPlayer.problem.orEmpty(), color = Jc.Amber, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                TileIconButton(
                    TileIcon.List,
                    if (open) "Close the queue" else "Show the queue",
                    cell,
                    on = open,
                    modifier =
                        Modifier
                            .focusRequester(listReq)
                            .onFocusChanged { if (it.isFocused) focusedButton = "list" else if (focusedButton == "list") focusedButton = null }
                            // ▼ into the queue lands on the track playing.
                            .onPreviewKeyEvent { e ->
                                open && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && currentReq.tryFocus()
                            },
                ) { if (open) closeQueue() else MusicUi.homeQueueOpen = true }
                TileIconButton(
                    TileIcon.Exit,
                    "Close the music",
                    cell,
                    modifier =
                        Modifier
                            .focusProperties { right = FocusRequester.Cancel }
                            .onFocusChanged { if (it.isFocused) focusedButton = "exit" else if (focusedButton == "exit") focusedButton = null },
                ) {
                    onExited()
                    MusicPlayer.clear()
                }
            }
        }
        if (open) {
            QueueList(
                Modifier.fillMaxWidth().height(NowPlayingQueueHeight).onFocusChanged { queueFocused = it.hasFocus },
                currentReq,
            )
        }
    }
}

/**
 * The queue under Home's tile: one column (bigger text) or two, by Settings or, on Auto, by the
 * TV's text size. OK plays a track; holding OK: Play next, Remove from the queue.
 */
@Composable
private fun QueueList(
    modifier: Modifier,
    currentReq: FocusRequester,
) {
    val q = MusicPlayer.queue
    val playing = MusicPlayer.index
    val cols =
        when (Jdvr.prefs.musicQueueColumns) {
            "1" -> 1
            "2" -> 2
            else -> if (LocalDensity.current.fontScale > 1.15f) 1 else 2
        }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var refocus by remember { mutableStateOf<Int?>(null) }
    // Opens with the track playing in view, a line or so below the top.
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = ((playing / cols - 1) * cols).coerceAtLeast(0))
    Column(modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Jc.Line))
        Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("QUEUE", color = Jc.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
            val total = q.sumOf { it.durationMs ?: 0L }
            Text("${q.size} tracks · ${trackTime(total)}", color = Jc.Muted, fontSize = 11.sp)
            Box(Modifier.weight(1f))
            Text("OK: play it · hold OK: Play next, Remove · List or Back: close", color = Jc.Focus, fontSize = 11.sp, maxLines = 1)
        }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(cols),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(q, key = { i, it -> "$i:${it.id}" }) { i, it ->
                val me = remember { FocusRequester() }
                LaunchedEffect(refocus) {
                    if (refocus != null && i == refocus!!.coerceAtMost(q.lastIndex)) {
                        me.tryFocus()
                        refocus = null
                    }
                }
                val on = i == playing
                Surface(
                    onClick = { MusicPlayer.jumpTo(i) },
                    onLongClick = { menuFor = i },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .focusRequester(me)
                            .then(if (on) Modifier.focusRequester(currentReq) else Modifier)
                            .onMenuKey { menuFor = i },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors =
                        ClickableSurfaceDefaults.colors(
                            containerColor = if (on) Jc.Panel2 else Color.Transparent,
                            focusedContainerColor = Jc.Focus,
                            contentColor = Jc.Text,
                            focusedContentColor = Jc.OnFocus,
                        ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                ) {
                    val c = LocalContentColor.current
                    Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (on) "▶" else "${i + 1}",
                            color = if (on) Jc.Title else Jc.Muted,
                            fontSize = 12.sp,
                            modifier = Modifier.width(22.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        )
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                it.name,
                                color = if (on && c == Jc.Text) Jc.Title else c,
                                fontSize = if (cols == 1) 16.sp else 14.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (cols == 1 && it.artist != null) Text(it.artist, color = Jc.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(trackTime(it.durationMs), color = if (c == Jc.Text) Jc.Muted else c, fontSize = 12.sp)
                    }
                }
            }
        }
    }
    menuFor?.let { i ->
        val it = q.getOrNull(i) ?: return@let
        val close = {
            refocus = menuFor
            menuFor = null
        }
        androidx.compose.ui.window.Dialog(onDismissRequest = close, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            MusicMenu(
                title = it.name,
                choices =
                    listOfNotNull(
                        if (i != MusicPlayer.index) "Play next" to { MusicPlayer.moveNext(i) } else null,
                        "Remove from the queue" to { MusicPlayer.remove(i) },
                    ),
                onDismiss = close,
            )
        }
    }
}

@Composable
private fun SongBar(
    positionMs: Long,
    durationMs: Long,
    // A spot being picked (OK pressed on the bar), else null.
    targetMs: Long?,
    focused: Boolean,
) {
    val played = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val picked = if (targetMs != null && durationMs > 0) (targetMs.toFloat() / durationMs).coerceIn(0f, 1f) else null
    val track = Jc.Line
    val fill = if (picked != null) Jc.Muted else Jc.Text
    val pick = Jc.Focus
    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(trackTime(positionMs).ifEmpty { "0:00" }, color = Jc.Muted, fontSize = 11.sp)
        Canvas(Modifier.weight(1f).height(12.dp)) {
            val h = 4.dp.toPx()
            val y = (size.height - h) / 2
            val r = CornerRadius(h / 2)
            drawRoundRect(track, Offset(0f, y), Size(size.width, h), r)
            drawRoundRect(fill, Offset(0f, y), Size(size.width * played, h), r)
            if (picked != null) {
                val a = minOf(played, picked)
                val b = maxOf(played, picked)
                drawRect(pick, Offset(size.width * a, y), Size(size.width * (b - a), h))
            }
            if (focused) {
                drawCircle(Color.White, 5.dp.toPx(), Offset(size.width * (picked ?: played), size.height / 2))
            }
        }
        if (targetMs != null) Text(trackTime(targetMs).ifEmpty { "0:00" }, color = Jc.Focus, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(if (MusicPlayer.buffering) "…" else trackTime(durationMs), color = Jc.Muted, fontSize = 11.sp)
    }
}

// Home's tile and Music's Now playing. Back and Forward are the circular arrows of the 10 s / 30 s
// skips (their number goes on top), Repeat the loop (Now playing writes a 1 on it for one track).
internal enum class TileIcon { Previous, Play, Pause, Next, Stop, List, Exit, Shuffle, Back, Forward, Repeat }

@Composable
private fun TileIconButton(
    icon: TileIcon,
    label: String,
    cell: Color,
    wide: Boolean = false,
    // Switched on (List with the queue open).
    on: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.width(if (wide) 50.dp else 42.dp).height(42.dp).semantics { contentDescription = label },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = if (on) Jc.FocusFill else cell,
                focusedContainerColor = Jc.Focus,
                contentColor = Jc.Text,
                focusedContentColor = Jc.OnFocus,
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        val color = LocalContentColor.current
        Canvas(Modifier.fillMaxSize().padding(12.dp)) { drawTileIcon(icon, color) }
    }
}

internal fun DrawScope.drawTileIcon(
    icon: TileIcon,
    c: Color,
) {
    val w = size.width
    val h = size.height
    fun tri(vararg p: Pair<Float, Float>) =
        drawPath(
            Path().apply {
                moveTo(p[0].first * w, p[0].second * h)
                p.drop(1).forEach { lineTo(it.first * w, it.second * h) }
                close()
            },
            c,
        )
    val bar = w * 0.16f
    when (icon) {
        TileIcon.Play -> tri(0.18f to 0.05f, 0.95f to 0.5f, 0.18f to 0.95f)
        TileIcon.Pause -> {
            drawRect(c, Offset(w * 0.18f, 0f), Size(w * 0.22f, h))
            drawRect(c, Offset(w * 0.6f, 0f), Size(w * 0.22f, h))
        }
        TileIcon.Previous -> {
            drawRect(c, Offset(w * 0.05f, h * 0.08f), Size(bar, h * 0.84f))
            tri(0.95f to 0.08f, 0.22f to 0.5f, 0.95f to 0.92f)
        }
        TileIcon.Next -> {
            drawRect(c, Offset(w * 0.95f - bar, h * 0.08f), Size(bar, h * 0.84f))
            tri(0.05f to 0.08f, 0.78f to 0.5f, 0.05f to 0.92f)
        }
        TileIcon.Stop -> drawRoundRect(c, Offset(w * 0.1f, h * 0.1f), Size(w * 0.8f, h * 0.8f), CornerRadius(w * 0.1f))
        TileIcon.List -> {
            val stroke = h * 0.13f
            for (y in listOf(0.15f, 0.5f, 0.85f)) {
                drawCircle(c, stroke * 0.75f, Offset(w * 0.08f, h * y))
                drawLine(c, Offset(w * 0.3f, h * y), Offset(w, h * y), stroke, StrokeCap.Round)
            }
        }
        TileIcon.Exit -> {
            val stroke = h * 0.15f
            drawLine(c, Offset(w * 0.12f, h * 0.12f), Offset(w * 0.88f, h * 0.88f), stroke, StrokeCap.Round)
            drawLine(c, Offset(w * 0.88f, h * 0.12f), Offset(w * 0.12f, h * 0.88f), stroke, StrokeCap.Round)
        }
        TileIcon.Shuffle -> {
            val st = Stroke(h * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg p: Pair<Float, Float>) =
                drawPath(
                    Path().apply {
                        moveTo(p[0].first * w, p[0].second * h)
                        p.drop(1).forEach { lineTo(it.first * w, it.second * h) }
                    },
                    c,
                    style = st,
                )
            line(0.02f to 0.22f, 0.28f to 0.22f, 0.72f to 0.78f, 0.95f to 0.78f)
            line(0.02f to 0.78f, 0.28f to 0.78f, 0.72f to 0.22f, 0.95f to 0.22f)
            line(0.8f to 0.08f, 0.96f to 0.22f, 0.8f to 0.36f)
            line(0.8f to 0.64f, 0.96f to 0.78f, 0.8f to 0.92f)
        }
        TileIcon.Back, TileIcon.Forward -> {
            val back = icon == TileIcon.Back
            val st = Stroke(h * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            // Most of a circle, open at the top on the arrow's side, with the arrowhead there.
            drawArc(c, if (back) -60f else -120f, if (back) -280f else 280f, false, Offset(w * 0.04f, h * 0.04f), Size(w * 0.92f, h * 0.92f), style = st)
            val tipX = if (back) w * 0.27f else w * 0.73f
            val dir = if (back) 1f else -1f
            drawPath(
                Path().apply {
                    moveTo(tipX + dir * w * 0.2f, h * 0.02f)
                    lineTo(tipX - dir * w * 0.02f, h * 0.1f)
                    lineTo(tipX + dir * w * 0.14f, h * 0.28f)
                },
                c,
                style = st,
            )
        }
        TileIcon.Repeat -> {
            val st = Stroke(h * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg p: Pair<Float, Float>) =
                drawPath(
                    Path().apply {
                        moveTo(p[0].first * w, p[0].second * h)
                        p.drop(1).forEach { lineTo(it.first * w, it.second * h) }
                    },
                    c,
                    style = st,
                )
            line(0.08f to 0.55f, 0.08f to 0.28f, 0.88f to 0.28f)
            line(0.74f to 0.12f, 0.9f to 0.28f, 0.74f to 0.44f)
            line(0.92f to 0.45f, 0.92f to 0.72f, 0.12f to 0.72f)
            line(0.26f to 0.56f, 0.1f to 0.72f, 0.26f to 0.88f)
        }
    }
}

/**
 * An LED-style equalizer: columns of segments, lit green → yellow → orange from the bottom, with a
 * white peak cap that falls behind. It's an impression, not the music's real spectrum (that would
 * need Android's microphone permission): each column swings at its own pace with a shared beat.
 * About 15 frames a second while [moving]; paused, the columns sink and it stops drawing.
 */
@Composable
private fun LedEqualizer(
    modifier: Modifier,
    moving: Boolean,
    unlit: Color,
) {
    val columns = 64
    val levels = remember { FloatArray(columns) }
    val peaks = remember { FloatArray(columns) }
    // Bumped each step: only the drawing reads it, so a step redraws and recomposes nothing.
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(moving) {
        val start = System.nanoTime()
        var last = start
        while (true) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.2f)
            last = now
            val s = (now - start) / 1e9f
            var still = true
            for (i in 0 until columns) {
                val target =
                    if (moving) {
                        val beat = exp(-((s * 2.1f) % 1f) * 5f) * (1f - i / (columns * 1.6f))
                        val a = 0.5f + 0.5f * sin(s * (2.3f + (i * 37 % 11) * 0.31f) + i * 1.7f)
                        val b = 0.6f + 0.4f * sin(s * (0.9f + (i * 53 % 7) * 0.23f) + i * 0.9f)
                        (0.12f + 0.72f * a * b + 0.45f * beat).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                // Rising fast, falling slower, like a meter.
                val k = if (target > levels[i]) 0.65f else 0.3f
                levels[i] += (target - levels[i]) * k
                peaks[i] = maxOf(levels[i], peaks[i] - dt * 0.55f)
                if (levels[i] > 0.01f || peaks[i] > 0.01f) still = false
            }
            if (!moving && still) {
                // Settled: nothing left lit (a last sliver of a peak would sit on the bottom row).
                levels.fill(0f)
                peaks.fill(0f)
                frame++
                break
            }
            frame++
            delay(66)
        }
    }
    val green = Color(0xFF2FD27A)
    val yellow = Color(0xFFF2D04B)
    val orange = Color(0xFFFF6A3D)
    Canvas(modifier) {
        @Suppress("UNUSED_EXPRESSION")
        frame
        val colW = 6.dp.toPx()
        val colGap = 2.5.dp.toPx()
        val segH = 3.dp.toPx()
        val segGap = 1.5.dp.toPx()
        val n = ((size.width + colGap) / (colW + colGap)).toInt().coerceAtMost(columns)
        val segs = ((size.height + segGap) / (segH + segGap)).toInt().coerceAtLeast(1)
        for (i in 0 until n) {
            val x = i * (colW + colGap)
            val lit = (levels[i] * segs).roundToInt()
            for (sIdx in 0 until segs) {
                val y = size.height - (sIdx + 1) * segH - sIdx * segGap
                val f = sIdx.toFloat() / segs
                val color =
                    if (sIdx < lit) {
                        if (f < 0.5f) green else if (f < 0.75f) yellow else orange
                    } else {
                        unlit
                    }
                drawRect(color, Offset(x, y), Size(colW, segH))
            }
            val peakSeg = ceil(peaks[i] * segs).toInt()
            if (peakSeg > lit && peakSeg in 1..segs && peaks[i] > 0.04f) {
                val y = size.height - peakSeg * segH - (peakSeg - 1) * segGap
                drawRect(Color.White, Offset(x, y), Size(colW, 1.5.dp.toPx()))
            }
        }
    }
}
