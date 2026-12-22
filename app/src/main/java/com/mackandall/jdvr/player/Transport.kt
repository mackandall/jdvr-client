package com.mackandall.jdvr.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.ui.Jc
import com.mackandall.jdvr.ui.tryFocus
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clip
import com.mackandall.jdvr.ui.overlay
import com.mackandall.jdvr.ui.MinimalScroll
import com.mackandall.jdvr.ui.ignoreOpeningOk
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class TransportIcon { Previous, Rewind, Stop, Play, Pause, Forward, Next, Record, Picture, Multiview, More }

/** One transport action: what it draws, whether it does anything here, and what it does. */
class TransportAction(
    val icon: TransportIcon,
    val enabled: Boolean = true,
    // Lit up: e.g. Record while the programme is being recorded.
    val active: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Settings › Playback › Playback bar: edge to edge, or floating in the middle at a size (rounded,
 * clear of the bottom edge). The bars sit at the bottom centre, so a narrower one is centred.
 */
fun Modifier.playbackBarFrame(): Modifier =
    when (Jdvr.prefs.playbackBar) {
        com.mackandall.jdvr.data.Prefs.SMALL -> padding(bottom = 24.dp).fillMaxWidth(0.66f).clip(RoundedCornerShape(18.dp))
        com.mackandall.jdvr.data.Prefs.MEDIUM -> padding(bottom = 24.dp).fillMaxWidth(0.8f).clip(RoundedCornerShape(18.dp))
        com.mackandall.jdvr.data.Prefs.LARGE -> padding(bottom = 24.dp).fillMaxWidth(0.92f).clip(RoundedCornerShape(18.dp))
        else -> fillMaxWidth()
    }

internal val NowFormat = DateTimeFormatter.ofPattern("EEE, MMM d  h:mm a")

/**
 * The row of transport buttons under the progress bar (SageTV's layout): previous, rewind, stop,
 * play/pause, fast forward, next; then any extra buttons, and the date and time at the right.
 * [playFocus] goes on the play/pause button, where focus lands when the controls open.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TransportBar(
    previous: TransportAction,
    rewind: TransportAction,
    stop: TransportAction,
    playPause: TransportAction,
    forward: TransportAction,
    next: TransportAction,
    playFocus: FocusRequester,
    record: TransportAction? = null,
    // Picture in picture: beside Record, as the live row's text buttons fill the width.
    picture: TransportAction? = null,
    // Multiview: beside picture in picture, for the same reason.
    multiview: TransportAction? = null,
    // Off where the screen shows the time elsewhere (live TV: on the key hints line).
    clock: Boolean = true,
    extras: @Composable RowScope.() -> Unit = {},
) {
    // The focused button's name above the row: the buttons are icons (design B), so the row fits.
    val caption = remember { RowCaption() }
    var rowLeft by remember { mutableFloatStateOf(0f) }
    var rowWidth by remember { mutableIntStateOf(0) }
    var captionWidth by remember { mutableIntStateOf(0) }
    Box(
        Modifier.fillMaxWidth().onGloballyPositioned {
            rowLeft = it.positionInRoot().x
            rowWidth = it.size.width
        },
    ) {
        caption.text?.let { text ->
            val x = (caption.centreX - rowLeft - captionWidth / 2f).coerceIn(0f, (rowWidth - captionWidth).coerceAtLeast(0).toFloat())
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .layout { measurable, constraints ->
                        // Drawn above the row without taking room in the bar.
                        val placeable = measurable.measure(constraints.copy(minWidth = 0))
                        layout(placeable.width, 0) { placeable.place(0, -placeable.height - 10.dp.roundToPx()) }
                    }.onSizeChanged { captionWidth = it.width }
                    .background(Jc.Ink.overlay(0.92f), RoundedCornerShape(8.dp))
                    .border(1.dp, Jc.Focus, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(text, color = Jc.Text, fontSize = 14.sp, maxLines = 1, softWrap = false)
            }
        }
    // A floating bar (Settings › Playback › Playback bar) keeps the main buttons in the row and
    // puts the rest behind ⋯ More.
    val small = Jdvr.prefs.playbackBar == com.mackandall.jdvr.data.Prefs.SMALL
    val medium = Jdvr.prefs.playbackBar == com.mackandall.jdvr.data.Prefs.MEDIUM
    val tucked =
        when {
            small -> listOfNotNull(previous, stop, next, picture, multiview)
            medium -> listOfNotNull(stop, picture, multiview)
            else -> emptyList()
        }.filter { it.enabled }
    var moreOpen by remember { mutableStateOf(false) }
    if (moreOpen) MoreMenu(tucked) { moreOpen = false }
    CompositionLocalProvider(LocalRowCaption provides caption) {
    // OK opens the controls on its key-down; its release mustn't press Pause.
    Row(Modifier.fillMaxWidth().ignoreOpeningOk(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!small) TransportButton(previous)
        TransportButton(rewind)
        if (!small && !medium) TransportButton(stop)
        TransportButton(playPause, Modifier.focusRequester(playFocus))
        TransportButton(forward)
        if (!small) TransportButton(next)
        record?.let {
            Spacer(Modifier.width(2.dp))
            TransportButton(it)
        }
        if (!small && !medium) {
            picture?.let { TransportButton(it) }
            multiview?.let { TransportButton(it) }
        }
        if (tucked.isNotEmpty()) TransportButton(TransportAction(TransportIcon.More) { moreOpen = true })
        // Icon buttons now (design B) fit the width; scrolling stays for a row that gets longer still.
        // Squeezed instead, a long label wrapped a letter a line and the bar filled the screen.
        val margin = with(LocalDensity.current) { 8.dp.toPx() }
        val rowScroll = remember(margin) { WithMargin(margin) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowScroll) {
            Row(
                // Padding (and the scroll's margin): room for the focused button's growth inside the clipped edges.
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { extras() }
        }
        if (clock && !small && !medium) {
            // One line: squeezed by long extras (audio, Watch from start) it would wrap a letter a line
            // and stretch the bar up the screen.
            Text(LocalDateTime.now().format(NowFormat), color = Jc.Text, fontSize = 16.sp, maxLines = 1, softWrap = false)
        }
    }
    }
    }
}

/** [MinimalScroll], keeping [margin] clear either side of the focused button. */
@OptIn(ExperimentalFoundationApi::class)
private class WithMargin(
    private val margin: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = MinimalScroll.calculateScrollDistance(offset - margin, size + 2 * margin, containerSize)
}

@Composable
private fun TransportButton(
    action: TransportAction,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = { if (action.enabled) action.onClick() },
        modifier = modifier.rowCaption(action.caption()).size(width = 50.dp, height = 44.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = if (action.active) Jc.Recording.copy(alpha = 0.28f) else Jc.Panel2,
                focusedContainerColor = if (action.active) Jc.Recording.copy(alpha = 0.45f) else Jc.FocusFill,
                contentColor = if (action.enabled) Jc.Text else Jc.Muted.copy(alpha = 0.45f),
                focusedContentColor = if (action.enabled) Jc.Text else Jc.Muted,
            ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        val color = LocalContentColor.current
        Box(Modifier.size(width = 50.dp, height = 44.dp), contentAlignment = Alignment.Center) {
            val tint = if (action.icon == TransportIcon.Record && action.enabled) Jc.Recording else color
            Canvas(Modifier.size(20.dp)) { drawIcon(action.icon, tint) }
        }
    }
}

/** Whether ⋯ More is open: the players keep their controls up meanwhile (it closes with them). */
object TransportMore {
    var open by mutableStateOf(false)
}

/** ⋯ More on a floating bar: the buttons that didn't fit in its row, by name. */
@Composable
private fun MoreMenu(
    actions: List<TransportAction>,
    onDismiss: () -> Unit,
) {
    val first = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        TransportMore.open = true
        onDispose { TransportMore.open = false }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(340.dp).background(Jc.Sheet.overlay(), RoundedCornerShape(16.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.runtime.CompositionLocalProvider(com.mackandall.jdvr.ui.LocalWideButtons provides true) {
                actions.forEachIndexed { i, a ->
                    com.mackandall.jdvr.ui.Button(
                        a.caption(),
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        leading = {
                            val c = LocalContentColor.current
                            androidx.compose.foundation.Canvas(Modifier.size(18.dp)) { drawIcon(a.icon, c) }
                        },
                    ) {
                        onDismiss()
                        a.onClick()
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        repeat(10) {
            if (first.tryFocus()) return@LaunchedEffect
            kotlinx.coroutines.delay(50)
        }
    }
}

/** The button's name, shown above the row while it has focus. */
private fun TransportAction.caption(): String =
    when (icon) {
        TransportIcon.Previous -> "Previous"
        TransportIcon.Rewind -> "Rewind"
        TransportIcon.Stop -> "Stop"
        TransportIcon.Play -> "Play"
        TransportIcon.Pause -> "Pause"
        TransportIcon.Forward -> "Fast forward"
        TransportIcon.Next -> "Next"
        TransportIcon.Record -> if (active) "Recording" else "Record"
        TransportIcon.Picture -> "Picture in picture"
        TransportIcon.Multiview -> "Multiview"
        TransportIcon.More -> "More"
    } + if (enabled) "" else " (not now)"

/** Plain shapes, so the icons look the same on every TV (no emoji font). */
private fun DrawScope.drawIcon(
    icon: TransportIcon,
    color: Color,
) {
    val w = size.width
    val h = size.height

    fun triangle(
        left: Float,
        right: Float,
        pointsRight: Boolean,
    ) {
        val p = Path()
        if (pointsRight) {
            p.moveTo(left, 0f)
            p.lineTo(right, h / 2)
            p.lineTo(left, h)
        } else {
            p.moveTo(right, 0f)
            p.lineTo(left, h / 2)
            p.lineTo(right, h)
        }
        p.close()
        drawPath(p, color)
    }

    fun bar(
        left: Float,
        width: Float,
    ) = drawRect(color, Offset(left, 0f), Size(width, h))
    when (icon) {
        TransportIcon.Play -> {
            triangle(w * 0.15f, w * 0.95f, true)
        }

        TransportIcon.Pause -> {
            bar(w * 0.15f, w * 0.25f)
            bar(w * 0.6f, w * 0.25f)
        }

        TransportIcon.Stop -> {
            drawRect(color, Offset(w * 0.1f, h * 0.1f), Size(w * 0.8f, h * 0.8f))
        }

        TransportIcon.Rewind -> {
            triangle(0f, w / 2, false)
            triangle(w / 2, w, false)
        }

        TransportIcon.Forward -> {
            triangle(0f, w / 2, true)
            triangle(w / 2, w, true)
        }

        TransportIcon.Previous -> {
            bar(w * 0.1f, w * 0.15f)
            triangle(w * 0.25f, w * 0.9f, false)
        }

        TransportIcon.Next -> {
            triangle(w * 0.1f, w * 0.75f, true)
            bar(w * 0.75f, w * 0.15f)
        }

        TransportIcon.Record -> {
            drawCircle(color, radius = w * 0.42f)
        }

        // A screen with a small one in its corner.
        TransportIcon.Picture -> {
            drawRect(color, Offset(0f, h * 0.1f), Size(w, h * 0.8f), style = Stroke(w * 0.09f))
            drawRect(color, Offset(w * 0.48f, h * 0.45f), Size(w * 0.38f, h * 0.32f))
        }
        TransportIcon.Multiview -> {
            // Four pictures.
            val gap = w * 0.1f
            val cw = (w - gap) / 2
            val ch = (h * 0.8f - gap) / 2
            for (r in 0..1) for (c in 0..1) drawRect(color, Offset(c * (cw + gap), h * 0.1f + r * (ch + gap)), Size(cw, ch))
        }
        // Three dots.
        TransportIcon.More -> {
            for (i in 0..2) drawCircle(color, radius = w * 0.11f, center = Offset(w * (0.18f + 0.32f * i), h / 2))
        }
    }
}
