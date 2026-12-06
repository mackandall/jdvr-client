package com.mackandall.jdvr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.mackandall.jdvr.PlayRecording
import com.mackandall.jdvr.data.CalendarEvent
import com.mackandall.jdvr.data.Channel
import com.mackandall.jdvr.data.TvCalendars
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Program
import com.mackandall.jdvr.data.Upcoming
import com.mackandall.jdvr.data.Weather
import com.mackandall.jdvr.data.WeatherDay
import com.mackandall.jdvr.data.WeatherHour
import com.mackandall.jdvr.data.WeatherWeek
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.toUuid
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/*
 * Your week (OK on Home's weather tile): the weather now and for the next 24 hours, and seven day
 * columns with each day's weather and scheduled recordings. OK on a day with something on it
 * opens that day in full: its weather hour by hour and every recording, with the forecast for
 * when it starts. OK on a recording there opens the programme's actions, as in the guide.
 */

private val Hour = DateTimeFormatter.ofPattern("h a")
private val LongDay = DateTimeFormatter.ofPattern("EEEE, MMMM d")
private val ShortDate = DateTimeFormatter.ofPattern("MMM d")
private val ShortDay = DateTimeFormatter.ofPattern("EEE")

/** A scheduled recording on the week page, with its times in this TV's zone. */
private class WeekItem(
    val r: Upcoming,
    val start: LocalDateTime,
    val end: LocalDateTime?,
    val channel: Channel?,
)

// Panels let the day's sky show through (as Home's tiles do).
private fun seePanel() = Jc.Panel.copy(alpha = 0.62f)

private fun seePanel2() = Jc.Panel2.copy(alpha = 0.72f)

internal fun calendarColor(e: CalendarEvent) = Color(e.color or 0xFF000000.toInt())

internal val EventAhead = Color(0xFF3FB950)
internal val EventDue = Color(0xFFE5534B)
internal val EventOver = Color(0xFF8E9196)

/** Over: the event has ended (shown grey and dimmed). */
internal fun eventOver(
    e: CalendarEvent,
    now: LocalDateTime,
) = !now.isBefore(e.end)

/**
 * An event's colour. By time (Settings › Home › Event colours): green until its reminder time, red
 * from then until it ends, grey after (an all-day event: green through its day). Else its calendar's.
 */
internal fun eventColor(
    e: CalendarEvent,
    now: LocalDateTime,
): Color {
    val prefs = Jdvr.prefs
    if (!prefs.eventTimeColours) return calendarColor(e)
    return when {
        eventOver(e, now) -> EventOver
        !e.allDay && !now.isBefore(e.start.minusMinutes(prefs.reminderMinutes.toLong())) -> EventDue
        else -> EventAhead
    }
}

/** The time now, a fresh one every 20 seconds (so events change colour as the time comes). */
@Composable
internal fun tickingNow(): LocalDateTime {
    val now by androidx.compose.runtime.produceState(LocalDateTime.now()) {
        while (true) {
            kotlinx.coroutines.delay(20_000)
            value = LocalDateTime.now()
        }
    }
    return now
}

private fun local(iso: String): LocalDateTime? = runCatching { LocalDateTime.ofInstant(Instant.parse(iso), ZoneId.systemDefault()) }.getOrNull()

/**
 * Your week while it's open over Home, for the menu: ► or Back from the menu (or the icon strip)
 * puts focus back where it was on the week, not on Home's tiles behind it, and Back with the menu
 * open (or Home picked in it) closes the week instead of leaving the app.
 */
object YourWeekOpen {
    var close: (() -> Unit)? = null
    var refocus: (() -> Boolean)? = null
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun YourWeek(
    onClose: () -> Unit,
    onPlayChannel: (UUID) -> Unit,
    onPlayRecording: (PlayRecording) -> Unit,
) {
    val prefs = Jdvr.prefs
    val page = remember { FocusRequester() }
    val closeNow by androidx.compose.runtime.rememberUpdatedState(onClose)
    androidx.compose.runtime.DisposableEffect(Unit) {
        YourWeekOpen.close = { closeNow() }
        YourWeekOpen.refocus = { page.restoreFocusedChild() || page.tryFocus() }
        onDispose {
            YourWeekOpen.close = null
            YourWeekOpen.refocus = null
        }
    }
    var week by remember { mutableStateOf<WeatherWeek?>(null) }
    var weatherFailed by remember { mutableStateOf(false) }
    var schedule by remember { mutableStateOf<List<Upcoming>?>(null) }
    var scheduleLoaded by remember { mutableStateOf(false) }
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    var openDay by remember { mutableStateOf<LocalDate?>(null) }
    var program by remember { mutableStateOf<Program?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    // A calendar event opened (OK on it on the day page).
    var openEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    val symbols = rememberMarkSymbols()
    val scope = rememberCoroutineScope()
    // The family's calendar (Settings › Home › Calendar): the TV's Google account's calendars, the
    // permission asked the first time; a TV without Android's calendar store never shows any of it.
    val context = androidx.compose.ui.platform.LocalContext.current
    var events by remember { mutableStateOf<List<CalendarEvent>>(emptyList()) }
    var calendarTick by remember { mutableStateOf(0) }
    val askCalendar =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts
                .RequestPermission(),
        ) { calendarTick++ }
    LaunchedEffect(Unit) {
        if (prefs.calendarOn && !prefs.calendarAsked && TvCalendars.available(context) && !TvCalendars.permitted(context)) {
            prefs.markCalendarAsked()
            askCalendar.launch(android.Manifest.permission.READ_CALENDAR)
        }
    }
    // Fresh events: ask Android to sync now, and reload whenever the calendar store changes
    // (that sync landing, a few seconds to a minute later), a second apart at most.
    LaunchedEffect(calendarTick == 0, prefs.calendarOn) {
        if (prefs.calendarOn) TvCalendars.syncNow(context)
    }
    var storeChanged by remember { mutableStateOf(0) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val stop = TvCalendars.watch(context) { storeChanged++ }
        onDispose { stop() }
    }
    LaunchedEffect(storeChanged) {
        if (storeChanged > 0) {
            kotlinx.coroutines.delay(1000)
            calendarTick++
        }
    }
    LaunchedEffect(calendarTick, prefs.calendarChoices, prefs.calendarOn) {
        events =
            if (!prefs.calendarOn || !TvCalendars.permitted(context)) {
                emptyList()
            } else {
                val cals = TvCalendars.calendars(context).filter { prefs.calendarShown(it) }
                // A Google account's own calendar is named after its address: "Main calendar" reads better.
                val names = cals.associate { it.id to if (it.primary) "Main calendar" else it.name.trim() }
                TvCalendars.events(context, cals.map { it.id }.toSet(), LocalDate.now(), 7).map { it.copy(calendar = names[it.calendarId] ?: it.calendar) }
            }
    }

    LaunchedEffect(Unit) {
        val place = prefs.weatherPlace
        if (place == null) {
            weatherFailed = true
        } else {
            launch { attempt { Weather.week(place, prefs.fahrenheit) }.let { if (it == null) weatherFailed = true else week = it } }
        }
        launch { channels = attempt { Jdvr.backend.channels() }.orEmpty() }
    }
    LaunchedEffect(reload) {
        schedule = attempt { Jdvr.backend.schedule() }
        scheduleLoaded = true
    }

    val today = LocalDate.now()
    val dates = week?.days?.map { it.date }?.takeIf { it.isNotEmpty() } ?: (0L..6L).map { today.plusDays(it) }
    val items =
        remember(schedule, channels) {
            schedule.orEmpty().mapNotNull { r ->
                val s = local(r.start) ?: return@mapNotNull null
                val ch = channels.firstOrNull { it.number == r.channelNumber && r.channelNumber != null } ?: channels.firstOrNull { it.name == r.channelName }
                WeekItem(r, s, local(r.end), ch)
            }.sortedBy { it.start }
        }
    val byDay = items.groupBy { it.start.toLocalDate() }
    // An event on each day it covers (a weekend trip shows on both days), all-day ones first.
    val eventsByDay =
        remember(events, dates, prefs.hiddenEvents) {
            dates.associateWith { d ->
                events
                    .filter { e -> e.eventId.toString() !in prefs.hiddenEvents }
                    .filter { e ->
                        val last = if (e.allDay || e.end.toLocalTime() == java.time.LocalTime.MIDNIGHT) e.end.minusNanos(1) else e.end
                        !d.isBefore(e.start.toLocalDate()) && !d.isAfter(last.toLocalDate().coerceAtLeast(e.start.toLocalDate()))
                    }.sortedWith(compareBy({ !it.allDay }, { it.start }))
            }
        }
    fun hasAny(d: LocalDate) = byDay[d].orEmpty().isNotEmpty() || eventsByDay[d].orEmpty().isNotEmpty()
    val dayFocus = remember { dates.associateWith { FocusRequester() } }
    var focusedDay by remember { mutableStateOf(today) }
    var backTo by remember { mutableStateOf<LocalDate?>(null) }

    BackHandler(enabled = openDay == null && program == null && openEvent == null) { onClose() }
    BackHandler(enabled = openDay != null && program == null && openEvent == null) {
        backTo = openDay
        openDay = null
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Jc.Ink)
            // Moving off this page (◄ from the first day) would reach Home's tiles behind it: it stays,
            // and ◄ opens the menu instead. The menu (or the strip) asking for focus may take it.
            .focusRequester(page)
            .focusProperties {
                onExit = {
                    if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Enter) page.saveFocusedChild() else cancelFocusChange()
                }
            }.focusGroup(),
    ) {
        val day = openDay
        // The sky behind: now's on the week (as on Home), that day's on a day opened in full.
        week?.let { w ->
            val d = day?.takeIf { it != today }?.let { o -> w.days.firstOrNull { it.date == o } }
            val sky = d?.sky ?: w.now.sky
            val isDay = if (d != null) true else w.now.isDay
            androidx.compose.animation.Crossfade(sky to isDay, label = "sky") { (s, isD) ->
                Box(Modifier.fillMaxSize()) {
                    WeatherPicture(s, isD)
                    Box(Modifier.fillMaxSize().background(Jc.Ink.copy(alpha = if (Jc.Light) 0.66f else 0.35f)))
                }
            }
        }
        if (day == null) {
            WeekPage(
                week = week,
                weatherFailed = weatherFailed,
                dates = dates,
                byDay = byDay,
                eventsByDay = eventsByDay,
                scheduleLoaded = scheduleLoaded,
                scheduleFailed = scheduleLoaded && schedule == null,
                dayFocus = dayFocus,
                focusedDay = focusedDay,
                onFocusDay = { focusedDay = it },
                onOpenDay = { if (hasAny(it)) openDay = it },
            )
            LaunchedEffect(Unit) {
                (dayFocus[backTo ?: today] ?: dayFocus[dates.first()])?.focusSoon(1500)
                backTo = null
            }
        } else {
            val withItems = dates.filter { hasAny(it) }
            DayPage(
                date = day,
                week = week,
                items = byDay[day].orEmpty(),
                events = eventsByDay[day].orEmpty(),
                panelOpen = program != null || openEvent != null,
                previous = withItems.lastOrNull { it.isBefore(day) },
                next = withItems.firstOrNull { it.isAfter(day) },
                note = note,
                onDay = {
                    note = null
                    openDay = it
                },
                onOpenEvent = { openEvent = it },
                onOpen = { item ->
                    val id = item.r.programId?.toUuid()
                    if (id == null) {
                        note = "This recording has no guide entry to open."
                    } else {
                        scope.launch {
                            val p = attempt { Jdvr.backend.program(id) }
                            if (p == null) note = "Couldn't find it in the guide (it may have just ended)." else program = p
                        }
                    }
                },
            )
        }
        openEvent?.let { e ->
            BackHandler { openEvent = null }
            ProgramActionsHost(onDismiss = { openEvent = null }) {
                EventPanel(e, week) { msg ->
                    note = msg
                    openEvent = null
                }
            }
        }
        program?.let { p ->
            fun close() {
                program = null
            }
            BackHandler { close() }
            ProgramActionsHost(onDismiss = { close() }) {
                ProgramPanel(
                    program = p,
                    channel = channels.firstOrNull { it.id == p.channelId },
                    symbols = symbols,
                    onWatch = {
                        close()
                        onPlayChannel(p.channelId)
                    },
                    onPlayItem = {
                        close()
                        onPlayRecording(it)
                    },
                    onWatchFromStart = { itemId ->
                        close()
                        onPlayRecording(PlayRecording(itemId, startMs = 0L))
                    },
                    onChanged = { reload++ },
                    onClose = { close() },
                    onActed = { msg ->
                        note = msg
                        close()
                        reload++
                    },
                )
            }
        }
    }
}

// ---- the week -----------------------------------------------------------------------------------

@Composable
private fun WeekPage(
    week: WeatherWeek?,
    weatherFailed: Boolean,
    dates: List<LocalDate>,
    byDay: Map<LocalDate, List<WeekItem>>,
    eventsByDay: Map<LocalDate, List<CalendarEvent>>,
    scheduleLoaded: Boolean,
    scheduleFailed: Boolean,
    dayFocus: Map<LocalDate, FocusRequester>,
    focusedDay: LocalDate,
    onFocusDay: (LocalDate) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
) {
    val prefs = Jdvr.prefs
    val today = LocalDate.now()
    Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 18.dp, end = 28.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("Your week", prefs.weatherPlace?.name, LocalDateTime.now().let { it.format(LongDay) + " · " + it.time() })
        val short = prefs.weekShortDays
        if (short) {
            // The weather written on the sky, the next hours in a slim strip; the sky shows down to the days.
            SkyNow(week, weatherFailed, Modifier.fillMaxWidth())
            Box(Modifier.weight(1f))
        } else {
            Row(Modifier.fillMaxWidth().height(146.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NowPanel(week, weatherFailed, Modifier.width(300.dp).fillMaxHeight())
                HoursPanel(week, Modifier.weight(1f).fillMaxHeight())
            }
        }
        Row(
            Modifier.fillMaxWidth().then(if (short) Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min) else Modifier.weight(1f)),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            dates.forEach { date ->
                DayColumn(
                    date = date,
                    weather = week?.days?.firstOrNull { it.date == date },
                    items = byDay[date].orEmpty(),
                    events = eventsByDay[date].orEmpty(),
                    focus = dayFocus[date],
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onFocused = { onFocusDay(date) },
                    onClick = { onOpenDay(date) },
                    short = short,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(Jc.Recording, RoundedCornerShape(50)))
                Text(
                    when {
                        !scheduleLoaded -> "Loading the schedule…"
                        scheduleFailed -> "Couldn't load the schedule from the server."
                        else -> "Recording"
                    },
                    color = if (scheduleFailed) Jc.Amber else Jc.Muted,
                    fontSize = 11.sp,
                )
                if (eventsByDay.values.any { it.isNotEmpty() }) {
                    if (prefs.eventTimeColours) {
                        // Events by time: ahead, due (from the reminder time to the end), over.
                        listOf(EventAhead to "Event ahead", EventDue to "Due now", EventOver to "Over").forEach { (c, label) ->
                            Box(Modifier.padding(start = 8.dp).size(7.dp).background(c, RoundedCornerShape(2.dp)))
                            Text(label, color = Jc.Muted, fontSize = 11.sp)
                        }
                    } else {
                        Box(Modifier.padding(start = 8.dp).size(7.dp).background(CalendarBlue, RoundedCornerShape(2.dp)))
                        Text("Calendar", color = Jc.Muted, fontSize = 11.sp)
                    }
                }
            }
            val name = if (focusedDay == today) "today" else focusedDay.format(DateTimeFormatter.ofPattern("EEEE"))
            val hint = if (byDay[focusedDay].orEmpty().isNotEmpty() || eventsByDay[focusedDay].orEmpty().isNotEmpty()) "OK  ${name.replaceFirstChar { it.uppercase() }} in full" else "Nothing scheduled"
            Text("◄ ►  Day   ·   $hint   ·   Back  Home", color = Jc.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun Header(
    title: String,
    place: String?,
    right: String,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(title, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        place?.let { Text(it, color = Jc.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp, bottom = 3.dp)) }
        Box(Modifier.weight(1f))
        Text(right, color = Jc.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
    }
}

@Composable
private fun NowPanel(
    week: WeatherWeek?,
    failed: Boolean,
    modifier: Modifier,
) {
    Column(modifier.background(seePanel(), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
        if (week == null) {
            Text("WEATHER", color = Jc.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(if (failed) (if (Jdvr.prefs.weatherPlace == null) "Set your town in Settings › Home." else "Couldn't load the weather.") else "Loading…", color = Jc.Muted, fontSize = 15.sp)
            return@Column
        }
        val n = week.now
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WeatherIcon(n.sky, n.isDay, 46.dp)
            Column {
                Text("${n.temperature}°", color = Jc.Text, fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 38.sp)
                val hl = if (n.high != null && n.low != null) " · High ${n.high}° Low ${n.low}°" else ""
                Text(n.label + hl, color = Jc.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val today = week.days.firstOrNull()
        val facts =
            listOfNotNull(
                "Feels like" to "${week.feelsLike}°",
                "Wind" to "${week.wind} ${week.windUnit} ${week.windFrom}",
                "Humidity" to "${week.humidity}%",
                today?.sunrise?.let { "Sunrise" to it.time() },
                today?.sunset?.let { "Sunset" to it.time() },
                week.uv?.let { "UV" to "$it ${uvWord(it)}" },
            )
        facts.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (k, v) ->
                    Column(Modifier.weight(1f)) {
                        Text(k, color = Jc.Muted, fontSize = 10.sp, lineHeight = 12.sp)
                        Text(v, color = Jc.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, lineHeight = 15.sp)
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** Your week (short days): the weather now straight on the sky, the next 24 hours in a slim strip. */
@Composable
private fun SkyNow(
    week: WeatherWeek?,
    failed: Boolean,
    modifier: Modifier,
) {
    val shade = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.6f), androidx.compose.ui.geometry.Offset(0f, 2f), 10f))
    Row(modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        if (week == null) {
            Text(if (failed) (if (Jdvr.prefs.weatherPlace == null) "Set your town in Settings › Home." else "Couldn't load the weather.") else "Loading the weather…", color = Jc.Text, fontSize = 16.sp, style = shade)
            return@Row
        }
        val n = week.now
        WeatherIcon(n.sky, n.isDay, 76.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${n.temperature}°", color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Bold, lineHeight = 56.sp, style = shade)
                Text(n.label, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(bottom = 9.dp), style = shade)
            }
            val hl = if (n.high != null && n.low != null) "H ${n.high}° · L ${n.low}°" else null
            val hours = week.hoursFromNow().take(24)
            Text(listOfNotNull(hl, rainSummary(hours)).joinToString(" · "), color = Color(0xFFDDE3EA), fontSize = 13.sp, maxLines = 1, style = shade)
            val today = week.days.firstOrNull()
            Text(
                listOfNotNull("Feels like ${week.feelsLike}°", "Wind ${week.wind} ${week.windUnit} ${week.windFrom}", "Humidity ${week.humidity}%", today?.sunset?.let { "Sunset ${it.time()}" })
                    .joinToString("   "),
                color = Color(0xFFC9D1DC),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = shade,
            )
        }
        val hours = week.hoursFromNow().take(24).filterIndexed { i, _ -> i % 3 == 0 }.take(8)
        if (hours.isNotEmpty()) {
            Row(Modifier.background(Jc.Panel.copy(alpha = 0.55f), RoundedCornerShape(12.dp)).padding(horizontal = 6.dp, vertical = 5.dp)) {
                hours.forEachIndexed { i, h ->
                    Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(if (i == 0) "Now" else h.time.format(Hour), color = Jc.Muted, fontSize = 10.sp, maxLines = 1)
                        WeatherIcon(h.sky, h.isDay, 18.dp)
                        Text("${h.temperature}°", color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("${h.chance ?: 0}%", color = if ((h.chance ?: 0) >= 40) RainBlue else Jc.Muted, fontSize = 9.sp)
                    }
                }
            }
        }
    }
}

private fun uvWord(uv: Int) =
    when {
        uv <= 2 -> "Low"
        uv <= 5 -> "Moderate"
        uv <= 7 -> "High"
        uv <= 10 -> "Very high"
        else -> "Extreme"
    }

@Composable
private fun HoursPanel(
    week: WeatherWeek?,
    modifier: Modifier,
) {
    Column(modifier.background(seePanel(), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        val hours = week?.hoursFromNow().orEmpty().take(24)
        Row(Modifier.fillMaxWidth()) {
            Text("NEXT 24 HOURS", color = Jc.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            rainSummary(hours)?.let { Text(it, color = Jc.Muted, fontSize = 11.sp) }
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            hours.filterIndexed { i, _ -> i % 3 == 0 }.take(8).forEachIndexed { i, h ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(seePanel2(), RoundedCornerShape(8.dp)).padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(if (i == 0) "Now" else h.time.format(Hour), color = Jc.Muted, fontSize = 11.sp, maxLines = 1)
                    WeatherIcon(h.sky, h.isDay, 24.dp)
                    Text("${h.temperature}°", color = Jc.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("${h.chance ?: 0}%", color = if ((h.chance ?: 0) >= 40) RainBlue else Jc.Muted, fontSize = 10.sp)
                }
            }
        }
    }
}

private val RainBlue = Color(0xFF8FC1EE)
private val CalendarBlue = Color(0xFF7CC2FF)

/** "Rain ends around 8 PM" / "Rain likely from 3 PM" over the next 24 hours, or nothing. */
private fun rainSummary(hours: List<WeatherHour>): String? {
    if (hours.isEmpty()) return null
    val wet = { h: WeatherHour -> (h.chance ?: 0) >= 50 }
    return if (wet(hours.first())) {
        hours.firstOrNull { !wet(it) }?.let { "Rain or snow ends around ${it.time.format(Hour)}" } ?: "Rain or snow most of the day"
    } else {
        hours.firstOrNull(wet)?.let { "Rain or snow likely from ${it.time.format(Hour)}" } ?: "No rain expected"
    }
}

@Composable
private fun DayColumn(
    date: LocalDate,
    weather: WeatherDay?,
    items: List<WeekItem>,
    events: List<CalendarEvent>,
    focus: FocusRequester?,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    // Up to 4 lines (Settings › Home › Your week days: Short); else as many as fit.
    short: Boolean = false,
) {
    val today = LocalDate.now()
    Surface(
        onClick = onClick,
        modifier =
            modifier
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged { if (it.isFocused) onFocused() },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = seePanel(), focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
        border =
            ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(2.dp, Jc.Line)),
                focusedBorder = Border(BorderStroke(2.dp, Jc.Focus)),
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(if (date == today) "Today" else date.format(ShortDay), fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(date.format(ShortDate), color = Jc.Muted, fontSize = 10.sp)
            }
            if (weather != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    WeatherIcon(weather.sky, true, if (short) 38.dp else 30.dp)
                    Column {
                        Text("${weather.high}°", fontSize = if (short) 20.sp else 17.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                        Text("${weather.low}°", color = Jc.Muted, fontSize = 12.sp, lineHeight = 14.sp)
                    }
                }
                Text("${weather.chance}% · ${weather.label}", color = if (weather.chance >= 40) RainBlue else Jc.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Jc.Line))
            val now = tickingNow()
            val colours = Jdvr.prefs.eventTimeColours
            // Today, short: what's over is left out (it's on the day's own page, greyed).
            val dropPast = short && date == today
            val evLines =
                events
                    .filter { !dropPast || !eventOver(it, now) }
                    .map { DayLine(if (it.allDay) "All day" else it.start.time(), it.title, eventColor(it, now), true, it.allDay, if (it.start.toLocalDate() == date) it.start else date.atStartOfDay()) }
            val recLines =
                items
                    .filter { !dropPast || (it.end ?: it.start).isAfter(now) }
                    .map { DayLine(it.start.time(), it.r.name, Jc.Recording, false, false, it.start) }
            // Today's all over (left out): say so rather than "Nothing scheduled".
            val empty = if (dropPast && (events.isNotEmpty() || items.isNotEmpty())) "Nothing more today" else "Nothing scheduled"
            if (short) {
                DayLines(evLines, recLines, 4, colours, empty)
            } else {
                // As many as fit (one line each), the last place saying how many more.
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    DayLines(evLines, recLines, maxOf(1, ((maxHeight.value + 6f) / 32f).toInt()), colours, empty)
                }
            }
        }
    }
}

/** One line of a day card: a calendar event or a recording. */
private class DayLine(
    val time: String,
    val title: String,
    val color: Color,
    val event: Boolean,
    val allDay: Boolean,
    val at: LocalDateTime,
)

/**
 * The lines a day card shows in [max] places. All of them if they fit; otherwise the calendar
 * events take the places first (a marathon of recordings must not push an event out of sight),
 * then the earliest recordings, the last place saying what's left ("+6 recordings"). What's shown
 * stays in time order, all-day events first. Returns the lines and the hidden events and recordings.
 */
private fun pickDayLines(
    events: List<DayLine>,
    recordings: List<DayLine>,
    max: Int,
): Triple<List<DayLine>, Int, Int> {
    val order = compareBy<DayLine>({ !it.allDay }, { it.at })
    if (events.size + recordings.size <= max) return Triple((events + recordings).sortedWith(order), 0, 0)
    val places = maxOf(0, max - 1)
    val e = events.sortedWith(order).take(places)
    val r = recordings.sortedWith(order).take(places - e.size)
    return Triple((e + r).sortedWith(order), events.size - e.size, recordings.size - r.size)
}

@Composable
private fun DayLines(
    events: List<DayLine>,
    recordings: List<DayLine>,
    max: Int,
    timeColours: Boolean,
    empty: String,
) {
    val (shown, moreEvents, moreRecordings) = pickDayLines(events, recordings, max)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (events.isEmpty() && recordings.isEmpty()) Text(empty, color = Jc.Muted, fontSize = 12.sp, maxLines = 2)
        shown.forEach { l ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                // A dot for a recording, a small square for a calendar event.
                Box(Modifier.padding(top = 4.dp).size(6.dp).background(l.color, RoundedCornerShape(if (l.event) 1.dp else 3.dp)))
                Column {
                    Text(l.time, color = Jc.Muted, fontSize = 10.sp, maxLines = 1, lineHeight = 12.sp)
                    // A calendar event that's over: greyed out.
                    Text(l.title, color = if (l.event && l.color == EventOver && timeColours) EventOver else Color.Unspecified, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                }
            }
        }
        if (moreEvents + moreRecordings > 0) {
            // Hidden events named first, in the event colour: there's more on the calendar that day.
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                fun n(count: Int, one: String) = "$count $one${if (count == 1) "" else "s"}"
                if (moreEvents > 0) Text("+" + n(moreEvents, "event"), color = if (timeColours) EventAhead else CalendarBlue, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (moreRecordings > 0) Text((if (moreEvents > 0) "· " else "+") + n(moreRecordings, "recording"), color = Jc.Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---- one day in full -----------------------------------------------------------------------------

@Composable
private fun DayPage(
    date: LocalDate,
    week: WeatherWeek?,
    items: List<WeekItem>,
    events: List<CalendarEvent>,
    // The programme panel is up: when it closes, focus goes back to the row that opened it.
    panelOpen: Boolean,
    previous: LocalDate?,
    next: LocalDate?,
    note: String?,
    onDay: (LocalDate) -> Unit,
    onOpenEvent: (CalendarEvent) -> Unit,
    onOpen: (WeekItem) -> Unit,
) {
    val prefs = Jdvr.prefs
    val rowFocus = remember(date) { mutableMapOf<String, FocusRequester>() }
    var opened by remember(date) { mutableStateOf<String?>(null) }
    // Recordings and events in one list, by time (all-day events first); keys "r…" and "e…".
    val rows: List<Any> =
        events.filter { it.allDay } +
            (items.map { it.start to it } + events.filter { !it.allDay }.map { (if (it.start.toLocalDate() == date) it.start else date.atStartOfDay()) to it })
                .sortedBy { it.first }
                .map { it.second }
    fun keyOf(row: Any) = if (row is WeekItem) "r" + row.r.timerId else "e" + (row as CalendarEvent).key
    LaunchedEffect(date) { rows.firstOrNull()?.let { rowFocus.getOrPut(keyOf(it)) { FocusRequester() } }?.focusSoon(1500) }
    LaunchedEffect(panelOpen) {
        // Back to the row that opened it (or, a hidden event's gone, the first).
        if (!panelOpen) (opened?.let { rowFocus[it] }?.takeIf { opened in rows.map(::keyOf) } ?: rows.firstOrNull()?.let { rowFocus[keyOf(it)] })?.focusSoon(1000)
    }
    // The footer follows the focused row: a recording opens its programme, an event its details.
    var focusedIsEvent by remember(date) { mutableStateOf(rows.firstOrNull() is CalendarEvent) }
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 28.dp, top = 18.dp, end = 28.dp, bottom = 12.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> {
                        previous?.let(onDay)
                        true
                    }
                    Key.DirectionRight -> {
                        next?.let(onDay)
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val nav = listOfNotNull(previous?.let { "◄ " + it.format(DateTimeFormatter.ofPattern("EEEE")) }, next?.let { it.format(DateTimeFormatter.ofPattern("EEEE")) + " ►" }).joinToString("   ·   ")
        Header(date.format(LongDay), prefs.weatherPlace?.name, nav)
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DayWeather(date, week, Modifier.width(246.dp).fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Text("THE DAY", color = Jc.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    val counts =
                        listOfNotNull(
                            items.size.takeIf { it > 0 }?.let { "$it recording" + if (it == 1) "" else "s" },
                            events.size.takeIf { it > 0 }?.let { "$it event" + if (it == 1) "" else "s" },
                        ).joinToString(" · ")
                    Text(note ?: counts, color = if (note != null) Jc.Amber else Jc.Muted, fontSize = 11.sp)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(rows, key = { keyOf(it) }) { row ->
                        val focus = Modifier.focusRequester(rowFocus.getOrPut(keyOf(row)) { FocusRequester() }).onFocusChanged { if (it.isFocused) focusedIsEvent = row is CalendarEvent }
                        if (row is WeekItem) {
                            AgendaRow(row, week, focus) {
                                opened = keyOf(row)
                                onOpen(row)
                            }
                        } else {
                            EventRow(row as CalendarEvent, date, week, focus) {
                                opened = keyOf(row)
                                onOpenEvent(row)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text("Weather beside each item is the forecast for when it starts", color = Jc.Muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text("▲ ▼  " + (if (events.isEmpty()) "Recording" else "Item") + "   ·   OK  " + (if (focusedIsEvent) "Details" else "Programme") + "   ·   ◄ ►  Day   ·   Back  Week", color = Jc.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun DayWeather(
    date: LocalDate,
    week: WeatherWeek?,
    modifier: Modifier,
) {
    Column(modifier.background(seePanel(), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val d = week?.days?.firstOrNull { it.date == date }
        if (week == null || d == null) {
            Text("WEATHER", color = Jc.Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(if (week == null) "No weather for this day." else "Beyond the forecast.", color = Jc.Muted, fontSize = 14.sp)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            WeatherIcon(d.sky, true, 40.dp)
            Column {
                Text("${d.high}° / ${d.low}°", color = Jc.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${d.label} · ${d.chance}% chance of rain or snow", color = Jc.Muted, fontSize = 11.sp, maxLines = 2, lineHeight = 13.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            d.sunrise?.let { Fact("Sunrise", it.time()) }
            d.sunset?.let { Fact("Sunset", it.time()) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Jc.Line))
        // Every two hours from 6 AM (today: from this hour) to 10 PM.
        val now = week.at.withMinute(0).withSecond(0).withNano(0)
        val hours = week.hours.filter { it.time.toLocalDate() == date && it.time.hour in 6..22 && it.time.hour % 2 == 0 && !it.time.isBefore(now.minusHours(1)) }
        hours.forEachIndexed { i, h ->
            Row(
                Modifier.fillMaxWidth().background(if (i % 2 == 0) seePanel2() else Color.Transparent, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(h.time.format(Hour), color = Jc.Muted, fontSize = 11.sp, modifier = Modifier.width(42.dp))
                WeatherIcon(h.sky, h.isDay, 16.dp)
                Text(h.label, color = Jc.Text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp))
                Text("${h.temperature}°", color = Jc.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(32.dp))
                Text("${h.chance ?: 0}%", color = Jc.Muted, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.width(32.dp))
            }
        }
    }
}

@Composable
private fun Fact(
    k: String,
    v: String,
) {
    Column {
        Text(k, color = Jc.Muted, fontSize = 10.sp)
        Text(v, color = Jc.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AgendaRow(
    item: WeekItem,
    week: WeatherWeek?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val r = item.r
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = seePanel(), focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
        border =
            ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(2.dp, Jc.Line)),
                focusedBorder = Border(BorderStroke(2.dp, Jc.Focus)),
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.width(76.dp)) {
                Text(item.start.time(), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                item.end?.let { Text("to ${it.time()}", color = Jc.Muted, fontSize = 10.sp) }
            }
            Box(Modifier.width(58.dp).height(36.dp).background(seePanel2(), RoundedCornerShape(6.dp)).padding(4.dp), contentAlignment = Alignment.Center) {
                val logo = item.channel?.logoUrl
                if (logo != null) {
                    AsyncImage(model = logo, contentDescription = item.channel.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                } else {
                    Text(r.channelName ?: r.channelNumber ?: "", fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(r.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(r.seasonEpisode, r.episodeTitle?.takeIf { it.isNotBlank() }, listOfNotNull(r.channelNumber, r.channelName).joinToString(" ").takeIf { it.isNotBlank() }, if (r.isRepeat) "Repeat" else null)
                if (detail.isNotEmpty()) Text(detail.joinToString(" · "), color = Jc.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val how =
                    when (r.kind) {
                        "favourite" -> "favourite: ${r.favourite ?: "Recording Favourites"}"
                        "series" -> "series recording"
                        else -> "one-off"
                    }
                Text((if (r.recordingNow) "● Recording now · " else "● Will record · ") + how, color = Jc.Recording, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            val h = week?.hourAt(item.start)
            if (h != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeatherIcon(h.sky, h.isDay, 22.dp)
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${h.temperature}°", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(h.label, color = Jc.Muted, fontSize = 9.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A calendar event on the day page: OK opens its details. */
@Composable
private fun EventRow(
    e: CalendarEvent,
    date: LocalDate,
    week: WeatherWeek?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = seePanel(), focusedContainerColor = Jc.FocusFill, contentColor = Jc.Text, focusedContentColor = Jc.Text),
        border =
            ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(2.dp, Jc.Line)),
                focusedBorder = Border(BorderStroke(2.dp, Jc.Focus)),
            ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        val now = tickingNow()
        val over = Jdvr.prefs.eventTimeColours && eventOver(e, now)
        Row(
            Modifier.fillMaxWidth().alpha(if (over) 0.5f else 1f).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.width(76.dp)) {
                val startsToday = e.start.toLocalDate() == date
                Text(if (e.allDay) "All day" else if (startsToday) e.start.time() else "Continues", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (!e.allDay && e.end.toLocalDate() == date) Text("to ${e.end.time()}", color = Jc.Muted, fontSize = 10.sp)
            }
            val c = eventColor(e, now)
            Box(
                Modifier
                    .width(58.dp)
                    .height(36.dp)
                    .background(c.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                    .border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) { CalendarGlyph(c) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(e.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                e.location?.let { Text(it, color = Jc.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(e.calendar.ifBlank { "Calendar" } + (if (Jdvr.prefs.reminds(e.eventId) && !e.allDay) "  ·  reminder ${Jdvr.prefs.reminderMinutes} min before" else ""), color = if (Jdvr.prefs.eventTimeColours) calendarColor(e) else c, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            val h = if (e.allDay || e.start.toLocalDate() != date) null else week?.hourAt(e.start)
            if (h != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeatherIcon(h.sky, h.isDay, 22.dp)
                    Column(horizontalAlignment = Alignment.End) {
                        Text("${h.temperature}°", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(h.label, color = Jc.Muted, fontSize = 9.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** A small calendar page (an event's mark on the day page). */
@Composable
private fun CalendarGlyph(c: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.08f)
        drawRoundRect(c, topLeft = androidx.compose.ui.geometry.Offset(w * 0.12f, w * 0.2f), size = androidx.compose.ui.geometry.Size(w * 0.76f, w * 0.68f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = stroke)
        drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.12f, w * 0.42f), androidx.compose.ui.geometry.Offset(w * 0.88f, w * 0.42f), strokeWidth = w * 0.08f)
        drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.33f, w * 0.1f), androidx.compose.ui.geometry.Offset(w * 0.33f, w * 0.28f), strokeWidth = w * 0.08f)
        drawLine(c, androidx.compose.ui.geometry.Offset(w * 0.67f, w * 0.1f), androidx.compose.ui.geometry.Offset(w * 0.67f, w * 0.28f), strokeWidth = w * 0.08f)
    }
}
