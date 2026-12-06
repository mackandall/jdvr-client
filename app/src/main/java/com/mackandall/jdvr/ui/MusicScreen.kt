package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.focus.focusRequester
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
import com.mackandall.jdvr.data.Album
import com.mackandall.jdvr.data.Artist
import com.mackandall.jdvr.data.Genre
import com.mackandall.jdvr.data.Music
import com.mackandall.jdvr.data.MusicPage
import com.mackandall.jdvr.data.Track
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.player.MusicPlayer
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

private enum class MusicTab(
    val label: String,
) {
    Recent("Recently added"),
    Albums("Albums"),
    Artists("Artists"),
    Genres("Genres"),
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

    suspend fun more() =
        lock.withLock {
            if (total >= 0 && items.size >= total) return@withLock
            val page = attempt { load(items.size, 120) }
            if (page == null) {
                failed = items.isEmpty()
                return@withLock
            }
            items = items + page.items
            total = page.total
        }
}

/**
 * Music (Jellyfin's music libraries): albums recently added or A–Z, album artists and genres;
 * an album's tracks; an artist's or genre's albums; and Now playing with the queue. OK on a track
 * plays the album from there; holding OK (or Menu) on one: Play next or Add to queue.
 */
@Composable
fun MusicScreen(entry: FocusRequester) {
    var tab by remember { mutableStateOf(MusicTab.Recent) }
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

    DisposableEffect(nowPlaying) {
        MusicUi.nowPlayingOpen = nowPlaying
        onDispose { MusicUi.nowPlayingOpen = false }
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
                Button(t.label, primary = t == tab, compact = true, modifier = if (t == MusicTab.Recent && !MusicPlayer.active) Modifier.focusRequester(entry) else Modifier) {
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
            MusicTab.Recent -> AlbumGrid(recent, restore) { album = it }
            MusicTab.Albums -> AlbumGrid(albums, restore) { album = it }
            MusicTab.Artists -> ArtistGrid(artists, restore) { artist = it }
            MusicTab.Genres -> {
                LaunchedEffect(Unit) { if (genres == null) genres = attempt { Music.genres() } ?: emptyList() }
                GenreGrid(genres, restore) { genre = it }
            }
        }
    }
}

@Composable
private fun <T> PagedGrid(
    paged: Paged<T>,
    columns: Int,
    empty: String,
    restore: UUID?,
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
                    LaunchedEffect(Unit) { if (idOf(it) == restore) me.tryFocus() }
                    cell(it, (if (i == 0) Modifier.focusRequester(first) else Modifier).focusRequester(me))
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    paged: Paged<Album>,
    restore: UUID?,
    onOpen: (Album) -> Unit,
) = PagedGrid(paged, 6, "No albums in the music library.", restore, { it.id }) { a, m -> AlbumCard(a, m) { onOpen(a) } }

@Composable
private fun ArtistGrid(
    paged: Paged<Artist>,
    restore: UUID?,
    onOpen: (Artist) -> Unit,
) = PagedGrid(paged, 6, "No artists in the music library.", restore, { it.id }) { a, m ->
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
    Box(modifier.background(Jc.Panel2), contentAlignment = Alignment.Center) {
        Text("♪", color = Jc.Muted, fontSize = 40.sp)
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
                Button("Play", primary = true, modifier = Modifier.focusRequester(play)) {
                    MusicPlayer.play(list)
                    onNowPlaying()
                }
                Button("Shuffle") {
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
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onHold,
        modifier = modifier.fillMaxWidth().then(onHold?.let { Modifier.onMenuKey(it) } ?: Modifier),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Jc.FocusFill),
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
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 20.dp, end = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text(subtitle.uppercase(), color = Jc.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                Text(title, color = Jc.Title, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            note?.let { Text(it, color = Jc.Muted, fontSize = 15.sp) }
            Button("Shuffle", primary = true, modifier = Modifier.focusRequester(shuffleReq)) {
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
    Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 32.dp, end = 32.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.width(470.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Cover(t.coverId, t.coverId != null, Modifier.size(260.dp).background(Jc.Panel2, RoundedCornerShape(14.dp)), 600)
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button("Previous") { MusicPlayer.previous() }
                Button("−10 s") { MusicPlayer.seekBy(-10_000) }
                Button(if (MusicPlayer.playing) "Pause" else "Play", primary = true, modifier = Modifier.focusRequester(playReq)) { MusicPlayer.toggle() }
                Button("+30 s") { MusicPlayer.seekBy(30_000) }
                Button("Next") { MusicPlayer.next() }
            }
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
                        modifier = Modifier.focusRequester(me),
                        onHold = { menuFor = j },
                    ) { MusicPlayer.jumpTo(j) }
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
private fun MusicMenu(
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
