package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
import coil3.imageLoader
import com.mackandall.jdvr.data.Album
import com.mackandall.jdvr.data.Artist
import com.mackandall.jdvr.data.Genre
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Music
import com.mackandall.jdvr.data.MusicPage
import com.mackandall.jdvr.data.MusicResults
import com.mackandall.jdvr.data.Track
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.player.MusicPlayer
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private enum class MusicTab(
    val label: String,
) {
    Played("Recently played"),
    Recent("Recently added"),
    Albums("Albums"),
    Artists("Artists"),
    Genres("Genres"),
    Search("Search"),
}

/** Whether Now playing is on screen (the mini player stays out of its way). */
object MusicUi {
    var nowPlayingOpen by mutableStateOf(false)

    // A track's menu is up (the mini player would sit on top of it).
    var menuOpen by mutableStateOf(false)

    // Home's Now playing tile is showing (the corner card stays away on Home then).
    var homeTileShown by mutableStateOf(false)

    // Home tile's cover: Music opens on (or goes to) Now playing.
    var wantNowPlaying by mutableStateOf(false)

    // Home tile's queue is open (List): Home makes room for it under the tile.
    var homeQueueOpen by mutableStateOf(false)

    // Search (the main one) picked an album or artist: Music opens on its page.
    var wantAlbum by mutableStateOf<Album?>(null)
    var wantArtist by mutableStateOf<Artist?>(null)

    // Music's Search tab: what was typed, kept for coming back.
    var searchText by mutableStateOf("")

    // Its results (and the words they're for), the list's place, and what was picked, so coming
    // back from Now playing or an album lands on the same item. The pick becomes [searchBack] only
    // when the tab is left (a picked song loads with its row still showing).
    var searchResults: MusicResults? = null
    var searchResultsFor = ""
    val searchList = androidx.compose.foundation.lazy.LazyListState()
    var searchPicked: UUID? = null
    var searchBack by mutableStateOf<UUID?>(null)
}

/** A grid's loaded pages, kept while an album is open so Back returns to the same place. */
private class Paged<T>(
    val load: suspend (start: Int, count: Int) -> MusicPage<T>,
) {
    var items by mutableStateOf<List<T>>(emptyList())
    var total by mutableIntStateOf(-1)
    var failed by mutableStateOf(false)
    val grid = LazyGridState()
    private val lock = Mutex()

    suspend fun more() = through(items.size)

    /** Loads pages until item [i] is in (or the list ends): a letter's first item, far down. */
    suspend fun through(i: Int) =
        lock.withLock {
            while (items.size <= i && (total < 0 || items.size < total)) {
                // Far down (a letter jump): everything up to it in one go, not page after page.
                val page = attempt { load(items.size, maxOf(120, i + 1 - items.size)) }
                if (page == null) {
                    failed = items.isEmpty()
                    return@withLock
                }
                items = items + page.items
                total = page.total
                if (page.items.isEmpty()) return@withLock
            }
        }
}

/**
 * Music (Jellyfin's music libraries): tracks recently played, albums recently added or A–Z (with a
 * letter strip, as are album artists), and genres;
 * an album's tracks; an artist's or genre's albums; and Now playing with the queue. OK on a track
 * plays the album from there; holding OK (or Menu) on one: Play next or Add to queue.
 */
@Composable
fun MusicScreen(entry: FocusRequester) {
    var tab by remember { mutableStateOf(MusicTab.Played) }
    var album by remember { mutableStateOf<Album?>(null) }
    var artist by remember { mutableStateOf<Artist?>(null) }
    var genre by remember { mutableStateOf<Genre?>(null) }
    var nowPlaying by remember { mutableStateOf(false) }
    // What to put focus back on after Back (an album, artist or genre), and on which tab.
    var restore by remember { mutableStateOf<UUID?>(null) }

    val recent = remember { Paged { s, c -> Music.albums(newest = true, start = s, count = c) } }
    val albums = remember { Paged { s, c -> Music.albums(newest = false, start = s, count = c) } }
    val artists = remember { Paged { s, c -> Music.artists(s, c) } }
    var genres by remember { mutableStateOf<List<Genre>?>(null) }
    var played by remember { mutableStateOf<List<Track>?>(null) }
    var albumLetters by remember { mutableStateOf<List<String>>(emptyList()) }
    var artistLetters by remember { mutableStateOf<List<String>>(emptyList()) }
    // The letter strips' letters, ready before their tab opens (the server takes a few seconds).
    LaunchedEffect(Unit) { albumLetters = attempt { Music.albumLetters() } ?: emptyList() }
    LaunchedEffect(Unit) { artistLetters = attempt { Music.artistLetters() } ?: emptyList() }
    LaunchedEffect(Unit) {
        played = attempt { Music.recentlyPlayed(Jdvr.prefs.musicPlayedDays) } ?: emptyList()
        // Nothing played yet: open on what's new instead.
        if (played.isNullOrEmpty() && tab == MusicTab.Played) tab = MusicTab.Recent
    }

    DisposableEffect(nowPlaying) {
        MusicUi.nowPlayingOpen = nowPlaying
        onDispose { MusicUi.nowPlayingOpen = false }
    }
    LaunchedEffect(MusicUi.wantAlbum, MusicUi.wantArtist) {
        MusicUi.wantAlbum?.let {
            nowPlaying = false
            artist = null
            genre = null
            album = it
            MusicUi.wantAlbum = null
        }
        MusicUi.wantArtist?.let {
            nowPlaying = false
            album = null
            genre = null
            artist = it
            MusicUi.wantArtist = null
        }
    }
    LaunchedEffect(MusicUi.wantNowPlaying) {
        if (MusicUi.wantNowPlaying) {
            album = null
            artist = null
            genre = null
            nowPlaying = true
            MusicUi.wantNowPlaying = false
        }
    }

    when {
        nowPlaying -> {
            BackHandler { nowPlaying = false }
            NowPlaying(onOpenAlbum = { a ->
                nowPlaying = false
                album = a
            })
            return
        }

        album != null -> {
            val a = album!!
            BackHandler {
                restore = a.id
                album = null
            }
            AlbumPage(a, onOpenArtist = { ar ->
                album = null
                artist = ar
            }, onNowPlaying = { nowPlaying = true })
            return
        }

        artist != null -> {
            val ar = artist!!
            BackHandler {
                restore = ar.id
                artist = null
            }
            AlbumsPage(
                title = ar.name,
                subtitle = "Albums",
                artist = ar,
                load = { Music.albumsBy(ar.id) },
                shuffle = { Music.shuffled(artistId = ar.id) },
                onOpen = { album = it },
                onNowPlaying = { nowPlaying = true },
            )
            return
        }

        genre != null -> {
            val g = genre!!
            BackHandler {
                restore = g.id
                genre = null
            }
            AlbumsPage(
                title = g.name,
                subtitle = "Genre",
                load = { Music.albumsIn(g.id) },
                shuffle = { Music.shuffled(genreId = g.id) },
                onOpen = { album = it },
                onNowPlaying = { nowPlaying = true },
            )
            return
        }
    }

    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 20.dp, end = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Music", color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(end = 8.dp))
            MusicTab.entries.forEach { t ->
                Button(t.label, primary = t == tab, compact = true, modifier = if (t == MusicTab.entries.first() && !MusicPlayer.active) Modifier.focusRequester(entry) else Modifier) {
                    if (tab != t) restore = null
                    tab = t
                }
            }
            Box(Modifier.weight(1f))
            if (MusicPlayer.active) {
                Button("Now playing", compact = true, modifier = Modifier.focusRequester(entry)) { nowPlaying = true }
            }
        }
        Box(Modifier.height(10.dp))
        when (tab) {
            MusicTab.Played -> {
                // Opened again: what was played since.
                LaunchedEffect(Unit) { if (played != null) played = attempt { Music.recentlyPlayed(Jdvr.prefs.musicPlayedDays) } ?: played }
                PlayedList(played, onOpenAlbum = { album = it }, onNowPlaying = { nowPlaying = true })
            }
            MusicTab.Recent -> AlbumGrid(recent, restore, null) { album = it }
            MusicTab.Albums -> {
                LaunchedEffect(Unit) { if (albumLetters.isEmpty()) albumLetters = attempt { Music.albumLetters() } ?: emptyList() }
                AlbumGrid(albums, restore, albumLetters) { album = it }
            }
            MusicTab.Artists -> {
                LaunchedEffect(Unit) { if (artistLetters.isEmpty()) artistLetters = attempt { Music.artistLetters() } ?: emptyList() }
                ArtistGrid(artists, restore, artistLetters) { artist = it }
            }
            MusicTab.Genres -> {
                LaunchedEffect(Unit) { if (genres == null) genres = attempt { Music.genres() } ?: emptyList() }
                GenreGrid(genres, restore) { genre = it }
            }
            MusicTab.Search -> MusicSearchTab(onOpenAlbum = { album = it }, onOpenArtist = { artist = it }, onNowPlaying = { nowPlaying = true })
        }
    }
}

@Composable
private fun <T> PagedGrid(
    paged: Paged<T>,
    columns: Int,
    empty: String,
    restore: UUID?,
    // A–Z order: every item's letter, for the strip beside the grid (null: no strip).
    letters: List<String>?,
    idOf: (T) -> UUID,
    cell: @Composable (T, Modifier) -> Unit,
) {
    LaunchedEffect(paged) { if (paged.total < 0) paged.more() }
    when {
        paged.failed -> Text("Couldn't reach the server's music.", color = Jc.Muted, fontSize = 16.sp)
        paged.total < 0 -> Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
        paged.items.isEmpty() -> Text(empty, color = Jc.Muted, fontSize = 16.sp)
        else -> {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (restore == null) first.tryFocus() }
            val scope = rememberCoroutineScope()
            val strip = !letters.isNullOrEmpty()
            val firstOf = remember(letters) { buildMap { letters?.forEachIndexed { i, l -> putIfAbsent(l, i) } } }
            val letterReqs = remember { LETTERS.associateWith { FocusRequester() } }
            // The cards on screen, by index, to focus one after a jump.
            val itemReqs = remember { mutableMapOf<Int, FocusRequester>() }
            var focusedIndex by remember { mutableIntStateOf(0) }
            val currentLetter = letters?.getOrNull(focusedIndex)
            var jumpJob by remember { mutableStateOf<Job?>(null) }

            // Scrolls to the letter's first item; with [focus], puts the cursor on it.
            fun jump(
                letter: String,
                focus: Boolean,
            ) {
                val idx = firstOf[letter] ?: return
                jumpJob?.cancel()
                jumpJob =
                    scope.launch {
                        paged.through(idx + 30)
                        runCatching { paged.grid.scrollToItem(idx) }
                        if (focus) {
                            repeat(20) {
                                delay(40)
                                val r = itemReqs[idx] ?: return@repeat
                                if (r.tryFocus()) return@launch
                            }
                        }
                    }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (strip) {
                    LetterStrip(
                        present = firstOf.keys,
                        current = currentLetter,
                        reqs = letterReqs,
                        onPreview = { if (it != currentLetter) jump(it, focus = false) },
                        onEnter = { l ->
                            // Back to the card it came from when the letter hasn't changed.
                            val back = itemReqs[focusedIndex].takeIf { l == currentLetter }
                            if (back == null || !back.tryFocus()) jump(l, focus = true)
                        },
                    )
                }
                LazyVerticalGrid(
                    state = paged.grid,
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(top = 10.dp, bottom = 90.dp),
                ) {
                    itemsIndexed(paged.items, key = { _, it -> idOf(it) }) { i, it ->
                        if (i >= paged.items.size - 18) LaunchedEffect(paged.items.size) { paged.more() }
                        val me = remember { FocusRequester() }
                        DisposableEffect(i, me) {
                            itemReqs[i] = me
                            onDispose { if (itemReqs[i] === me) itemReqs.remove(i) }
                        }
                        LaunchedEffect(Unit) { if (idOf(it) == restore) me.tryFocus() }
                        val letter = letters?.getOrNull(i)
                        cell(
                            it,
                            (if (i == 0) Modifier.focusRequester(first) else Modifier)
                                .focusRequester(me)
                                .onFocusChanged { f -> if (f.isFocused) focusedIndex = i }
                                // First column: Left goes to this item's letter on the strip.
                                .then(
                                    if (strip && i % columns == 0 && letter != null) {
                                        Modifier.focusProperties { left = letterReqs[letter] ?: FocusRequester.Default }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    paged: Paged<Album>,
    restore: UUID?,
    letters: List<String>?,
    onOpen: (Album) -> Unit,
) = PagedGrid(paged, 6, "No albums in the music library.", restore, letters, { it.id }) { a, m -> AlbumCard(a, m) { onOpen(a) } }

@Composable
private fun ArtistGrid(
    paged: Paged<Artist>,
    restore: UUID?,
    letters: List<String>?,
    onOpen: (Artist) -> Unit,
) = PagedGrid(paged, 6, "No artists in the music library.", restore, letters, { it.id }) { a, m ->
    CoverCard(a.id, a.name, null, a.hasImage, m, round = true) { onOpen(a) }
}

@Composable
private fun GenreGrid(
    genres: List<Genre>?,
    restore: UUID?,
    onOpen: (Genre) -> Unit,
) {
    when {
        genres == null -> Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
        genres.isEmpty() -> Text("No genres in the music library.", color = Jc.Muted, fontSize = 16.sp)
        else -> {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { if (restore == null) first.tryFocus() }
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 90.dp),
            ) {
                itemsIndexed(genres, key = { _, g -> g.id }) { i, g ->
                    val me = remember { FocusRequester() }
                    LaunchedEffect(Unit) { if (g.id == restore) me.tryFocus() }
                    Surface(
                        onClick = { onOpen(g) },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).focusRequester(me).fillMaxWidth().height(64.dp),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                        colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel, focusedContainerColor = Jc.FocusFill),
                        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
                    ) {
                        Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                            Text(g.name, color = Jc.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Recently played: the tracks played last, latest first, with when. Play all / Shuffle play the list;
 * OK plays that track's album from it (Settings: or the list from it); holding OK: Play next, Add
 * to queue, Go to album.
 */
@Composable
private fun PlayedList(
    tracks: List<Track>?,
    onOpenAlbum: (Album) -> Unit,
    onNowPlaying: () -> Unit,
) {
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var refocus by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val list = tracks.orEmpty()
    val first = remember { FocusRequester() }
    val playAll = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tracks != null) { if (list.isNotEmpty()) first.tryFocus() }
    when {
        tracks == null -> Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
        list.isEmpty() -> Text("Nothing played yet. Tracks show here once they've played.", color = Jc.Muted, fontSize = 16.sp)
        else -> {
            Column {
                // Coming down from the tabs: Play all first.
                Row(
                    Modifier.focusRestorer(playAll).focusGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button("Play all", icon = ActionIcon.Play, compact = true, modifier = Modifier.focusRequester(playAll)) {
                        MusicPlayer.play(list)
                        onNowPlaying()
                    }
                    Button("Shuffle", icon = ActionIcon.Shuffle, compact = true) {
                        MusicPlayer.play(list.shuffled())
                        onNowPlaying()
                    }
                    Text(note ?: "${list.size} tracks, latest first" + playedSpan(list), color = if (note != null) Jc.Green else Jc.Muted, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp))
                }
                Box(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 90.dp)) {
                    itemsIndexed(list, key = { i, t -> "$i:${t.id}" }) { i, t ->
                        val me = remember { FocusRequester() }
                        LaunchedEffect(refocus) {
                            if (refocus == i) {
                                me.tryFocus()
                                refocus = null
                            }
                        }
                        PlayedRow(
                            t,
                            on = MusicPlayer.current?.id == t.id,
                            modifier =
                                (if (i == 0) Modifier.focusRequester(first).focusProperties { up = playAll } else Modifier)
                                    .focusRequester(me),
                            onHold = { menuFor = i },
                        ) {
                            if (Jdvr.prefs.musicPickPlays == "list") {
                                MusicPlayer.play(list, i)
                                onNowPlaying()
                            } else {
                                // Its album from this track (a single: more by the artist, or a mix).
                                scope.launch {
                                    val (tracks, at) = Music.around(t)
                                    MusicPlayer.play(tracks, at)
                                    onNowPlaying()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    menuFor?.let { i ->
        val t = list.getOrNull(i) ?: return@let
        MusicMenu(
            title = t.name,
            choices =
                listOfNotNull(
                    "Play next" to {
                        val was = MusicPlayer.active
                        MusicPlayer.playNext(listOf(t))
                        note = if (was) "${t.name} plays next." else "Playing ${t.name}."
                    },
                    "Add to queue" to {
                        val was = MusicPlayer.active
                        MusicPlayer.addToQueue(listOf(t))
                        note = if (was) "Added ${t.name} to the queue." else "Playing ${t.name}."
                    },
                    t.albumId?.let { id -> "Go to album" to { onOpenAlbum(Album(id, t.album.orEmpty(), t.artist, null, null, true)) } },
                ),
            onDismiss = {
                refocus = menuFor
                menuFor = null
            },
        )
    }
}

// " · last 2 weeks" when the list is that span (not the latest-50 stand-in nor "Everything").
private fun playedSpan(list: List<Track>): String {
    val days = Jdvr.prefs.musicPlayedDays
    if (days <= 0) return ""
    val since = java.time.LocalDateTime.now().minusDays(days.toLong())
    if (list.any { it.playedAt?.isAfter(since) != true }) return ""
    return when (days) {
        7 -> " · last week"
        14 -> " · last 2 weeks"
        30 -> " · last month"
        else -> " · last $days days"
    }
}

@Composable
private fun PlayedRow(
    track: Track,
    on: Boolean,
    modifier: Modifier,
    onHold: () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier = modifier.fillMaxWidth().onMenuKey(onHold),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(9.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel, focusedContainerColor = Jc.FocusFill),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(track.coverId, track.coverId != null, Modifier.size(36.dp).background(Jc.Panel2, RoundedCornerShape(5.dp)), 100)
            Text(
                (if (on) "▶ " else "") + track.name,
                color = if (on) Jc.Focus else Jc.Text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(340.dp),
            )
            Text(listOfNotNull(track.artist, track.album).joinToString(" · "), color = Jc.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(playedWhen(track.playedAt), color = Jc.Muted, fontSize = 13.sp)
            Text(trackTime(track.durationMs), color = Jc.Muted, fontSize = 13.sp, modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

// "Today 2:41 PM", "Yesterday 9:14 PM", "Thu 7:12 PM", "Nov 29" (the SDK gives the TV's local time).
private fun playedWhen(t: java.time.LocalDateTime?): String {
    if (t == null) return ""
    val days =
        java.time.temporal.ChronoUnit.DAYS
            .between(t.toLocalDate(), java.time.LocalDate.now())
    val clock = t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))
    return when {
        days <= 0L -> "Today $clock"
        days == 1L -> "Yesterday $clock"
        days < 7L -> t.format(java.time.format.DateTimeFormatter.ofPattern("EEE")) + " $clock"
        else -> t.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))
    }
}

@Composable
private fun AlbumCard(
    a: Album,
    modifier: Modifier,
    onClick: () -> Unit,
) = CoverCard(a.id, a.name, listOfNotNull(a.artist, a.year?.toString()).joinToString(" · "), a.hasCover, modifier, onClick = onClick)

/** A square cover (an artist's photo, round) with its name under it; a note where there's no picture. */
@Composable
private fun CoverCard(
    id: UUID,
    name: String,
    line: String?,
    hasImage: Boolean,
    modifier: Modifier,
    round: Boolean = false,
    onClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().aspectRatio(1f),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(if (round) 200.dp else 9.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel2, focusedContainerColor = Jc.Panel2),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Jc.Focus))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        ) {
            Cover(id, hasImage, Modifier.fillMaxSize())
        }
        Text(name, color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!line.isNullOrBlank()) Text(line, color = Jc.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Cover(
    id: UUID?,
    hasImage: Boolean,
    modifier: Modifier,
    size: Int = 400,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(Jc.Panel2), contentAlignment = Alignment.Center) {
        // Half the cover, at most 40 sp: a fixed 40 sp was cut off in a song row's small cover.
        val side = minOf(maxWidth, maxHeight)
        val note = if (side == androidx.compose.ui.unit.Dp.Infinity) 40.sp else with(androidx.compose.ui.platform.LocalDensity.current) { (side * 0.5f).toSp() }
        Text("♪", color = Jc.Muted, fontSize = if (note.value < 40f) note else 40.sp, lineHeight = if (note.value < 40f) note else 40.sp, maxLines = 1)
        if (id != null && hasImage) {
            AsyncImage(model = Music.coverUrl(id, size), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

internal fun trackTime(ms: Long?): String {
    if (ms == null || ms <= 0) return ""
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** An album: its cover and details, Play / Shuffle / Add to queue, and its tracks. */
@Composable
private fun AlbumPage(
    album: Album,
    onOpenArtist: (Artist) -> Unit,
    onNowPlaying: () -> Unit,
) {
    var tracks by remember(album.id) { mutableStateOf<List<Track>?>(null) }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    // The row the menu was opened on, to put focus back on when it closes.
    var refocus by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(album.id) { tracks = attempt { Music.tracks(album.id) } ?: emptyList() }
    val play = remember { FocusRequester() }
    LaunchedEffect(tracks != null) { if (tracks != null) play.tryFocus() }
    val list = tracks.orEmpty()
    val discs = list.mapNotNull { it.disc }.distinct().size > 1

    val fill = musicRowFill
    Box(Modifier.fillMaxSize()) {
    // "Various Artists" (and "Various", "VA") has a stock picture of headphones: a compilation gets
    // its own cover, blurred.
    val various = album.artist?.trim()?.lowercase()?.let { it.startsWith("various") || it == "va" } == true
    MusicBackdrop(album.id, album.artistId.takeUnless { various }, album.id.takeIf { album.hasCover })
    Row(Modifier.fillMaxSize().padding(start = 40.dp, top = 32.dp, end = 32.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
        Column(Modifier.width(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Cover(album.id, album.hasCover, Modifier.size(320.dp).background(Jc.Panel2, RoundedCornerShape(12.dp)), 640)
            Text(album.name, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            album.artist?.let { Text(it, color = Jc.Text, fontSize = 17.sp) }
            val total = list.sumOf { it.durationMs ?: 0L }
            Text(
                listOfNotNull(album.year?.toString(), tracks?.let { "${it.size} tracks" }, trackTime(total).takeIf { it.isNotEmpty() }).joinToString(" · "),
                color = Jc.Muted,
                fontSize = 15.sp,
            )
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button("Play", icon = ActionIcon.Play, primary = true, modifier = Modifier.focusRequester(play)) {
                    MusicPlayer.play(list)
                    onNowPlaying()
                }
                Button("Shuffle", icon = ActionIcon.Shuffle) {
                    MusicPlayer.play(list.shuffled())
                    onNowPlaying()
                }
                Button("Add to queue") {
                    val was = MusicPlayer.active
                    MusicPlayer.addToQueue(list)
                    note = if (was) "Added ${list.size} tracks to the queue." else "Playing ${album.name}."
                }
                val artistId = album.artistId
                if (artistId != null && album.artist != null) {
                    Button("More by ${album.artist}") { onOpenArtist(Artist(artistId, album.artist, true)) }
                }
            }
            note?.let { Text(it, color = Jc.Green, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp)) }
            Box(Modifier.height(12.dp))
            when {
                tracks == null -> Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
                list.isEmpty() -> Text("No tracks found in this album.", color = Jc.Muted, fontSize = 16.sp)
                else -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 90.dp)) {
                        itemsIndexed(list, key = { _, t -> t.id }) { i, t ->
                            if (discs && (i == 0 || list[i - 1].disc != t.disc)) {
                                Text("Disc ${t.disc}", color = Jc.Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = if (i == 0) 0.dp else 10.dp, bottom = 2.dp))
                            }
                            val me = remember { FocusRequester() }
                            LaunchedEffect(refocus) {
                                if (refocus == i) {
                                    me.tryFocus()
                                    refocus = null
                                }
                            }
                            TrackRow(
                                number = t.number?.toString() ?: "${i + 1}",
                                track = t,
                                showArtist = t.artist != null && t.artist != album.artist,
                                on = MusicPlayer.current?.id == t.id,
                                fill = fill,
                                modifier = Modifier.focusRequester(me),
                                onHold = { menuFor = i },
                            ) {
                                MusicPlayer.play(list, i)
                                onNowPlaying()
                            }
                        }
                    }
                }
            }
        }
    }
    }
    menuFor?.let { i ->
        val t = list.getOrNull(i) ?: return@let
        MusicMenu(
            title = t.name,
            choices =
                listOf(
                    "Play next" to {
                        val was = MusicPlayer.active
                        MusicPlayer.playNext(listOf(t))
                        note = if (was) "${t.name} plays next." else "Playing ${t.name}."
                    },
                    "Add to queue" to {
                        val was = MusicPlayer.active
                        MusicPlayer.addToQueue(listOf(t))
                        note = if (was) "Added ${t.name} to the queue." else "Playing ${t.name}."
                    },
                    "Play from here" to {
                        MusicPlayer.play(list, i)
                        onNowPlaying()
                    },
                ),
            onDismiss = {
                refocus = menuFor
                menuFor = null
            },
        )
    }
}

@Composable
private fun TrackRow(
    number: String,
    track: Track,
    showArtist: Boolean,
    on: Boolean,
    modifier: Modifier = Modifier,
    // Over a background picture: see-through dark rows.
    fill: Color = Color.Transparent,
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier = modifier.fillMaxWidth().then(onHold?.let { Modifier.onMenuKey(it) } ?: Modifier),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = fill, focusedContainerColor = Jc.FocusFill),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Jc.Focus))),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (on) "▶" else number, color = if (on) Jc.Focus else Jc.Muted, fontSize = 15.sp, modifier = Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text(track.name, color = if (on) Jc.Focus else Jc.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showArtist) Text(track.artist.orEmpty(), color = Jc.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(trackTime(track.durationMs), color = Jc.Muted, fontSize = 15.sp)
        }
    }
}

/** An artist's or a genre's albums, with Shuffle for all their tracks. */
@Composable
private fun AlbumsPage(
    title: String,
    subtitle: String,
    // An artist's page: their fanart behind and their name logo for the title.
    artist: Artist? = null,
    load: suspend () -> List<Album>,
    shuffle: suspend () -> List<Track>,
    onOpen: (Album) -> Unit,
    onNowPlaying: () -> Unit,
) {
    var albums by remember(title) { mutableStateOf<List<Album>?>(null) }
    var restore by remember { mutableStateOf<UUID?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(title) { albums = attempt { load() } ?: emptyList() }
    val shuffleReq = remember { FocusRequester() }
    LaunchedEffect(albums != null) { if (albums != null && restore == null) shuffleReq.tryFocus() }
    // The artist's name logo, shown in place of the title once it has loaded (most artists have none).
    val context = androidx.compose.ui.platform.LocalContext.current
    var logoOk by remember(artist?.id) { mutableStateOf(false) }
    val logo = artist?.let { Music.logoUrl(it.id) }
    LaunchedEffect(logo) {
        if (logo != null && Jdvr.prefs.musicBackgrounds == "fanart") {
            val r = context.imageLoader.execute(coil3.request.ImageRequest.Builder(context).data(logo).build())
            logoOk = r is coil3.request.SuccessResult
        }
    }
    Box(Modifier.fillMaxSize()) {
    if (artist != null) {
        // Their photo blurred when there's no fanart, else the first album's cover.
        val cover = if (artist.hasImage) artist.id else albums?.firstOrNull { it.hasCover }?.id
        MusicBackdrop(artist.id, artist.id, cover)
    }
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 20.dp, end = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (artist != null) "ARTIST" else subtitle.uppercase(), color = Jc.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                if (logoOk && logo != null) {
                    AsyncImage(model = logo, contentDescription = title, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, modifier = Modifier.padding(top = 4.dp).height(96.dp).width(420.dp))
                } else {
                    Text(title, color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            note?.let { Text(it, color = Jc.Muted, fontSize = 15.sp) }
            Button("Shuffle", icon = ActionIcon.Shuffle, primary = true, modifier = Modifier.focusRequester(shuffleReq)) {
                note = "Shuffling…"
                scope.launch {
                    val t = attempt { shuffle() }.orEmpty()
                    if (t.isEmpty()) {
                        note = "Couldn't get the tracks."
                    } else {
                        note = null
                        MusicPlayer.play(t)
                        onNowPlaying()
                    }
                }
            }
        }
        Box(Modifier.height(10.dp))
        val list = albums
        when {
            list == null -> Text("Loading…", color = Jc.Muted, fontSize = 16.sp)
            list.isEmpty() -> Text("No albums here.", color = Jc.Muted, fontSize = 16.sp)
            else -> {
                val grid = rememberLazyGridState()
                LazyVerticalGrid(
                    state = grid,
                    columns = GridCells.Fixed(6),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(top = 10.dp, bottom = 90.dp),
                ) {
                    itemsIndexed(list, key = { _, a -> a.id }) { _, a ->
                        AlbumCard(a, Modifier) {
                            restore = a.id
                            onOpen(a)
                        }
                    }
                }
            }
        }
    }
    }
}

/** Now playing: the cover, the track and where it is, the controls, and the queue beside them. */
@Composable
private fun NowPlaying(onOpenAlbum: (Album) -> Unit) {
    val t = MusicPlayer.current
    val playReq = remember { FocusRequester() }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    // The row the menu was opened on, to put focus back on when it closes.
    var refocus by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { playReq.tryFocus() }
    if (t == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Nothing playing. Pick an album or a track in Music.", color = Jc.Muted, fontSize = 18.sp)
        }
        return
    }
    val fill = musicRowFill
    Box(Modifier.fillMaxSize()) {
    // The artist playing (a compilation's own singer); the picture changes with them, not every track.
    MusicBackdrop(t.artistId ?: t.albumId, t.artistId, t.coverId)
    Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 32.dp, end = 32.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.width(500.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Cover(t.coverId, t.coverId != null, Modifier.size(228.dp).background(Jc.Panel2, RoundedCornerShape(14.dp)), 600)
            Text(t.name, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(t.artist, t.album).joinToString(" · "), color = Jc.Text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val f = if (MusicPlayer.durationMs > 0) (MusicPlayer.positionMs.toFloat() / MusicPlayer.durationMs).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(6.dp).background(Jc.Line, RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Jc.Text, RoundedCornerShape(3.dp)))
            }
            Row {
                Text(trackTime(MusicPlayer.positionMs).ifEmpty { "0:00" }, color = Jc.Muted, fontSize = 14.sp)
                Box(Modifier.weight(1f))
                Text(if (MusicPlayer.buffering) "Loading…" else trackTime(MusicPlayer.durationMs), color = Jc.Muted, fontSize = 14.sp)
            }
            PlayerControls(Modifier.focusRequester(playReq))
            MusicPlayer.problem?.let { Text(it, color = Jc.Amber, fontSize = 15.sp) }
            val albumId = t.albumId
            if (albumId != null && t.album != null) {
                Button("Go to album", compact = true) { onOpenAlbum(Album(albumId, t.album, t.artist, null, null, true)) }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val q = MusicPlayer.queue
            val i = MusicPlayer.index
            Text("UP NEXT · ${(q.size - i - 1).coerceAtLeast(0)} more", color = Jc.Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            Box(Modifier.height(8.dp))
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = i.coerceAtLeast(0))
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
                itemsIndexed(q, key = { j, it -> "$j:${it.id}" }) { j, it ->
                    val me = remember { FocusRequester() }
                    LaunchedEffect(refocus) {
                        if (refocus != null && j == refocus!!.coerceAtMost(q.lastIndex)) {
                            me.tryFocus()
                            refocus = null
                        }
                    }
                    TrackRow(
                        number = "${j + 1}",
                        track = it,
                        showArtist = true,
                        on = j == i,
                        fill = fill,
                        modifier = Modifier.focusRequester(me),
                        onHold = { menuFor = j },
                    ) { MusicPlayer.jumpTo(j) }
                }
            }
        }
    }
    }
    menuFor?.let { j ->
        val it = MusicPlayer.queue.getOrNull(j) ?: return@let
        MusicMenu(
            title = it.name,
            choices =
                listOf(
                    "Play now" to { MusicPlayer.jumpTo(j) },
                    "Remove from the queue" to { MusicPlayer.remove(j) },
                    "Clear the queue" to { MusicPlayer.clear() },
                ),
            onDismiss = {
                refocus = menuFor
                menuFor = null
            },
        )
    }
}

/** Holding OK on a track: a short menu over the screen; Back closes it. */
@Composable
internal fun MusicMenu(
    title: String,
    choices: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }
    DisposableEffect(Unit) {
        MusicUi.menuOpen = true
        onDispose { MusicUi.menuOpen = false }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryFocus() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(420.dp).background(Jc.Sheet, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = Jc.Title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
            androidx.compose.runtime.CompositionLocalProvider(LocalWideButtons provides true) {
                choices.forEachIndexed { i, (label, act) ->
                    Button(label, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) {
                        act()
                        onDismiss()
                    }
                }
            }
        }
    }
}

/**
 * The music while it plays and you're elsewhere in JDVR: a small card in the bottom corner with
 * the cover, track and artist. It takes no focus; Music › Now playing has the controls, and the
 * remote's play/pause works anywhere.
 */
@Composable
fun MiniPlayer(modifier: Modifier = Modifier) {
    val t = MusicPlayer.current ?: return
    Row(
        modifier.width(380.dp).background(Jc.Sheet.copy(alpha = 0.94f), RoundedCornerShape(12.dp)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cover(t.coverId, t.coverId != null, Modifier.size(48.dp).background(Jc.Panel2, RoundedCornerShape(6.dp)), 120)
        Column(Modifier.weight(1f)) {
            Text(t.name, color = Jc.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artist.orEmpty(), color = Jc.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val f = if (MusicPlayer.durationMs > 0) (MusicPlayer.positionMs.toFloat() / MusicPlayer.durationMs).coerceIn(0f, 1f) else 0f
            Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(3.dp).background(Jc.Line, RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(Jc.Text, RoundedCornerShape(2.dp)))
            }
        }
        Text(if (MusicPlayer.playing) "❚❚" else "▶", color = Jc.Text, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

/**
 * A music search's results, as rows of a list (Music's Search tab, and the main Search under the
 * movies and shows): album artists and albums in rows of covers, then songs.
 */
internal fun LazyListScope.musicResults(
    r: MusicResults,
    maxSongs: Int,
    songModifier: Modifier = Modifier,
    // An item to put focus back on (coming back to these results), and what to do once it has it.
    back: UUID? = null,
    onBack: () -> Unit = {},
    // Put on the first result (the first artist, else album, else song): ▼ from the search box goes there.
    first: FocusRequester? = null,
    onArtist: (Artist) -> Unit,
    onAlbum: (Album) -> Unit,
    onSong: (Track) -> Unit,
    onSongHold: (Track) -> Unit,
) {
    if (r.artists.isNotEmpty()) {
        item { ResultHeading("Artists", r.artists.size) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)) {
                itemsIndexed(r.artists, key = { _, a -> a.id }) { i, a ->
                    val m = Modifier.backHere(a.id, back, onBack).rowEnd(i == r.artists.lastIndex).firstOf(first, i == 0)
                    Box(Modifier.width(112.dp)) { CoverCard(a.id, a.name, null, a.hasImage, m, round = true) { onArtist(a) } }
                }
            }
        }
    }
    if (r.albums.isNotEmpty()) {
        item { ResultHeading("Albums", r.albums.size) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)) {
                itemsIndexed(r.albums, key = { _, a -> a.id }) { i, a ->
                    val m = Modifier.backHere(a.id, back, onBack).rowEnd(i == r.albums.lastIndex).firstOf(first, i == 0 && r.artists.isEmpty())
                    Box(Modifier.width(112.dp)) { AlbumCard(a, m) { onAlbum(a) } }
                }
            }
        }
    }
    if (r.songs.isNotEmpty()) {
        item { ResultHeading("Songs", r.songs.size) }
        itemsIndexed(r.songs.take(maxSongs), key = { _, t -> "song:${t.id}" }) { i, t ->
            val m = songModifier.backHere(t.id, back, onBack).firstOf(first, i == 0 && r.artists.isEmpty() && r.albums.isEmpty())
            PlayedRow(t, on = MusicPlayer.current?.id == t.id, modifier = m, onHold = { onSongHold(t) }) { onSong(t) }
        }
    }
}

/** The last card in a row: ► stays on it (it went up to the nearest tab). */
internal fun Modifier.rowEnd(last: Boolean): Modifier = if (last) focusProperties { right = FocusRequester.Cancel } else this

private fun Modifier.firstOf(
    first: FocusRequester?,
    isFirst: Boolean,
): Modifier = if (first != null && isFirst) focusRequester(first) else this

/** Focus on this item when it's the one to come back to ([back]). */
@Composable
private fun Modifier.backHere(
    id: UUID,
    back: UUID?,
    onBack: () -> Unit,
): Modifier {
    // Always on (adding it only when needed, then taking it off, rebuilt the row and lost focus).
    val me = remember { FocusRequester() }
    LaunchedEffect(back) {
        if (back == id && me.focusSoon()) onBack()
    }
    return focusRequester(me)
}

@Composable
private fun ResultHeading(
    title: String,
    count: Int,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
        Text(title, color = Jc.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("$count", color = Jc.Muted, fontSize = 13.sp)
    }
}

/** A song picked from search results: its album from that song (a single: more by the artist). */
internal suspend fun playFromSearch(t: Track) {
    val (tracks, at) = Music.around(t)
    MusicPlayer.play(tracks, at)
}

/** Holding OK on a song in search results: Play next, Add to queue, Go to album. */
@Composable
internal fun SongMenu(
    t: Track,
    onOpenAlbum: (Album) -> Unit,
    onNote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    MusicMenu(
        title = t.name,
        choices =
            listOfNotNull(
                "Play next" to {
                    val was = MusicPlayer.active
                    MusicPlayer.playNext(listOf(t))
                    onNote(if (was) "${t.name} plays next." else "Playing ${t.name}.")
                },
                "Add to queue" to {
                    val was = MusicPlayer.active
                    MusicPlayer.addToQueue(listOf(t))
                    onNote(if (was) "Added ${t.name} to the queue." else "Playing ${t.name}.")
                },
                t.albumId?.let { id -> "Go to album" to { onOpenAlbum(Album(id, t.album.orEmpty(), t.artist, null, null, true)) } },
            ),
        onDismiss = onDismiss,
    )
}

/** Music's Search tab: music only (artists, albums, songs), so a song never comes back mixed with a movie. */
@Composable
private fun MusicSearchTab(
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onNowPlaying: () -> Unit,
) {
    val text = MusicUi.searchText
    val firstResult = remember { FocusRequester() }
    var results by remember { mutableStateOf(MusicUi.searchResults.takeIf { MusicUi.searchResultsFor == text.trim() }) }
    var searching by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Track?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        onDispose {
            MusicUi.searchBack = MusicUi.searchPicked
            MusicUi.searchPicked = null
        }
    }
    LaunchedEffect(text) {
        val q = text.trim()
        if (q.length < 2) {
            results = null
            return@LaunchedEffect
        }
        // Back from Now playing or an album: the same results, no new search.
        if (results != null && MusicUi.searchResultsFor == q) return@LaunchedEffect
        delay(400)
        searching = true
        // New results: nothing to come back to in them (focus stays where the typing is).
        MusicUi.searchPicked = null
        MusicUi.searchBack = null
        results = attempt { Music.search(q) } ?: MusicResults(emptyList(), emptyList(), emptyList())
        MusicUi.searchResults = results
        MusicUi.searchResultsFor = q
        MusicUi.searchList.scrollToItem(0)
        searching = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MusicSearchField(text, "An artist, album or song", Modifier.width(560.dp), down = firstResult) { MusicUi.searchText = it }
            val r = results
            Text(
                note ?: when {
                    text.trim().length < 2 -> "Type at least two letters."
                    searching || r == null -> "Searching…"
                    r.isEmpty -> "Nothing in the music for \"${text.trim()}\"."
                    else -> ""
                },
                color = if (note != null) Jc.Green else Jc.Muted,
                fontSize = 15.sp,
            )
        }
        val r = results
        if (r != null && !r.isEmpty) {
            LazyColumn(state = MusicUi.searchList, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 90.dp)) {
                musicResults(
                    r,
                    maxSongs = 40,
                    back = MusicUi.searchBack,
                    onBack = { MusicUi.searchBack = null },
                    first = firstResult,
                    onArtist = {
                        MusicUi.searchPicked = it.id
                        onOpenArtist(it)
                    },
                    onAlbum = {
                        MusicUi.searchPicked = it.id
                        onOpenAlbum(it)
                    },
                    onSong = { t ->
                        MusicUi.searchPicked = t.id
                        scope.launch {
                            playFromSearch(t)
                            onNowPlaying()
                        }
                    },
                    onSongHold = { menuFor = it },
                )
            }
        }
    }
    menuFor?.let { t -> SongMenu(t, onOpenAlbum, onNote = { note = it }, onDismiss = { menuFor = null }) }
}
