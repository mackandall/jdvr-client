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
import androidx.compose.ui.focus.focusRequester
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
    Box(Modifier.fillMaxSize().background(washOf(name))) {
        val own = Jdvr.prefs.bannerOwnArt && art?.bannerTag != null
        if (itemId != null && own) {
            AsyncImage(
                model = Jdvr.backend.artUrl(itemId, "Banner", art!!.bannerTag, 1280),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (itemId != null) {
            val tags = art?.backdropTags.orEmpty()
            val picture =
                when {
                    tags.isNotEmpty() -> (backdrop % tags.size).let { i -> Jdvr.backend.artUrl(itemId, "Backdrop", tags[i], 1280, index = i) }
                    art?.thumbTag != null -> Jdvr.backend.artUrl(itemId, "Thumb", art.thumbTag, 1280)
                    // No facts from the server (NextPVR): its wide picture.
                    art == null -> Jdvr.backend.wideImageUrl(itemId.toString(), 360)
                    else -> null
                }
            picture?.let {
                // Faces sit in the upper part of a backdrop: a strip from there.
                AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.35f), modifier = Modifier.fillMaxSize())
            }
        }
        // Dark on the left, where the logo and name are.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.72f), 0.55f to Color.Black.copy(alpha = 0.2f), 1f to Color.Black.copy(alpha = 0.45f))))
        if (!own) {
            val logo = art?.logoTag?.let { t -> itemId?.let { Jdvr.backend.artUrl(it, "Logo", t, 600) } }
            if (label != null) {
                // A season: the show small at the top, the season large.
                Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (tall) {
                        if (logo != null) {
                            AsyncImage(model = logo, contentDescription = name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, modifier = Modifier.height(30.dp).widthIn(max = 200.dp))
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
            LaunchedEffect(focusedIndex) { if (focusedIndex >= 0) runCatching { state.animateScrollToItem(focusedIndex) } }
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
    val h by animateDpAsState(if (focused) TALL else SLIM, tween(160), label = "banner height")
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier =
            modifier
                .fillMaxWidth()
                .height(h)
                .alpha(if (focused) 1f else fade)
                .onFocusChangedCompat { if (it) onFocus() }
                .then(onHold?.let { Modifier.onMenuKey(it) } ?: Modifier),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel2, focusedContainerColor = Jc.Panel2),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) { content(focused) }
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
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = maxWidth * 0.37f
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            BannerList(state, focusedIndex, Modifier.weight(1f).fillMaxHeight()) {
                itemsIndexed(cards, key = { _, c -> c.id }) { i, c ->
                    var m: Modifier = Modifier
                    if (i == 0) m = m.focusRequester(entry)
                    if (c.id == returnTo) m = m.focusRequester(back)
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
                            movingFor(c.id)?.let { MovingOverlay(it) } ?: cuttingFor(c.id)?.let { CuttingOverlay(it) }
                            if (tall) {
                                Row(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (c.recordingCount > 0) Pill("● Recording", Jc.Recording)
                                    badges[c.id.plainId()]?.let { b -> commercialColor(b.state, b.failed == true).let { (color, dark) -> Pill("✂ ${b.label}", color, dark) } }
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
            val c = cards.getOrNull(focusedIndex)
            if (c != null) ShowPanel(c, c.artId()?.let { art[it] }, nextRecording(c.name, schedule), Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp))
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
) {
    val id = c.artId()
    val watched = c.count - c.unplayedCount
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
                listOfNotNull(art?.genres?.take(2)?.joinToString(" · ")?.ifEmpty { null }, plural(c.count, "recording") + ", $watched watched").joinToString(" · "),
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
                    art?.let { years(it) },
                    plural(c.count, "recording"),
                    "$watched watched",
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
                AsyncImage(
                    model = art?.thumbTag?.let { Jdvr.backend.artUrl(id, "Thumb", it, 720) } ?: art?.backdropTags?.firstOrNull()?.let { Jdvr.backend.artUrl(id, "Backdrop", it, 720) } ?: Jdvr.backend.wideImageUrl(id.toString(), 300),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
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
    LaunchedEffect(show.id, refresh, reload) {
        if (Jdvr.prefs.moreSeasons && seriesUuid != null) seasons = Answers.get(seasonsAsk) ?: seasons
    }
    var schedule by remember { mutableStateOf(Answers.peek(bannerScheduleAsk)) }
    LaunchedEffect(Unit) { schedule = Answers.get(bannerScheduleAsk) ?: schedule }

    var opened by remember { mutableStateOf<String?>(null) }
    var lastSeason by remember { mutableStateOf<String?>(null) }
    var lastEpisode by remember { mutableStateOf<UUID?>(null) }
    var info by remember { mutableStateOf<UUID?>(null) }
    var quick by remember { mutableStateOf<EpisodeEntry?>(null) }
    var library by remember { mutableStateOf<Pair<LibItem, Int?>?>(null) }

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
    if (list == null) {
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
    val open = if (single) blocks[0] else blocks.firstOrNull { it.key == opened }
    if (open != null) {
        if (!single) BackHandler { opened = null }
        SeasonRecordings(
            show = show,
            block = open,
            entry = entry,
            remembered = lastEpisode,
            onFocused = { lastEpisode = it.id },
            onPlay = { onPlay(it.id) },
            onInfo = { info = it.id },
            onHold = if (!holdEnabled) null else { e -> holdOk(menu = { quick = e }, details = { info = e.id }) },
            onToggleWatched = { e ->
                scope.launch {
                    attempt { Jdvr.backend.setPlayed(e.id, !e.played) }
                    reload++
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
            onOpen = { b ->
                lastSeason = b.key
                if (b.recordings.isNotEmpty()) {
                    lastEpisode = null
                    opened = b.key
                } else if (seriesUuid != null) {
                    scope.launch {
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
            extra = { det, say, done -> RecordingActions(det.item.id, say, tools = false, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location, onDeleted = done) },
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
    onOpen: (SeasonBlock) -> Unit,
) {
    // Back from a season: that one. First time: the newest season with something new recorded, else
    // the newest with recordings (not season 1 of a show only its latest season was recorded of).
    val start =
        blocks.indexOfFirst { it.key == remembered }.takeIf { it >= 0 }
            ?: blocks.indexOfLast { b -> b.recordings.any { !it.played } }.takeIf { it >= 0 }
            ?: blocks.indexOfLast { it.recordings.isNotEmpty() }.coerceAtLeast(0)
    var focusedKey by remember { mutableStateOf(blocks[start].key) }
    val focusedIndex = blocks.indexOfFirst { it.key == focusedKey }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
    LaunchedEffect(Unit) { entry.focusSoon(withinMs = 2000) }
    val recordings = blocks.sumOf { it.recordings.size }
    val onServer = blocks.count { it.recordings.isEmpty() }
    val artId = show.artId()
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 22.dp, end = 28.dp)) {
        PageHeader(
            show.name,
            null,
            "Seasons · " + plural(recordings, "recording") + (if (onServer > 0) " · $onServer more on the server" else ""),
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
                            onHold = null,
                            onClick = { onOpen(b) },
                        ) { tall ->
                            Box(Modifier.fillMaxSize()) {
                                BannerArt(artId, art, show.name, tall, label = b.title.uppercase(), backdrop = i)
                                val unwatched = b.recordings.count { !it.played }
                                if (tall && b.recordings.isNotEmpty()) {
                                    Row(Modifier.align(Alignment.TopEnd).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (b.recordings.any { it.recording }) Pill("● Recording", Jc.Recording)
                                        val scanned = b.recordings.count { it.commercialState != null && it.commercialState != "scanning" }
                                        if (scanned > 0) Pill("✂ $scanned/${b.recordings.size} scanned", Jc.Green)
                                        if (unwatched > 0) Pill("$unwatched new", Jc.FocusFill)
                                    }
                                }
                                Text(
                                    if (b.recordings.isEmpty()) {
                                        "On the server · " + plural(b.server?.childCount ?: 0, "episode")
                                    } else {
                                        plural(b.recordings.size, "recording") + if (!tall && unwatched > 0) " · $unwatched new" else ""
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
                blocks.getOrNull(focusedIndex)?.let { b ->
                    SeasonPanel(show, art, b, next, Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp))
                }
            }
        }
    }
}

/** The focused season: its poster (the show's where it has none) and what's recorded of it. */
@Composable
private fun SeasonPanel(
    show: RecordingCard,
    art: ShowArt?,
    b: SeasonBlock,
    next: String?,
    modifier: Modifier,
) {
    Column(
        modifier.background(Jc.Panel.seeThrough(0.9f), RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val showId = show.artId()
        AsyncImage(
            model = b.server?.id?.let { Jdvr.backend.imageUrl(it, 420) } ?: showId?.let { i -> art?.posterTag?.let { Jdvr.backend.artUrl(i, "Primary", it, 300) } ?: Jdvr.backend.imageUrl(i, 420) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.weight(1f, fill = false).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Jc.Panel2),
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(b.title, color = Jc.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            val watched = b.recordings.count { it.played }
            val facts =
                listOfNotNull(
                    if (b.recordings.isEmpty()) "Not recorded" else plural(b.recordings.size, "recording"),
                    b.recordings.takeIf { it.isNotEmpty() }?.let { "$watched watched" },
                    b.server?.childCount?.let { plural(it, "episode") + " on the server" },
                    b.server?.year?.let { "Aired $it" },
                )
            // One a line: "7 episodes on the server" doesn't fit half the panel.
            facts.forEach { Text(it, color = Jc.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (b.recordings.isEmpty()) Text("OK opens this season in the library.", color = Jc.Muted, fontSize = 13.sp)
            next?.let { FactLines(emptyList(), it) }
        }
    }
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
) {
    val list = block.recordings
    val startId = remembered?.takeIf { id -> list.any { it.id == id } } ?: (list.firstOrNull { !it.played } ?: list.first()).id
    var focusedId by remember(block.key) { mutableStateOf(startId) }
    val focusedIndex = list.indexOfFirst { it.id == focusedId }.coerceAtLeast(0)
    val focused = list[focusedIndex]
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (list.indexOfFirst { it.id == startId } - 2).coerceAtLeast(0))
    val first = remember { FocusRequester() }
    LaunchedEffect(block.key) { first.focusSoon(withinMs = 2000) }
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
        PageHeader(show.name, block.title, plural(list.size, "recording") + " · $watched watched")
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
                    itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                        val isFocused = e.id == focusedId
                        val h by animateDpAsState(if (isFocused) 62.dp else 44.dp, tween(140), label = "row height")
                        Surface(
                            onClick = { onPlay(e) },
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
                            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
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
                RecordingPanel(focused, more[focused.id], onPlay, onInfo, onToggleWatched, Modifier.width(panelWidth).fillMaxHeight().padding(bottom = 18.dp))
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
            Button("Play", primary = true) { onPlay(e) }
            Button(if (e.played) "Unwatch" else "Watched") { onToggleWatched(e) }
            Button("Info") { onInfo(e) }
        }
    }
}

/** A recording's tags: commercials found, partial, in the archive. */
@Composable
private fun ColumnScope.RecordingPills(e: EpisodeEntry) {
    if (e.commercials == null && !e.partial && !e.archived) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        e.commercials?.let { label -> commercialColor(e.commercialState).let { (color, dark) -> Pill("✂ $label", color, dark) } }
        if (e.partial) Pill("Partial" + (e.partialMinutes?.let { " · $it min" } ?: ""), Jc.Amber, dark = true)
        if (e.archived) Pill("Archive", Jc.Panel2)
    }
}
