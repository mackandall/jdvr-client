package com.mackandall.jdvr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.MarkSymbols
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Text on a coloured tag: dark on amber; on a light theme, white on the darker status colours. */
fun badgeText(
    background: Color,
    onAmber: Boolean = false,
): Color =
    when {
        onAmber -> Jc.OnAmber
        Jc.Light && background.luminance() < 0.4f -> Color.White
        // A badge the colour of the theme's own text (the white selection colour): dark on it.
        contrast(Jc.Text, background) < 2f -> if (background.luminance() > 0.4f) Color(0xFF15181D) else Color.White
        else -> Jc.Text
    }

fun Modifier.onFocusChangedCompat(onChange: (Boolean) -> Unit): Modifier = onFocusChanged { onChange(it.isFocused) }

/** Shown where channels or the guide would be, on a server with no Live TV. */
const val NO_LIVE_TV =
    "This server has no Live TV channels. Once a tuner is set up in Jellyfin's dashboard (Live TV), its channels and guide show here."

/**
 * Tunes a Live TV channel in the player ("Watch live" on a recording in progress). Provided around
 * the screens; null in the players (they have their own Back to live).
 */
val LocalWatchLive = androidx.compose.runtime.compositionLocalOf<((java.util.UUID) -> Unit)?> { null }

/** Buttons stretch to the full width of what holds them (a menu's column), where this is true. */
val LocalWideButtons = androidx.compose.runtime.compositionLocalOf { false }

/** Buttons drawn smaller (a details page whose buttons came from elsewhere, in a tighter layout). */
val LocalCompactButtons = androidx.compose.runtime.compositionLocalOf { false }

/**
 * A menu's buttons in two columns side by side, each button as wide as its column, so a long menu
 * stays on the screen. ◄ ► cross between the columns, ▲ ▼ move within one.
 */
@Composable
fun MenuColumns(
    left: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    right: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    // Each column only as wide as its longest button (not halves of the space there is).
    fit: Boolean = false,
    // One column, [left]'s buttons over [right]'s (the programme panel with its picture beside).
    single: Boolean = false,
) {
    if (single) {
        androidx.compose.runtime.CompositionLocalProvider(LocalWideButtons provides true) {
            androidx.compose.foundation.layout.Column(
                Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max),
                verticalArrangement =
                    androidx.compose.foundation.layout.Arrangement
                        .spacedBy(10.dp),
            ) {
                left()
                right()
            }
        }
        return
    }
    val column = if (fit) Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max) else null
    androidx.compose.foundation.layout.Row(
        if (fit) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement =
            androidx.compose.foundation.layout.Arrangement
                .spacedBy(16.dp),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalWideButtons provides true) {
            androidx.compose.foundation.layout
                .Column(
                    column ?: Modifier.weight(1f),
                    verticalArrangement =
                        androidx.compose.foundation.layout.Arrangement
                            .spacedBy(10.dp),
                    content = left,
                )
            androidx.compose.foundation.layout
                .Column(
                    column ?: Modifier.weight(1f),
                    verticalArrangement =
                        androidx.compose.foundation.layout.Arrangement
                            .spacedBy(10.dp),
                    content = right,
                )
        }
    }
}

/** A remote-friendly button: blue ring when focused. */
@Composable
fun Button(
    label: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    // Smaller, for a title row (the guide's channel group).
    compact: Boolean = false,
    // Drawn before the label (when there's no [leading]); with icon buttons on, the button itself.
    icon: ActionIcon? = null,
    onClick: () -> Unit,
) {
    val compact = compact || LocalCompactButtons.current
    // Icon buttons (a details page, Settings › Appearance): one size, the icon alone, the label
    // in a bubble over the focused one.
    val iconOnly = LocalIconButtons.current && (icon != null || leading != null)
    // SageTV: the focused button is its glossy blue bar.
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val sage = Jc.Style == UiStyle.Sage
    val npvr = Jc.Style == UiStyle.NextPvr
    // Embuary: square-ish, a white frame on focus (the green Resume keeps its green).
    val emb = Jc.Style == UiStyle.Embuary
    // Channels: the focused button goes pale lavender with dark type, as its guide cells do.
    val chan = Jc.Style == UiStyle.Channels
    // Glass themes (Gemstone): no solid accent buttons; focus is tinted glass with an outline
    // (the main button keeps a faint outline so it still stands out).
    val gem = Jc.Glass
    val filled = primary && !gem
    val container = if (filled) Jc.Focus else Jc.Button
    // Light: whatever the button, focus turns it white (as Emby's Apple theme does).
    val focusedContainer =
        if (chan) {
            Color(0xFFE4D9FF)
        } else if (gem && Jc.Frost) {
            FrostBase
        } else if (gem) {
            // A dark base under the glass: whatever is behind doesn't read through.
            Color(0xFF0B0C0F).copy(alpha = 0.8f)
        } else if (emb && !primary) {
            Color.White.copy(alpha = 0.26f)
        } else if (primary && !Jc.Light) {
            Jc.Focus
        } else {
            Jc.FocusFill
        }
    Surface(
        onClick = onClick,
        modifier =
            (
                if (iconOnly) {
                    modifier.then(Modifier.size(if (compact) 42.dp else 52.dp))
                } else if (LocalWideButtons.current) {
                    modifier.then(Modifier.fillMaxWidth())
                } else {
                    modifier
                }
            ).onFocusChanged { focused = it.isFocused },
        shape =
            ClickableSurfaceDefaults.shape(
                RoundedCornerShape(
                    if (emb) {
                        3.dp
                    } else if (chan) {
                        6.dp
                    } else {
                        10.dp
                    },
                ),
            ),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = container,
                focusedContainerColor = focusedContainer,
                contentColor = if (filled) Jc.OnFocus else Jc.OnButton,
                focusedContentColor =
                    if (npvr) {
                        NextPvrInk
                    } else if (chan) {
                        ChannelsInk
                    } else if (gem) {
                        if (Jc.Frost) FrostInk else Jc.Text
                    } else if (primary && !Jc.Light) {
                        Jc.OnFocus
                    } else {
                        Jc.Text
                    },
            ),
        border =
            ClickableSurfaceDefaults.border(
                border = if (gem && primary) Border(BorderStroke(1.dp, Jc.Focus.copy(alpha = 0.5f))) else Border.None,
                focusedBorder =
                    if (chan) {
                        Border.None
                    } else if (emb) {
                        Border(BorderStroke(3.dp, Color.White))
                    } else {
                        Border(BorderStroke(2.dp, Jc.Focus))
                    },
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (Jc.Light) 1.06f else 1.03f),
    ) {
        // The gloss fills the whole button, also when it's wider than its label.
        if (focused && (sage || npvr || gem)) {
            androidx.compose.foundation.layout
                .Box(Modifier.matchParentSize().then(if (sage) Modifier.sageGloss() else if (gem) Modifier.glassGloss() else Modifier.nextPvrGloss()))
        }
        // The icon in its action's colour; the label's where the button is itself a colour (the main
        // button, SageTV's and NextPVR's glossy bars).
        val content = androidx.tv.material3.LocalContentColor.current
        val iconColor =
            if (icon == null || filled || (focused && (sage || npvr))) {
                content
            } else {
                iconTint(icon, content, (if (focused) focusedContainer else container).compositeOver(Jc.Sheet.copy(alpha = 1f)))
            }
        if (iconOnly) {
            androidx.compose.foundation.layout.Box(Modifier.matchParentSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                if (icon != null) ActionGlyph(icon, iconColor, if (compact) 20.dp else 24.dp) else leading?.invoke()
            }
            if (focused) LabelBubble(label)
        } else {
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 5.dp else 12.dp),
                horizontalArrangement =
                    androidx.compose.foundation.layout.Arrangement
                        .spacedBy(10.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                if (leading != null) leading() else icon?.let { ActionGlyph(it, iconColor, if (compact) 16.dp else 20.dp) }
                Text(label, fontSize = if (compact) 14.sp else 16.sp)
            }
        }
    }
}

/** An icon button's label, in a bubble just over it (below when there's no room above). */
@Composable
private fun LabelBubble(label: String) {
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.roundToPx() }
    val above =
        androidx.compose.runtime.remember(gap) {
            object : androidx.compose.ui.window.PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: androidx.compose.ui.unit.IntRect,
                    windowSize: androidx.compose.ui.unit.IntSize,
                    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                    popupContentSize: androidx.compose.ui.unit.IntSize,
                ): androidx.compose.ui.unit.IntOffset {
                    val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                    val up = anchorBounds.top - popupContentSize.height - gap
                    return androidx.compose.ui.unit.IntOffset(x, if (up >= 0) up else anchorBounds.bottom + gap)
                }
            }
        }
    androidx.compose.ui.window.Popup(popupPositionProvider = above, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        Text(
            label,
            color = Color.White,
            fontSize = 15.sp,
            maxLines = 2,
            modifier =
                Modifier
                    .widthIn(max = 420.dp)
                    .background(Color(0xF0101318), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** SageTV's selection: a glossy blue bar, light on top, a sharp band halfway down. */
fun Modifier.sageGloss(): Modifier =
    drawBehind {
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to Color(0xFF5FB0FF),
                0.48f to Color(0xFF2C7BE0),
                0.52f to Color(0xFF1A5BC4),
                1f to Color(0xFF2470D8),
            ),
        )
        drawRect(
            Color.White.copy(alpha = 0.55f),
            size =
                androidx.compose.ui.geometry
                    .Size(size.width, 1.dp.toPx()),
        )
    }

/** A frosted selection's solid colour, under its gloss: white, or a pale tint of the gem. */
val FrostBase: Color
    get() = if (Jc.Focus == Color.White) Color(0xFFEDEFF2) else androidx.compose.ui.graphics.lerp(Jc.Focus, Color.White, 0.58f)

/** Type on a frosted selection: the theme's ink on white, a deep shade of the gem on a tint. */
val FrostInk: Color get() = frostInk(Jc.Focus)

fun frostInk(gem: Color): Color = if (gem == Color.White) Jc.Ink else androidx.compose.ui.graphics.lerp(gem, Color.Black, 0.82f)

/**
 * A glass theme's selection: the accent as tinted glass, lighter in its top half with a sharp step halfway.
 * Frosted ([solid]): opaque white or a pale tint of the gem, with the same step, for dark text.
 */
fun Modifier.glassGloss(solid: Boolean = Jc.Frost): Modifier =
    drawBehind {
        val c = Jc.Focus
        if (solid && c == Color.White) {
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color(0xFFFFFFFF),
                    0.49f to Color(0xFFF1F2F4),
                    0.51f to Color(0xFFDCDFE3),
                    1f to Color(0xFFE9EBEE),
                ),
            )
            return@drawBehind
        }
        if (solid) {
            // A frosted gem: the same step, in pale tints of the gem.
            val tint = { t: Float -> androidx.compose.ui.graphics.lerp(c, Color.White, t) }
            drawRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to tint(0.72f),
                    0.49f to tint(0.58f),
                    0.51f to tint(0.40f),
                    1f to tint(0.50f),
                ),
            )
            return@drawBehind
        }
        val top = androidx.compose.ui.graphics.lerp(c, Color.White, 0.25f)
        val low = androidx.compose.ui.graphics.lerp(c, Color.Black, 0.3f)
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(
                0f to top.copy(alpha = 0.42f),
                0.49f to c.copy(alpha = 0.24f),
                0.51f to low.copy(alpha = 0.12f),
                1f to c.copy(alpha = 0.18f),
            ),
        )
    }

/** Type on NextPVR's pale selection. */
val NextPvrInk = Color(0xFF000305)

/** NextPVR's selection: white at the top fading to pale blue. */
fun Modifier.nextPvrGloss(): Modifier =
    background(
        androidx.compose.ui.graphics.Brush
            .verticalGradient(listOf(Color(0xFFFAFCFF), Color(0xFFADD6FF))),
    )

private val TimeFormat = DateTimeFormatter.ofPattern("h:mm a")
private val DayFormat = DateTimeFormatter.ofPattern("EEE MMM d")

fun LocalDateTime.time(): String = format(TimeFormat)

fun LocalDateTime.day(): String = format(DayFormat)

/**
 * Episode History's guide marks, read off the front of an episode title ("✓💾 Ranch Dressing"):
 * shown as coloured chips, with the clean title. Its symbols are configurable, so they come from
 * the plugin.
 */
data class Marks(
    val watched: Boolean = false,
    val inLibrary: Boolean = false,
    val recordedBefore: Boolean = false,
    val skipped: Boolean = false,
    val otherAiring: Boolean = false,
    val title: String? = null,
) {
    val any: Boolean get() = watched || inLibrary || recordedBefore || skipped || otherAiring

    companion object {
        private val Labels = setOf("Watched", "In library", "Recorded before", "Not recording", "Recording another airing")

        fun parse(
            raw: String?,
            symbols: MarkSymbols?,
        ): Marks {
            if (raw.isNullOrEmpty() || symbols == null) return Marks(title = raw)
            val known =
                listOf(symbols.watched, symbols.inLibrary, symbols.recordedBefore, symbols.skipped, symbols.otherAiring)
                    .filter { it.isNotEmpty() }
                    .sortedByDescending { it.length }
            var rest: String = raw
            val seen = mutableSetOf<String>()
            while (true) {
                val s = known.firstOrNull { rest.startsWith(it) } ?: break
                seen += s
                rest = rest.substring(s.length)
            }
            if (seen.isEmpty()) return Marks(title = raw)
            rest = rest.trimStart()
            return Marks(
                watched = symbols.watched in seen,
                inLibrary = symbols.inLibrary in seen,
                recordedBefore = symbols.recordedBefore in seen,
                skipped = symbols.skipped.isNotEmpty() && symbols.skipped in seen,
                otherAiring = symbols.otherAiring.isNotEmpty() && symbols.otherAiring in seen,
                title = rest.takeUnless { it.isEmpty() || it in Labels },
            )
        }
    }
}

/** Scrolls a focused item just into view (no TV-style pivot), or not at all when it's already in view. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
val MinimalScroll =
    object : androidx.compose.foundation.gestures.BringIntoViewSpec {
        override fun calculateScrollDistance(
            offset: Float,
            size: Float,
            containerSize: Float,
        ): Float {
            val trailing = offset + size
            return when {
                offset >= 0 && trailing <= containerSize -> 0f
                offset < 0 && trailing > containerSize -> 0f
                kotlin.math.abs(offset) < kotlin.math.abs(trailing - containerSize) -> offset
                else -> trailing - containerSize
            }
        }
    }

/**
 * For a panel that OK opens on its key-down: that OK is still held, and its repeats and release
 * would press whatever button just took focus (Pause, Watch full screen). OK does nothing in the
 * panel until a fresh press.
 */
fun Modifier.ignoreOpeningOk(): Modifier =
    composed {
        var fresh by remember { mutableStateOf(false) }
        onPreviewKeyEvent { k ->
            val ok = k.key == Key.DirectionCenter || k.key == Key.Enter || k.key == Key.NumPadEnter
            when {
                !ok || fresh -> {
                    false
                }

                k.type == KeyEventType.KeyDown && k.nativeKeyEvent.repeatCount == 0 -> {
                    fresh = true
                    false
                }

                else -> {
                    true
                }
            }
        }
    }
