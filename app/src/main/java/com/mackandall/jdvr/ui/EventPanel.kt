package com.mackandall.jdvr.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.CalendarEvent
import com.mackandall.jdvr.data.EventExtras
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Prefs
import com.mackandall.jdvr.data.TvCalendars
import com.mackandall.jdvr.data.WeatherWeek
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/*
 * A calendar event on Your week, opened: its details, the weather across it, and what a TV can do
 * with it — remind on screen before it starts, hide it here, or open it on a phone (a QR code to
 * Google Calendar, where it can be changed or cancelled). Nothing changes in Google from the TV.
 */

private val Hour = DateTimeFormatter.ofPattern("h a")
private val WhenDay = DateTimeFormatter.ofPattern("EEEE, MMMM d")

internal fun eventDot(e: CalendarEvent) = Color(e.color or 0xFF000000.toInt())

/** "Every Sunday", "Every day", "Every month"… from the event's repeat rule; null when it doesn't repeat. */
internal fun repeatText(
    rrule: String?,
    start: LocalDateTime,
): String? {
    val parts = rrule?.split(';')?.mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { it[0] to it[1] } }?.toMap() ?: return null
    val every = (parts["INTERVAL"]?.toIntOrNull() ?: 1).takeIf { it > 1 }
    val days =
        parts["BYDAY"]?.split(',')?.mapNotNull { d ->
            when (d.takeLast(2)) {
                "MO" -> "Monday"
                "TU" -> "Tuesday"
                "WE" -> "Wednesday"
                "TH" -> "Thursday"
                "FR" -> "Friday"
                "SA" -> "Saturday"
                "SU" -> "Sunday"
                else -> null
            }
        }
    return when (parts["FREQ"]) {
        "DAILY" -> if (every != null) "Every $every days" else "Every day"
        "WEEKLY" -> {
            val on = (days?.takeIf { it.isNotEmpty() } ?: listOf(start.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }))
            val list = if (on.size == 5 && "Saturday" !in on && "Sunday" !in on) "weekday" else on.joinToString(", ")
            if (every != null) "Every $every weeks on $list" else "Every $list"
        }
        "MONTHLY" -> if (every != null) "Every $every months" else "Every month"
        "YEARLY" -> "Every year"
        else -> "Repeats"
    }
}

/** When: "All day", "1:15 PM – 5:15 PM", or across days. */
internal fun eventWhen(e: CalendarEvent): String =
    when {
        e.allDay && e.end.toLocalDate().minusDays(1) > e.start.toLocalDate() -> "All day, " + e.start.format(WhenDay) + " to " + e.end.minusDays(1).format(WhenDay)
        e.allDay -> "All day, " + e.start.format(WhenDay)
        e.end.toLocalDate() != e.start.toLocalDate() -> e.start.format(WhenDay) + " " + e.start.time() + " to " + e.end.format(WhenDay) + " " + e.end.time()
        else -> e.start.format(WhenDay) + " · " + e.start.time() + " – " + e.end.time()
    }

@Composable
internal fun EventPanel(
    e: CalendarEvent,
    week: WeatherWeek?,
    onHidden: (String) -> Unit,
) {
    val prefs = Jdvr.prefs
    val context = LocalContext.current
    var extras by remember(e.key) { mutableStateOf<EventExtras?>(null) }
    LaunchedEffect(e.key) { extras = TvCalendars.extras(context, e) }
    val first = remember { FocusRequester() }
    LaunchedEffect(e.key) { first.focusSoon(1000) }
    var confirmHide by remember(e.key) { mutableStateOf(false) }
    val c = eventDot(e)

    Row(Modifier.width(620.dp).fillMaxSize().padding(22.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(9.dp).background(c, RoundedCornerShape(2.dp)))
                Text(e.calendar.ifBlank { "Calendar" }, color = c, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(e.title, color = Jc.Title, fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp)
            Text(eventWhen(e), color = Jc.Text, fontSize = 15.sp)
            repeatText(e.rrule, e.start)?.let { Text(it, color = Jc.Muted, fontSize = 13.sp) }
            e.location?.let { Text("📍 $it", color = Jc.Text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            extras?.guests?.takeIf { it.isNotEmpty() }?.let { g ->
                Text("With " + (if (g.size <= 4) g.joinToString(", ") else g.take(3).joinToString(", ") + " and ${g.size - 3} more"), color = Jc.Muted, fontSize = 13.sp)
            }
            // The weather across it (hour by hour, up to 8); an all-day event: that day's.
            if (week != null) {
                val day = week.days.firstOrNull { it.date == e.start.toLocalDate() }
                val hours =
                    if (e.allDay) {
                        emptyList()
                    } else {
                        week.hours.filter { !it.time.isBefore(e.start.withMinute(0)) && it.time.isBefore(e.end) }.let { hs -> if (hs.size > 8) hs.filterIndexed { i, _ -> i % ((hs.size + 7) / 8) == 0 } else hs }
                    }
                if (hours.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                        hours.forEach { h ->
                            Column(
                                Modifier.background(Jc.Panel2, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(h.time.format(Hour), color = Jc.Muted, fontSize = 10.sp)
                                WeatherIcon(h.sky, h.isDay, 20.dp)
                                Text("${h.temperature}°", color = Jc.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text("${h.chance ?: 0}%", color = Jc.Muted, fontSize = 9.sp)
                            }
                        }
                    }
                } else if (day != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WeatherIcon(day.sky, true, 24.dp)
                        Text("${day.label} · ${day.high}° / ${day.low}° · ${day.chance}% chance of rain or snow", color = Jc.Text, fontSize = 13.sp)
                    }
                }
            }
            e.description?.let { d ->
                val text = d.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]+>"), "").replace("&nbsp;", " ").replace("&amp;", "&").trim()
                if (text.isNotEmpty()) ScrollingOverview(text, 4)
            }
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val remindAll = prefs.eventReminders == Prefs.REMIND_ALL
                val on = prefs.reminds(e.eventId)
                Button(
                    when {
                        prefs.eventReminders == Prefs.OFF -> "Reminders are off (Settings › Home)"
                        remindAll -> "Reminds ${prefs.reminderMinutes} min before (all events)"
                        on -> "✓ Remind me ${prefs.reminderMinutes} min before"
                        else -> "Remind me ${prefs.reminderMinutes} min before"
                    },
                    modifier = Modifier.focusRequester(first),
                ) {
                    if (prefs.eventReminders == Prefs.REMIND_CHOSEN) prefs.toggleRemind(e.eventId)
                }
                Button(if (confirmHide) "Press again to hide it on this TV" else "Hide on this TV") {
                    if (!confirmHide) {
                        confirmHide = true
                    } else {
                        prefs.hideEvent(e.eventId)
                        onHidden("Hidden on this TV: ${e.title} (Settings › Home shows hidden events again)")
                    }
                }
            }
        }
        // The phone: Google Calendar there changes or cancels it.
        Column(Modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val link = extras?.link
            if (link != null) {
                Box(Modifier.background(Color.White, RoundedCornerShape(10.dp)).padding(10.dp)) { QrCode(link, 150.dp) }
                Text("Scan to open it on your phone, to change or cancel it", color = Jc.Muted, fontSize = 12.sp, lineHeight = 15.sp)
            } else if (extras != null) {
                Text("Change or cancel it in Google Calendar on your phone.", color = Jc.Muted, fontSize = 12.sp, lineHeight = 15.sp)
            }
        }
    }
}

/** A QR code, black on the white its caller puts behind it. */
@Composable
internal fun QrCode(
    text: String,
    size: Dp,
) {
    val matrix =
        remember(text) {
            runCatching {
                com.google.zxing.qrcode
                    .QRCodeWriter()
                    .encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))
            }.getOrNull()
        } ?: return
    Canvas(Modifier.size(size)) {
        val n = matrix.width
        val cell = this.size.width / n
        for (y in 0 until n) {
            for (x in 0 until n) {
                if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
    }
}

/**
 * Reminders on screen (Settings › Home › Event reminders): a card at the top right a set time
 * before an event starts, over whatever is on, for 20 seconds. Each event once.
 */
@Composable
fun EventReminders() {
    val prefs = Jdvr.prefs
    val context = LocalContext.current
    var card by remember { mutableStateOf<CalendarEvent?>(null) }
    val done = remember { mutableSetOf<String>() }
    LaunchedEffect(prefs.calendarOn, prefs.eventReminders, prefs.reminderMinutes) {
        if (!prefs.calendarOn || prefs.eventReminders == Prefs.OFF) return@LaunchedEffect
        var minutes = 0
        while (true) {
            // Every 15 minutes, ask Android to sync (its own schedule can lag behind a phone's change).
            if (minutes % 15 == 0) TvCalendars.syncNow(context)
            minutes++
            if (TvCalendars.permitted(context)) {
                val ids = TvCalendars.calendars(context).filter { prefs.calendarShown(it) }.map { it.id }.toSet()
                val now = LocalDateTime.now()
                val due =
                    TvCalendars
                        .events(context, ids, LocalDate.now(), 2)
                        .filter { e ->
                            !e.allDay && e.eventId.toString() !in prefs.hiddenEvents && prefs.reminds(e.eventId) && e.key !in done &&
                                !now.isBefore(e.start.minusMinutes(prefs.reminderMinutes.toLong())) && now.isBefore(e.start)
                        }
                due.firstOrNull()?.let {
                    done += it.key
                    card = it
                }
            }
            delay(60_000)
        }
    }
    LaunchedEffect(card) {
        if (card != null) {
            delay(20_000)
            card = null
        }
    }
    val e = card ?: return
    Box(Modifier.fillMaxSize().padding(top = 28.dp, end = 28.dp), contentAlignment = Alignment.TopEnd) {
        Row(
            Modifier.width(520.dp).background(Jc.Sheet, RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).background(eventDot(e), RoundedCornerShape(3.dp)))
            Column(Modifier.weight(1f)) {
                val mins = java.time.Duration.between(LocalDateTime.now(), e.start).toMinutes().coerceAtLeast(0)
                Text(e.title, color = Jc.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(if (mins <= 1) "Starting now" else "In $mins min, at ${e.start.time()}", e.location).joinToString(" · "),
                    color = Jc.Muted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
