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
    // The account's own calendar (named after its address): shown as "Main calendar".
    val primary: Boolean = false,
)

/** One event, in this TV's time. All-day events run from the start of [start]'s day. */
data class CalendarEvent(
    val key: String,
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val location: String?,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val calendar: String,
    val color: Int,
    val description: String? = null,
    // The repeat rule ("FREQ=WEEKLY;BYDAY=SU"), for "Every Sunday".
    val rrule: String? = null,
)

/** What the details panel adds: who's invited, and the event's Google Calendar link. */
data class EventExtras(
    val guests: List<String>,
    val link: String?,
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
                                    primary = owner.equals(c.getString(2).orEmpty(), ignoreCase = true),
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
                            CalendarContract.Instances.DESCRIPTION,
                            CalendarContract.Instances.RRULE,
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
                                    eventId = c.getLong(0),
                                    calendarId = c.getLong(6),
                                    title = c.getString(1)?.takeIf { it.isNotBlank() } ?: "(No title)",
                                    location = c.getString(2)?.takeIf { it.isNotBlank() },
                                    start = s,
                                    end = time(c.getLong(4)),
                                    allDay = allDay,
                                    calendar = c.getString(7).orEmpty(),
                                    color = c.getInt(8),
                                    description = c.getString(9)?.takeIf { it.isNotBlank() },
                                    rrule = c.getString(10)?.takeIf { it.isNotBlank() },
                                )
                        }
                    }
            }
            out
        }

    /**
     * Guests, and the event's page on Google Calendar (for the phone: the QR code). The link is
     * Google's own "eid": the event's Google id and its calendar's address, base64; none for an
     * event that isn't Google's.
     */
    suspend fun extras(
        context: Context,
        e: CalendarEvent,
    ): EventExtras =
        withContext(Dispatchers.IO) {
            if (!permitted(context)) return@withContext EventExtras(emptyList(), null)
            val r = context.contentResolver
            val guests =
                runCatching {
                    r
                        .query(
                            CalendarContract.Attendees.CONTENT_URI,
                            arrayOf(CalendarContract.Attendees.ATTENDEE_NAME, CalendarContract.Attendees.ATTENDEE_EMAIL),
                            "${CalendarContract.Attendees.EVENT_ID} = ?",
                            arrayOf(e.eventId.toString()),
                            null,
                        )?.use { c ->
                            buildList {
                                while (c.moveToNext()) {
                                    val name = c.getString(0)?.takeIf { it.isNotBlank() } ?: c.getString(1)?.substringBefore('@')
                                    name?.let { add(it) }
                                }
                            }
                        }
                }.getOrNull().orEmpty()
            val syncId =
                runCatching {
                    r
                        .query(
                            android.content.ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.eventId),
                            arrayOf(CalendarContract.Events._SYNC_ID),
                            null,
                            null,
                            null,
                        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
            val owner =
                runCatching {
                    r
                        .query(
                            android.content.ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, e.calendarId),
                            arrayOf(CalendarContract.Calendars.OWNER_ACCOUNT, CalendarContract.Calendars.ACCOUNT_TYPE),
                            null,
                            null,
                            null,
                        )?.use { c -> if (c.moveToFirst() && c.getString(1) == "com.google") c.getString(0) else null }
                }.getOrNull()
            val link =
                if (syncId.isNullOrBlank() || owner.isNullOrBlank()) {
                    null
                } else {
                    // A repeating event's one day: "<id>_<UTC start>"; the link opens that day's.
                    val id = syncId.substringBefore('_')
                    val eid =
                        android.util.Base64.encodeToString(
                            "$id $owner".toByteArray(),
                            android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING or android.util.Base64.URL_SAFE,
                        )
                    "https://www.google.com/calendar/event?eid=$eid"
                }
            EventExtras(guests.distinct(), link)
        }

    /**
     * Ask Android to sync the calendars now (as a calendar app's refresh does) instead of waiting
     * for its own schedule: each account that has a calendar here.
     */
    suspend fun syncNow(context: Context) =
        withContext(Dispatchers.IO) {
            if (!permitted(context)) return@withContext
            runCatching {
                val accounts = mutableSetOf<android.accounts.Account>()
                context.contentResolver
                    .query(
                        CalendarContract.Calendars.CONTENT_URI,
                        arrayOf(CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.ACCOUNT_TYPE),
                        null,
                        null,
                        null,
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(0) ?: continue
                            val type = c.getString(1) ?: continue
                            if (type != CalendarContract.ACCOUNT_TYPE_LOCAL) accounts += android.accounts.Account(name, type)
                        }
                    }
                val extras =
                    android.os.Bundle().apply {
                        putBoolean(android.content.ContentResolver.SYNC_EXTRAS_MANUAL, true)
                        putBoolean(android.content.ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
                    }
                accounts.forEach { android.content.ContentResolver.requestSync(it, CalendarContract.AUTHORITY, extras) }
            }
        }

    /** Calls [onChange] (on the main thread) whenever the calendar store changes, e.g. a sync landed. */
    fun watch(
        context: Context,
        onChange: () -> Unit,
    ): () -> Unit {
        val observer =
            object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = onChange()
            }
        runCatching { context.contentResolver.registerContentObserver(android.net.Uri.parse("content://" + CalendarContract.AUTHORITY), true, observer) }
        return { runCatching { context.contentResolver.unregisterContentObserver(observer) } }
    }
}
