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
import com.mackandall.jdvr.data.ArchiveChoices
import com.mackandall.jdvr.data.CaptionStatus
import com.mackandall.jdvr.data.CommercialBadge
import com.mackandall.jdvr.data.RerecordState
import com.mackandall.jdvr.data.VideoFacts
import com.mackandall.jdvr.data.plain
import com.mackandall.jdvr.data.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Hold OK (or Menu) on a season: play its first unwatched episode or shuffle it, mark it all
 * watched or unwatched, Comskip on every episode (scan the ones without commercial marks, re-scan
 * all, remove them all), fix the audio format on all, refresh the metadata, convert the H.264 ones
 * to HEVC, and, for recordings, move the season to the archive, re-record the incomplete ones and
 * delete the season. Those that change something for every episode ask for a second press. The
 * work goes on when the menu is closed ([SeasonWork]); opening it again shows how far it got. [episodes] are the season's; [recordings] says whether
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
    val key = "$show\u0000$season"
    var note by remember { mutableStateOf(SeasonWork.notes.remove(key)) }
    val busy = SeasonWork.running[key]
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
    val confirmAudio = rememberConfirm<Unit>(eps.map { it.id })
    val confirmHevc = rememberConfirm<Unit>(eps.map { it.id })
    val confirmRerecord = rememberConfirm<Unit>(eps.map { it.id })
    val confirmRefresh = rememberConfirm<Unit>(eps.map { it.id })

    // Move to archive: the recordings in the live folder, if this TV may archive and Space takes them.
    val toArchive = remember(eps, recordings) { if (recordings) eps.filter { !it.inArchive && !it.recording && !it.library } else emptyList() }
    var archive by remember(eps) { mutableStateOf<ArchiveChoices?>(null) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(toArchive, rights.archive) {
        if (!rights.archive || toArchive.isEmpty()) return@LaunchedEffect
        val c = attempt { Jdvr.backend.archiveChoices(toArchive.first().id) } ?: return@LaunchedEffect
        if (!c.isRecording) return@LaunchedEffect
        val bytes = attempt { Jdvr.backend.fileSizes(toArchive.map { it.id }) }?.values?.sum() ?: c.bytes
        archive = c.copy(name = "$show: $season", count = toArchive.size, bytes = bytes, blocked = null, inFlight = null, note = null)
    }
    // Re-record: the incomplete recordings Episode History would record again (and those already asked).
    var rerecord by remember(eps) { mutableStateOf<Map<UUID, RerecordState>?>(null) }
    var rerecordCheck by remember { mutableStateOf(0) }
    LaunchedEffect(eps, recordings, rights.record, rerecordCheck) {
        if (!recordings || !rights.record) return@LaunchedEffect
        rerecord =
            eps.filter { !it.recording && !it.library }.map { e -> async { attempt { Jdvr.backend.rerecordState(e.id) }?.let { e.id to it } } }
                .awaitAll().filterNotNull().toMap()
    }
    // Convert to HEVC: Space's rule for what's worth it (H.264 at 1080p or less, a broadcast file, 20 minutes or more).
    var facts by remember(eps) { mutableStateOf<Map<UUID, VideoFacts>?>(null) }
    LaunchedEffect(eps, edit != null) {
        if (edit == null) return@LaunchedEffect
        facts = attempt { Jdvr.backend.videoFacts(eps.map { it.id }) } ?: emptyMap()
    }
    // AI captions: each episode's state, asked on opening and again every few seconds while some
    // wait or are being written, so episodes found to have captions already are counted as they go.
    var captionStates by remember(eps) { mutableStateOf<Map<UUID, CaptionStatus>?>(null) }
    var captionCheck by remember { mutableStateOf(0) }
    LaunchedEffect(eps, captionCheck, edit?.aiCaptions) {
        if (edit == null || !edit.aiCaptions) return@LaunchedEffect
        while (true) {
            captionStates =
                eps.map { e -> async { attempt { Jdvr.backend.captionStatus(e.id) }?.let { e.id to it } } }
                    .awaitAll().filterNotNull().toMap()
            if (captionStates.orEmpty().values.none { it.state == "running" || it.state == "queued" }) break
            delay(5000)
        }
    }
    // Find missing episodes: Episode History's (with TVmaze's episode list).
    var hasHistory by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { hasHistory = attempt { Jdvr.backend.hasEpisodeHistory() } == true }
    var findMissing by remember { mutableStateOf(false) }
    val trashDays = rememberTrashDays()
    var okFresh by remember { mutableStateOf(false) }
    var firstFocused by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(note) {
        if (note != null) {
            SeasonWork.notes.remove(key)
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
        SeasonWork.run(key, onChanged, { n -> note = n }) { say ->
            var ok = 0
            list.forEachIndexed { i, e ->
                say("$label ${i + 1} of ${list.size}…")
                if (runCatching { act(e) }.getOrDefault(false)) ok++
            }
            done(ok)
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
                Button("Close", icon = ActionIcon.Close, onClick = onDismiss)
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
                        icon = ActionIcon.Play,
                    ) {
                        PlayOrder.ids = null
                        onDismiss()
                        onPlay(start)
                    }
                }
                if (eps.size > 1) {
                    Button("Shuffle", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.Shuffle) {
                        val order = eps.shuffled()
                        // The player's Next and Up Next follow this order until playback ends.
                        PlayOrder.ids = order.map { it.id }
                        onDismiss()
                        onPlay(order.first())
                    }
                }
                val seasonNumber = eps.firstNotNullOfOrNull { it.season }
                if (hasHistory && seasonNumber != null && eps.isNotEmpty()) {
                    Button("Find missing episodes…", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.FindMissing) { findMissing = true }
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
                    icon = if (mark) ActionIcon.Watched else ActionIcon.Unwatched,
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
                        val toScan = eps.filter { state(it) != "found" && state(it) != "scanning" && state(it) != "cut" }
                        if (scanning > 0) Text("${plural(scanning, "episode")} being scanned now", color = Jc.Muted, fontSize = 14.sp)
                        if (toScan.isNotEmpty()) {
                            Button("Scan for commercials (${plural(toScan.size, "episode")})", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.Scan) {
                                eachEpisode("Queueing", toScan, { e -> Jdvr.backend.scanCommercials(e.id) != null }) { n ->
                                    badgeCheck++
                                    "Queued ${plural(n, "episode")} for a commercial scan"
                                }
                            }
                        }
                        if (found.isNotEmpty()) {
                            Button(if (confirmRescan.isArmed) "Press again: re-scan all ${eps.size}" else "Re-scan all ${plural(eps.size, "episode")}", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.Rescan) {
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
                                icon = ActionIcon.RemoveCommercials,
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
                if (edit != null && rights.edit && edit.aiCaptions) {
                    val cs = captionStates.orEmpty()
                    val st = { e: EpisodeEntry -> cs[e.id]?.state }
                    val written = eps.count { st(it) == "written" }
                    val broadcast = eps.count { st(it) == "has-captions" }
                    val writing = eps.firstOrNull { st(it) == "running" }
                    val waiting = eps.count { st(it) == "queued" }
                    val summary =
                        listOfNotNull(
                            writing?.let { e -> "writing ${e.seasonEpisode ?: e.shortName()} (${cs[e.id]?.percent ?: 0}%)" },
                            waiting.takeIf { it > 0 }?.let { "$it waiting" },
                            written.takeIf { it > 0 }?.let { "$it written" },
                            broadcast.takeIf { it > 0 }?.let { "$it already ${if (it == 1) "has" else "have"} captions (not needed)" },
                        )
                    if (summary.isNotEmpty()) Text("Captions: " + summary.joinToString(" · "), color = Jc.Muted, fontSize = 14.sp)
                    // AI captions for the episodes that have none yet (each is checked for its own first).
                    val toWrite = if (captionStates == null) eps else eps.filter { st(it) !in setOf("written", "has-captions", "running", "queued") }
                    if (toWrite.isNotEmpty()) {
                        Button("Write captions (${plural(toWrite.size, "episode")})", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.Captions) {
                            var queued = 0
                            var had = 0
                            eachEpisode("Queueing", toWrite, { e ->
                                val r = Jdvr.backend.writeCaptions(e.id, redo = false)
                                if ((r?.count ?: 0) > 0) queued++ else if (r != null) had++
                                r != null
                            }) { _ ->
                                captionCheck++
                                listOfNotNull(
                                    queued.takeIf { it > 0 }?.let { "Queued ${plural(it, "episode")} for captions; any found to have their own captions are skipped (counted above)" },
                                    had.takeIf { it > 0 }?.let { "${plural(it, "episode")} already had captions" },
                                ).joinToString(". ").ifEmpty { "Every episode already has captions" }
                            }
                        }
                    }
                }
                if (edit != null && rights.edit) {
                    // Fix audio format: one cut at a time (each waits for the last to finish).
                    Button(
                        if (confirmAudio.isArmed) "Press again: fix the audio format on ${plural(eps.size, "episode")}" else "Fix audio format on all",
                        modifier = Modifier.fillMaxWidth(),
                        icon = ActionIcon.Audio,
                    ) {
                        confirmAudio.press {
                            eachEpisode("Fixing audio", eps, { e ->
                                val ok = Jdvr.backend.fixAudioFormat(e.id) != null
                                if (ok) waitForCut(e.id)
                                ok
                            }) { n ->
                                CommercialMarks.changed++
                                "Audio format checked on ${plural(n, "episode")}; stray audio cut off where there was some"
                            }
                        }
                    }
                    Button(
                        if (confirmRefresh.isArmed) "Press again: refresh ${plural(eps.size, "episode")}" else "Refresh metadata",
                        modifier = Modifier.fillMaxWidth(),
                        icon = ActionIcon.Metadata,
                    ) {
                        confirmRefresh.press {
                            eachEpisode("Refreshing", eps, { e -> Jdvr.backend.refreshMetadata(e.id) }) { n ->
                                "Asked the server to refresh ${plural(n, "episode")}: titles and pictures fill in over the next minute or so"
                            }
                        }
                    }
                    val f = facts
                    val hevc =
                        f?.let {
                            eps.filter { e ->
                                val v = f[e.id]
                                v != null && v.codec == "h264" && (v.width ?: 0) <= 1920 && v.extension in HevcExtensions && v.minutes >= 20 && !e.recording
                            }
                        }.orEmpty()
                    if (hevc.isNotEmpty()) {
                        Button(
                            if (confirmHevc.isArmed) "Press again: queue ${plural(hevc.size, "episode")} for HEVC" else "Convert to HEVC (${plural(hevc.size, "H.264 episode")})",
                            modifier = Modifier.fillMaxWidth(),
                            icon = ActionIcon.Hevc,
                        ) {
                            confirmHevc.press {
                                SeasonWork.run(key, onChanged, { n -> note = n }) { say ->
                                    say("Queueing for HEVC…")
                                    if (attempt { Jdvr.backend.queueHevc(hevc.map { it.id }) } == true) {
                                        "Queued ${plural(hevc.size, "episode")} on JellyDVR Space's Convert to HEVC list: it converts in its hours (1–7 AM by default), keeping the originals for Undo"
                                    } else {
                                        "Couldn't queue them: Convert to HEVC needs JellyDVR Space and an admin."
                                    }
                                }
                            }
                        }
                    }
                }
                val a = archive
                if (a != null && rights.archive && toArchive.isNotEmpty()) {
                    Button("Move season to archive… (${plural(toArchive.size, "episode")})", modifier = Modifier.fillMaxWidth(), icon = ActionIcon.Archive) { picking = true }
                }
                val rr = rerecord
                if (rr != null) {
                    val asked = eps.count { rr[it.id]?.pending == true }
                    val flawed = eps.filter { e -> rr[e.id]?.let { it.eligible && it.canManage && !it.pending && it.short != null } == true }
                    if (asked > 0) Text("${plural(asked, "episode")} waiting to be re-recorded", color = Jc.Muted, fontSize = 14.sp)
                    if (flawed.isNotEmpty()) {
                        Button(
                            if (confirmRerecord.isArmed) "Press again: re-record ${plural(flawed.size, "episode")}" else "Re-record incomplete (${plural(flawed.size, "episode")})",
                            modifier = Modifier.fillMaxWidth(),
                            icon = ActionIcon.Rerecord,
                        ) {
                            confirmRerecord.press {
                                eachEpisode("Asking", flawed, { e -> Jdvr.backend.rerecord(e.id, null, rr[e.id]?.short) != null }) { n ->
                                    rerecordCheck++
                                    "Re-recording ${plural(n, "episode")} at their next airings; each new copy replaces the old one once it's in full"
                                }
                            }
                        }
                    }
                }
                // Delete: recordings only, each as its own Delete would (live folder or archive rights).
                val deletable = if (recordings) eps.filter { !it.recording && !it.library && if (it.inArchive) rights.deleteArchive else rights.delete } else emptyList()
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
    if (findMissing) {
        eps.firstOrNull()?.let { e ->
            MissingEpisodesDialog(seriesId = e.id, show = show, season = e.season, onNote = { note = it }, onDismiss = { findMissing = false })
        }
    }
    if (picking) {
        archive?.let { choices ->
            ArchivePicker(
                choices = choices,
                onPick = { t ->
                    picking = false
                    eachEpisode("Moving", toArchive, { e -> Jdvr.backend.archive(e.id, t.path) != null }) { n ->
                        MoveWatcher.kick()
                        "Moving ${plural(n, "episode")} to ${t.path}, one at a time" + if (n < toArchive.size) " (${toArchive.size - n} couldn't go)" else ""
                    }
                },
                onDismiss = { picking = false },
            )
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

// The files JellyDVR Space's Convert to HEVC takes.
private val HevcExtensions = setOf(".ts", ".mpg", ".m2ts")

// Waits while the Comskip plugin is cutting [id] (a fix of the audio format), up to an hour.
private suspend fun waitForCut(id: UUID) {
    val key = id.plain()
    repeat(720) {
        delay(5000)
        val cuts = attempt { Jdvr.backend.cuts() } ?: return
        if (cuts.none { it.itemId.replace("-", "").equals(key, ignoreCase = true) }) return
    }
}

/**
 * A season menu's work, carried on after the menu is closed: what each season is doing now
 * ("Fixing audio 2 of 10…") and the note it finished with, for the menu opened again.
 */
object SeasonWork {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var running by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    val notes = HashMap<String, String>()

    /** Runs [work] for the season [key]; it says how far it got and gives the note to end with. */
    fun run(
        key: String,
        onChanged: () -> Unit,
        onNote: (String) -> Unit,
        work: suspend (say: (String) -> Unit) -> String,
    ) {
        if (key in running) return
        running = running + (key to "Starting…")
        scope.launch {
            val end =
                try {
                    work { running = running + (key to it) }
                } catch (e: Exception) {
                    "Stopped: ${e.message ?: "something went wrong"}"
                }
            running = running - key
            notes[key] = end
            onNote(end)
            onChanged()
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
