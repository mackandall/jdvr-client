package com.mackandall.jdvr.data

import org.jellyfin.sdk.model.api.PlayMethod
import java.time.LocalDateTime
import java.util.UUID

/** A live channel, with what's on now. */
data class Channel(
    val id: UUID,
    val number: String,
    val name: String,
    val logoUrl: String?,
    val now: Program?,
)

/** A guide entry. [rawEpisodeTitle] still carries Episode History's marks ("💾 Ranch Dressing"). */
data class Program(
    val id: UUID,
    val channelId: UUID,
    val name: String,
    val rawEpisodeTitle: String?,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val overview: String?,
    val isMovie: Boolean,
    val isSeries: Boolean,
    val isRepeat: Boolean,
    val season: Int?,
    val episode: Int?,
    val timerId: String?,
    val seriesTimerId: String?,
    // Year made, rating (TV-14) and genres, as the web client's programme page shows them.
    val year: Int? = null,
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    // A stand-in for a channel with no guide data (see [noGuide]): OK on it watches the channel.
    val noGuide: Boolean = false,
    // First run: a series not marked repeat (the web guide's "New"), or "[NEW]" in its title.
    val isNew: Boolean = false,
) {
    val isRecording: Boolean get() = timerId != null
    val seasonEpisode: String? get() = if (season != null && episode != null) "S$season:E$episode" else null

    fun isOn(at: LocalDateTime = LocalDateTime.now()) = !start.isAfter(at) && end.isAfter(at)

    companion object {
        /**
         * A "No guide data" entry filling [from]–[to] on a channel the guide has nothing for (an IPTV
         * channel without listings): something to land on and press OK to watch.
         */
        fun noGuide(
            channelId: UUID,
            from: LocalDateTime,
            to: LocalDateTime,
        ) = Program(
            id = UUID.nameUUIDFromBytes("noguide:$channelId:$from".toByteArray()),
            channelId = channelId,
            name = "No guide data",
            rawEpisodeTitle = null,
            start = from,
            end = to,
            overview = "No listings here for this channel. OK watches it.",
            isMovie = false,
            isSeries = false,
            isRepeat = false,
            season = null,
            episode = null,
            timerId = null,
            seriesTimerId = null,
            noGuide = true,
        )

        /**
         * One channel's [programs] with every stretch of [from]–[to] they leave empty filled by a
         * [noGuide] entry: listings that stop early, start late or have a hole leave nothing to land
         * on there either. Gaps of a few minutes (a listing's rounding) stay as they are.
         */
        fun fillGaps(
            programs: List<Program>,
            channelId: UUID,
            from: LocalDateTime,
            to: LocalDateTime,
        ): List<Program> {
            val sorted = programs.sortedBy { it.start }
            val gaps = mutableListOf<Program>()
            var at = from

            fun gapUntil(end: LocalDateTime) {
                if (java.time.Duration.between(at, end).toMinutes() >= MIN_GAP_MINUTES) gaps += noGuide(channelId, at, end)
            }
            for (p in sorted) {
                if (!p.end.isAfter(from) || !p.start.isBefore(to)) continue
                if (p.start.isAfter(at)) gapUntil(p.start)
                if (p.end.isAfter(at)) at = p.end
            }
            if (at.isBefore(to)) gapUntil(to)
            return (sorted + gaps).sortedBy { it.start }
        }

        private const val MIN_GAP_MINUTES = 5L
    }
}

/** Everything needed to play a live channel and to tell Jellyfin about it. */
data class LivePlayback(
    val channelId: UUID,
    val url: String,
    val mediaSourceId: String?,
    val liveStreamId: String?,
    val playSessionId: String?,
    val playMethod: PlayMethod,
    // The same live stream as HLS (a remux the server keeps from tune-in on): where pause and
    // rewind go, so they're instant. Null if the server wouldn't give one.
    val hlsUrl: String? = null,
)

/** A recording (library item): how to play it, and where the user left off. */
data class ItemPlayback(
    val itemId: UUID,
    val name: String,
    val url: String,
    val mediaSourceId: String?,
    val playSessionId: String?,
    val playMethod: PlayMethod,
    val resumeMs: Long,
    val durationMs: Long?,
    val seriesId: String? = null,
    // Subtitle files Jellyfin serves beside the video (.srt, .vtt, .ass…).
    val subtitles: List<ExternalSubtitle> = emptyList(),
)

data class ExternalSubtitle(
    val url: String,
    val mimeType: String,
    val language: String?,
    val label: String?,
)

/** A series recording's scheduled airings: how many, and when and where the next one is. */
data class SeriesScheduled(
    val count: Int,
    val next: java.time.LocalDateTime,
    val nextChannel: String?,
)

/** A stretch to skip: "Commercial", "Intro", "Recap", "Preview" or "Outro". */
data class Segment(
    val type: String,
    val startMs: Long,
    val endMs: Long,
)

// The guide's channel groups on Jellyfin.
const val ALL_CHANNELS = "All channels"
const val FAVOURITE_CHANNELS = "Favourites"

/** "[NEW]" or "(New)" written into a programme's title or episode title by some guide sources. */
internal object NewText {
    private val mark = Regex("""\s*[\[(]\s*new\s*[\])]\s*""", RegexOption.IGNORE_CASE)

    fun has(s: String?): Boolean = s != null && mark.containsMatchIn(s)

    fun strip(s: String): String = mark.replace(s, " ").trim()
}

/** A programme with "[NEW]" in its title counts as new; the text comes out unless Settings › Guide keeps it. */
internal fun Program.withNewText(remove: Boolean): Program {
    if (!NewText.has(name) && !NewText.has(rawEpisodeTitle)) return this
    if (!remove) return copy(isNew = true)
    return copy(
        isNew = true,
        name = NewText.strip(name),
        rawEpisodeTitle = rawEpisodeTitle?.let { NewText.strip(it) }?.takeIf { it.isNotBlank() },
    )
}
