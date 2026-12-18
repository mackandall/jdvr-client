package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.plainId
import com.mackandall.jdvr.data.toUuid
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private fun local(iso: String?): LocalDateTime? = iso?.let { runCatching { LocalDateTime.ofInstant(Instant.parse(it), ZoneId.systemDefault()) }.getOrNull() }

/**
 * How Recorded Shows opens from SageTV's submenu (All Recordings, By Date, Unwatched, Archive): its
 * view and filter for this visit only; the screen's own buttons still change the saved ones.
 */
data class RecordingsPreset(
    val view: String? = null,
    val filter: String? = null,
    val unwatched: Boolean = false,
)

/**
 * Recorded Shows, as in the web client (Episode History's list): what the DVR recorded, newest first,
 * recordings folder only for now. A show opens its episodes; an episode or movie plays.
 */
@Composable
fun RecordedShowsScreen(
    entry: FocusRequester,
    onPlay: (UUID) -> Unit,
    openShowId: String? = null,
    onShowOpened: () -> Unit = {},
    onLeave: () -> Unit = {},
    refresh: Int = 0,
    onPlayItem: (com.mackandall.jdvr.PlayRecording) -> Unit = { onPlay(it.itemId) },
    preset: RecordingsPreset? = null,
) {
    // Its view goes when View is pressed, all of it when Showing is.
    var visit by remember { mutableStateOf(preset) }
    // A movie or one-off recording's details page (from the grid).
    var details by remember { mutableStateOf<UUID?>(null) }
    // The last list (kept a few minutes) is there from the first frame; it's asked again to update.
    val keptList = remember { Answers.peek(showsAsk(visit?.filter ?: Jdvr.prefs.recordingsFilter)) }
    var badges by remember { mutableStateOf(keptList?.let { Answers.peek(cardBadgesAsk(visit?.filter ?: Jdvr.prefs.recordingsFilter)) }.orEmpty()) }
    var reloadCards by remember { mutableStateOf(0) }
    // Opened on a show from elsewhere (Home): Back from it goes back there, not to the grid.
    val cameForShow = remember { openShowId != null }
    var cards by remember { mutableStateOf(keptList?.cards) }
    var focusedCard by remember { mutableStateOf<String?>(null) }
    // Without Episode History: Jellyfin's own recordings, one card each (no live folder / archive).
    var plain by remember { mutableStateOf(keptList?.plain ?: false) }
    var loaded by remember { mutableStateOf(keptList != null) }
    var openShow by remember { mutableStateOf<RecordingCard?>(null) }
    // Hold OK on a card: its quick actions.
    var quick by remember { mutableStateOf<RecordingCard?>(null) }
    // Hold OK on a line of the list by date: its quick actions.
    var quickLine by remember { mutableStateOf<UUID?>(null) }
    // The list by date needs a newer Episode History; without it, the cards.
    var noDateList by remember { mutableStateOf(false) }
    // SageTV's "All Recordings" asks for the shows: the banners when they're the chosen way to show them.
    val view = visit?.view?.takeUnless { it == Prefs.SHOWS && Jdvr.prefs.recordingsView == Prefs.BANNER } ?: Jdvr.prefs.recordingsView
    val byDate = view == Prefs.BY_DATE && !noDateList
    // A banner per show (not on a plain server, whose cards are single recordings without Episode History).
    val banner = view == Prefs.BANNER && !plain
    val unwatchedOnly = visit?.unwatched == true

    // NextPVR has no archive: always its recordings (whatever was picked on a Jellyfin server).
    val filter = if (Jdvr.isNextPvr) Prefs.CURRENT else visit?.filter ?: Jdvr.prefs.recordingsFilter
    // A move to the archive finished: the recording now lives elsewhere.
    val movesFinished by MoveWatcher.finished.collectAsState()
    LaunchedEffect(filter, reloadCards, movesFinished) {
        // The last list shows at once (coming back, or after a change); it's asked again to update.
        val kept = Answers.peek(showsAsk(filter))
        if (kept != null) {
            cards = kept.cards
            plain = kept.plain
            badges = Answers.peek(cardBadgesAsk(filter)) ?: badges
            loaded = true
        } else {
            loaded = false
        }
        val got = Answers.get(showsAsk(filter))
        if (got != null) {
            cards = got.cards
            plain = got.plain
        } else if (kept == null) {
            cards = null
        }
        loaded = true
        // Asked to open a show (from Home): straight to its episodes.
        openShowId?.let { id -> cards?.firstOrNull { it.id == id || it.name.equals(id, ignoreCase = true) }?.let { openShow = it } }
        onShowOpened()
        // Comskip's badges for the cards (a show's: how many of its recordings are scanned), after
        // the cards: the grid doesn't wait for them. Both kinds asked together.
        val list = cards.orEmpty()
        badges =
            kotlinx.coroutines.coroutineScope {
                val items = async { list.mapNotNull { it.id.toUuid() }.takeIf { it.isNotEmpty() }?.let { ids -> attempt { Jdvr.backend.commercialBadges(ids) } }.orEmpty() }
                val shows = async { list.filter { it.id.toUuid() == null }.map { it.id }.takeIf { it.isNotEmpty() }?.let { ids -> attempt { Jdvr.backend.showCommercialBadges(ids) } }.orEmpty() }
                items.await() + shows.await()
            }
        Answers.put(cardBadgesAsk(filter), badges)
    }
    // Resting on a card asks ahead what opening it needs: a show's recordings and its menu, or a
    // recording's details and menu.
    LaunchedEffect(focusedCard) {
        val c = cards?.firstOrNull { it.id == focusedCard } ?: return@LaunchedEffect
        delay(350)
        val id = c.id.toUuid()
        if (c.type == "Series") {
            Answers.prefetch(showEpisodesAsk(c.id, filter))
            // The Banner view picks its layout (season banners, or one season's episodes) by them.
            if (Jdvr.prefs.moreSeasons && id != null) Answers.prefetch(showSeasonsAsk(c.id))
            id?.let { ItemAsk.prefetchShow(it) }
        } else {
            id?.let { ItemAsk.prefetchItem(it) }
        }
    }

    // Focus goes to the first card once the grid is there (it comes after the cards and their
    // badges load); only the first time, so switching the filter leaves focus on its button.
    var focusedFirst by remember { mutableStateOf(false) }
    // The card a show or details page was opened from: Back from there lands on it again (closing
    // that page removes the focused button, and Android otherwise leaves nothing focused).
    var returnTo by remember { mutableStateOf<String?>(null) }
    val back = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    val bannerState = androidx.compose.foundation.lazy.rememberLazyListState()
    // The Banner view's artwork and facts for the cards (one request; kept like the cards).
    var art by remember { mutableStateOf<Map<UUID, com.mackandall.jdvr.data.ShowArt>>(emptyMap()) }
    LaunchedEffect(banner, cards) {
        val ids = cards.orEmpty().mapNotNull { it.artId() }
        if (!banner || ids.isEmpty()) return@LaunchedEffect
        val ask = showArtAsk(ids)
        Answers.peek(ask)?.let { art = it }
        Answers.get(ask)?.let { art = it }
    }

    details?.let { id ->
        // The list behind is loaded again: what was done on the page (a stop, a scan) shows.
        BackHandler {
            details = null
            reloadCards++
        }
        DetailsPage(id, refresh, onPlay = onPlayItem, actions = { det, say ->
            RecordingActions(det.item.id, say, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location) {
                details = null
                reloadCards++
            }
        })
        return
    }
    val show = openShow
    if (show != null) {
        // Back to the cards: loaded again, so a show emptied on its page (all deleted) goes.
        BackHandler {
            if (cameForShow) {
                onLeave()
            } else {
                openShow = null
                reloadCards++
            }
        }
        if (banner) {
            BannerShow(show, show.artId()?.let { art[it] }, entry, filter, refresh, onPlay, onPlayItem)
        } else {
            ShowEpisodes(show, entry, filter, refresh, onPlay, onPlayItem)
        }
        return
    }

    // Gemstone: the focused show's fanart behind the wall, under black glass.
    if (Jc.Style == UiStyle.Gem) {
        androidx.compose.animation.Crossfade(
            targetState = focusedCard?.toUuid(),
            animationSpec =
                androidx.compose.animation.core
                    .tween(600),
            label = "gem fanart",
        ) { id ->
            if (id != null) AsyncImage(model = Jdvr.backend.backdropUrl(id), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics
                    .Color(0xC708090C),
            ),
        )
    } else {
        // The other themes: the focused show's picture at the top right (a NextPVR show's from its
        // newest recording), once focus rests on a card.
        var artCard by remember { mutableStateOf<RecordingCard?>(null) }
        LaunchedEffect(focusedCard, cards) {
            if (artCard != null) kotlinx.coroutines.delay(300)
            artCard = cards?.firstOrNull { it.id == focusedCard }
        }
        val artId = artCard?.let { (it.imageId ?: it.id).toUuid() }
        val wide = artId?.let { Jdvr.backend.backdropUrl(it) }
        val poster = artId?.let { Jdvr.backend.imageUrl(it, 720) }
        // The Banner view without motion: the background changes straight away (a 600 ms fade
        // redraws the whole screen every frame, which a slow TV feels while moving on).
        when {
            banner && Jdvr.prefs.bannerMotion == Prefs.NONE_MOTION -> if (artId != null) Backdrop(wide, poster, strength = 0.85f)
            banner && Jdvr.prefs.bannerMotion == Prefs.QUICK -> FadingBackdrop(artId, wide, poster, strength = 0.85f, fadeMs = 250)
            else -> FadingBackdrop(artId, wide, poster, strength = 0.85f)
        }
    }
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 24.dp, end = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Recorded Shows", color = Jc.Title, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    (
                        if (plain) {
                            "Jellyfin's recordings · newest first"
                        } else if (Jdvr.isNextPvr) {
                            "NextPVR's recordings · newest first"
                        } else {
                            when (filter) {
                                Prefs.ARCHIVED -> "Moved to the archive · newest first"
                                Prefs.ALL -> "Recordings folder and archive · newest first"
                                else -> "Recordings folder · newest first"
                            }
                        }
                    ).let { if (banner && Jdvr.prefs.bannerOrder == Prefs.AZ) it.replace("newest first", "A–Z") else it } + if (unwatchedOnly && !byDate) " · unwatched only" else "",
                    color = Jc.Muted,
                    fontSize = 15.sp,
                )
            }
            // Cards per show, or one line per recording by date with its channel.
            if (!plain) {
                Button(
                    when {
                        byDate -> "View: By date"
                        banner -> "View: Banners"
                        else -> "View: Posters"
                    },
                ) {
                    // Posters → By date → Banners → Posters.
                    Jdvr.prefs.changeRecordingsView(
                        when {
                            byDate -> Prefs.BANNER
                            banner -> Prefs.SHOWS
                            else -> Prefs.BY_DATE
                        },
                    )
                    // Only the view: what's shown (Archive, Unwatched) stays.
                    visit = visit?.copy(view = null)
                }
            }
            if (banner) {
                Button(if (Jdvr.prefs.bannerOrder == Prefs.AZ) "Order: A–Z" else "Order: Newest") {
                    Jdvr.prefs.changeBannerOrder(if (Jdvr.prefs.bannerOrder == Prefs.AZ) Prefs.NEWEST else Prefs.AZ)
                }
            }
            // Live folder → Archive → Both (Episode History's; not on a plain server).
            if (!plain && !Jdvr.isNextPvr) {
                Button(
                    when (filter) {
                        Prefs.ARCHIVED -> "Showing: Archive"
                        Prefs.ALL -> "Showing: Both"
                        else -> "Showing: Live folder"
                    },
                ) {
                    Jdvr.prefs.changeRecordingsFilter(
                        when (filter) {
                            Prefs.CURRENT -> Prefs.ARCHIVED
                            Prefs.ARCHIVED -> Prefs.ALL
                            else -> Prefs.CURRENT
                        },
                    )
                    visit = null
                }
            }
        }
        Spacer(14)
        // Unwatched (SageTV's submenu): shows with something new in them.
        val list =
            cards
                ?.let { all -> if (unwatchedOnly) all.filter { it.unplayedCount > 0 } else all }
                // The Banner view by name: A–Z, with jumps by letter.
                ?.let { l -> if (banner && Jdvr.prefs.bannerOrder == Prefs.AZ) l.sortedBy { bannerSortKey(it.name) } else l }
        // Where the focused card sits, so the one after it can take focus once it's deleted or moved.
        var focusedIndex by remember { mutableStateOf(0) }

        // Focus to the card at [index] (scrolled into view first).
        suspend fun focusCard(
            cards: List<RecordingCard>,
            index: Int,
        ): Boolean {
            val target = cards.getOrNull(index)?.id ?: return false
            returnTo = target
            if (banner) {
                if (bannerState.layoutInfo.visibleItemsInfo.none { it.index == index }) bannerState.scrollToItem((index - 1).coerceAtLeast(0))
            } else if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                gridState.scrollToItem(index)
            }
            // The handle moves to the card at the next layout: ask until focus is really on it.
            repeat(40) {
                delay(50)
                back.tryFocus()
                if (focusedCard == target) {
                    if (returnTo == target) returnTo = null
                    return true
                }
            }
            return false
        }
        LaunchedEffect(focusedCard, list) {
            list?.indexOfFirst { it.id == focusedCard }?.takeIf { it >= 0 }?.let { focusedIndex = it }
        }
        // A card's quick actions closed, or the cards came back without the focused one (deleted
        // or moved from its menu or page): focus goes to that card again, or to the one that took
        // its place, not to the menu.
        // The card a quick-actions menu was opened on, and where it sat: closing the menu hands focus
        // to the first card before the list comes back without a deleted one, so it's kept a while.
        var menuFrom by remember { mutableStateOf<Pair<String, Int>?>(null) }
        LaunchedEffect(quick) {
            val q = quick ?: return@LaunchedEffect
            menuFrom = q.id to (list?.indexOfFirst { it.id == q.id } ?: -1)
        }
        LaunchedEffect(menuFrom, quick == null) {
            if (menuFrom != null && quick == null) {
                delay(8000)
                menuFrom = null
            }
        }
        LaunchedEffect(list, quick == null) {
            if (quick != null || byDate || list.isNullOrEmpty()) return@LaunchedEffect
            menuFrom?.let { (id, at) ->
                if (at >= 0 && list.none { it.id == id }) {
                    menuFrom = null
                    focusCard(list, at.coerceAtMost(list.lastIndex))
                }
                return@LaunchedEffect
            }
            val f = focusedCard ?: return@LaunchedEffect
            val gone = list.none { it.id == f }
            if (!gone && returnTo != f) return@LaunchedEffect
            focusCard(list, if (gone) focusedIndex.coerceAtMost(list.lastIndex) else list.indexOfFirst { it.id == f })
        }
        when {
            // Not waiting for the cards: the list by date asks the server for its own (a plain
            // server's answer sends it back to the cards).
            byDate && !plain -> {
                RecordingsByDate(
                    filter = filter,
                    reload = reloadCards,
                    entry = entry,
                    onPlay = onPlay,
                    onHold = { quickLine = it },
                    onDetails = { details = it },
                    onUnavailable = { noDateList = true },
                )
            }

            !loaded -> {
                Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
            }

            list == null -> {
                Text("Couldn't load the recordings from the server.", color = Jc.Amber, fontSize = 16.sp)
            }

            list.isEmpty() -> {
                Text(
                    if (unwatchedOnly) {
                        "Everything here has been watched."
                    } else if (filter == Prefs.ARCHIVED) {
                        "Nothing has been moved to the archive."
                    } else {
                        "Nothing recorded yet."
                    },
                    color = Jc.Muted,
                    fontSize = 16.sp,
                )
            }

            banner -> {
                LaunchedEffect(Unit) {
                    returnTo?.let { id ->
                        val index = list.indexOfFirst { it.id == id }
                        if (index >= 0) {
                            if (bannerState.layoutInfo.visibleItemsInfo.none { it.index == index }) bannerState.scrollToItem((index - 1).coerceAtLeast(0))
                            repeat(40) {
                                if (back.tryFocus()) {
                                    returnTo = null
                                    return@LaunchedEffect
                                }
                                delay(50)
                            }
                        }
                        if (index < 0 && focusCard(list, focusedIndex.coerceAtMost(list.lastIndex))) return@LaunchedEffect
                        returnTo = null
                        focusedFirst = false
                    }
                    if (focusedFirst) return@LaunchedEffect
                    focusedFirst = true
                    entry.focusSoon(withinMs = 2000)
                }
                BannerShows(
                    cards = list,
                    badges = badges,
                    art = art,
                    state = bannerState,
                    entry = entry,
                    back = back,
                    returnTo = returnTo,
                    onFocused = { focusedCard = it.id },
                    onOpen = { c ->
                        returnTo = c.id
                        if (c.type == "Series") openShow = c else details = c.id.toUuid()
                    },
                    onHold =
                        if (!holdEnabled) {
                            null
                        } else {
                            { c ->
                                returnTo = c.id
                                holdOk(menu = { quick = c }, details = { if (c.type == "Series") openShow = c else details = c.id.toUuid() })
                            }
                        },
                )
            }

            else -> {
                LaunchedEffect(Unit) {
                    returnTo?.let { id ->
                        val index = list.indexOfFirst { it.id == id }
                        if (index >= 0) {
                            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == index }) gridState.scrollToItem(index)
                            repeat(40) {
                                if (back.tryFocus()) {
                                    returnTo = null
                                    return@LaunchedEffect
                                }
                                delay(50)
                            }
                        }
                        // The card is gone (deleted or moved): the one that took its place.
                        if (index < 0 && focusCard(list, focusedIndex.coerceAtMost(list.lastIndex))) return@LaunchedEffect
                        returnTo = null
                        focusedFirst = false
                    }
                    if (focusedFirst) return@LaunchedEffect
                    focusedFirst = true
                    entry.focusSoon(withinMs = 2000)
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    state = gridState,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    // Top: room for the focused card, which grows (the grid crops what's above it).
                    contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp),
                ) {
                    itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                        var m: Modifier = Modifier
                        if (i == 0) m = m.focusRequester(entry)
                        if (c.id == returnTo) m = m.focusRequester(back)
                        RecordingCardView(
                            c,
                            badges[c.id.plainId()],
                            m.onFocusChangedCompat { if (it) focusedCard = c.id },
                            onHold =
                                if (!holdEnabled) {
                                    null
                                } else {
                                    {
                                        returnTo = c.id
                                        holdOk(menu = { quick = c }, details = { if (c.type == "Series") openShow = c else details = c.id.toUuid() })
                                    }
                                },
                        ) {
                            returnTo = c.id
                            if (c.type == "Series") openShow = c else details = c.id.toUuid()
                        }
                    }
                }
            }
        }
    }
    quickLine?.let { id ->
        QuickActions(
            itemId = id,
            onPlay = { fromStart -> onPlayItem(com.mackandall.jdvr.PlayRecording(id, startMs = if (fromStart) 0L else null)) },
            onDetails = { details = id },
            onChanged = { reloadCards++ },
            onDismiss = {
                quickLine = null
                reloadCards++
            },
            extra = { det, say, done ->
                RecordingActions(det.item.id, say, tools = false, commercialsButton = true, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location, onDeleted = done)
            },
        )
    }
    val q = quick
    val qid = q?.id?.toUuid()
    if (q != null && qid != null) {
        QuickActions(
            itemId = qid,
            onPlay = { fromStart -> onPlayItem(com.mackandall.jdvr.PlayRecording(qid, startMs = if (fromStart) 0L else null)) },
            onDetails = { details = qid },
            onChanged = { reloadCards++ },
            onDismiss = {
                quick = null
                reloadCards++
            },
            onOpenShow =
                if (q.type == "Series") {
                    { openShow = q }
                } else {
                    null
                },
            extra = { det, say, done ->
                if (q.type != "Series") {
                    RecordingActions(det.item.id, say, tools = false, commercialsButton = true, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location, onDeleted = done)
                } else {
                    ShowActions(qid, say, onDeleted = done)
                }
            },
        )
    }
}

@Composable
private fun RecordingCardView(
    c: RecordingCard,
    commercials: CommercialBadge?,
    modifier: Modifier,
    onHold: (() -> Unit)?,
    onClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            onClick = onClick,
            onLongClick = onHold,
            modifier = modifier.fillMaxWidth().aspectRatio(2f / 3f).then(onHold?.let { Modifier.onMenuKey(it) } ?: Modifier),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel2, focusedContainerColor = Jc.Panel2),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        ) {
            Box(Modifier.fillMaxSize()) {
                val image = (c.imageId ?: c.id).let { Jdvr.backend.imageUrl(it, 400) }
                if (image != null) {
                    AsyncImage(model = image, contentDescription = c.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                movingFor(c.id)?.let { MovingOverlay(it) } ?: cuttingFor(c.id)?.let { CuttingOverlay(it) }
                // A badge that doesn't fit goes to its own line; its text never wraps inside the pill.
                FlowRow(
                    Modifier.align(Alignment.BottomStart).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (c.recordingCount > 0) Badge("● Recording", Jc.Recording)
                    // The plain count only when it says something "N new" doesn't: some are watched.
                    if (c.count > 1 && c.unplayedCount != c.count) Badge("${c.count}", Jc.Panel)
                    if (c.unplayedCount > 0 && c.count > 1) Badge("${c.unplayedCount} new", Jc.FocusFill)
                    commercials?.let { b -> commercialColor(b.state, b.failed == true).let { (color, dark) -> Badge(b.text, color, dark) } }
                    if (c.partialCount > 0) Badge(if (c.count == 1) "Partial${c.partialMinutes?.let { " · $it min" } ?: ""}" else "${c.partialCount} partial", Jc.Amber, dark = true)
                }
            }
        }
        Text(c.name, color = Jc.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        c.subtitle?.let { Text(it, color = Jc.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** The web badge's blue for a recording whose commercials were cut out (#1d6fd8), the same in every theme. */
val CutBlue = androidx.compose.ui.graphics.Color(0xFF1D6FD8)

/**
 * A commercial badge's colour, as on the web client and Wholphin: green when ads were found, amber
 * while scanning, grey when there were none, red when the scan failed; a show's summary is green
 * (amber with one failed). The Boolean: dark text on it.
 */
@Composable
fun commercialColor(
    state: String?,
    anyFailed: Boolean = false,
): Pair<androidx.compose.ui.graphics.Color, Boolean> =
    when (state) {
        "found" -> Jc.Green to false
        "scanning" -> Jc.Amber to true
        "failed" -> Jc.Recording to false
        "cut" -> CutBlue to false
        "summary" -> (if (anyFailed) Jc.Amber to true else Jc.Green to false)
        else -> Jc.Panel2 to false
    }

@Composable
private fun Badge(
    text: String,
    color: androidx.compose.ui.graphics.Color,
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

/** A show's recordings, in the episode browser (list with details, or tiles); OK plays one. */
@Composable
private fun ShowEpisodes(
    show: RecordingCard,
    entry: FocusRequester,
    filter: String,
    refresh: Int,
    onPlay: (UUID) -> Unit,
    onPlayItem: (com.mackandall.jdvr.PlayRecording) -> Unit,
) {
    var info by remember { mutableStateOf<UUID?>(null) }
    var quick by remember { mutableStateOf<EpisodeEntry?>(null) }
    // The last list (or one fetched ahead from the grid) is there from the first frame; it's asked
    // again to update.
    val ask = showEpisodesAsk(show.id, filter)
    var episodes by remember { mutableStateOf(Answers.peek(ask)) }
    var reload by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(show.id, refresh, reload) {
        Answers.peek(ask)?.let { episodes = it }
        episodes = Answers.get(ask) ?: episodes ?: emptyList()
    }
    // The show's seasons on the server (TV library included: Jellyfin groups the show's folders).
    val seriesUuid = show.id.toUuid()
    val seasonsAsk = showSeasonsAsk(show.id)
    var seasons by remember { mutableStateOf(Answers.peek(seasonsAsk)) }
    LaunchedEffect(show.id, refresh, reload, Jdvr.prefs.moreSeasons) {
        if (Jdvr.prefs.moreSeasons && seriesUuid != null) seasons = Answers.get(seasonsAsk) ?: seasons
    }
    // A season opened from there: the show's library page at that season; Back comes here, to it.
    var opened by remember { mutableStateOf<Pair<LibItem, Int?>?>(null) }
    var backSeason by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(opened) {
        if (opened == null && backSeason != null) {
            kotlinx.coroutines.delay(2500)
            backSeason = null
        }
    }
    opened?.let { (lib, n) ->
        BackHandler {
            opened = null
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
    EpisodeBrowser(
        seriesId = show.id.toUuid(),
        title = show.name,
        subtitle = episodes?.let { "${it.size} recording" + (if (it.size == 1) "" else "s") },
        entries = episodes,
        entry = entry,
        onPlay = { onPlay(it.id) },
        onPlayFromStart = { onPlayItem(com.mackandall.jdvr.PlayRecording(it.id, startMs = 0L)) },
        onInfo = { info = it.id },
        onShowChanged = { reload++ },
        onToggleWatched = { e ->
            scope.launch {
                attempt { Jdvr.backend.setPlayed(e.id, !e.played) }
                reload++
            }
        },
        actions = { e, say -> RecordingActions(e.id, say, onDeleted = { reload++ }, tools = false, manage = !e.inArchive && !e.library) },
        emptyText = "No recordings of this show here.",
        onHold = { quick = it },
        onPlayItem = onPlayItem,
        moreSeasons =
            if (!Jdvr.prefs.moreSeasons || seriesUuid == null) {
                null
            } else {
                moreSeasonsOf(seriesUuid, seasons, episodes, backSeason, open = { s ->
                    scope.launch {
                        val lib = attempt { Jdvr.backend.libItem(seriesUuid) } ?: return@launch
                        forgetSeasonListReturn(seriesUuid)
                        backSeason = s.number
                        opened = lib to s.number
                    }
                }, play = { onPlay(it) })
            },
    )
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
            // Only a recording in the live folder can be deleted or moved from here (never an archive copy).
            extra = { det, say, done -> RecordingActions(det.item.id, say, tools = false, commercialsButton = true, manage = det.location == LIVE_FOLDER, canDelete = det.canDelete, place = det.location, onDeleted = done) },
        )
    }
}

// The grid's cards, and whether they're Jellyfin's own (no Episode History).
private class ShowsList(
    val cards: List<RecordingCard>?,
    val plain: Boolean,
)

private fun showsAsk(filter: String) =
    Ask("recordedShows:$filter") {
        val shows = Jdvr.backend.recordedShows(filter)
        ShowsList(shows ?: Jdvr.backend.jellyfinRecordings(), plain = shows == null)
    }

// The cards' badges: kept by the grid (only ever put, never asked on their own).
private fun cardBadgesAsk(filter: String) = Ask<Map<String, CommercialBadge>>("cardBadges:$filter") { null }

// A show's seasons, across every folder Jellyfin groups it from.
internal fun showSeasonsAsk(showId: String) = Ask("showSeasons:$showId") { showId.toUuid()?.let { Jdvr.backend.seasons(it) } }

/**
 * The show's seasons for "More seasons on the server", or null when the server has nothing of
 * it beyond its recordings (every season's episodes are the ones recorded).
 */
private fun moreSeasonsOf(
    seriesId: UUID,
    seasons: List<LibItem>?,
    recordings: List<EpisodeEntry>?,
    back: Int?,
    open: (SeasonCard) -> Unit,
    play: (UUID) -> Unit,
): MoreSeasons? {
    if (seasons.isNullOrEmpty() || recordings == null) return null
    val recorded = recordings.groupBy { it.season }.mapValues { (_, l) -> l.mapNotNull { it.episode }.distinct().size.coerceAtLeast(if (l.isEmpty()) 0 else 1) }
    val cards =
        seasons
            .distinctBy { it.season?.toString() ?: it.id.toString() }
            .map { SeasonCard(it.id, it.season, it.name, it.childCount ?: 0, it.unplayed ?: 0, recorded = it.season != null && it.season in recorded) }
    if (cards.none { it.episodes > (recorded[it.number] ?: 0) }) return null
    return MoreSeasons(seriesId, cards, back, open, play)
}

// A show's recordings, as its page lists them.
internal fun showEpisodesAsk(
    showId: String,
    filter: String,
) = Ask("showRecordings:$showId:$filter") {
    Jdvr.backend
        .showRecordings(showId, filter)
        ?.mapNotNull { e ->
            e.id.toUuid()?.let { id ->
                EpisodeEntry(
                    id = id,
                    name = e.name,
                    season = e.season,
                    episode = e.episode,
                    played = e.played,
                    recordedAt = local(e.recordedUtc),
                    archived = e.archived && filter == Prefs.ALL,
                    inArchive = e.archived,
                    partial = e.partial,
                    partialMinutes = e.minutes,
                    recording = e.recording,
                )
            }
        }?.let { recs -> if (filter == Prefs.CURRENT) recs else recs + libraryEpisodes(showId, recs, filter) }
        ?.sortedWith(compareBy<EpisodeEntry>({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }, { it.recordedAt }))
        ?.let { withCommercialBadges(it) }
}

/**
 * The show's other episodes on the server in the seasons it has recordings of: copies Jellyfin
 * has that aren't recordings (an older DVR's files in another library, say). Jellyfin's own
 * clients list them in the season, so the show's page does too, tagged "Library". Seasons without
 * recordings are the "On the server" ones already.
 */
private suspend fun libraryEpisodes(
    showId: String,
    recordings: List<EpisodeEntry>,
    filter: String,
): List<EpisodeEntry> {
    val seriesId = showId.toUuid() ?: return emptyList()
    val seasons = recordings.map { it.season }.toSet()
    // Showing the archive only: the live folder's recordings are left out on purpose, not library.
    val others = if (filter == Prefs.ALL) emptyList() else Jdvr.backend.showRecordings(showId, Prefs.ALL).orEmpty().map { it.id }
    val known = recordings.map { it.id.toString() }.toSet() + others.map { it.replace("-", "") } + others
    val isKnown = { id: UUID -> id.toString() in known || id.toString().replace("-", "") in known }
    return attempt { Jdvr.backend.episodes(seriesId, null, missing = false) }
        .orEmpty()
        .filter { !isKnown(it.id) && it.season in seasons }
        .map { EpisodeEntry(it.id, it.name, it.season, it.episode, it.played, it.resumeMs, it.runtimeMin, it.overview, library = true) }
}
