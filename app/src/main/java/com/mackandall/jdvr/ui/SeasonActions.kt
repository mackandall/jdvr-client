package com.mackandall.jdvr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.CommercialBadge
import com.mackandall.jdvr.data.plain
import com.mackandall.jdvr.data.attempt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Hold OK (or Menu) on a season: play its first unwatched episode or shuffle it, mark it all
 * watched or unwatched, Comskip on every episode (scan the ones without commercial marks, re-scan
 * all, remove them all), and, for recordings, delete the season. Those that change something for
 * every episode ask for a second press. [episodes] are the season's; [recordings] says whether
 * they are recordings (only those can be deleted here). [onChanged] follows a change the page
 * should show.
 */
@Composable
fun SeasonActions(
    show: String,
    season: String,
    episodes: List<EpisodeEntry>,
    recordings: Boolean,
    onPlay: (EpisodeEntry) -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val eps = remember(episodes) { episodes.sortedWith(compareBy<EpisodeEntry>({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }, { it.recordedAt })) }
    val rights = deviceRights()
    val edit = editPermission()
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var watched by remember(eps) { mutableStateOf(eps.filter { it.played }.map { it.id }.toSet()) }
    // Comskip's state of each episode ("found", "none", "scanning", "failed"…), asked for on opening.
    var badges by remember(eps) { mutableStateOf<Map<String, CommercialBadge>?>(null) }
    var badgeCheck by remember { mutableStateOf(0) }
    LaunchedEffect(eps, badgeCheck, edit != null) {
        if (edit == null) return@LaunchedEffect
        badges = attempt { Jdvr.backend.commercialBadges(eps.map { it.id }) } ?: emptyMap()
    }
    val confirmWatched = rememberConfirm<Unit>(eps.map { it.id })
    val confirmRescan = rememberConfirm<Unit>(eps.map { it.id })
    val confirmRemove = rememberConfirm<Unit>(eps.map { it.id })
    val confirmDelete = rememberConfirm<Unit>(eps.map { it.id })
    val trashDays = rememberTrashDays()
    var okFresh by remember { mutableStateOf(false) }
    var firstFocused by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(note) {
        if (note != null) {
            delay(6000)
            note = null
        }
    }

    fun plural(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"

    // Runs [act] on each episode in turn, saying how far it got; [done] gets how many worked.
    fun eachEpisode(
        label: String,
        list: List<EpisodeEntry>,
        act: suspend (EpisodeEntry) -> Boolean,
        done: (Int) -> String,
    ) {
        if (busy != null || list.isEmpty()) return
        scope.launch {
            var ok = 0
            list.forEachIndexed { i, e ->
                busy = "$label ${i + 1} of ${list.size}…"
                if (runCatching { act(e) }.getOrDefault(false)) ok++
            }
            busy = null
            note = done(ok)
            onChanged()
        }
    }

    val firstUnwatched = eps.firstOrNull { it.id !in watched }
    val allWatched = eps.isNotEmpty() && firstUnwatched == null

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .width(760.dp)
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Jc.Sheet)
                .onPreviewKeyEvent { k ->
                    // The OK that opened the menu is still held: its repeats and release do nothing.
                    val ok = k.key == Key.DirectionCenter || k.key == Key.Enter || k.key == Key.NumPadEnter
                    when {
                        !ok || okFresh -> false
                        k.type == KeyEventType.KeyDown && k.nativeKeyEvent.repeatCount == 0 -> {
                            okFresh = true
                            false
                        }
                        else -> true
                    }
                }.verticalScroll(rememberScrollState())
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$show: $season", color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(plural(eps.size, "episode") + " · ${watched.size} watched", color = Jc.Muted, fontSize = 15.sp)
                }
                Button("Close", onClick = onDismiss)
            }
            (busy ?: note)?.let { Text(it, color = Jc.Focus, fontSize = 15.sp) }
            val left: @Composable ColumnScope.() -> Unit = {
                val firstMod = Modifier.fillMaxWidth().focusRequester(first).onFocusChanged { if (it.isFocused) firstFocused = true }
                val start = firstUnwatched ?: eps.firstOrNull()
                if (start != null) {
                    val what = listOfNotNull(start.seasonEpisode, start.shortName()).joinToString(" ")
                    Button(
                        when {
                            allWatched -> "Play from the first: $what"
                            start.resumeMs > 0 -> "Resume $what"
                            else -> "Play first unwatched: $what"
                        },
                        primary = true,
                        modifier = firstMod,
                    ) {
                        PlayOrder.ids = null
                        onDismiss()
                        onPlay(start)
                    }
                }
                if (eps.size > 1) {
                    Button("Shuffle", modifier = Modifier.fillMaxWidth()) {
                        val order = eps.shuffled()
                        // The player's Next and Up Next follow this order until playback ends.
                        PlayOrder.ids = order.map { it.id }
                        onDismiss()
                        onPlay(order.first())
                    }
                }
                val mark = !allWatched
                Button(
                    if (confirmWatched.isArmed) {
                        "Press again: mark all ${plural(eps.size, "episode")} " + if (mark) "watched" else "unwatched"
                    } else if (mark) {
                        "Mark season watched"
                    } else {
                        "Mark season unwatched"
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    confirmWatched.press {
                        val list = eps.filter { (it.id in watched) != mark }
                        eachEpisode(if (mark) "Marking watched" else "Marking unwatched", list, { e ->
                            Jdvr.backend.setPlayed(e.id, mark)
                            watched = if (mark) watched + e.id else watched - e.id
                            Answers.forget(ItemAsk.details(e.id))
                            true
                        }) { n -> (if (mark) "Marked watched: " else "Marked unwatched: ") + plural(n, "episode") }
                    }
                }
            }
            val right: @Composable ColumnScope.() -> Unit = {
                // Comskip: for users allowed to edit recordings, as on an episode's details page.
                val b = badges
                if (edit != null && rights.edit) {
                    if (b == null) {
                        Text("Checking commercial marks…", color = Jc.Muted, fontSize = 14.sp)
                    } else {
                        val state = { e: EpisodeEntry -> b[e.id.plain()]?.state }
                        val found = eps.filter { state(it) == "found" }
                        val scanning = eps.count { state(it) == "scanning" }
                        val toScan = eps.filter { state(it) != "found" && state(it) != "scanning" }
                        if (scanning > 0) Text("${plural(scanning, "episode")} being scanned now", color = Jc.Muted, fontSize = 14.sp)
                        if (toScan.isNotEmpty()) {
                            Button("Scan for commercials (${plural(toScan.size, "episode")})", modifier = Modifier.fillMaxWidth()) {
                                eachEpisode("Queueing", toScan, { e -> Jdvr.backend.scanCommercials(e.id) != null }) { n ->
                                    badgeCheck++
                                    "Queued ${plural(n, "episode")} for a commercial scan"
                                }
                            }
                        }
                        if (found.isNotEmpty()) {
                            Button(if (confirmRescan.isArmed) "Press again: re-scan all ${eps.size}" else "Re-scan all ${plural(eps.size, "episode")}", modifier = Modifier.fillMaxWidth()) {
                                confirmRescan.press {
                                    eachEpisode("Queueing", eps, { e -> Jdvr.backend.scanCommercials(e.id) != null }) { n ->
                                        badgeCheck++
                                        "Queued ${plural(n, "episode")} for a commercial scan"
                                    }
                                }
                            }
                            Button(
                                if (confirmRemove.isArmed) "Press again: remove commercials from ${plural(found.size, "episode")}" else "Remove commercials (${plural(found.size, "episode")})",
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                confirmRemove.press {
                                    eachEpisode("Removing", found, { e -> Jdvr.backend.removeCommercials(e.id)?.cleared == true }) { n ->
                                        badgeCheck++
                                        CommercialMarks.changed++
                                        "Commercials removed from ${plural(n, "episode")}"
                                    }
                                }
                            }
                        }
                    }
                }
                // Delete: recordings only, each as its own Delete would (live folder or archive rights).
                val deletable = if (recordings) eps.filter { !it.recording && if (it.inArchive) rights.deleteArchive else rights.delete } else emptyList()
                if (deletable.isNotEmpty()) {
                    val forGood = if (trashDays != null) "to the trash" else "for good"
                    Button(
                        if (confirmDelete.isArmed) "Press again: delete ${plural(deletable.size, "episode")} $forGood" else "Delete season (${plural(deletable.size, "episode")})",
                        modifier = Modifier.fillMaxWidth(),
                        leading = { TrashMark() },
                    ) {
                        confirmDelete.press {
                            eachEpisode("Deleting", deletable, { e -> Jdvr.backend.deleteRecording(e.id).deleted > 0 }) { n ->
                                "Deleted ${plural(n, "episode")}" + (if (trashDays != null) " to the trash" else "") + (if (n < deletable.size) " (${deletable.size - n} couldn't be)" else "")
                            }
                        }
                    }
                }
            }
            MenuColumns(left = left, right = right)
        }
    }
    LaunchedEffect(Unit) {
        // The dialog's window needs a frame or two before anything in it can take focus.
        repeat(40) {
            if (firstFocused) return@LaunchedEffect
            first.tryFocus()
            delay(50)
        }
    }
}

/**
 * A play order set from a season's Shuffle: while playback follows it, the player's Next and Up
 * Next take the next one in it rather than the next episode. Cleared when playback ends.
 */
object PlayOrder {
    var ids: List<UUID>? = null
}
