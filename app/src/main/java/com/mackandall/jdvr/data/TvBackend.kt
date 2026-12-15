package com.mackandall.jdvr.data

import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import java.time.LocalDateTime
import java.util.UUID

/**
 * Everything the screens ask of the server. [JellyfinBackend] is the Jellyfin one. The
 * features in their own interfaces ([RecordingHistory], [Commercials], [Archiving], [RecordingRules],
 * [LiveBuffers], [ServerAlerts], [SportsOverruns]) come from our plugins there: they answer null when the plugin isn't installed, and
 * the screens hide what's missing.
 */
interface TvBackend :
    RecordingHistory,
    Commercials,
    Archiving,
    RecordingRules,
    LiveBuffers,
    ServerAlerts,
    SportsOverruns {
    /** The channels to show: those of the channel group picked in the guide. */
    suspend fun channels(): List<Channel>

    /** Every channel, whatever group is picked (for naming a programme's channel). */
    suspend fun allChannels(): List<Channel> = channels()

    /** The channel groups to pick from, all channels first; empty where there's no choice. */
    suspend fun channelGroups(): List<String> = emptyList()

    /**
     * The favourite channels (live TV's favourites bar), with what's on now: Jellyfin's favourite
     * channels; on NextPVR, which has no favourites of its own, the channel group picked as
     * favourites (Settings › Live TV). Empty when there are none.
     */
    suspend fun favouriteChannels(): List<Channel> = emptyList()

    /**
     * Whether this app may add and remove favourite channels on the server. NextPVR lets a PIN
     * sign-in change channel groups only when its config.xml allows it (PinLoginAllowSettings).
     */
    suspend fun canChangeFavourites(): Boolean = false

    /** Adds the channel to the favourites, or takes it out. */
    suspend fun setFavouriteChannel(
        channelId: UUID,
        favourite: Boolean,
    ) {}

    suspend fun programs(
        channelIds: List<UUID>,
        from: LocalDateTime,
        to: LocalDateTime,
    ): List<Program>

    suspend fun program(id: UUID): Program?

    fun imageUrl(
        itemId: UUID,
        maxHeight: Int,
    ): String

    /** A picture for a 16:9 box: on NextPVR the show's landscape art, not its poster cropped; elsewhere [imageUrl]. */
    fun wideImageUrl(
        itemId: UUID,
        maxHeight: Int,
    ): String = imageUrl(itemId, maxHeight)

    suspend fun record(
        programId: UUID,
        series: Boolean,
    )

    /**
     * Cancels a recording (stops it when it is under way). Takes either Jellyfin's API id or the
     * DVR's own id, which JellyDVR Schedule's list gives (its timers.json); Jellyfin's API only
     * knows the first ("Timer … not found"), so the second is looked up among its timers.
     */
    suspend fun cancelRecording(timerId: String)

    suspend fun cancelSeries(seriesTimerId: String)

    /** Opens the channel's live stream and works out how to play it. */
    /**
     * The recording being made on [channelId] right now, by channel (a manual timeslot has no guide
     * programme to look it up by), or null when the backend can't tell: then it's looked up by the
     * programme on now.
     */
    suspend fun recordingOnChannel(channelId: UUID): UUID? = null

    /** The channels recording right now, fresh; null when the backend can't tell (the guide's flags are used). */
    suspend fun channelsRecording(): Set<UUID>? = null

    /** A recording still being made, as a stream that reads on as it grows (NextPVR); else as it is. */
    fun followingUrl(url: String): String = url

    /**
     * [copyOnly]: play the server's HLS copy alone, without the direct stream beside it (one
     * connection to the source). The backend may also choose it by itself.
     */
    suspend fun startLive(
        channelId: UUID,
        copyOnly: Boolean = false,
    ): LivePlayback

    /**
     * A second picture's own live stream (picture in picture): a separate play session, no pause
     * or rewind. [slot] tells pictures apart where the server needs it.
     */
    suspend fun startPictureLive(
        channelId: UUID,
        slot: Int,
    ): LivePlayback = startLive(channelId)

    /** Lets go of a [startPictureLive] stream (frees its tuner). */
    suspend fun stopPictureLive(p: LivePlayback) = reportStopped(p)

    /** Request the HLS playlist once, so the server starts the remux now (from tune-in). */
    suspend fun warmHls(url: String)

    /**
     * Where pause and rewind go for [p], asked once its stream plays: Jellyfin's HLS copy, or
     * NextPVR's live buffer file (only known once the tuner is writing it), never [notThis] (the
     * one before a fresh start).
     */
    suspend fun liveCopyUrl(
        p: LivePlayback,
        notThis: String? = null,
    ): String? = p.hlsUrl

    /**
     * The copy is a file that only grows (NextPVR): opened at its size then, so playing reaches
     * that end and it's opened again; how far behind live is the time since tune-in less the position.
     */
    val liveCopyIsFile: Boolean get() = false

    /** The copy's URL to open now (a growing file: pinned to its size at this moment). */
    fun liveCopyOpenUrl(url: String): String = url

    /** For a [liveCopyOpenUrl] still growing: the plain file, to read on past the size it was opened at. */
    fun liveCopyGrowingUrl(url: String): String? = null

    /**
     * On: the player is about to leave the live stream for the copy, and the stream must stay
     * open meanwhile (NextPVR drops the tuner and its buffer once it closes). Off: let it go.
     */
    fun holdLive(on: Boolean) = Unit

    suspend fun startItem(itemId: UUID): ItemPlayback

    suspend fun reportItem(
        p: ItemPlayback,
        positionMs: Long,
        paused: Boolean,
        event: String,
    )

    suspend fun reportStart(p: LivePlayback)

    suspend fun reportProgress(
        p: LivePlayback,
        paused: Boolean,
    )

    /** Closes a live stream nobody is playing (its player went away while it opened): frees the tuner. */
    suspend fun closeLiveStream(id: String)

    /** Must carry the live stream id, or Jellyfin keeps the tuner open (found with Moonfin). */
    suspend fun reportStopped(p: LivePlayback)

    /** The user's libraries that hold videos (Live TV and playlists left out). */
    suspend fun libraries(): List<Library>

    /** A library's movies and shows, a page at a time: by name, or newest first. */
    suspend fun libraryItems(
        libraryId: UUID,
        newestFirst: Boolean,
        start: Int,
        count: Int,
    ): Pair<List<LibItem>, Int>

    /**
     * Each item's letter ("#" for digits and symbols), in A–Z order: what the library's letter strip
     * jumps by. One small reply (names only), however big the library.
     */
    suspend fun libraryLetters(libraryId: UUID): List<String>

    /** Movies and shows in every library whose name matches. */
    suspend fun searchLibrary(term: String): List<LibItem>

    /** Guide programmes whose name matches, still to come or on now, soonest first. */
    suspend fun searchGuide(term: String): List<Program>

    /** A show's seasons (`season` = its number, `childCount` = its episodes), across every folder Jellyfin groups the show from. */
    suspend fun seasons(seriesId: UUID): List<LibItem>

    /** A show's episodes, in order (one season, or all of them); [missing] false leaves out those with no file. */
    suspend fun episodes(
        seriesId: UUID,
        seasonId: UUID?,
        missing: Boolean = true,
    ): List<LibItem>

    suspend fun details(id: UUID): ItemDetails

    fun backdropUrl(itemId: UUID): String

    /** The Banner view's artwork and facts for these items (shows or recordings); empty where the server can't say. */
    suspend fun showArt(ids: List<UUID>): Map<UUID, ShowArt> = emptyMap()

    /** The recordings' file sizes in bytes (their first media source); empty where the server can't say. */
    suspend fun fileSizes(ids: List<UUID>): Map<UUID, Long> = emptyMap()

    /** The items' video codec, width, file extension and minutes (to tell what HEVC conversion takes); empty where the server can't say. */
    suspend fun videoFacts(ids: List<UUID>): Map<UUID, VideoFacts> = emptyMap()

    /** Asks the server to look the item's metadata and pictures up again, filling in what's missing (admins); false when it couldn't. */
    suspend fun refreshMetadata(itemId: UUID): Boolean = false

    /** One of an item's pictures by kind ("Logo", "Banner", "Backdrop", "Thumb", "Primary") and tag; null where the server can't say. */
    fun artUrl(
        itemId: UUID,
        kind: String,
        tag: String?,
        maxWidth: Int,
        index: Int? = null,
    ): String? = null

    fun personImageUrl(personId: UUID): String

    /** A cast or crew member's page (null when the backend has no people). */
    suspend fun person(id: UUID): PersonDetails? = null

    /** What a person is in, in the libraries: movies, shows and episodes, newest first. */
    suspend fun personCredits(id: UUID): List<LibItem> = emptyList()

    suspend fun libItem(id: UUID): LibItem

    /** A library's latest additions, as the web client's "Recently added in …" rows (episodes grouped by show). */
    suspend fun latestIn(
        libraryId: UUID,
        limit: Int = 16,
    ): List<LibItem>?

    /** Jellyfin's "continue watching": started, unfinished items, most recent first. */
    suspend fun resumeItems(limit: Int = 12): List<LibItem>?

    /**
     * The user's Home sections in the web client's order (its Settings › Home screen), e.g.
     * "smalllibrarytiles", "resume", "nextup", "latestmedia"; null where there is no web Home.
     */
    suspend fun homeSections(): List<String>? = null

    /** Libraries the user left out of the web's "Latest" rows (Settings › Home there). */
    suspend fun latestExcluded(): Set<UUID> = emptySet()

    /** Jellyfin's "next up": the next episode of each show being watched. */
    suspend fun nextUp(limit: Int = 16): List<LibItem>? = null

    /** The libraries holding the recordings folder (their rows get the "N new" badges). */
    suspend fun recordingLibraries(): Set<UUID> = emptySet()

    /** The library an item is in (to open it from a row that isn't one library's). */
    suspend fun libraryOf(itemId: UUID): UUID? = null

    suspend fun setPlayed(
        id: UUID,
        played: Boolean,
    )

    /** Deletes a recording: its file and the files beside it (Jellyfin's own delete). */
    suspend fun deleteItem(itemId: UUID)

    /**
     * Deletes a recording through Episode History: a partial one takes the episode's other
     * partial versions with it (the pieces of an interrupted recording), so it records again;
     * a full one goes alone. Without that endpoint, Jellyfin's own delete. Returns how many
     * files went.
     */
    suspend fun deleteRecording(itemId: UUID): DeletedRecording

    fun imageUrl(
        itemId: String,
        maxHeight: Int,
    ): String?

    fun wideImageUrl(
        itemId: String,
        maxHeight: Int,
    ): String? = imageUrl(itemId, maxHeight)

    /** An item's image of a given kind ("Primary", "Thumb", "Backdrop"); null when the server can't say. */
    fun imageUrl(
        itemId: String,
        type: String,
        maxHeight: Int,
        tag: String?,
    ): String? = imageUrl(itemId, maxHeight)

    /** One scheduled (or under way) recording's timer, by its id; null when it's gone. */
    suspend fun timer(timerId: String): org.jellyfin.sdk.model.api.TimerInfoDto? = null

    /** Saves one recording's options (start early, end late). */
    suspend fun updateTimer(t: org.jellyfin.sdk.model.api.TimerInfoDto) {}

    /** Saves a series recording's options (new only, any channel / time, padding, keep…). */
    suspend fun updateSeriesTimer(t: org.jellyfin.sdk.model.api.SeriesTimerInfoDto)

    /** What each series recording has scheduled, by its id ([plainId]): how many, and the first of them. */
    suspend fun seriesScheduled(): Map<String, SeriesScheduled> = emptyMap()

    /** A new series recording for [programId] as the server would set it up, to change before [createSeriesTimer]. */
    suspend fun newSeriesTimer(programId: UUID): org.jellyfin.sdk.model.api.SeriesTimerInfoDto? = null

    /** Sets up a series recording with the options chosen. */
    suspend fun createSeriesTimer(t: org.jellyfin.sdk.model.api.SeriesTimerInfoDto) {}

    suspend fun seriesTimers(): List<org.jellyfin.sdk.model.api.SeriesTimerInfoDto>

    /**
     * What will record: JellyDVR Schedule's list, or, on a server without it, Jellyfin's own
     * scheduled recordings in the same shape (no Recording Favourites there). Null only when
     * neither answers.
     */
    suspend fun schedule(): List<Upcoming>?

    /**
     * Whether this server is a DVR: it has Live TV channels, or has recorded something. False only
     * when both answers say no; an unanswered call counts as yes (keep what's shown).
     */
    suspend fun hasDvr(): Boolean

    /**
     * Jellyfin's own list of recordings, newest first, one card per recording (no grouping into
     * shows): Recorded Shows on a server without Episode History.
     */
    suspend fun jellyfinRecordings(): List<RecordingCard>?

    /**
     * Jellyfin's "recently added" (newest first, episodes and movies, not grouped), as cards: Home's
     * row on a server without Episode History.
     */
    suspend fun recentlyAdded(limit: Int = 5): List<RecordingCard>?

    /** Jellyfin's segments for a finished recording (Comskip's breaks, Intro Skipper's intros). */
    suspend fun segments(itemId: UUID): List<Segment>
}

/** What a recording's file is, for HEVC conversion: "h264" at 1920 wide in a ".ts", 44 minutes. */
data class VideoFacts(
    val codec: String?,
    val width: Int?,
    val extension: String?,
    val minutes: Double,
)
