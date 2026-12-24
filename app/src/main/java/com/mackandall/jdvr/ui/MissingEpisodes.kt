package com.mackandall.jdvr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Airing
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.MissingEpisode
import com.mackandall.jdvr.data.MissingReport
import com.mackandall.jdvr.data.MissingWatches
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.attemptResult
import com.mackandall.jdvr.data.toUuid
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

private fun plural(
    n: Int,
    what: String,
) = "$n $what" + if (n == 1) "" else "s"

/** "Thu Dec 26 · 8:00 PM · TBS 52". */
private fun airingText(a: Airing): String =
    listOfNotNull(
        serverLocal(a.start)?.let { dayWordOf(it) + " · " + it.time() },
        listOfNotNull(a.channelName?.ifEmpty { null }, a.channelNumber).joinToString(" ").ifEmpty { null },
    ).joinToString(" · ")

// The first airing still to start with no recording set and a free tuner.
private fun firstFree(m: MissingEpisode): Airing? = m.airings.firstOrNull { !it.onNow && it.recording == null && !it.clash }

/**
 * "Find missing episodes" of a show ([season] null: every season, as a list to pick from) or of
 * one season: the episodes that have aired but were never recorded or watched here (Episode
 * History, by TVmaze's episode list), when each airs next, Record or Record anyway (no free
 * tuner), Record the ones that fit, and Keep watching (the guide is searched for the rest and
 * they're recorded when they turn up). [seriesId]: the show, a season or an episode of it.
 */
@Composable
fun MissingEpisodesDialog(
    seriesId: UUID,
    show: String,
    season: Int?,
    onNote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // The season shown; null: the show's seasons.
    var picked by remember { mutableStateOf(season) }
    var emptySeasons by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<MissingReport?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var others by remember { mutableStateOf<String?>(null) }
    var waitingList by remember { mutableStateOf(false) }
    val canRecord = deviceRights().record
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(picked, emptySeasons, reload) {
        loaded = false
        report = attempt { Jdvr.backend.missingEpisodes(seriesId, picked, emptySeasons) }
        loaded = true
    }
    LaunchedEffect(loaded, picked) { if (loaded) first.focusSoon() }

    fun act(work: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            note = runCatching { work() }.getOrElse { "That didn't work: ${it.message ?: "no answer"}" }
            busy = false
            reload++
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalWideButtons provides false) {
            Column(
                Modifier
                    .width(900.dp)
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Jc.Sheet)
                    .verticalScroll(rememberScrollState())
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val r = report
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(show + (picked?.let { " · Season $it" } ?: ""), color = Jc.Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                !loaded && r == null -> "Finding missing episodes…"
                                r == null -> "Episode History can't do this on this server."
                                r.problem != null -> "No episode list"
                                r.missing == 0 -> "Nothing missing"
                                else -> plural(r.missing, "episode") + " missing"
                            },
                            color = Jc.Title,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    // Close first, where focus starts: a stray OK records nothing.
                    Button("Close", icon = ActionIcon.Close, modifier = Modifier.focusRequester(first), onClick = onDismiss)
                }
                if (r != null) {
                    Text(summaryOf(r), color = Jc.Muted, fontSize = 15.sp)
                }
                (if (busy) "Working…" else note)?.let { Text(it, color = Jc.Focus, fontSize = 15.sp) }
                if (r != null && r.problem == null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (season == null && picked != null) {
                            Button("All seasons", icon = ActionIcon.Season) { picked = null }
                        }
                        if (canRecord && r.fit > 0) {
                            Button("Record the ${plural(r.fit, "episode")} that fit", primary = true, leading = { RecordDot() }) {
                                act { attempt { Jdvr.backend.recordMissing(seriesId, picked) }?.message ?: "They couldn't be scheduled." }
                            }
                        }
                        if (canRecord && r.missing > 0) {
                            val whole = if (picked == null) "show" else "season"
                            Button(if (r.watching) "Keep watching the guide: On" else "Keep watching the guide for this $whole", icon = ActionIcon.Waiting) {
                                act {
                                    if (r.watching) {
                                        if (Jdvr.backend.stopWatchingMissing(null, seriesId, picked, null)) "Stopped watching the guide for them." else "Couldn't stop it."
                                    } else {
                                        attempt { Jdvr.backend.watchMissing(seriesId, picked) }?.message ?: "Couldn't start it."
                                    }
                                }
                            }
                        }
                        Button("Waiting list…", icon = ActionIcon.Waiting) { waitingList = true }
                        if (picked == null && (r.emptySeasons.isNotEmpty() || emptySeasons)) {
                            Button(if (emptySeasons) "Leave out seasons you have none of" else "Count seasons you have none of (${r.emptySeasons.size})") { emptySeasons = !emptySeasons }
                        }
                    }
                    if (r.watching) {
                        Text("Missing ones not in the guide yet are recorded when they turn up (checked every half hour); each leaves the list once it's in.", color = Jc.Muted, fontSize = 14.sp)
                    }
                    if (picked == null && r.seasons.size > 1) {
                        r.seasons.forEach { s ->
                            if (s.missing == 0) {
                                Text("Season ${s.season} · complete (${s.aired})", color = Jc.Green, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                            } else {
                                Button(
                                    "Season ${s.season} · ${s.missing} of ${s.aired} missing" + (if (s.airSoon > 0) " · ${s.airSoon} in the guide" else "") + (if (s.watching) " · watching" else ""),
                                    modifier = Modifier.fillMaxWidth(),
                                    icon = ActionIcon.Season,
                                ) { picked = s.season }
                            }
                        }
                        if (r.emptySeasons.isNotEmpty()) {
                            Text("Seasons you have none of, left out: " + r.emptySeasons.joinToString(", "), color = Jc.Muted, fontSize = 14.sp)
                        }
                    } else {
                        r.episodes.forEach { m ->
                            MissingRow(
                                m,
                                canRecord = canRecord,
                                onRecord = { a ->
                                    act {
                                        val ok = a.programId.toUuid()?.let { pid -> attemptResult { Jdvr.backend.record(pid, series = false) }.isSuccess } == true
                                        if (ok) "Recording ${m.label} ${airingText(a)}" else "It couldn't be scheduled."
                                    }
                                },
                                onOthers = { others = it },
                                onWait = {
                                    act { attempt { Jdvr.backend.watchMissing(seriesId, m.season) }?.message ?: "Couldn't start it." }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    others?.let { pid ->
        AiringsDialog(programId = pid.toUuid(), onNote = { note = it }, onDismiss = {
            others = null
            reload++
        })
    }
    if (waitingList) {
        WaitingListDialog(onNote = onNote, onDismiss = {
            waitingList = false
            reload++
        })
    }
}

private fun summaryOf(r: MissingReport): String {
    r.problem?.let { return it }
    val until = serverLocal(r.guideUntil)?.day()
    val notInGuide = r.missing - r.airSoon
    return listOfNotNull(
        "${r.have} of ${r.aired} aired episodes here",
        r.airSoon.takeIf { it > 0 }?.let { "$it in the guide" + (if (r.scheduled > 0) " (${r.scheduled} already set to record)" else "") },
        notInGuide.takeIf { it > 0 }?.let { "$it not in the guide" + (until?.let { u -> " (it runs to $u)" } ?: "") },
    ).joinToString(" · ")
}

@Composable
private fun RecordDot() = Text("●", color = Jc.Recording, fontSize = 14.sp)

@Composable
private fun MissingRow(
    m: MissingEpisode,
    canRecord: Boolean,
    onRecord: (Airing) -> Unit,
    onOthers: (String) -> Unit,
    onWait: () -> Unit,
) {
    val scheduled = m.airings.firstOrNull { it.recording != null }
    val free = firstFree(m)
    val next = m.airings.firstOrNull { !it.onNow } ?: m.airings.firstOrNull()
    Row(
        Modifier.fillMaxWidth().background(Jc.Panel, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(m.label, color = Jc.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(86.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(m.title.ifEmpty { "Episode ${m.episode}" }, color = Jc.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    scheduled != null -> airingText(scheduled)
                    next != null -> airingText(next) + (if (m.airings.size > 1) " · ${m.airings.size - 1} more" else "") + (if (free == null && next.clash) " · clashes with " + (next.clashes.joinToString(", ").ifEmpty { "${next.busy} recordings" }) else "")
                    else -> "Not in the guide" + (m.aired?.let { a -> runCatching { LocalDate.parse(a.take(10)).year }.getOrNull()?.let { " · first aired $it" } } ?: "")
                },
                color = Jc.Muted,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            scheduled != null -> Chip(if (scheduled.recording == "series") "● series recording" else "● scheduled", Jc.Recording)
            next == null && m.waiting -> Chip("waiting for it", Jc.Green)
            next == null && canRecord -> Button("Wait for it", icon = ActionIcon.Waiting, onClick = onWait)
            next == null -> Chip("not airing yet", Jc.Muted)
            free != null && canRecord -> Button("Record", leading = { RecordDot() }) { onRecord(free) }
            canRecord && !next.onNow -> {
                Chip("needs a tuner", Jc.Amber)
                Button("Record anyway") { onRecord(next) }
            }
        }
        if (next != null && m.airings.size > 1) Button("Other airings", icon = ActionIcon.Airings) { onOthers(next.programId) }
    }
}

/**
 * The Keep watching list: every show or season whose missing episodes the guide is searched for,
 * each episode with how long it has waited and when the guide last had it (or a recording set),
 * Stop waiting per episode or show, and Search the guide now.
 */
@Composable
fun WaitingListDialog(
    onNote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var list by remember { mutableStateOf<MissingWatches?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    val canRecord = deviceRights().record
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(reload) {
        list = attempt { Jdvr.backend.missingWatches() }
        loaded = true
    }
    LaunchedEffect(loaded) { if (loaded) first.focusSoon() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalWideButtons provides false) {
            Column(
                Modifier
                    .width(900.dp)
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Jc.Sheet)
                    .verticalScroll(rememberScrollState())
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val watches = list?.watches.orEmpty()
                val total = watches.sumOf { it.episodes.size }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Waiting for episodes", color = Jc.Muted, fontSize = 15.sp)
                        Text(
                            when {
                                !loaded -> "Loading…"
                                list == null -> "Episode History can't do this on this server."
                                total == 0 -> "Nothing waited for"
                                else -> "Waiting for " + plural(total, "episode")
                            },
                            color = Jc.Title,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Button("Close", icon = ActionIcon.Close, modifier = Modifier.focusRequester(first), onClick = onDismiss)
                }
                Text("The guide is searched every half hour; one that turns up is recorded at an airing with a free tuner, and you're told under Problems.", color = Jc.Muted, fontSize = 14.sp)
                note?.let { Text(it, color = Jc.Focus, fontSize = 15.sp) }
                if (canRecord && total > 0) {
                    Button("Search the guide now", icon = ActionIcon.FindMissing) {
                        scope.launch {
                            note = if (Jdvr.backend.checkMissingNow()) "Searched the guide." else "Couldn't search it."
                            reload++
                        }
                    }
                }
                val now = LocalDate.now()
                watches.forEach { w ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Text(
                            w.show + (w.season?.let { " · Season $it" } ?: "") + " · " + "${w.episodes.size} waiting" + (if (w.found > 0) " · ${w.found} found" else ""),
                            color = Jc.Title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (canRecord) {
                            Button("Stop all") {
                                scope.launch {
                                    if (Jdvr.backend.stopWatchingMissing(w.key, null, w.season, null)) note = "Stopped waiting for ${w.show}" + (w.season?.let { " season $it" } ?: "") + "."
                                    reload++
                                }
                            }
                        }
                    }
                    w.episodes.forEach { e ->
                        val since = serverLocal(e.since)?.toLocalDate()
                        val days = since?.let { java.time.temporal.ChronoUnit.DAYS.between(it, now) }
                        val seen = serverLocal(e.lastSeen)
                        Row(
                            Modifier.fillMaxWidth().background(Jc.Panel, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text("S${e.season}E${e.episode}", color = Jc.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(86.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(e.title.ifEmpty { "Episode ${e.episode}" }, color = Jc.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sched = serverLocal(e.scheduledStart)
                                Text(
                                    listOfNotNull(
                                        since?.let { "waiting since ${it.month.name.lowercase().replaceFirstChar { c -> c.uppercase() }.take(3)} ${it.dayOfMonth}" + (days?.takeIf { d -> d > 0 }?.let { d -> " ($d days)" } ?: " (today)") },
                                        when {
                                            sched != null -> "recording ${dayWordOf(sched)} ${sched.time()}" + (e.scheduledChannel?.let { " on $it" } ?: "")
                                            seen != null -> "last in the guide ${seen.day()}" + (e.lastSeenChannel?.let { " on $it" } ?: "")
                                            else -> "never in the guide yet" + if ((days ?: 0) > 60) ": it may not rerun" else ""
                                        },
                                    ).joinToString(" · "),
                                    color = if (sched == null && seen == null) Jc.Amber else Jc.Muted,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (canRecord) {
                                Button("Stop waiting") {
                                    scope.launch {
                                        if (Jdvr.backend.stopWatchingMissing(w.key, null, e.season, e.episode)) note = "Stopped waiting for S${e.season}E${e.episode}."
                                        reload++
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
