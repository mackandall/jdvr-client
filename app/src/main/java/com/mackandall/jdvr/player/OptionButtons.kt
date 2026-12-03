package com.mackandall.jdvr.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mackandall.jdvr.ui.Jc

/**
 * The name (and value) of the focused button in a controls row, drawn above the row by
 * [TransportBar]: the buttons themselves are icons, the same size as the transport ones, so
 * everything fits on one line without scrolling sideways (design B, 2026-12-02).
 */
@Stable
class RowCaption {
    var text by mutableStateOf<String?>(null)
    // The focused button's horizontal centre, in root coordinates.
    var centreX by mutableStateOf(0f)
    private var owner: Any? = null

    fun show(
        by: Any,
        text: String,
        centreX: Float,
    ) {
        owner = by
        this.text = text
        this.centreX = centreX
    }

    fun hide(by: Any) {
        if (owner === by) {
            owner = null
            text = null
        }
    }
}

val LocalRowCaption = staticCompositionLocalOf<RowCaption?> { null }

/** Shows [caption] above the row while this button has focus (and keeps it current as it changes). */
@Composable
internal fun Modifier.rowCaption(caption: String): Modifier {
    val row = LocalRowCaption.current ?: return this
    val key = remember { Any() }
    var focused by remember { mutableStateOf(false) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun centre() = coords?.takeIf { it.isAttached }?.boundsInRoot()?.center?.x ?: 0f
    // A value that changes while focused (Subtitles: Off → CC) updates the caption.
    LaunchedEffect(caption, focused) { if (focused) row.show(key, caption, centre()) }
    DisposableEffect(Unit) { onDispose { row.hide(key) } }
    return this
        .onGloballyPositioned {
            coords = it
            if (focused) row.show(key, caption, centre())
        }.onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) row.show(key, caption, centre()) else row.hide(key)
        }
}

enum class OptionGlyph { Captions, Info, Favourites, Audio, FromStart, BackToLive }

/**
 * An icon button for a controls row, the size of a transport button. [caption] is its name and
 * current value, shown above the row while focused ("Subtitles: CC · OK to change"); [lit] marks a
 * setting that is on (captions showing).
 */
@Composable
fun OptionButton(
    glyph: OptionGlyph,
    caption: String,
    lit: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.rowCaption(caption).size(width = 50.dp, height = 44.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Jc.Panel2,
                focusedContainerColor = Jc.FocusFill,
                contentColor = Jc.Text,
                focusedContentColor = Jc.Text,
            ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) {
        val color = LocalContentColor.current
        Box(Modifier.size(width = 50.dp, height = 44.dp), contentAlignment = Alignment.Center) {
            when (glyph) {
                OptionGlyph.Captions ->
                    // Filled while captions are on, outlined while off.
                    Box(
                        Modifier
                            .background(if (lit) color else Color.Transparent, RoundedCornerShape(3.dp))
                            .then(if (lit) Modifier else Modifier.border(1.5.dp, color, RoundedCornerShape(3.dp)))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text("CC", color = if (lit) Jc.Panel2 else color, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                    }

                OptionGlyph.Info ->
                    Text("i", color = color, fontSize = 22.sp, fontStyle = FontStyle.Italic, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif)

                OptionGlyph.BackToLive ->
                    Text("LIVE", color = Jc.Recording, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)

                else -> Canvas(Modifier.size(20.dp)) { drawGlyph(glyph, color) }
            }
        }
    }
}

private fun DrawScope.drawGlyph(
    glyph: OptionGlyph,
    color: Color,
) {
    val s = size.minDimension / 24f
    fun p(
        x: Float,
        y: Float,
    ) = Offset(x * s, y * s)
    val line = Stroke(width = 1.9f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (glyph) {
        OptionGlyph.Favourites -> {
            val pts = listOf(12f to 3f, 14.7f to 8.6f, 20.8f to 9.5f, 16.4f to 13.8f, 17.4f to 19.9f, 12f to 17f, 6.6f to 19.9f, 7.6f to 13.8f, 3.2f to 9.5f, 9.3f to 8.6f)
            val path = Path().apply {
                pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * s, y * s) else lineTo(x * s, y * s) }
                close()
            }
            drawPath(path, color, style = line)
        }

        OptionGlyph.Audio -> {
            val body = Path().apply {
                moveTo(3 * s, 9 * s)
                lineTo(7 * s, 9 * s)
                lineTo(12 * s, 5 * s)
                lineTo(12 * s, 19 * s)
                lineTo(7 * s, 15 * s)
                lineTo(3 * s, 15 * s)
                close()
            }
            drawPath(body, color)
            drawArc(color, -50f, 100f, false, topLeft = p(11f, 8.5f), size = androidx.compose.ui.geometry.Size(7 * s, 7 * s), style = line)
            drawArc(color, -50f, 100f, false, topLeft = p(10f, 5f), size = androidx.compose.ui.geometry.Size(12 * s, 14 * s), style = line)
        }

        OptionGlyph.FromStart -> {
            // A circular arrow turning back to the start.
            drawArc(color, 200f, 290f, false, topLeft = p(5f, 5f), size = androidx.compose.ui.geometry.Size(14 * s, 14 * s), style = line)
            val head = Path().apply {
                moveTo(4 * s, 4 * s)
                lineTo(4.5f * s, 9.5f * s)
                lineTo(10 * s, 8.5f * s)
            }
            drawPath(head, color, style = line)
        }

        else -> Unit
    }
}
