package com.mackandall.jdvr.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** A calendar on this TV (the Google account's own, shared ones, holidays, birthdays). */
data class TvCalendar(
    val id: Long,
    val name: String,
    val account: String,
    val color: Int,
    // Google's holiday calendars: left out until chosen (they'd fill every week).
    val holidays: Boolean,
)

/** One event, in this TV's time. All-day events run from the start of [start]'s day. */
data class CalendarEvent(
    val key: String,
    val title: String,
    val location: String?,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val calendar: String,
    val color: Int,
)

/**
 * The family's calendar on Your week: what the TV's Google account syncs into Android's own
 * calendar store (no sign-in of our own). A TV without one (Fire TV, or no Google account) has no
 * calendars, and the calendar parts stay out of sight.
 */
object TvCalendars {
    /** Android's calendar store is on this TV at all. */
    fun available(context: Context): Boolean = context.packageManager.resolveContentProvider(CalendarContract.AUTHORITY, 0) != null

    fun permitted(context: Context): Boolean = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    suspend fun calendars(context: Context): List<TvCalendar> =
        withContext(Dispatchers.IO) {
            if (!permitted(context)) return@withContext emptyList()
            val out = mutableListOf<TvCalendar>()
            runCatching {
                context.contentResolver
                    .query(
                        CalendarContract.Calendars.CONTENT_URI,
                        arrayOf(
                            CalendarContract.Calendars._ID,
                            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                            CalendarContract.Calendars.ACCOUNT_NAME,
                            CalendarContract.Calendars.CALENDAR_COLOR,
                            CalendarContract.Calendars.OWNER_ACCOUNT,
                        ),
                        "${CalendarContract.Calendars.VISIBLE} = 1",
                        null,
                        CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val owner = c.getString(4).orEmpty()
                            out +=
                                TvCalendar(
                                    id = c.getLong(0),
                                    name = c.getString(1) ?: "Calendar",
                                    account = c.getString(2).orEmpty(),
                                    color = c.getInt(3),
                                    holidays = owner.contains("#holiday@"),
                                )
                        }
                    }
            }
            out
        }

    /** Events from [from] through [days] days, in the chosen calendars, soonest first. */
    suspend fun events(
        context: Context,
        calendarIds: Set<Long>,
        from: LocalDate,
        days: Int,
    ): List<CalendarEvent> =
        withContext(Dispatchers.IO) {
            if (!permitted(context) || calendarIds.isEmpty()) return@withContext emptyList()
            val zone = ZoneId.systemDefault()
            val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = from.plusDays(days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
            val uri =
                CalendarContract.Instances.CONTENT_URI
                    .buildUpon()
                    .also {
                        android.content.ContentUris.appendId(it, begin)
                        android.content.ContentUris.appendId(it, end)
                    }.build()
            val out = mutableListOf<CalendarEvent>()
            runCatching {
                context.contentResolver
                    .query(
                        uri,
                        arrayOf(
                            CalendarContract.Instances.EVENT_ID,
                            CalendarContract.Instances.TITLE,
                            CalendarContract.Instances.EVENT_LOCATION,
                            CalendarContract.Instances.BEGIN,
                            CalendarContract.Instances.END,
                            CalendarContract.Instances.ALL_DAY,
                            CalendarContract.Instances.CALENDAR_ID,
                            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                            CalendarContract.Instances.DISPLAY_COLOR,
                        ),
                        "${CalendarContract.Instances.CALENDAR_ID} IN (${calendarIds.joinToString(",")})",
                        null,
                        "${CalendarContract.Instances.BEGIN} ASC",
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val allDay = c.getInt(5) == 1
                            // All-day events are stored at UTC midnight: their date is the UTC one.
                            fun time(ms: Long) =
                                if (allDay) {
                                    LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneOffset.UTC)
                                } else {
                                    LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)
                                }
                            val s = time(c.getLong(3))
                            out +=
                                CalendarEvent(
                                    key = "${c.getLong(0)}-${c.getLong(3)}",
                                    title = c.getString(1)?.takeIf { it.isNotBlank() } ?: "(No title)",
                                    location = c.getString(2)?.takeIf { it.isNotBlank() },
                                    start = s,
                                    end = time(c.getLong(4)),
                                    allDay = allDay,
                                    calendar = c.getString(7).orEmpty(),
                                    color = c.getInt(8),
                                )
                        }
                    }
            }
            out
        }
}
