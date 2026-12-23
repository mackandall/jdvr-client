package com.mackandall.jdvr.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

/** A soft backdrop: a base colour with blurred patches of colour over it (light themes). */
data class Wash(
    val key: String,
    val name: String,
    val base: Color,
    // Each patch: centre (fractions of the screen), radius (fraction of the width), colour.
    val spots: List<Triple<Offset, Float, Color>>,
)

val Washes =
    listOf(
        Wash("blue", "Dusty blue", Color(0xFFAFC4D6), listOf(Triple(Offset(0.15f, 0.1f), 0.7f, Color(0xFFD6E1EA)), Triple(Offset(0.9f, 0.8f), 0.62f, Color(0xFF93AFC6)), Triple(Offset(0.7f, 0.2f), 0.45f, Color(0xFFC9D2DC)))),
        Wash("sage", "Sage", Color(0xFFA9C0BC), listOf(Triple(Offset(0.2f, 0.05f), 0.7f, Color(0xFFD3E0DC)), Triple(Offset(0.9f, 0.85f), 0.62f, Color(0xFF8CAAA7)))),
        Wash("lavender", "Lavender", Color(0xFFC2C8DA), listOf(Triple(Offset(0.15f, 0.1f), 0.7f, Color(0xFFE1E4EF)), Triple(Offset(0.85f, 0.85f), 0.62f, Color(0xFFA9B2CC)))),
    )

fun washFor(key: String?): Wash = Washes.firstOrNull { it.key == key } ?: Washes.first()

/**
 * A colour theme: the backgrounds, panels, text and focus colour, and the status colours
 * (recording red, commercial amber, watched green, star gold), which a light theme darkens.
 */
data class Palette(
    val key: String,
    val name: String,
    val ink: Color,
    val rail: Color,
    val panel: Color,
    val panel2: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val focus: Color,
    val focusFill: Color,
    // Text on the focus colour (a primary button).
    val onFocus: Color,
    val recording: Color = Color(0xFFE5484D),
    val amber: Color = Color(0xFFF5A524),
    // Text on amber (the CS and Partial tags).
    val onAmber: Color = Color(0xFF1A1206),
    val green: Color = Color(0xFF2EA36B),
    val gold: Color = Color(0xFFF2C94C),
    // Unfocused buttons; a light theme makes them slate tiles with white text.
    val button: Color? = null,
    // Panels that open over other things (side panels, dialogs): solid even when panels are frosted.
    val sheet: Color? = null,
    val onButton: Color? = null,
    // Light: a soft wash behind the screens (Settings › Backdrop), white focus, dark text.
    val light: Boolean = false,
    // A light theme without the wash: its ink, solid, behind the screens (and no Backdrop setting).
    val wash: Boolean = true,
    // Glass selection: focus is the accent as tinted glass, lighter in its top half (SageTV's curve),
    // with an outline; panels and idle buttons let the picture behind show. A template for dark themes.
    val glass: Boolean = false,
    // Glass with a solid selection: the focused button or menu entry is frosted white with dark text
    // (Gemstone's Frosted white); guide cells keep the see-through glass.
    val frost: Boolean = false,
    // SageTV's themes change more than colours: Home becomes their main menu ([UiStyle]).
    val style: UiStyle = UiStyle.Standard,
    // Screen titles, when not the text colour (NextPVR's yellow).
    val title: Color? = null,
)

/** How much a theme changes besides its colours. */
enum class UiStyle {
    Standard,

    // SageTV's default theme: Home is a vertical main menu with submenus, glossy blue selection.
    Sage,

    // SageTV's Gemstone theme: fanart behind black glass, the same side menu in one gem colour.
    Gem,

    // After NextPVR's own client: black glass on a deep blue glow, a white-to-pale-blue selection,
    // a dark menu bar with a green edge, green guide selection. Home stays the tiles.
    NextPvr,

    // After Kodi/Emby's Embuary: navy glass over fanart, a thin top bar, landscape card rows with a
    // white focus frame and green progress. Home is its own (card rows); the slide-out menu stays.
    Embuary,

    // After Channels DVR: deep purple, an icon strip down the left, lavender guide channels.
    Channels,
}

/** The look-alike themes that draw their own Home (and keep the slide-out menu). */
val UiStyle.ownHome get() = this == UiStyle.Embuary


/** Gemstone's accent (the swatches under its card in the theme gallery). */
data class Gem(
    val key: String,
    val name: String,
    val color: Color,
    // Frosted white: the selection turns solid, with dark text ([Palette.frost]).
    val frost: Boolean = false,
)

val Gems =
    listOf(
        // Sapphire first: Gemstone's own selection is a blue outline.
        Gem("sapphire", "Sapphire", Color(0xFF5AA9FF)),
        Gem("emerald", "Emerald", Color(0xFF3DDC97)),
        Gem("ruby", "Ruby", Color(0xFFFF5C7A)),
        Gem("amethyst", "Amethyst", Color(0xFFB993FF)),
        Gem("topaz", "Topaz", Color(0xFFFFB648)),
        // Black and white: white glass, or a frosted white selection with dark text.
        Gem("white", "White glass", Color(0xFFFFFFFF)),
        Gem("frost", "Frosted white", Color(0xFFFFFFFF), frost = true),
        // Frosted gems: Frosted white's solid selection, in a pale tint of the gem with dark gem-coloured text.
        Gem("frostsapphire", "Frosted sapphire", Color(0xFF5AA9FF), frost = true),
        Gem("frostemerald", "Frosted emerald", Color(0xFF3DDC97), frost = true),
        Gem("frostruby", "Frosted ruby", Color(0xFFFF5C7A), frost = true),
        Gem("frostamethyst", "Frosted amethyst", Color(0xFFB993FF), frost = true),
        Gem("frosttopaz", "Frosted topaz", Color(0xFFFFB648), frost = true),
    )

fun gemFor(key: String?): Gem = Gems.firstOrNull { it.key == key } ?: Gems.first()

val Palettes =
    listOf(
        // The mockup's "broadcast console" palette.
        Palette(
            "midnight",
            "Midnight",
            ink = Color(0xFF0D1117),
            rail = Color(0xFF11161D),
            panel = Color(0xFF161B22),
            panel2 = Color(0xFF1F2630),
            line = Color(0xFF222A35),
            text = Color(0xFFE6EAF0),
            muted = Color(0xFF9AA4B2),
            focus = Color(0xFF3BA3FF),
            focusFill = Color(0xFF1E2A3A),
            onFocus = Color(0xFF06121F),
        ),
        Palette(
            "graphite",
            "Graphite",
            ink = Color(0xFF111111),
            rail = Color(0xFF151515),
            panel = Color(0xFF1B1B1B),
            panel2 = Color(0xFF262626),
            line = Color(0xFF2E2E2E),
            text = Color(0xFFEDEDED),
            muted = Color(0xFFA3A3A3),
            focus = Color(0xFFE6E6E6),
            focusFill = Color(0xFF333333),
            onFocus = Color(0xFF111111),
        ),
        Palette(
            "forest",
            "Forest",
            ink = Color(0xFF0B1411),
            rail = Color(0xFF0E1915),
            panel = Color(0xFF12201B),
            panel2 = Color(0xFF1A2B25),
            line = Color(0xFF21352D),
            text = Color(0xFFE4EEE9),
            muted = Color(0xFF94A89F),
            focus = Color(0xFF2BC4B4),
            focusFill = Color(0xFF15372F),
            onFocus = Color(0xFF032420),
        ),
        Palette(
            "plum",
            "Plum",
            ink = Color(0xFF130F1A),
            rail = Color(0xFF17121F),
            panel = Color(0xFF1C1626),
            panel2 = Color(0xFF261E33),
            line = Color(0xFF30263F),
            text = Color(0xFFEDE8F2),
            muted = Color(0xFFA89DB6),
            focus = Color(0xFFF06A9E),
            focusFill = Color(0xFF3A1F34),
            onFocus = Color(0xFF2A0816),
        ),
        // After Windows Media Center: royal blue, white type, a bright blue bar on the selection.
        Palette(
            "mediacenter",
            "Media Center",
            ink = Color(0xFF061A3D),
            rail = Color(0xFF08214A),
            panel = Color(0xFF0C2C5E),
            panel2 = Color(0xFF123A78),
            line = Color(0xFF1F4E94),
            text = Color(0xFFFFFFFF),
            muted = Color(0xFFA9C3E8),
            focus = Color(0xFF2E8BEA),
            focusFill = Color(0xFF14427F),
            onFocus = Color(0xFFFFFFFF),
        ),
        // After MythTV's classic menus: indigo panes, silver type, an amber selection.
        Palette(
            "mythblue",
            "MythTV Blue",
            ink = Color(0xFF0A0F2C),
            rail = Color(0xFF0F1640),
            panel = Color(0xFF16205A),
            panel2 = Color(0xFF1E2B70),
            line = Color(0xFF2C3B8C),
            text = Color(0xFFF2F2F2),
            muted = Color(0xFFAEB8DE),
            focus = Color(0xFFF2B33D),
            focusFill = Color(0xFF2A2A55),
            onFocus = Color(0xFF1A1206),
        ),
        // After Kodi's default skin: dark slate, white type, a light-blue focus.
        Palette(
            "estuary",
            "Estuary",
            ink = Color(0xFF13171C),
            rail = Color(0xFF181D23),
            panel = Color(0xFF1E242B),
            panel2 = Color(0xFF2A3139),
            line = Color(0xFF353D46),
            text = Color(0xFFFFFFFF),
            muted = Color(0xFFA0A8B2),
            focus = Color(0xFF12B2E7),
            focusFill = Color(0xFF0F3A4A),
            onFocus = Color(0xFF021A24),
        ),
        // After TiVo: purple-blue screens with a lime highlight.
        Palette(
            "peanut",
            "Peanut",
            ink = Color(0xFF120A2E),
            rail = Color(0xFF170D3A),
            panel = Color(0xFF1F1250),
            panel2 = Color(0xFF2A1A66),
            line = Color(0xFF3B2785),
            text = Color(0xFFFFFFFF),
            muted = Color(0xFFBBB0E0),
            focus = Color(0xFF9BE15D),
            focusFill = Color(0xFF2E2A5E),
            onFocus = Color(0xFF132006),
        ),
        // Warm charcoal with a coral focus.
        Palette(
            "ember",
            "Ember",
            ink = Color(0xFF14110F),
            rail = Color(0xFF191512),
            panel = Color(0xFF201B17),
            panel2 = Color(0xFF2B241F),
            line = Color(0xFF3A312A),
            text = Color(0xFFF3ECE4),
            muted = Color(0xFFB3A699),
            focus = Color(0xFFFF8A65),
            focusFill = Color(0xFF3B2620),
            onFocus = Color(0xFF2A0F06),
        ),
        // Navy panels and a cyan focus.
        Palette(
            "deepsea",
            "Deep sea",
            ink = Color(0xFF06141F),
            rail = Color(0xFF091A28),
            panel = Color(0xFF0D2233),
            panel2 = Color(0xFF132D42),
            line = Color(0xFF1C3A52),
            text = Color(0xFFE2EEF6),
            muted = Color(0xFF8EA8BC),
            focus = Color(0xFF4DD0E1),
            focusFill = Color(0xFF0F3A47),
            onFocus = Color(0xFF02191E),
        ),
        // After the old cable guide channel: a royal-blue grid with a yellow highlight.
        Palette(
            "prevue",
            "Prevue",
            ink = Color(0xFF0A1650),
            rail = Color(0xFF0C1A5E),
            panel = Color(0xFF13278A),
            panel2 = Color(0xFF1A34A8),
            line = Color(0xFF2A46C0),
            text = Color(0xFFFFFFFF),
            muted = Color(0xFFC3CCF4),
            focus = Color(0xFFFFD400),
            focusFill = Color(0xFF22379F),
            onFocus = Color(0xFF0A1650),
            recording = Color(0xFFFF5A5F),
            amber = Color(0xFFFF9F1C),
            green = Color(0xFF3DDC84),
        ),
        // After SageTV's default theme: navy lit from the top left, a glossy cyan-blue selection.
        Palette(
            "sagetv",
            "SageTV",
            ink = Color(0xFF0A1D4A),
            rail = Color(0xFF0C2257),
            panel = Color(0xFF0E2A63).copy(alpha = 0.78f),
            panel2 = Color(0xFF1B3B7C),
            line = Color(0xFF2D5AA8),
            text = Color(0xFFFFFFFF),
            muted = Color(0xFF9DB6DA),
            focus = Color(0xFF5FB0FF),
            focusFill = Color(0xFF2470D8),
            onFocus = Color(0xFFFFFFFF),
            recording = Color(0xFFFF5A5A),
            green = Color(0xFF3FAE6E),
            sheet = Color(0xFF0E2A63),
            style = UiStyle.Sage,
        ),
        // After SageTV's Gemstone theme: black glass over fanart, one gem colour (picked in the theme gallery).
        Palette(
            "gemstone",
            "Gemstone Glass",
            ink = Color(0xFF0B0C0F),
            // Glass menu: a little darker than the panels, so its entries stay easy to read over posters.
            rail = Color(0xFF0A0B0E).copy(alpha = 0.86f),
            // Grey glass, so panels read against the black (and still let a picture show).
            panel = Color(0xFF2A2E37).copy(alpha = 0.55f),
            panel2 = Color(0xFF1C1F26),
            line = Color(0xFF2C3038),
            text = Color(0xFFF2F3F5),
            muted = Color(0xFF9AA0AA),
            focus = Gems.first().color,
            focusFill = Color(0xFF1C2A25),
            onFocus = Color(0xFF07140E),
            sheet = Color(0xFF14161B),
            // Mostly solid, so text behind a see-through pop-up doesn't read through its buttons.
            button = Color(0xFF22252C).copy(alpha = 0.88f),
            style = UiStyle.Gem,
            glass = true,
        ),
        // After NextPVR's own client: deep blue glow, black glass, yellow titles, pale-blue selection.
        Palette(
            "nextpvr",
            "NextPVR",
            ink = Color(0xFF020A1C),
            rail = Color(0xFF000305).copy(alpha = 0.92f),
            panel = Color(0xFF000305).copy(alpha = 0.8f),
            panel2 = Color(0xFF0E2A4E),
            line = Color(0x61C2E9FF),
            text = Color(0xFFEAF4FF),
            muted = Color(0xFF8DB8E3),
            focus = Color(0xFF1F8FFF),
            focusFill = Color(0xFF143A66),
            onFocus = Color.White,
            recording = Color(0xFFFF3B2F),
            amber = Color(0xFFFF9D00),
            green = Color(0xFF00C23D),
            sheet = Color(0xFF061A36),
            style = UiStyle.NextPvr,
            title = Color(0xFFFFF04A),
        ),
        // After Embuary (Kodi/Emby skin): navy glass, white focus frames, green accents.
        Palette(
            "jdvrembuary",
            "JDVR Embuary",
            ink = Color(0xFF0B1A33),
            rail = Color(0xFF061022).copy(alpha = 0.95f),
            panel = Color(0xFF0E2A52).copy(alpha = 0.78f),
            panel2 = Color(0xFF1C355C),
            line = Color(0xFF2E4A78),
            text = Color.White,
            muted = Color(0xFFA9B8CC),
            focus = Color(0xFF3FAE49),
            focusFill = Color(0xFF2A4A78),
            onFocus = Color.White,
            recording = Color(0xFFE0443A),
            green = Color(0xFF3FAE49),
            button = Color.White.copy(alpha = 0.14f),
            sheet = Color(0xFF0C2244),
            style = UiStyle.Embuary,
        ),
        // After Channels DVR: deep purple, lavender channels, a purple-white focus.
        Palette(
            "channelsjdvr",
            "Channels JDVR",
            ink = Color(0xFF1D1631),
            rail = Color(0xFF17112A),
            panel = Color(0xFF2A2045),
            panel2 = Color(0xFF3B2B63),
            line = Color(0xFF4A3A78),
            text = Color.White,
            muted = Color(0xFFA99CC8),
            focus = Color(0xFFA77BFF),
            focusFill = Color(0xFF4A2F84),
            onFocus = Color.White,
            recording = Color(0xFFFF5A4F),
            gold = Color(0xFFE8E85A),
            sheet = Color(0xFF241B3D),
            style = UiStyle.Channels,
        ),
        // Light, after Emby's Apple TV theme: frosted panels on a soft wash, slate tiles, white focus.
        Palette(
            "ode",
            "Ode to Emby's Apple",
            ink = Color(0xFFBFD0DE),
            rail = Color(0xFFC9D7E3),
            panel = Color.White.copy(alpha = 0.42f),
            panel2 = Color.White.copy(alpha = 0.6f),
            line = Color(0xFF93A6B8),
            text = Color(0xFF1F2A33),
            muted = Color(0xFF4C5B69),
            focus = Color(0xFF2F4F6B),
            focusFill = Color.White,
            onFocus = Color.White,
            recording = Color(0xFFC62828),
            amber = Color(0xFF9A4508),
            onAmber = Color.White,
            green = Color(0xFF2E7D32),
            gold = Color(0xFF8A6D00),
            button = Color(0xFF5F7890),
            onButton = Color.White,
            sheet = Color(0xFFDCE6EE),
            light = true,
        ),
        // Light and solid: warm off-white like newsprint, an ink-green focus.
        Palette(
            "paper",
            "Paper",
            ink = Color(0xFFF3EFE7),
            rail = Color(0xFFEAE4D8),
            panel = Color(0xFFFFFDF8),
            panel2 = Color(0xFFE3DBCB),
            line = Color(0xFFD3CABA),
            text = Color(0xFF23201B),
            muted = Color(0xFF5F584D),
            focus = Color(0xFF1F6B57),
            focusFill = Color(0xFFDCEDE5),
            onFocus = Color.White,
            recording = Color(0xFFC62828),
            amber = Color(0xFF9A4508),
            onAmber = Color.White,
            green = Color(0xFF2E7D32),
            gold = Color(0xFF8A6D00),
            light = true,
            wash = false,
        ),
        // Light and solid: crisp cool white, a strong blue focus.
        Palette(
            "daylight",
            "Daylight",
            ink = Color(0xFFEEF2F7),
            rail = Color(0xFFE3E9F1),
            panel = Color(0xFFFFFFFF),
            panel2 = Color(0xFFD9E2ED),
            line = Color(0xFFC6D1DE),
            text = Color(0xFF111827),
            muted = Color(0xFF4B5563),
            focus = Color(0xFF1D4ED8),
            focusFill = Color(0xFFDBE6FB),
            onFocus = Color.White,
            recording = Color(0xFFC62828),
            amber = Color(0xFF9A4508),
            onAmber = Color.White,
            green = Color(0xFF2E7D32),
            gold = Color(0xFF8A6D00),
            light = true,
            wash = false,
        ),
    )

fun paletteFor(key: String?): Palette {
    // JDVR Estuary (removed 2026-12): its own Home broke the app's menu; the plain Estuary stays.
    val k = if (key == "jdvrestuary") "estuary" else key
    return Palettes.firstOrNull { it.key == k } ?: Palettes.first()
}

/** The theme as shown: Gemstone takes its focus colours from the chosen gem. */
fun paletteFor(
    key: String?,
    gem: String?,
): Palette {
    val p = paletteFor(key)
    if (p.style != UiStyle.Gem) return p
    val g = gemFor(gem)
    val c = g.color
    return p.copy(focus = c, focusFill = c.copy(alpha = 0.2f), frost = g.frost)
}

/** The app's colours, from the current theme (Settings › Appearance); screens follow a change at once. */
object Jc {
    var palette by mutableStateOf(Palettes.first())

    val Ink get() = palette.ink
    val Rail get() = palette.rail
    val Panel get() = palette.panel
    val Panel2 get() = palette.panel2
    val Line get() = palette.line
    val Text get() = palette.text
    val Muted get() = palette.muted
    val Focus get() = palette.focus
    val FocusFill get() = palette.focusFill
    val OnFocus get() = palette.onFocus
    val Recording get() = palette.recording
    val Amber get() = palette.amber
    val OnAmber get() = palette.onAmber
    val Green get() = palette.green
    val Gold get() = palette.gold
    val Button get() = palette.button ?: palette.panel2
    val Sheet get() = palette.sheet ?: palette.panel
    val OnButton get() = palette.onButton ?: palette.text
    val Light get() = palette.light
    val Style get() = palette.style
    val Title get() = palette.title ?: palette.text
    val Glass get() = palette.glass
    val Frost get() = palette.glass && palette.frost

    // The app's name in Home's header and the menu.
    val Brand get() = palette.title ?: palette.focus

    // The light themes' backdrop (Settings › Backdrop).
    var wash by mutableStateOf(Washes.first())
}

/**
 * A panel made see-through (over art, a picture or video): [alpha] of the panel's own opacity, so a
 * light theme's frosted panels get lighter still rather than turning solid white.
 */
fun Color.seeThrough(alpha: Float): Color = copy(alpha = this.alpha * alpha)

/**
 * A pop-up over a picture (Settings › Appearance › See-through pop-ups): drawn [today] as opaque as
 * it always was, unless the setting asks for lighter; never lighter than Strong, so text stays
 * readable however busy the picture.
 */
fun Color.overlay(today: Float = 1f): Color =
    copy(alpha = minOf(this.alpha * today, com.mackandall.jdvr.data.Jdvr.prefs.seeThroughAlpha))

/** A screen's background: the theme's ink, or for a light theme with a wash its soft wash. */
fun Modifier.screenBackground(): Modifier =
    drawBehind {
        if (Jc.Style == UiStyle.Sage) {
            // SageTV's backdrop: navy, lit from the top left, with its two faint swoosh lines low down.
            drawRect(Color(0xFF06122F))
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFF2A5BB0), Color(0xFF133779), Color(0xFF0A1D4A), Color(0xFF06122F)),
                    center = Offset(size.width * 0.18f, size.height * 0.1f),
                    radius = size.width * 0.75f,
                ),
            )
            val w = size.width
            val h = size.height
            fun swoosh(y0: Float, y1: Float, y2: Float, y3: Float, alpha: Float, width: Float) {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, h * y0)
                    cubicTo(w * 0.25f, h * y1, w * 0.55f, h * y2, w, h * y3)
                }
                drawPath(p, Color(0xFF3D74C9).copy(alpha = alpha), style = androidx.compose.ui.graphics.drawscope.Stroke(width))
            }
            swoosh(0.76f, 0.72f, 0.83f, 0.73f, 0.6f, 2f * density)
            swoosh(0.8f, 0.78f, 0.89f, 0.79f, 0.38f, 1.5f * density)
            return@drawBehind
        }
        if (Jc.Style == UiStyle.Gem) {
            // Gemstone: black with a soft grey sheen from the top left, for the glass to sit on.
            drawRect(Color(0xFF07080A))
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFF2B2F38), Color(0xFF14161B), Color(0xFF07080A)),
                    center = Offset(size.width * 0.3f, size.height * 0.05f),
                    radius = size.width * 0.8f,
                ),
            )
            return@drawBehind
        }
        if (Jc.Style == UiStyle.NextPvr) {
            drawRect(Color(0xFF020A1C))
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFF0D3A78), Color(0xFF061C45), Color(0xFF020A1C)),
                    center = Offset(size.width * 0.3f, size.height * 0.2f),
                    radius = size.width * 0.8f,
                ),
            )
            return@drawBehind
        }
        if (Jc.Style == UiStyle.Embuary) {
            // Navy glass over a soft, blurred-looking glow (Embuary's fanart behind its glass).
            drawRect(Color(0xFF0B1A33))
            drawRect(Brush.radialGradient(listOf(Color(0x73967AAA), Color(0x00967AAA)), center = Offset(size.width * 0.5f, size.height * 0.72f), radius = size.width * 0.38f))
            drawRect(Brush.radialGradient(listOf(Color(0x595A82AA), Color(0x005A82AA)), center = Offset(size.width * 0.77f, size.height * 0.42f), radius = size.width * 0.28f))
            drawRect(Brush.verticalGradient(listOf(Color(0xEB0A1E3E), Color(0xCC0E264A), Color(0x9E282850))))
            return@drawBehind
        }
        if (!Jc.Light || !Jc.palette.wash) {
            drawRect(Jc.Ink)
            return@drawBehind
        }
        val w = Jc.wash
        drawRect(w.base)
        w.spots.forEach { (c, r, color) ->
            val centre = Offset(c.x * size.width, c.y * size.height)
            drawRect(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = centre, radius = r * size.width))
        }
    }

@Composable
fun JdvrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme =
            if (Jc.Light) {
                lightColorScheme(primary = Jc.Focus, background = Jc.Ink, surface = Jc.Panel, onSurface = Jc.Text, onBackground = Jc.Text)
            } else {
                darkColorScheme(primary = Jc.Focus, background = Jc.Ink, surface = Jc.Panel, onSurface = Jc.Text, onBackground = Jc.Text)
            },
        content = content,
    )
}
