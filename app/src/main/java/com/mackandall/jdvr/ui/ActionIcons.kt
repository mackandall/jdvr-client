package com.mackandall.jdvr.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The icons beside button labels in menus and on details pages (and, with Settings › Appearance ›
 * Details page buttons on Icons, the buttons themselves). One line drawing per [ActionIcon] on a
 * 24×24 grid, in the menu's Line look: strokes, and fills (even-odd) for solid parts.
 */
enum class ActionIcon {
    Play, FromStart, Shuffle, Watched, Unwatched, Details, OpenShow, Close,
    Scan, Rescan, ClearCommercials, Captions, Audio, Metadata, Hevc,
    Archive, Folder, Rerecord, CancelRerecord, Airings, Favourite, FavouriteOn,
    ProgramStart, RemoveStart, Undo, Forget, Live, Season, FindMissing, Waiting, Cut,
}

private class ActionGlyph(
    val strokes: List<String> = emptyList(),
    val fills: List<String> = emptyList(),
)

private const val CIRCLE = "M20.5 12a8.5 8.5 0 1 1-17 0a8.5 8.5 0 1 1 17 0z"
private const val STAR = "M12 3.2l2.7 5.5 6.1.9-4.4 4.3 1 6.1L12 17.1l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"
private const val FLAG = "M5 21V4M5 4h11l-2 4 2 4H5"

private val GLYPHS =
    mapOf(
        ActionIcon.Play to ActionGlyph(fills = listOf("M8 5.2v13.6L19 12z")),
        ActionIcon.FromStart to ActionGlyph(strokes = listOf("M6 5.5v13"), fills = listOf("M19 5.5v13L9 12z")),
        ActionIcon.Shuffle to ActionGlyph(listOf("M3 17.5h2c1.6 0 2.7-.7 3.6-2l5.2-7c.9-1.3 2-2 3.6-2H21", "m18.5 4 2.5 2.5L18.5 9", "M3 6.5h2c1.4 0 2.4.6 3.2 1.6", "M21 17.5h-3.6c-1.4 0-2.5-.6-3.3-1.7", "m18.5 15 2.5 2.5-2.5 2.5")),
        ActionIcon.Watched to ActionGlyph(listOf(CIRCLE, "m8 12.3 2.8 2.8 5.4-5.6")),
        ActionIcon.Unwatched to ActionGlyph(listOf("M2.8 12S6.2 6 12 6s9.2 6 9.2 6-3.4 6-9.2 6-9.2-6-9.2-6z", "M14.5 12a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0z", "M4.5 4.5l15 15")),
        ActionIcon.Details to ActionGlyph(listOf(CIRCLE, "M12 11v5.5", "M12 7.8v.1")),
        ActionIcon.OpenShow to ActionGlyph(listOf("M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M8 20h8M12 16v4")),
        ActionIcon.Close to ActionGlyph(listOf("M6 6l12 12M18 6 6 18")),
        // A recording's timeline with two breaks found on it (scissors are for cutting the video).
        ActionIcon.Scan to ActionGlyph(strokes = listOf("M4 6h16A1.5 1.5 0 0 1 21.5 7.5v9a1.5 1.5 0 0 1-1.5 1.5H4A1.5 1.5 0 0 1 2.5 16.5v-9A1.5 1.5 0 0 1 4 6z"), fills = listOf("M6.6 9h3.4v6H6.6zM14 9h3.4v6H14z")),
        ActionIcon.Rescan to ActionGlyph(listOf("M3.5 12a8.5 8.5 0 0 1 14.6-5.9L20.5 8.5", "M20.5 3.5v5h-5", "M20.5 12a8.5 8.5 0 0 1-14.6 5.9L3.5 15.5", "M3.5 20.5v-5h5")),
        // The same timeline struck out: the marks go, the video stays whole.
        ActionIcon.ClearCommercials to ActionGlyph(strokes = listOf("M4 6h16A1.5 1.5 0 0 1 21.5 7.5v9a1.5 1.5 0 0 1-1.5 1.5H4A1.5 1.5 0 0 1 2.5 16.5v-9A1.5 1.5 0 0 1 4 6z", "M4.5 2.5l15 19"), fills = listOf("M6.6 9h3.4v6H6.6zM14 9h3.4v6H14z")),
        // Scissors: only where the recording itself is cut.
        ActionIcon.Cut to ActionGlyph(listOf("M9 6a3 3 0 1 1-6 0a3 3 0 1 1 6 0z", "M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0z", "M20 4 8.1 15.9", "M14.5 14.5 20 20", "M8.1 8.1 12 12")),
        ActionIcon.Captions to ActionGlyph(listOf("M4.5 5h15A2.5 2.5 0 0 1 22 7.5v9a2.5 2.5 0 0 1-2.5 2.5h-15A2.5 2.5 0 0 1 2 16.5v-9A2.5 2.5 0 0 1 4.5 5z", "M10.5 10a2.4 2.4 0 1 0 0 4", "M17 10a2.4 2.4 0 1 0 0 4")),
        ActionIcon.Audio to ActionGlyph(listOf("M11 5 6.5 9H3v6h3.5L11 19z", "M15.5 8.5a5 5 0 0 1 0 7", "M18.5 5.5a9.2 9.2 0 0 1 0 13")),
        ActionIcon.Metadata to ActionGlyph(listOf("M12.6 2.6A2 2 0 0 0 11.2 2H4a2 2 0 0 0-2 2v7.2a2 2 0 0 0 .6 1.4l8.7 8.7a2.4 2.4 0 0 0 3.4 0l6.6-6.6a2.4 2.4 0 0 0 0-3.4z", "M7.5 7.5h.1")),
        ActionIcon.Hevc to ActionGlyph(listOf("M4 14h6v6", "M20 10h-6V4", "M14 10l6.5-6.5", "M3.5 20.5 10 14")),
        ActionIcon.Archive to ActionGlyph(listOf("M4.2 4h15.6a1.2 1.2 0 0 1 1.2 1.2v2.6a1.2 1.2 0 0 1-1.2 1.2H4.2A1.2 1.2 0 0 1 3 7.8V5.2A1.2 1.2 0 0 1 4.2 4z", "M5 9v10.5h14V9", "M10 13h4")),
        ActionIcon.Folder to ActionGlyph(listOf("M5 5h4l2 2.5h8a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z")),
        ActionIcon.Rerecord to ActionGlyph(strokes = listOf("M3.5 12a8.5 8.5 0 1 0 2.5-6L3.5 8.5", "M3.5 3.5v5h5"), fills = listOf("M12 9a3 3 0 1 1 0 6a3 3 0 1 1 0-6z")),
        ActionIcon.CancelRerecord to ActionGlyph(listOf(CIRCLE, "m9 9 6 6M15 9l-6 6")),
        ActionIcon.Airings to ActionGlyph(listOf("M5 5h14a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M3 9.5h18M8 3v4M16 3v4", "M7.5 13h.1M12 13h.1M16.5 13h.1M7.5 16.5h.1M12 16.5h.1")),
        ActionIcon.Favourite to ActionGlyph(listOf(STAR)),
        ActionIcon.FavouriteOn to ActionGlyph(strokes = listOf(STAR), fills = listOf(STAR)),
        ActionIcon.ProgramStart to ActionGlyph(listOf(FLAG)),
        ActionIcon.RemoveStart to ActionGlyph(listOf(FLAG, "M3 3l18 18")),
        ActionIcon.Undo to ActionGlyph(listOf("M9 14 4 9l5-5", "M4 9h10.5a5.5 5.5 0 0 1 0 11H11")),
        // A line struck off the list: Episode History forgets it, so it records again.
        ActionIcon.Forget to ActionGlyph(listOf("M4 6h13M4 11h10M4 16h6", "m15 14 6 6M21 14l-6 6")),
        ActionIcon.Live to ActionGlyph(listOf("M5 7h14a2 2 0 0 1 2 2v8.5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2z", "M8.5 3.5 12 7l3.5-3.5", "M14.2 13.25a2.2 2.2 0 1 1-4.4 0a2.2 2.2 0 1 1 4.4 0z")),
        ActionIcon.Season to ActionGlyph(listOf("M4 6h16M4 12h16M4 18h10", "M18 16v5M15.5 18.5h5")),
        // A magnifier with a plus: find what isn't there yet.
        ActionIcon.FindMissing to ActionGlyph(listOf("M17 10.5a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0z", "m20 20-4.8-4.8", "M10.5 7.5v6M7.5 10.5h6")),
        // A bell: the guide is watched for it.
        ActionIcon.Waiting to ActionGlyph(listOf("M12 3a6 6 0 0 0-6 6v4l-2 3h16l-2-3V9a6 6 0 0 0-6-6z", "M10 19a2 2 0 0 0 4 0")),
    )

private val cache = HashMap<String, androidx.compose.ui.graphics.Path>()

private fun path(
    d: String,
    evenOdd: Boolean,
) = cache.getOrPut((if (evenOdd) "e" else "n") + d) {
    PathParser().parsePathString(d).toPath().apply { if (evenOdd) fillType = PathFillType.EvenOdd }
}

/** One action icon, [size] square, in [color]. */
@Composable
fun ActionGlyph(
    icon: ActionIcon,
    color: Color,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    val g = GLYPHS[icon] ?: return
    Canvas(modifier.size(size)) {
        val f = this.size.width / 24f
        scale(f, f, pivot = Offset.Zero) {
            g.fills.forEach { drawPath(path(it, evenOdd = true), color) }
            g.strokes.forEach { drawPath(path(it, evenOdd = false), color, style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}

/**
 * Buttons that have an icon show only it, all the same size, with their label in a bubble over
 * the focused one (Settings › Appearance › Details page buttons: Icons).
 */
val LocalIconButtons = compositionLocalOf { false }

/**
 * Each icon's colour, so an action can be found by it: the same everywhere the action has a button.
 * An action and its opposite share one; Close has none. For dark buttons; [iconTint] darkens it.
 */
internal val ActionIcon.colour: Color?
    get() =
        when (this) {
            ActionIcon.Play -> Color(0xFF5FD38D)
            ActionIcon.FromStart, ActionIcon.Shuffle, ActionIcon.Season -> Color(0xFF6DB3FF)
            ActionIcon.Watched, ActionIcon.Unwatched -> Color(0xFFB4DC6A)
            ActionIcon.OpenShow, ActionIcon.FindMissing -> Color(0xFF4FD0D6)
            ActionIcon.Scan -> Color(0xFFFFC94D)
            ActionIcon.Rescan, ActionIcon.Live -> Color(0xFFFF9D5C)
            ActionIcon.ClearCommercials, ActionIcon.Cut, ActionIcon.Forget -> Color(0xFFFF8080)
            ActionIcon.Captions -> Color(0xFFB79BFF)
            ActionIcon.Audio -> Color(0xFFF08FD0)
            ActionIcon.Details, ActionIcon.Metadata, ActionIcon.Undo -> Color(0xFFB5C0D0)
            ActionIcon.Hevc, ActionIcon.ProgramStart, ActionIcon.RemoveStart -> Color(0xFF6FDDBF)
            ActionIcon.Archive, ActionIcon.Folder -> Color(0xFFDDB68E)
            ActionIcon.Rerecord, ActionIcon.CancelRerecord -> Color(0xFFFF7FA0)
            ActionIcon.Airings -> Color(0xFF9DB0FF)
            ActionIcon.Favourite, ActionIcon.FavouriteOn, ActionIcon.Waiting -> Color(0xFFFFE066)
            ActionIcon.Close -> null
        }

/** WCAG contrast of two opaque colours. */
internal fun contrast(
    a: Color,
    b: Color,
): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

/**
 * [icon]'s colour on a button of [background] whose label is [label]: a darker shade where the label
 * is dark (a white selection, the light theme), and the label's own colour where neither would show.
 */
internal fun iconTint(
    icon: ActionIcon,
    label: Color,
    background: Color,
): Color {
    val c = icon.colour ?: return label
    val tint = if (label.luminance() < 0.4f) lerp(c, Color.Black, 0.4f) else c
    return if (contrast(tint, background) >= 3f) tint else label
}
