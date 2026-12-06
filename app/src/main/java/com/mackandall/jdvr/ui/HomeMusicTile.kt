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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Home's Now playing tile is this tall (it sits between the top row and the second). */
val NowPlayingTileHeight: Dp = 84.dp

/**
 * Home's Now playing tile, while music is queued: the cover (OK: the Music player's Now playing),
 * the track, Previous · Play/Pause · Next · Stop, and at the right end an LED equalizer over the
 * song's bar. The bar is a stop of its own: OK starts moving through the song (◄ ► 10 s, held
 * 30 s), OK again plays from there, Back leaves it where it was.
 */
@Composable
fun NowPlayingTile(
    modifier: Modifier,
    background: Color,
    cell: Color,
    onOpenMusic: () -> Unit,
    // Stop pressed (focus is about to lose its place: the tile goes).
    onStopped: () -> Unit,
) {
    val t = MusicPlayer.current ?: return
    var scrubbing by remember { mutableStateOf(false) }
    var target by remember { mutableLongStateOf(0L) }
    var barFocused by remember { mutableStateOf(false) }
    // Another track: whatever spot was being picked belonged to the last one.
    LaunchedEffect(MusicPlayer.index) { scrubbing = false }
    BackHandler(enabled = scrubbing) { scrubbing = false }

    Row(
        modifier.background(background, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp),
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
                    else -> "PAUSED"
                }
            Text(
                "$state · ${MusicPlayer.index + 1} of ${MusicPlayer.queue.size}",
                color = Jc.Muted,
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
            TileIconButton(TileIcon.Stop, "Stop", cell) {
                onStopped()
                MusicPlayer.clear()
            }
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
                        }.focusProperties { right = FocusRequester.Cancel }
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
                    else -> null
                }
            Box(Modifier.height(14.dp)) {
                when {
                    hint != null -> Text(hint, color = Jc.Focus, fontSize = 11.sp, maxLines = 1)
                    MusicPlayer.problem != null -> Text(MusicPlayer.problem.orEmpty(), color = Jc.Amber, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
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

private enum class TileIcon { Previous, Play, Pause, Next, Stop }

@Composable
private fun TileIconButton(
    icon: TileIcon,
    label: String,
    cell: Color,
    wide: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.width(if (wide) 50.dp else 42.dp).height(42.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = cell,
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

private fun DrawScope.drawTileIcon(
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
