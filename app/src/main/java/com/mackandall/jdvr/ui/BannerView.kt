package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mackandall.jdvr.data.CommercialBadge
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.LibItem
import com.mackandall.jdvr.data.Prefs
import com.mackandall.jdvr.data.RecordingCard
import com.mackandall.jdvr.data.ShowArt
import com.mackandall.jdvr.data.Upcoming
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.plainId
import com.mackandall.jdvr.data.toUuid
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

// Recorded Shows' Banner view: every show a banner (its backdrop with its logo on top, or its own
// banner picture), the focused one taller, the focused show's facts beside the list. A show opens
// on its seasons as banners too, then a season's recordings as a list with the focused one's
// picture and description.

private val SLIM = 48.dp
private val TALL = 112.dp
private val GAP = 8.dp

/** The item a card's pictures and facts come from: a show's own item, else the recording's. */
internal fun RecordingCard.artId(): UUID? = (if (type == "Series") id.toUuid() else null) ?: (imageId ?: id).toUuid()

/** The Banner view's artwork and facts for these cards, in one request. */
internal fun showArtAsk(ids: List<UUID>) = Ask("showArt:${ids.sorted().hashCode()}") { Jdvr.backend.showArt(ids) }

/** What will record (the next recording of each show), for the Banner view's panels. */
internal val bannerScheduleAsk = Ask("bannerSchedule") { Jdvr.backend.schedule() }

private fun localTime(iso: String?): LocalDateTime? = iso?.let { runCatching { LocalDateTime.ofInstant(Instant.parse(it), ZoneId.systemDefault()) }.getOrNull() }

private val NextFormat = DateTimeFormatter.ofPattern("EEE h:mm a", Locale.getDefault())

/** The show's next recording, as a line: "● Recording now", or "● Records Fri 9:00 PM"; null when nothing is scheduled. */
private fun nextRecording(
    name: String,
    schedule: List<Upcoming>?,
): String? {
    val mine = schedule.orEmpty().filter { it.name.equals(name, ignoreCase = true) }
    if (mine.any { it.recordingNow }) return "● Recording now"
    val now = LocalDateTime.now()
    val next = mine.mapNotNull { localTime(it.start) }.filter { it.isAfter(now) }.minOrNull() ?: return null
    return "● Records " + next.format(NextFormat)
}

private val TextShadow = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 8f))

/** A wash for a banner with no picture: its own colour, from its name. */
private fun washOf(name: String): Brush {
    val hue = ((name.hashCode() % 360) + 360) % 360
    val dark = Color.hsv(hue.toFloat(), 0.7f, 0.22f)
    val light = Color.hsv(hue.toFloat(), 0.65f, 0.55f)
    return Brush.horizontalGradient(listOf(dark, light))
}

/**
 * A banner's picture: the show's backdrop (a season takes its own one where there are several)
 * with its logo, or its name where it has no logo; or, set so, its own banner picture. [label]
 * goes over it ("SEASON 2").
 */
@Composable
internal fun BannerArt(
    itemId: UUID?,
    art: ShowArt?,
    name: String,
    tall: Boolean,
    label: String? = null,
    backdrop: Int = 0,
) {
    // Each layer here is painted over the whole banner on every frame: a slow TV is held back by how
    // much it paints, so the colour wash goes only where there's no picture, the shade only where
    // the logo is.
    // A picture the server lists but can't send (a moved or missing file): the poster instead, and
    // the name in place of a logo that doesn't come.
    var pictureBroken by remember(itemId, art) { mutableStateOf(false) }
    var logoBroken by remember(itemId, art) { mutableStateOf(false) }
    val own = Jdvr.prefs.bannerOwnArt && art?.bannerTag != null && !pictureBroken
    val pictured = itemId != null && (own || art == null || art.backdropTags.isNotEmpty() || art.thumbTag != null)
    Box(Modifier.fillMaxSize().then(if (pictured) Modifier else Modifier.background(washOf(name)))) {
        if (itemId != null && own) {
            AsyncImage(
                model = Jdvr.backend.artUrl(itemId, "Banner", art!!.bannerTag, 1280),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                onError = { pictureBroken = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (itemId != null) {
            val tags = art?.backdropTags.orEmpty()
            val picture =
                when {
                    pictureBroken -> Jdvr.backend.imageUrl(itemId, 400)
                    tags.isNotEmpty() -> (backdrop % tags.size).let { i -> Jdvr.backend.artUrl(itemId, "Backdrop", tags[i], 1280, index = i) }
                    art?.thumbTag != null -> Jdvr.backend.artUrl(itemId, "Thumb", art.thumbTag, 1280)
                    // No facts from the server (NextPVR): its wide picture.
                    art == null -> Jdvr.backend.wideImageUrl(itemId.toString(), 360)
                    else -> null
                }
            picture?.let {
                // Faces sit in the upper part of a backdrop: a strip from there.
                AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.35f), onError = { pictureBroken = true }, modifier = Modifier.fillMaxSize())
            }
        }
        // Dark on the left, where the logo and name are; the count on the right has its own shadow.
        Box(Modifier.fillMaxHeight().fillMaxWidth(0.55f).background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.72f), 1f to Color.Transparent)))
        if (!own) {
            val logo = art?.logoTag?.takeIf { !logoBroken }?.let { t -> itemId?.let { Jdvr.backend.artUrl(it, "Logo", t, 600) } }
            if (label != null) {
                // A season: the show small at the top, the season large.
                Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (tall) {
                        if (logo != null) {
                            AsyncImage(model = logo, contentDescription = name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, onError = { logoBroken = true }, modifier = Modifier.height(30.dp).widthIn(max = 200.dp))
                        } else {
                            Text(name.uppercase(), color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, style = TextShadow, maxLines = 1)
                        }
                    }
                    Text(label, color = Color.White, fontSize = if (tall) 38.sp else 20.sp, fontWeight = FontWeight.Black, style = TextShadow, maxLines = 1)
                }
            } else if (logo != null) {
                AsyncImage(
                    model = logo,
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoBroken = true },
                    modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp, vertical = if (tall) 14.dp else 7.dp).fillMaxHeight().widthIn(max = if (tall) 320.dp else 190.dp),
                )
            } else {
                Text(
                    name.uppercase(),
                    color = Color.White,
                    fontSize = if (tall) 34.sp else 20.sp,
                    fontWeight = FontWeight.Black,
                    style = TextShadow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp).fillMaxWidth(0.62f),
                )
            }
        } else if (label != null) {
            Text(label, color = Color.White, fontSize = if (tall) 30.sp else 18.sp, fontWeight = FontWeight.Black, style = TextShadow, modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp))
        }
    }
}

/**
 * Scrolling for a banner list. Moving: a row's room kept above and below the focused banner.
 * Middle: the list scrolls itself (to the focused banner, held mid-screen by the list's padding).
 */
@OptIn(ExperimentalFoundationApi::class)
private class BannerScroll(
    private val middle: Boolean,
    private val tall: Float,
    private val margin: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (middle) return 0f
        // The banner's size once grown, whatever it is as focus arrives.
        val h = maxOf(size, tall)
        return when {
            offset < margin -> offset - margin
            offset + h > containerSize - margin -> offset + h - (containerSize - margin)
            else -> 0f
        }
    }
}

/** A list of banners, scrolled as the Banner view's focus setting says. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BannerList(
    state: LazyListState,
    focusedIndex: Int,
    modifier: Modifier,
    content: LazyListScope.() -> Unit,
) {
    val middle = Jdvr.prefs.bannerFocus == Prefs.MIDDLE
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val spec = remember(middle, density) { with(density) { BannerScroll(middle, TALL.toPx(), (SLIM + GAP).toPx()) } }
        val edge = if (middle) ((maxHeight - TALL) / 2).coerceAtLeast(8.dp) else 8.dp
        if (middle) {
            LaunchedEffect(focusedIndex) {
                if (focusedIndex < 0) return@LaunchedEffect
                // Smooth: glides; otherwise straight there (no frames to draw on the way).
                runCatching { if (Jdvr.prefs.bannerMotion == Prefs.SMOOTH) state.animateScrollToItem(focusedIndex) else state.scrollToItem(focusedIndex) }
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
            LazyColumn(
                state = state,
                verticalArrangement = Arrangement.spacedBy(GAP),
                // Sides: room for the focused banner's growth.
                contentPadding = PaddingValues(top = edge, bottom = edge.coerceAtLeast(30.dp), start = 6.dp, end = 6.dp),
                content = content,
            )
        }
    }
}

/** How faded a banner is: the further from the focused one, the more. */
private fun fadeFor(
    index: Int,
    focused: Int,
): Float = if (focused < 0) 1f else (1f - 0.13f * kotlin.math.abs(index - focused)).coerceAtLeast(0.38f)

/** One banner of the list: taller and outlined when focused. */
@Composable
private fun BannerRow(
    focused: Boolean,
    fade: Float,
    modifier: Modifier,
    onFocus: () -> Unit,
    onHold: (() -> Unit)?,
    onClick: () -> Unit,
    content: @Composable (Boolean) -> Unit,
) {
    val h = grow(focused, TALL, SLIM)
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier =
            modifier
                .fillMaxWidth()
                .height(h)
                // Measured on an onn stick: a see-through row costs less than a dark coat over it.
                .alpha(if (focused) 1f else fade)
                .onFocusChangedCompat { if (it) onFocus() }
                .then(onHold?.let { Modifier.onMenuKey(it) } ?: Modifier),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel2, focusedContainerColor = Jc.Panel2),
        border = bannerBorder(),
        scale = ClickableSurfaceDefaults.scale(focusedScale = if (Jdvr.prefs.bannerMotion == Prefs.SMOOTH) 1.02f else 1f),
    ) {
        content(focused)
    }
}

/**
 * Which item a panel shows: the focused one once focus rests (a moment, except with smooth
 * motion), so passing over banners doesn't load each one's pictures and facts.
 */
@Composable
private fun settled(index: Int): Int {
    var shown by remember { mutableStateOf(index) }
    LaunchedEffect(index) {
        if (Jdvr.prefs.bannerMotion != Prefs.SMOOTH && shown >= 0) kotlinx.coroutines.delay(140)
        shown = index
    }
    return shown
}

/**
 * A row's height as focus comes and goes, by the motion setting: none (straight there: the list
 * lays out once, not every frame of a grow), quick (90 ms) or smooth (180 ms).
 */
@Composable
private fun grow(
    focused: Boolean,
    tall: Dp,
    slim: Dp,
): Dp {
    val target = if (focused) tall else slim
    return when (Jdvr.prefs.bannerMotion) {
        Prefs.NONE_MOTION -> target
        Prefs.SMOOTH -> animateDpAsState(target, tween(180), label = "grow").value
        else -> animateDpAsState(target, tween(90), label = "grow").value
    }
}

/** The focused banner's outline, by the outline setting (none: no line at all). */
@Composable
private fun bannerBorder() =
    Jdvr.prefs.bannerOutline.let { w ->
        if (w <= 0) {
            ClickableSurfaceDefaults.border(focusedBorder = Border.None)
        } else {
            ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(w.dp, Jc.Focus)))
        }
    }

/** What a show sorts and jumps by: its name without a leading "The ". */
internal fun bannerSortKey(name: String): String = name.trim().removePrefix("The ").removePrefix("the ").lowercase()

/** A show's letter for the jumps: A–Z, or # for anything else. */
private fun letterOf(name: String): Char = bannerSortKey(name).firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'

/** A thin line along a banner's bottom: how much of it is watched. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.WatchedLine(fraction: Float) {
    if (fraction <= 0f) return
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = 0.45f)))
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction.coerceIn(0f, 1f)).height(3.dp).background(Color.White.copy(alpha = 0.9f)))
}

@Composable
private fun Pill(
    text: String,
    color: Color,
    dark: Boolean = false,
) {
    Text(
        text,
        color = badgeText(color, dark),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.background(color.copy(alpha = 0.92f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

private fun plural(
    n: Int,
    one: String,
) = "$n $one" + if (n == 1) "" else "s"

/** A show card's count line: "3 recordings · 1 new"; a single episode's "S6:E3 · new" (its title would cover the logo). */
private fun countLine(c: RecordingCard): String {
    val new = if (c.count == 1) "new" else "${c.unplayedCount} new"
    if (c.count == 1 && c.type != "Series") {
        val first = c.subtitle?.substringBefore(" - ")?.takeIf { it.length <= 12 } ?: localTime(c.recordedUtc)?.day() ?: "1 recording"
        return first + if (c.unplayedCount > 0) " · $new" else ""
    }
    return plural(c.count, "recording") + if (c.unplayedCount > 0) " · $new" else ""
}

/**
 * The shows as banners, with the focused show's facts beside them. [back] marks the banner a page
 * was opened from (Back lands on it); [entry] the first.
 */
@Composable
internal fun BannerShows(
    cards: List<RecordingCard>,
    badges: Map<String, CommercialBadge>,
    art: Map<UUID, ShowArt>,
    state: LazyListState,
    entry: FocusRequester,
    back: FocusRequester,
    returnTo: String?,
    onFocused: (RecordingCard) -> Unit,
    onOpen: (RecordingCard) -> Unit,
    onHold: ((RecordingCard) -> Unit)?,
) {
    var focusedId by remember { mutableStateOf(returnTo ?: cards.firstOrNull()?.id) }
    val focusedIndex = cards.indexOfFirst { it.id == focusedId }
    var schedule by remember { mutableStateOf(Answers.peek(bannerScheduleAsk)) }
    LaunchedEffect(Unit) { schedule = Answers.get(bannerScheduleAsk) ?: schedule }
    // By name: a letter strip on the left, and jumps letter to letter (fast-forward and rewind,
    // channel or page up and down).
    val byName = Jdvr.prefs.bannerOrder == Prefs.AZ
    val firstOf = remember(cards, byName) { if (!byName) emptyMap() else cards.withIndex().groupBy({ letterOf(it.value.name) }, { it.index }).mapValues { it.value.first() } }
    val letters = firstOf.keys.toList()
    val bannerAt = remember(letters) { letters.associateWith { FocusRequester() } }
    val letterAt = remember(letters) { letters.associateWith { FocusRequester() } }
    val scope = rememberCoroutineScope()

    fun jumpTo(letter: Char) {
        val index = firstOf[letter] ?: return
        scope.launch {
            runCatching { state.scrollToItem((index - 1).coerceAtLeast(0)) }
            bannerAt[letter]?.focusSoon(withinMs = 1000)
        }
    }
    val keys =
        Modifier.onPreviewKeyEvent { k ->
            if (!byName || k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val here = cards.getOrNull(focusedIndex)?.let { letterOf(it.name) } ?: return@onPreviewKeyEvent false
            val i = letters.indexOf(here)
            val to =
                when (k.key) {
                    Key.MediaFastForward, Key.MediaNext, Key.ChannelDown, Key.PageDown -> letters.getOrNull(i + 1)
                    Key.MediaRewind, Key.MediaPrevious, Key.ChannelUp, Key.PageUp -> letters.getOrNull(i - 1)
                    else -> return@onPreviewKeyEvent false
                }
            to?.let { jumpTo(it) }
            true
        }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = maxWidth * 0.37f
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (byName && letters.size > 1) {
                LetterStrip(letters, cards.getOrNull(focusedIndex)?.let { letterOf(it.name) }, letterAt, bannerAt) { l ->
                    // Resting on a letter shows its shows; OK or ► goes to its first.
                    firstOf[l]?.let { index -> scope.launch { runCatching { state.scrollToItem((index - 1).coerceAtLeast(0)) } } }
                }
            }
            BannerList(state, focusedIndex, Modifier.weight(1f).fillMaxHeight().then(keys)) {
                itemsIndexed(cards, key = { _, c -> c.id }) { i, c ->
                    var m: Modifier = Modifier
                    if (i == 0) m = m.focusRequester(entry)
                    if (c.id == returnTo) m = m.focusRequester(back)
                    if (byName) {
                        val l = letterOf(c.name)
                        if (firstOf[l] == i) bannerAt[l]?.let { m = m.focusRequester(it) }
                        // ◄ goes to this show's letter in the strip.
                        letterAt[l]?.let { req -> m = m.focusProperties { left = req } }
                    }
                    val isFocused = c.id == focusedId
                    BannerRow(
                        focused = isFocused,
                        fade = fadeFor(i, focusedIndex),
                        modifier = m,
                        onFocus = {
                            focusedId = c.id
                            onFocused(c)
                        },
                        onHold = onHold?.let { h -> { h(c) } },
                        onClick = { onOpen(c) },
                    ) { tall ->
                        Box(Modifier.fillMaxSize()) {
                            val id = c.artId()
                            BannerArt(id, id?.let { art[it] }, c.name, tall)
                            if (c.count > 0) WatchedLine((c.count - c.unplayedCount).toFloat() / c.count)
                            movingFor(c.id)?.let { MovingOverlay(it) } ?: cuttingFor(c.id)?.let { CuttingOverlay(it) }
                            if (tall) {
                                Row(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (c.recordingCount > 0) Pill("● Recording", Jc.Recording)
                                    badges[c.id.plainId()]?.let { b -> CommercialPill(b.label, b.state, b.failed == true) }
                                    CaptionPill(c.id, large = true)
                                    if (c.partialCount > 0) Pill(if (c.count == 1) "Partial" else "${c.partialCount} partial", Jc.Amber, dark = true)
                                }
                            }
                            Text(
                                countLine(c),
                                color = Color.White,
                                fontSize = if (tall) 15.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextShadow,
                                maxLines = 1,
                                modifier = Modifier.align(if (tall) Alignment.BottomEnd else Alignment.CenterEnd).padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
            val c = cards.getOrNull(settled(focusedIndex))
            if (c != null) ShowPanel(c, c.artId()?.let { art[it] }, nextRecording(c.name, schedule), Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp))
        }
    }
}

/** The letters the shows start with, down the left: resting on one shows its shows, OK or ► goes to the first. */
@Composable
private fun LetterStrip(
    letters: List<Char>,
    current: Char?,
    letterAt: Map<Char, FocusRequester>,
    bannerAt: Map<Char, FocusRequester>,
    onRest: (Char) -> Unit,
) {
    LazyColumn(
        Modifier.width(40.dp).fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(letters.size) { i ->
            val l = letters[i]
            Surface(
                onClick = { bannerAt[l]?.requestFocus() },
                modifier =
                    Modifier
                        .size(width = 36.dp, height = 28.dp)
                        .focusRequester(letterAt.getValue(l))
                        .focusProperties { bannerAt[l]?.let { right = it } }
                        .onFocusChangedCompat { if (it) onRest(l) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
                colors =
                    ClickableSurfaceDefaults.colors(
                        containerColor = if (l == current) Jc.Panel2 else Color.Transparent,
                        focusedContainerColor = Jc.FocusFill,
                        contentColor = if (l == current) Jc.Text else Jc.Muted,
                        focusedContentColor = Jc.Text,
                    ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(l.toString(), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

private fun years(a: ShowArt): String? {
    val from = a.year ?: return null
    return when {
        a.status == "Continuing" -> "Aired since $from"
        a.endYear != null && a.endYear != from -> "Aired $from–${a.endYear}"
        else -> "Aired $from"
    }
}

private fun studioLine(a: ShowArt): String? = listOfNotNull(a.studio, a.rating?.let { "★ %.1f".format(it) }).joinToString(" · ").ifEmpty { null }

/** The focused show's facts: its wide picture and a grid of facts, or its poster with the facts beside it. */
@Composable
private fun ShowPanel(
    c: RecordingCard,
    art: ShowArt?,
    next: String?,
    modifier: Modifier,
    // A library item (Libraries in the Banner view): its own watched facts instead of recordings.
    library: LibItem? = null,
) {
    val id = c.artId()
    val watched = c.count - c.unplayedCount
    val libFacts = library?.let { libraryFacts(it) }
    Column(modifier.background(Jc.Panel.seeThrough(0.9f), RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (Jdvr.prefs.bannerPanel == Prefs.POSTER) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                AsyncImage(
                    model = id?.let { i -> art?.posterTag?.let { Jdvr.backend.artUrl(i, "Primary", it, 300) } ?: Jdvr.backend.imageUrl(i, 300) },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 100.dp, height = 150.dp).clip(RoundedCornerShape(8.dp)).background(Jc.Panel2),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    art?.let { studioLine(it) }?.let { Pill(it, Jc.Text, dark = true) }
                    art?.seasons?.let { Text(plural(it, "season") + " on the server", color = Jc.Muted, fontSize = 13.sp) }
                    art?.let { a -> listOfNotNull(a.year?.toString(), a.officialRating).joinToString(" · ").ifEmpty { null } }?.let { Text(it, color = Jc.Muted, fontSize = 13.sp) }
                    art?.status?.let { Text("Series " + it.lowercase(), color = Jc.Muted, fontSize = 13.sp) }
                }
            }
            Text(c.name, color = Jc.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(art?.genres?.take(2)?.joinToString(" · ")?.ifEmpty { null }, libFacts?.joinToString(", ") ?: (plural(c.count, "recording") + ", $watched watched")).joinToString(" · "),
                color = Jc.Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(c.name, color = Jc.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            art?.genres?.take(3)?.joinToString(" · ")?.ifEmpty { null }?.let { Text(it, color = Jc.Muted, fontSize = 13.sp, maxLines = 1) }
            val facts =
                listOfNotNull(
                    art?.seasons?.let { plural(it, "season") + " on server" },
                    art?.let { a -> if (library != null && library.type != "Series") a.year?.let { "Released $it" } else years(a) },
                    *(libFacts ?: listOf(plural(c.count, "recording"), "$watched watched")).toTypedArray(),
                    art?.status?.let { "Series " + it.lowercase() },
                    art?.let { studioLine(it) },
                )
            facts.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { Text(it, color = Jc.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)) }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
            if (id != null) {
                var wideBroken by remember(id, art) { mutableStateOf(false) }
                AsyncImage(
                    model = if (wideBroken) Jdvr.backend.imageUrl(id, 400) else art?.thumbTag?.let { Jdvr.backend.artUrl(id, "Thumb", it, 720) } ?: art?.backdropTags?.firstOrNull()?.let { Jdvr.backend.artUrl(id, "Backdrop", it, 720) } ?: Jdvr.backend.wideImageUrl(id.toString(), 300),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = { wideBroken = true },
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Jc.Panel2),
                )
            }
        }
        FactLines(
            listOfNotNull(
                // A single recording's card names its episode; a show's says how many (already above).
                c.subtitle?.takeIf { c.count == 1 }?.let { "Episode" to it },
                localTime(c.recordedUtc)?.let { "Recorded" to "${it.day()} ${it.time()}" },
            ),
            next,
        )
        (art?.overview)?.let { Text(it, color = Jc.Text, fontSize = 13.sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
    }
}

/** A library item's watched facts for the panel: a show's unwatched episodes, a movie's length and state. */
private fun libraryFacts(it: LibItem): List<String> =
    if (it.type == "Series") {
        listOfNotNull(it.childCount?.let { n -> plural(n, "season") }, (it.unplayed ?: 0).let { u -> if (u > 0) "$u unwatched" else "All watched" })
    } else {
        listOfNotNull(it.runtimeMin?.let { m -> "$m min" }, if (it.played) "Watched" else "Not watched")
    }

/** A library item's line on its banner. */
private fun libraryCountLine(it: LibItem): String =
    if (it.type == "Series") {
        listOfNotNull(it.childCount?.let { n -> plural(n, "season") }, it.unplayed?.takeIf { u -> u > 0 }?.let { u -> "$u unwatched" }).joinToString(" · ")
    } else {
        listOfNotNull(it.year?.toString(), if (it.played) "watched" else null).joinToString(" · ")
    }

/**
 * A library (Libraries in the Banner view): every movie and show as a banner, the focused one's
 * facts beside the list, as Recorded Shows. [items] arrive a page at a time ([needMore], [ensure]
 * to load through an index); pictures are asked for only around the focus. A–Z ([letters]: each
 * item's letter, from the server) gets the letter strip and the letter jumps.
 */
@Composable
internal fun LibraryBanners(
    items: List<LibItem>,
    letters: List<String>,
    entry: FocusRequester,
    restore: UUID?,
    restoreIndex: Int,
    needMore: () -> Unit,
    ensure: suspend (Int) -> Unit,
    onHold: ((LibItem, Int) -> Unit)?,
    onOpen: (LibItem, Int) -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (restoreIndex - 1).coerceAtLeast(0))
    var focusedIndex by remember { mutableStateOf(restoreIndex.coerceAtLeast(0)) }
    val scope = rememberCoroutineScope()
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (restore == null) entry.focusSoon(withinMs = 2000) else back.focusSoon(withinMs = 2000) }

    // Pictures and facts for the banners near the focus, a few dozen at a time.
    val art = remember { mutableStateMapOf<UUID, ShowArt>() }
    val asked = remember { mutableSetOf<UUID>() }
    LaunchedEffect(focusedIndex / 8, items.size) {
        val near = items.subList((focusedIndex - 8).coerceIn(0, items.size), (focusedIndex + 16).coerceIn(0, items.size)).map { it.id }.filter { it !in asked }
        if (near.isEmpty()) return@LaunchedEffect
        asked += near
        attempt { Jdvr.backend.showArt(near) }?.let { art.putAll(it) }
    }

    val letterOf: (Int) -> Char = { i -> letters.getOrNull(i)?.firstOrNull()?.uppercaseChar() ?: items.getOrNull(i)?.name?.let { n -> letterOf(n) } ?: '#' }
    val byName = letters.isNotEmpty()
    val firstOf = remember(letters) { buildMap { letters.forEachIndexed { i, l -> l.firstOrNull()?.uppercaseChar()?.let { c -> putIfAbsent(c, i) } } } }
    val stripLetters = firstOf.keys.toList()
    val bannerAt = remember(stripLetters) { stripLetters.associateWith { FocusRequester() } }
    val letterAt = remember(stripLetters) { stripLetters.associateWith { FocusRequester() } }

    fun jumpTo(
        l: Char,
        focus: Boolean,
    ) {
        val index = firstOf[l] ?: return
        scope.launch {
            ensure(index + 20)
            runCatching { state.scrollToItem((index - 1).coerceAtLeast(0)) }
            if (focus) bannerAt[l]?.focusSoon(withinMs = 1500)
        }
    }
    val keys =
        Modifier.onPreviewKeyEvent { k ->
            if (!byName || k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val i = stripLetters.indexOf(letterOf(focusedIndex))
            val to =
                when (k.key) {
                    Key.MediaFastForward, Key.MediaNext, Key.ChannelDown, Key.PageDown -> stripLetters.getOrNull(i + 1)
                    Key.MediaRewind, Key.MediaPrevious, Key.ChannelUp, Key.PageUp -> stripLetters.getOrNull(i - 1)
                    else -> return@onPreviewKeyEvent false
                }
            to?.let { jumpTo(it, focus = true) }
            true
        }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = maxWidth * 0.37f
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (byName && stripLetters.size > 1) {
                LetterStrip(stripLetters, letterOf(focusedIndex), letterAt, bannerAt) { l -> jumpTo(l, focus = false) }
            }
            BannerList(state, focusedIndex, Modifier.weight(1f).fillMaxHeight().then(keys)) {
                itemsIndexed(items, key = { _, it -> it.id }) { i, item ->
                    if (i >= items.size - 14) LaunchedEffect(items.size) { needMore() }
                    var m: Modifier = Modifier
                    if (i == 0) m = m.focusRequester(entry)
                    if (item.id == restore) m = m.focusRequester(back)
                    if (byName) {
                        val l = letterOf(i)
                        if (firstOf[l] == i) bannerAt[l]?.let { m = m.focusRequester(it) }
                        letterAt[l]?.let { req -> m = m.focusProperties { left = req } }
                    }
                    BannerRow(
                        focused = i == focusedIndex,
                        fade = fadeFor(i, focusedIndex),
                        modifier = m,
                        onFocus = { focusedIndex = i },
                        onHold = onHold?.let { h -> { h(item, i) } },
                        onClick = { onOpen(item, i) },
                    ) { tall ->
                        Box(Modifier.fillMaxSize()) {
                            BannerArt(item.id, art[item.id], item.name, tall)
                            if (item.type != "Series" && item.played) WatchedLine(1f)
                            Text(
                                libraryCountLine(item),
                                color = Color.White,
                                fontSize = if (tall) 15.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = TextShadow,
                                maxLines = 1,
                                modifier = Modifier.align(if (tall) Alignment.BottomEnd else Alignment.CenterEnd).padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
            items.getOrNull(settled(focusedIndex))?.let { item ->
                val card = remember(item.id) { RecordingCard(type = item.type, id = item.id.toString(), name = item.name) }
                ShowPanel(card, art[item.id], null, Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp), library = item)
            }
        }
    }
}

/** Label-and-value lines ("Latest", "Recorded"), then the next recording in red. */
@Composable
private fun FactLines(
    lines: List<Pair<String, String>>,
    next: String?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        lines.forEach { (k, v) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(k, color = Jc.Muted, fontSize = 13.sp, modifier = Modifier.width(66.dp))
                Text(v, color = Jc.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        next?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Next", color = Jc.Muted, fontSize = 13.sp, modifier = Modifier.width(66.dp))
                Text(it, color = Jc.Recording, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

// ---- A show: its seasons, then a season's recordings ----------------------------------------------

/** A season on a show's banner page: its recordings, and the server's own season where there is one. */
private class SeasonBlock(
    val number: Int?,
    val recordings: List<EpisodeEntry>,
    val server: LibItem?,
    // The season's episodes from the library, listed in place of recordings (a season not recorded).
    val fromLibrary: Boolean = false,
) {
    val key: String get() = number?.toString() ?: "other"
    val title: String
        get() =
            when (number) {
                null -> "Other recordings"
                0 -> "Specials"
                else -> "Season $number"
            }
}

/**
 * A recorded show in the Banner view: its seasons as banners with the focused season's poster
 * beside them; OK opens a season's recordings. A show with one season opens straight on it. A
 * season only on the server (More seasons on the server) opens in the library.
 */
@Composable
internal fun BannerShow(
    show: RecordingCard,
    art: ShowArt?,
    entry: FocusRequester,
    filter: String,
    refresh: Int,
    onPlay: (UUID) -> Unit,
    onPlayItem: (com.mackandall.jdvr.PlayRecording) -> Unit,
) {
    val ask = showEpisodesAsk(show.id, filter)
    var episodes by remember { mutableStateOf(Answers.peek(ask)) }
    var reload by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(show.id, refresh, reload) {
        Answers.peek(ask)?.let { episodes = it }
        episodes = Answers.get(ask) ?: episodes ?: emptyList()
    }
    val seriesUuid = show.id.toUuid()
    val seasonsAsk = showSeasonsAsk(show.id)
    var seasons by remember { mutableStateOf(if (Jdvr.prefs.moreSeasons) Answers.peek(seasonsAsk) else null) }
    // Whether the server's seasons are in (or not wanted): until then a show whose recordings are
    // all one season can't tell whether it gets season banners or that season's episodes, and
    // showing the episodes first flashes them before the banners. A slow server doesn't hold the
    // page past 2.5 s.
    var seasonsIn by remember { mutableStateOf(!Jdvr.prefs.moreSeasons || seriesUuid == null || Answers.known(seasonsAsk)) }
    LaunchedEffect(show.id, refresh, reload) {
        if (Jdvr.prefs.moreSeasons && seriesUuid != null) {
            val asked = Answers.start(seasonsAsk, fresh = Answers.known(seasonsAsk))
            // In time: the answer (a list in a list, as "none beyond the recordings" is null).
            val inTime = kotlinx.coroutines.withTimeoutOrNull(2500) { listOf(asked.await()) }
            seasonsIn = true
            seasons = (if (inTime != null) inTime[0] else asked.await()) ?: seasons
        }
    }
    var schedule by remember { mutableStateOf(Answers.peek(bannerScheduleAsk)) }
    LaunchedEffect(Unit) { schedule = Answers.get(bannerScheduleAsk) ?: schedule }

    var opened by remember { mutableStateOf<String?>(null) }
    var lastSeason by remember { mutableStateOf<String?>(null) }
    var lastEpisode by remember { mutableStateOf<UUID?>(null) }
    var info by remember { mutableStateOf<UUID?>(null) }
    var quick by remember { mutableStateOf<EpisodeEntry?>(null) }
    var library by remember { mutableStateOf<Pair<LibItem, Int?>?>(null) }
    // An unrecorded season opened: its library episodes, on the same page as a season's recordings.
    var libSeason by remember { mutableStateOf<SeasonBlock?>(null) }
    var seasonMenu by remember { mutableStateOf(false) }

    library?.let { (lib, n) ->
        BackHandler {
            library = null
            reload++
        }
        ShowPage(lib, refresh, onPlayItem, startSeason = n)
        return
    }
    info?.let { id ->
        BackHandler {
            info = null
            reload++
        }
        DetailsPage(id, refresh, onPlay = onPlayItem, actions = { det, say ->
            RecordingActions(det.item.id, say, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location) {
                info = null
                reload++
            }
        })
        return
    }

    val list = episodes
    if (list == null || (!seasonsIn && list.map { it.season }.distinct().size <= 1)) {
        Column(Modifier.padding(start = 28.dp, top = 24.dp)) {
            Text(show.name, color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(12)
            Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
        }
        return
    }
    val recorded = list.groupBy { it.season }
    val serverByNumber = seasons.orEmpty().filter { it.season != null }.associateBy { it.season }
    val blocks =
        (
            recorded.map { (n, eps) -> SeasonBlock(n, eps, serverByNumber[n]) } +
                serverByNumber.values.filter { it.season !in recorded.keys && (it.childCount ?: 0) > 0 }.map { SeasonBlock(it.season, emptyList(), it) }
        ).sortedWith(compareBy({ it.number == null }, { it.number ?: 0 }))

    val single = blocks.size == 1 && blocks[0].recordings.isNotEmpty()
    val open = if (single) blocks[0] else libSeason?.takeIf { it.key == opened } ?: blocks.firstOrNull { it.key == opened && it.recordings.isNotEmpty() }
    if (open != null && seasonMenu) {
        SeasonActions(
            show = show.name,
            season = open.title.replaceFirstChar { it.uppercase() },
            episodes = open.recordings,
            recordings = !open.fromLibrary,
            onPlay = { onPlay(it.id) },
            onChanged = { reload++ },
            onDismiss = { seasonMenu = false },
        )
    }
    if (open != null) {
        if (!single) BackHandler { opened = null }
        SeasonRecordings(
            show = show,
            block = open,
            entry = entry,
            remembered = lastEpisode,
            refresh = refresh,
            onFocused = { lastEpisode = it.id },
            onPlay = { onPlay(it.id) },
            onInfo = { info = it.id },
            onHold = if (!holdEnabled) null else { e -> holdOk(menu = { quick = e }, details = { info = e.id }) },
            onSeasonActions = if (!holdEnabled) null else ({ seasonMenu = true }),
            onToggleWatched = { e ->
                scope.launch {
                    attempt { Jdvr.backend.setPlayed(e.id, !e.played) } ?: return@launch
                    if (open.fromLibrary) {
                        libSeason = SeasonBlock(open.number, open.recordings.map { if (it.id == e.id) it.copy(played = !e.played) else it }, open.server, fromLibrary = true)
                    } else {
                        reload++
                    }
                }
            },
        )
    } else if (blocks.isEmpty()) {
        Column(Modifier.padding(start = 28.dp, top = 24.dp)) {
            Text(show.name, color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(12)
            Text("No recordings of this show here.", color = Jc.Muted, fontSize = 16.sp)
        }
    } else {
        SeasonBanners(
            show = show,
            art = art,
            blocks = blocks,
            next = nextRecording(show.name, schedule),
            entry = entry,
            remembered = lastSeason,
            onPlay = { onPlay(it.id) },
            onMoved = { reload++ },
            seriesId = seriesUuid,
            onOpen = { b ->
                lastSeason = b.key
                if (b.recordings.isNotEmpty()) {
                    lastEpisode = null
                    opened = b.key
                } else if (seriesUuid != null) {
                    scope.launch {
                        val eps =
                            b.server?.let { season ->
                                attempt { Jdvr.backend.episodes(seriesUuid, season.id) }
                                    ?.map { EpisodeEntry(it.id, it.name, it.season ?: b.number, it.episode, it.played, it.resumeMs, it.runtimeMin, it.overview) }
                                    ?.let { withCommercialBadges(it) }
                            }
                        if (!eps.isNullOrEmpty()) {
                            libSeason = SeasonBlock(b.number, eps, b.server, fromLibrary = true)
                            lastEpisode = null
                            opened = b.key
                            return@launch
                        }
                        // No episode list: the library's own page for the show.
                        val lib = attempt { Jdvr.backend.libItem(seriesUuid) } ?: return@launch
                        forgetSeasonListReturn(seriesUuid)
                        library = lib to b.number
                    }
                }
            },
        )
    }
    quick?.let { q ->
        QuickActions(
            itemId = q.id,
            onPlay = { fromStart -> if (fromStart) onPlayItem(com.mackandall.jdvr.PlayRecording(q.id, startMs = 0L)) else onPlay(q.id) },
            onDetails = { info = q.id },
            onChanged = { reload++ },
            onDismiss = {
                quick = null
                reload++
            },
            extra = { det, say, done -> RecordingActions(det.item.id, say, tools = false, commercialsButton = true, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location, onDeleted = done) },
        )
    }
}

/**
 * A library show in the Banner view (from Libraries, Search, a person's page…): the same pages as a
 * recorded show, every season as a banner with its episodes from the library.
 */
@Composable
internal fun LibraryBannerShow(
    show: LibItem,
    refresh: Int,
    onPlay: (com.mackandall.jdvr.PlayRecording) -> Unit,
    startSeason: Int? = null,
) {
    val card = remember(show.id) { RecordingCard(type = "Series", id = show.id.toString(), name = show.name) }
    val artAsk = remember(show.id) { showArtAsk(listOf(show.id)) }
    var art by remember { mutableStateOf(Answers.peek(artAsk)?.get(show.id)) }
    LaunchedEffect(show.id) { art = Answers.get(artAsk)?.get(show.id) ?: art }
    var reload by remember { mutableStateOf(0) }
    var blocks by remember { mutableStateOf<List<SeasonBlock>?>(null) }
    LaunchedEffect(show.id, refresh, reload) {
        val seasons = attempt { Jdvr.backend.seasons(show.id) }.orEmpty()
        val eps =
            attempt { Jdvr.backend.episodes(show.id, null) }
                ?.map { EpisodeEntry(it.id, it.name, it.season, it.episode, it.played, it.resumeMs, it.runtimeMin, it.overview) }
                ?.let { withCommercialBadges(it) }
                .orEmpty()
        val byNumber = eps.groupBy { it.season }
        blocks =
            (seasons.filter { it.season != null }.map { SeasonBlock(it.season, byNumber[it.season].orEmpty(), it, fromLibrary = true) } +
                byNumber.filterKeys { n -> seasons.none { it.season == n } }.map { (n, list) -> SeasonBlock(n, list, null, fromLibrary = true) })
                .filter { it.recordings.isNotEmpty() }
                .sortedWith(compareBy({ it.number == null }, { it.number ?: 0 }))
    }
    var schedule by remember { mutableStateOf(Answers.peek(bannerScheduleAsk)) }
    LaunchedEffect(Unit) { schedule = Answers.get(bannerScheduleAsk) ?: schedule }
    val scope = rememberCoroutineScope()
    val entry = remember { FocusRequester() }
    var opened by remember { mutableStateOf<String?>(null) }
    var lastSeason by remember { mutableStateOf(startSeason?.toString()) }
    var seasonMenu by remember { mutableStateOf(false) }
    var lastEpisode by remember { mutableStateOf<UUID?>(null) }
    var info by remember { mutableStateOf<UUID?>(null) }
    var quick by remember { mutableStateOf<EpisodeEntry?>(null) }

    info?.let { id ->
        BackHandler {
            info = null
            reload++
        }
        DetailsPage(id, refresh, onPlay = onPlay, actions = { det, say ->
            RecordingActions(det.item.id, say, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location) {
                info = null
                reload++
            }
        })
        return
    }
    val list = blocks
    if (list == null || list.isEmpty()) {
        Column(Modifier.padding(start = 28.dp, top = 24.dp)) {
            Text(show.name, color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(12)
            Text(if (list == null) "Loading…" else "No episodes of this show in the library.", color = Jc.Muted, fontSize = 16.sp)
        }
        return
    }
    val single = list.size == 1
    val open = if (single) list[0] else list.firstOrNull { it.key == opened }
    if (open != null && seasonMenu) {
        SeasonActions(
            show = show.name,
            season = open.title.replaceFirstChar { it.uppercase() },
            episodes = open.recordings,
            recordings = false,
            onPlay = { onPlay(com.mackandall.jdvr.PlayRecording(it.id)) },
            onChanged = { reload++ },
            onDismiss = { seasonMenu = false },
        )
    }
    if (open != null) {
        if (!single) BackHandler { opened = null }
        SeasonRecordings(
            show = card,
            block = open,
            entry = entry,
            remembered = lastEpisode,
            refresh = refresh,
            onFocused = { lastEpisode = it.id },
            onPlay = { onPlay(com.mackandall.jdvr.PlayRecording(it.id)) },
            onInfo = { info = it.id },
            onHold = if (!holdEnabled) null else { e -> holdOk(menu = { quick = e }, details = { info = e.id }) },
            onSeasonActions = if (!holdEnabled) null else ({ seasonMenu = true }),
            onToggleWatched = { e ->
                scope.launch {
                    attempt { Jdvr.backend.setPlayed(e.id, !e.played) }
                    reload++
                }
            },
        )
    } else {
        SeasonBanners(
            show = card,
            art = art,
            blocks = list,
            next = nextRecording(show.name, schedule),
            entry = entry,
            remembered = lastSeason,
            onPlay = { onPlay(com.mackandall.jdvr.PlayRecording(it.id)) },
            onMoved = { reload++ },
            onOpen = { b ->
                lastSeason = b.key
                lastEpisode = null
                opened = b.key
            },
        )
    }
    quick?.let { q ->
        QuickActions(
            itemId = q.id,
            onPlay = { fromStart -> onPlay(com.mackandall.jdvr.PlayRecording(q.id, startMs = if (fromStart) 0L else null)) },
            onDetails = { info = q.id },
            onChanged = { reload++ },
            onDismiss = {
                quick = null
                reload++
            },
            extra = { det, say, done -> RecordingActions(det.item.id, say, tools = false, commercialsButton = true, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location, onDeleted = done) },
        )
    }
}

@Composable
private fun PageHeader(
    title: String,
    second: String?,
    subtitle: String,
) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        second?.let { Text(it, color = Jc.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp)) }
        Text(subtitle, color = Jc.Muted, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun SeasonBanners(
    show: RecordingCard,
    art: ShowArt?,
    blocks: List<SeasonBlock>,
    next: String?,
    entry: FocusRequester,
    remembered: String?,
    onPlay: (EpisodeEntry) -> Unit,
    onMoved: () -> Unit,
    onOpen: (SeasonBlock) -> Unit,
    // The show on the server: hold OK on a season only there lists its episodes from it.
    seriesId: UUID? = null,
) {
    // Hold OK (or Menu) on a season: its actions, with its episodes (fetched for one only on the server).
    var held by remember { mutableStateOf<Pair<SeasonBlock, List<EpisodeEntry>>?>(null) }
    val holdScope = rememberCoroutineScope()
    held?.let { (b, eps) ->
        SeasonActions(
            show = show.name,
            season = b.title.replaceFirstChar { it.uppercase() },
            episodes = eps,
            recordings = !b.fromLibrary && b.recordings.isNotEmpty(),
            onPlay = onPlay,
            onChanged = onMoved,
            onDismiss = { held = null },
        )
    }
    // Back from a season: that one. First time: the newest season with something new recorded, else
    // the newest with recordings (not season 1 of a show only its latest season was recorded of).
    // A library show (watched in order): the first season with something unwatched.
    val start =
        blocks.indexOfFirst { it.key == remembered }.takeIf { it >= 0 }
            ?: blocks.indexOfFirst { b -> b.fromLibrary && b.recordings.any { !it.played } }.takeIf { it >= 0 }
            ?: blocks.indexOfLast { b -> b.recordings.any { !it.played } }.takeIf { it >= 0 }
            ?: blocks.indexOfLast { it.recordings.isNotEmpty() }.coerceAtLeast(0)
    var focusedKey by remember { mutableStateOf(blocks[start].key) }
    val focusedIndex = blocks.indexOfFirst { it.key == focusedKey }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
    LaunchedEffect(Unit) { entry.focusSoon(withinMs = 2000) }
    val recordings = blocks.sumOf { b -> b.recordings.count { !it.library } }
    val onServer = blocks.count { it.recordings.isEmpty() }
    val library = blocks.all { it.fromLibrary }
    val artId = show.artId()
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 22.dp, end = 28.dp)) {
        PageHeader(
            show.name,
            null,
            if (library) {
                plural(blocks.size, "season") + " · " + plural(recordings, "episode") + " · " + "${blocks.sumOf { b -> b.recordings.count { it.played } }} watched"
            } else {
                "Seasons · " + plural(recordings, "recording") + (if (onServer > 0) " · $onServer more on the server" else "")
            },
        )
        Spacer(12)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val panelWidth = maxWidth * 0.37f
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                BannerList(state, focusedIndex, Modifier.weight(1f).fillMaxHeight()) {
                    itemsIndexed(blocks, key = { _, b -> b.key }) { i, b ->
                        BannerRow(
                            focused = b.key == focusedKey,
                            fade = fadeFor(i, focusedIndex),
                            modifier = if (i == start) Modifier.focusRequester(entry) else Modifier,
                            onFocus = { focusedKey = b.key },
                            onHold =
                                if (!holdEnabled) {
                                    null
                                } else {
                                    {
                                        holdScope.launch {
                                            val eps =
                                                b.recordings.ifEmpty {
                                                    val s = b.server ?: return@launch
                                                    val id = seriesId ?: return@launch
                                                    attempt { Jdvr.backend.episodes(id, s.id) }
                                                        ?.map { EpisodeEntry(it.id, it.name, it.season ?: b.number, it.episode, it.played, it.resumeMs, it.runtimeMin, it.overview) }
                                                        .orEmpty()
                                                }
                                            if (eps.isNotEmpty()) held = b to eps
                                        }
                                    }
                                },
                            onClick = { onOpen(b) },
                        ) { tall ->
                            Box(Modifier.fillMaxSize()) {
                                BannerArt(artId, art, show.name, tall, label = b.title.uppercase(), backdrop = i)
                                val unwatched = b.recordings.count { !it.played }
                                if (b.recordings.isNotEmpty()) WatchedLine((b.recordings.size - unwatched).toFloat() / b.recordings.size)
                                if (tall && b.recordings.isNotEmpty()) {
                                    Row(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (b.recordings.any { it.recording }) Pill("● Recording", Jc.Recording)
                                        val scanned = b.recordings.count { it.commercialState != null && it.commercialState != "scanning" }
                                        if (scanned > 0) CommercialPill("$scanned/${b.recordings.size} scanned", "summary")
                                        if (unwatched > 0) Pill(if (b.fromLibrary) "$unwatched unwatched" else "$unwatched new", Jc.FocusFill)
                                    }
                                }
                                Text(
                                    if (b.recordings.isEmpty()) {
                                        "On the server · " + plural(b.server?.childCount ?: 0, "episode")
                                    } else {
                                        recordingsLabel(b.recordings, b.fromLibrary) + if (!tall && unwatched > 0) " · $unwatched " + (if (b.fromLibrary) "unwatched" else "new") else ""
                                    },
                                    color = Color.White,
                                    fontSize = if (tall) 15.sp else 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = TextShadow,
                                    maxLines = 1,
                                    modifier = Modifier.align(if (tall) Alignment.BottomEnd else Alignment.CenterEnd).padding(horizontal = 14.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
                blocks.getOrNull(settled(focusedIndex))?.let { b ->
                    SeasonPanel(show, art, b, next, onPlay, onMoved, Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp))
                }
            }
        }
    }
}

/**
 * The focused season: its poster (the show's where it has none), its description, how much is
 * watched, where its recordings are and their size, the next one to watch (with Play), the next
 * recording, and "Move to archive…" for those still in the live folder.
 */
@Composable
private fun SeasonPanel(
    show: RecordingCard,
    art: ShowArt?,
    b: SeasonBlock,
    next: String?,
    onPlay: (EpisodeEntry) -> Unit,
    onMoved: () -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val rights = deviceRights()
    val ids = b.recordings.map { it.id }
    val sizesAsk = remember(ids) { Ask("seasonSizes:${ids.hashCode()}") { Jdvr.backend.fileSizes(ids) } }
    var sizes by remember(ids) { mutableStateOf(Answers.peek(sizesAsk)) }
    LaunchedEffect(ids) { if (ids.isNotEmpty()) sizes = Answers.get(sizesAsk) ?: sizes }
    var note by remember(b.key) { mutableStateOf<String?>(null) }
    var picking by remember(b.key) { mutableStateOf<com.mackandall.jdvr.data.ArchiveChoices?>(null) }
    // Library episodes: not recordings, so nothing to move.
    val live = if (b.fromLibrary) emptyList() else b.recordings.filter { !it.inArchive && !it.library }
    val nextUp = b.recordings.firstOrNull { !it.played }
    Column(
        modifier.background(Jc.Panel.seeThrough(0.9f), RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val showId = show.artId()
        // Gives way to the lines below: the poster shrinks rather than the facts going.
        AsyncImage(
            model = b.server?.id?.let { Jdvr.backend.imageUrl(it, 420) } ?: showId?.let { i -> art?.posterTag?.let { Jdvr.backend.artUrl(i, "Primary", it, 300) } ?: Jdvr.backend.imageUrl(i, 420) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.weight(1f, fill = false).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Jc.Panel2),
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(b.title, color = Jc.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            b.server?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = Jc.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (b.recordings.isNotEmpty()) {
                val watched = b.recordings.count { it.played }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("$watched of ${b.recordings.size} watched", color = Jc.Text, fontSize = 13.sp, maxLines = 1)
                    Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Jc.Panel2)) {
                        Box(Modifier.fillMaxWidth(watched.toFloat() / b.recordings.size).fillMaxHeight().background(Jc.Focus))
                    }
                }
            } else {
                Text("Not recorded", color = Jc.Text, fontSize = 13.sp)
            }
            listOfNotNull(
                if (b.fromLibrary) {
                    b.server?.year?.let { "Aired $it" }
                } else {
                    b.server?.childCount?.let { plural(it, "episode") + " on the server" + (b.server.year?.let { y -> " · aired $y" } ?: "") }
                },
                b.recordings.takeIf { it.isNotEmpty() && b.fromLibrary }?.let { recs ->
                    val bytes = sizes?.let { m -> recs.sumOf { m[it.id] ?: 0L } } ?: 0L
                    if (bytes > 0) "%.1f GB".format(bytes / 1e9) else null
                },
                b.recordings.takeIf { it.isNotEmpty() && !b.fromLibrary }?.let { recs ->
                    val own = recs.filter { !it.library }
                    val where =
                        when {
                            own.isEmpty() -> "In the library"
                            own.all { it.inArchive } -> "In the archive"
                            own.none { it.inArchive } -> "In the live folder"
                            else -> "Live folder and archive"
                        } + if (own.isNotEmpty() && own.size < recs.size) " · library" else ""
                    val bytes = sizes?.let { m -> recs.sumOf { m[it.id] ?: 0L } } ?: 0L
                    where + if (bytes > 0) " · %.1f GB".format(bytes / 1e9) else ""
                },
            ).forEach { Text(it, color = Jc.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (b.recordings.isEmpty()) Text("OK lists this season's episodes from the library.", color = Jc.Muted, fontSize = 13.sp)
            FactLines(listOfNotNull(nextUp?.let { "Next up" to listOfNotNull(it.episode?.let { n -> "E$n" }, it.cleanName()).joinToString(" · ") }), next)
            note?.let { Text(it, color = Jc.Amber, fontSize = 13.sp, maxLines = 2) }
            if (nextUp != null || (rights.archive && live.isNotEmpty() && !Jdvr.isNextPvr)) {
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    nextUp?.let { e -> Button("Play " + (e.episode?.let { "E$it" } ?: "next"), primary = true, icon = ActionIcon.Play) { onPlay(e) } }
                    if (rights.archive && live.isNotEmpty() && !Jdvr.isNextPvr) {
                        Button("Archive…", icon = ActionIcon.Archive) {
                            scope.launch {
                                // Where it can go: asked of the first one (they're one show, so the same places).
                                val choices = attempt { Jdvr.backend.archiveChoices(live.first().id) }
                                if (choices == null || !choices.isRecording) {
                                    note = "Moving needs JellyDVR Space and an administrator."
                                    return@launch
                                }
                                val bytes = sizes?.let { m -> live.sumOf { m[it.id] ?: 0L } } ?: 0L
                                picking = choices.copy(count = live.size, bytes = if (bytes > 0) bytes else choices.bytes, name = "${show.name} · ${b.title}")
                            }
                        }
                    }
                }
            }
        }
    }
    picking?.let { choices ->
        ArchivePicker(
            choices,
            onPick = { t ->
                picking = null
                scope.launch {
                    var moving = 0
                    live.forEach { e -> if (attempt { Jdvr.backend.archive(e.id, t.path) } != null) moving++ }
                    note = if (moving == 0) "Couldn't move them." else "Moving " + plural(moving, "recording") + " to the archive…"
                    MoveWatcher.kick()
                    onMoved()
                }
            },
            onDismiss = { picking = null },
        )
    }
}

// "6 recordings + 3 library", "9 episodes" (a library season), "5 recordings".
private fun recordingsLabel(
    list: List<EpisodeEntry>,
    fromLibrary: Boolean,
): String {
    if (fromLibrary) return plural(list.size, "episode")
    val lib = list.count { it.library }
    return plural(list.size - lib, "recording") + if (lib > 0) " + $lib library" else ""
}

/** A season's recordings: a list on the left, the focused one's picture and description on the right. */
@Composable
private fun SeasonRecordings(
    show: RecordingCard,
    block: SeasonBlock,
    entry: FocusRequester,
    remembered: UUID?,
    onFocused: (EpisodeEntry) -> Unit,
    onPlay: (EpisodeEntry) -> Unit,
    onInfo: (EpisodeEntry) -> Unit,
    onHold: ((EpisodeEntry) -> Unit)?,
    onToggleWatched: (EpisodeEntry) -> Unit,
    // Changes when a player closes: focus goes back to the episode that was played.
    refresh: Int = 0,
    // Hold OK on: a "Season 1 · season actions" heading above the episodes opens the season's menu.
    onSeasonActions: (() -> Unit)? = null,
) {
    val list = block.recordings
    val top = if (onSeasonActions != null) 1 else 0
    val startId = remembered?.takeIf { id -> list.any { it.id == id } } ?: (list.firstOrNull { !it.played } ?: list.first()).id
    var focusedId by remember(block.key) { mutableStateOf(startId) }
    val focusedIndex = list.indexOfFirst { it.id == focusedId }.coerceAtLeast(0)
    val focused = list[focusedIndex]
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (list.indexOfFirst { it.id == startId } + top - 2).coerceAtLeast(0))
    val first = remember { FocusRequester() }
    LaunchedEffect(block.key) { first.focusSoon(withinMs = 2000) }
    // The episode played last: when the player closes, focus would land on the first episode and
    // scroll the list to the top; it goes back to this one instead.
    var playedId by remember(block.key) { mutableStateOf<UUID?>(null) }
    val play: (EpisodeEntry) -> Unit = { e ->
        playedId = e.id
        onPlay(e)
    }
    val seenRefresh = remember { mutableStateOf(refresh) }
    LaunchedEffect(refresh) {
        if (refresh == seenRefresh.value) return@LaunchedEffect
        seenRefresh.value = refresh
        val id = playedId ?: return@LaunchedEffect
        val i = list.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return@LaunchedEffect
        focusedId = id
        runCatching { state.scrollToItem((i + top - 2).coerceAtLeast(0)) }
        entry.focusSoon(withinMs = 1500)
    }
    // Descriptions the list didn't come with, fetched as recordings get focus.
    val more = remember { mutableStateMapOf<UUID, LibItem>() }
    LaunchedEffect(focused.id) {
        onFocused(focused)
        if (focused.overview == null && focused.id !in more) attempt { Jdvr.backend.libItem(focused.id) }?.let { more[focused.id] = it }
    }
    LaunchedEffect(focused.id) {
        kotlinx.coroutines.delay(350)
        ItemAsk.prefetchItem(focused.id, recording = true)
    }
    val watched = list.count { it.played }
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 22.dp, end = 28.dp)) {
        PageHeader(show.name, block.title, plural(list.size, if (block.fromLibrary || list.any { it.library }) "episode" else "recording") + " · $watched watched" + if (block.fromLibrary) " · from the library" else "")
        Spacer(12)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val panelWidth = maxWidth * 0.42f
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    state = state,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 30.dp, start = 6.dp, end = 6.dp),
                ) {
                    onSeasonActions?.let { open ->
                        item(key = "season-actions") {
                            Surface(
                                onClick = open,
                                onLongClick = open,
                                modifier = Modifier.onMenuKey(open),
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                                colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Jc.FocusFill, contentColor = Jc.Muted, focusedContentColor = Jc.Text),
                                border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
                                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                            ) {
                                Text(block.title.replaceFirstChar { it.uppercase() } + "  ·  season actions", fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                            }
                        }
                    }
                    itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                        val isFocused = e.id == focusedId
                        val h = grow(isFocused, 62.dp, 44.dp)
                        Surface(
                            onClick = { play(e) },
                            onLongClick = onHold?.let { hold -> { hold(e) } },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(h)
                                    .alpha(if (isFocused) 1f else fadeFor(i, focusedIndex).coerceAtLeast(0.5f))
                                    .then(if (e.id == startId) Modifier.focusRequester(first) else Modifier)
                                    .then(if (isFocused) Modifier.focusRequester(entry) else Modifier)
                                    .onFocusChangedCompat { if (it) focusedId = e.id }
                                    .then(onHold?.let { hold -> Modifier.onMenuKey { hold(e) } } ?: Modifier),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel.seeThrough(0.85f), focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
                            border = bannerBorder(),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = if (Jdvr.prefs.bannerMotion == Prefs.SMOOTH) 1.02f else 1f),
                        ) {
                            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(
                                    e.episode?.let { "E$it" } ?: e.recordedAt?.day() ?: "",
                                    color = if (isFocused) Jc.Gold else Jc.Muted,
                                    fontSize = if (isFocused) 22.sp else 18.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    modifier = Modifier.width(64.dp),
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(e.cleanName(), fontSize = if (isFocused) 18.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (isFocused) {
                                        Text(
                                            listOfNotNull(e.recordedAt?.let { "recorded ${it.day()}" }, (e.runtimeMin ?: more[e.id]?.runtimeMin)?.let { "$it min" }).joinToString(" · "),
                                            color = Jc.Muted,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                if (e.recording) Pill("● Recording", Jc.Recording) else if (!e.played) Text("New", color = Jc.Muted, fontSize = 13.sp)
                            }
                        }
                    }
                }
                RecordingPanel(focused, more[focused.id], play, onInfo, onToggleWatched, Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp))
            }
        }
    }
}

/** The name without a leading "S3:E1 - " (the row shows the episode number). */
private fun EpisodeEntry.cleanName(): String {
    val se = seasonEpisode ?: return name
    return name.removePrefix("$se - ").ifBlank { name }
}

@Composable
private fun RecordingPanel(
    e: EpisodeEntry,
    more: LibItem?,
    onPlay: (EpisodeEntry) -> Unit,
    onInfo: (EpisodeEntry) -> Unit,
    onToggleWatched: (EpisodeEntry) -> Unit,
    modifier: Modifier,
) {
    Column(modifier.background(Jc.Panel.seeThrough(0.9f), RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AsyncImage(
            model = Jdvr.backend.wideImageUrl(e.id, 360),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Jc.Panel2),
        )
        CommercialMap(e, more)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            e.seasonEpisode?.let { Text(it, color = Jc.Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 2.dp)) }
            Text(e.cleanName(), color = Jc.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            listOfNotNull(
                e.recordedAt?.let { "recorded ${it.day()} ${it.time()}" },
                (e.runtimeMin ?: more?.runtimeMin)?.let { "$it min" },
                more?.officialRating,
            ).joinToString(" · "),
            color = Jc.Muted,
            fontSize = 13.sp,
            maxLines = 1,
        )
        RecordingPills(e)
        (e.overview ?: more?.overview)?.let { Text(it, color = Jc.Text, fontSize = 13.sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Play", primary = true, icon = ActionIcon.Play) { onPlay(e) }
            Button(if (e.played) "Unwatch" else "Watched", icon = if (e.played) ActionIcon.Unwatched else ActionIcon.Watched) { onToggleWatched(e) }
            Button("Info", icon = ActionIcon.Details) { onInfo(e) }
        }
    }
}

/** A recording's tags: commercials found, partial, in the archive. */
@Composable
private fun ColumnScope.RecordingPills(e: EpisodeEntry) {
    if (e.commercials == null && !e.partial && !e.archived && !e.library) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        e.commercials?.let { CommercialPill(it, e.commercialState) }
        if (e.partial) Pill("Partial" + (e.partialMinutes?.let { " · $it min" } ?: ""), Jc.Amber, dark = true)
        if (e.archived) Pill("Archive", Jc.Panel2)
        if (e.library) Pill("Library", Jc.Panel2)
    }
}

/** Where Comskip found the breaks in a recording: amber marks along a bar as long as the recording. */
@Composable
private fun CommercialMap(
    e: EpisodeEntry,
    more: LibItem?,
) {
    val ask = remember(e.id) { Ask("bannerSegments:${e.id}") { Jdvr.backend.segments(e.id) } }
    var segments by remember(e.id) { mutableStateOf(Answers.peek(ask)) }
    LaunchedEffect(e.id) { segments = Answers.get(ask) ?: segments }
    val ads = segments.orEmpty().filter { it.type.equals("Commercial", ignoreCase = true) && it.endMs > it.startMs }
    if (ads.isEmpty()) return
    val runtime = maxOf((e.runtimeMin ?: more?.runtimeMin ?: 0L) * 60_000L, ads.maxOf { it.endMs })
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BoxWithConstraints(Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(4.dp)).background(Jc.Panel2)) {
            val w = maxWidth
            ads.forEach { a ->
                Box(
                    Modifier
                        .padding(start = w * (a.startMs.toFloat() / runtime))
                        .width((w * ((a.endMs - a.startMs).toFloat() / runtime)).coerceAtLeast(2.dp))
                        .fillMaxHeight()
                        .background(Jc.Amber),
                )
            }
        }
        val minutes = (ads.sumOf { it.endMs - it.startMs } + 30_000L) / 60_000L // as Comskip's badge rounds
        Text(plural(ads.size, "break") + " · $minutes min", color = Jc.Muted, fontSize = 12.sp, maxLines = 1)
    }
}
