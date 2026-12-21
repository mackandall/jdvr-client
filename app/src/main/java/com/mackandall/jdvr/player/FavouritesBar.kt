package com.mackandall.jdvr.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mackandall.jdvr.data.Channel
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Prefs
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.ui.Jc
import com.mackandall.jdvr.ui.overlay
import com.mackandall.jdvr.ui.seeThrough
import com.mackandall.jdvr.ui.time
import com.mackandall.jdvr.ui.tryFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID
import android.view.KeyEvent as AndroidKeyEvent

// Untouched this long, the bar tucks away again.
private const val IDLE_MS = 20_000L

/** One place on the bar: a channel, or the last one, which adds or takes out the channel playing. */
private sealed interface BarTile {
    data class Fav(
        val channel: Channel,
    ) : BarTile

    data object Edit : BarTile
}

/**
 * The favourites bar (Channels DVR's): a row across the top of live TV with each favourite
 * channel's logo and what's on now. ◀▶ move, OK watches, ▲ changes between favourites and recent
 * channels (kept), ▼ or Back close; the last place adds the channel playing to the favourites or takes it out (Menu or Info on a channel takes that one
 * out). No favourites yet: the recent channels, if Settings › Live TV says so.
 */
@Composable
internal fun FavouritesBar(
    currentChannelId: UUID,
    // The guide's channels: the current one's name, and the recent ones with what's on now.
    channels: List<Channel>,
    onWatch: (UUID) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var favourites by remember { mutableStateOf<List<Channel>?>(null) }
    var canChange by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var index by remember { mutableIntStateOf(-1) }
    var note by remember { mutableStateOf<String?>(null) }
    var lastKeyAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val listState = rememberLazyListState()

    LaunchedEffect(reload) {
        canChange = attempt { Jdvr.backend.canChangeFavourites() } ?: false
        favourites = attempt { Jdvr.backend.favouriteChannels() } ?: emptyList()
    }
    LaunchedEffect(Unit) { focus.tryFocus() }
    LaunchedEffect(lastKeyAt) {
        delay(IDLE_MS)
        onClose()
    }
    LaunchedEffect(note) {
        if (note == null) return@LaunchedEffect
        delay(6000)
        note = null
    }

    val favs = favourites
    val recent =
        remember(channels) {
            Jdvr.session.recentChannels
                .mapNotNull { id -> channels.firstOrNull { it.id.toString() == id } }
                .filter { it.id != currentChannelId }
                .take(8)
        }
    // ▲ in the bar: recent channels or favourites (null: as left last time, else recent while there are no favourites).
    var picked by remember { mutableStateOf<Boolean?>(null) }
    val showingRecent =
        picked ?: (
            recent.isNotEmpty() &&
                (Jdvr.prefs.favouritesBarRecent || (favs != null && favs.isEmpty() && Jdvr.prefs.favouritesFallback == Prefs.RECENT))
        )
    val shown = if (showingRecent) recent else favs.orEmpty()
    val tiles: List<BarTile> = shown.map { BarTile.Fav(it) } + BarTile.Edit
    val current = channels.firstOrNull { it.id == currentChannelId } ?: favs?.firstOrNull { it.id == currentChannelId }
    val isFavourite = favs?.any { it.id == currentChannelId } == true

    // Opening: on the channel playing when it's a favourite, else the first.
    LaunchedEffect(favs != null, showingRecent) {
        if (favs == null) return@LaunchedEffect
        index = shown.indexOfFirst { it.id == currentChannelId }.coerceAtLeast(0)
    }
    LaunchedEffect(index) { if (index >= 0) listState.animateScrollToItem((index - 2).coerceAtLeast(0)) }
    // One taken out: stay on the bar.
    LaunchedEffect(tiles.size) { if (index > tiles.lastIndex) index = tiles.lastIndex }

    fun change(
        channel: Channel,
        favourite: Boolean,
    ) {
        scope.launch {
            val done = attempt { Jdvr.backend.setFavouriteChannel(channel.id, favourite) } != null
            note =
                when {
                    !done -> "Couldn't change the favourites"
                    favourite -> "${channel.name} added to the favourites"
                    else -> "${channel.name} taken out of the favourites"
                }
            if (done) reload++
        }
    }

    fun edit() {
        val ch = current ?: return
        if (!canChange) {
            note = howToAdd()
            return
        }
        change(ch, !isFavourite)
    }

    Column(
        modifier
            .fillMaxWidth()
            .background(Jc.Ink.overlay(0.86f))
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                lastKeyAt = System.currentTimeMillis()
                when (e.key.nativeKeyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> index = (index - 1).coerceAtLeast(0)
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> index = (index + 1).coerceAtMost(tiles.lastIndex)
                    // Not while held: the ▲ that opened the bar repeats.
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            val to = !showingRecent
                            picked = to
                            Jdvr.prefs.changeFavouritesBarRecent(to)
                        }
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> onClose()
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER -> {
                        when (val t = tiles.getOrNull(index)) {
                            is BarTile.Fav -> if (t.channel.id == currentChannelId) onClose() else onWatch(t.channel.id)
                            BarTile.Edit -> edit()
                            null -> {}
                        }
                    }

                    AndroidKeyEvent.KEYCODE_MENU, AndroidKeyEvent.KEYCODE_INFO -> {
                        val t = tiles.getOrNull(index) as? BarTile.Fav
                        if (t != null && !showingRecent) {
                            if (canChange) change(t.channel, false) else note = howToAdd()
                        }
                    }

                    else -> return@onKeyEvent false
                }
                true
            }.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("Favourites" to !showingRecent, "Recent" to showingRecent).forEach { (name, on) ->
                Text(name, color = if (on) Jc.Text else Jc.Muted, fontSize = if (on) 20.sp else 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
            val hint =
                when {
                    favs == null -> "Loading…"
                    showingRecent && shown.isEmpty() -> "No recent channels yet · ▲ favourites · ▼ close"
                    showingRecent -> "OK watch · ▲ favourites · ▼ close"
                    shown.isEmpty() -> "No favourites yet · ▲ recent channels · ▼ close"
                    canChange -> "OK watch · Menu take out · ▲ recent channels · ▼ close"
                    else -> "OK watch · ▲ recent channels · ▼ close"
                }
            Text(note ?: hint, color = if (note != null) Jc.Text else Jc.Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(tiles) { i, t ->
                val on = i == index
                when (t) {
                    is BarTile.Fav -> FavouriteTile(t.channel, on, playing = t.channel.id == currentChannelId)
                    BarTile.Edit ->
                        EditTile(
                            label =
                                when {
                                    current == null -> "This channel"
                                    !canChange -> "How to add favourites"
                                    isFavourite -> "★ Take out ${current.name}"
                                    else -> "☆ Add ${current.name}"
                                },
                            on = on,
                        )
                }
            }
        }
    }
}

// What to do on a server where this app can't change the favourites (NextPVR without settings for the PIN).
private fun howToAdd(): String =
    "Add channels to the “${Jdvr.prefs.favouritesGroup}” group in NextPVR's web page (channel groups), " +
        "or let PIN sign-ins change settings (Settings › Live TV says how)."

private val TileShape = RoundedCornerShape(8.dp)

@Composable
private fun FavouriteTile(
    channel: Channel,
    on: Boolean,
    playing: Boolean,
) {
    Column(
        Modifier
            .width(176.dp)
            .background(if (on) Jc.FocusFill else Jc.Panel.seeThrough(0.9f), TileShape)
            .then(if (on) Modifier.border(2.dp, Jc.Focus, TileShape) else Modifier)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(54.dp).background(Jc.Panel2, RoundedCornerShape(6.dp)).padding(6.dp), contentAlignment = Alignment.Center) {
            if (channel.logoUrl != null) {
                AsyncImage(model = channel.logoUrl, contentDescription = channel.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                Text(channel.name, color = Jc.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(channel.number, color = Jc.Muted, fontSize = 12.sp)
            Text(channel.name, color = Jc.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (playing) Text("▶", color = Jc.Focus, fontSize = 11.sp)
        }
        val now = channel.now
        Text(now?.name ?: "No guide data", color = Jc.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // How far into what's on now.
        val t = LocalDateTime.now()
        val frac =
            now?.let {
                val total = Duration.between(it.start, it.end).toMinutes().coerceAtLeast(1)
                Duration.between(it.start, t).toMinutes().coerceIn(0, total).toFloat() / total
            }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f).height(3.dp).background(Jc.Line, RoundedCornerShape(2.dp))) {
                if (frac != null) Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Jc.Focus, RoundedCornerShape(2.dp)))
            }
            now?.let { Text("to " + it.end.time(), color = Jc.Muted, fontSize = 11.sp, maxLines = 1) }
        }
    }
}

@Composable
private fun EditTile(
    label: String,
    on: Boolean,
) {
    Box(
        Modifier
            .width(176.dp)
            .height(124.dp)
            .background(if (on) Jc.FocusFill else Jc.Panel.seeThrough(0.6f), TileShape)
            .then(if (on) Modifier.border(2.dp, Jc.Focus, TileShape) else Modifier.border(1.dp, Jc.Line, TileShape))
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
