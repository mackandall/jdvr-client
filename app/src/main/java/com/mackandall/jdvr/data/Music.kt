package com.mackandall.jdvr.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.artistsApi
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.instantMixApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

data class Album(
    val id: UUID,
    val name: String,
    val artist: String?,
    val artistId: UUID?,
    val year: Int?,
    val hasCover: Boolean,
)

data class Artist(
    val id: UUID,
    val name: String,
    val hasImage: Boolean,
)

/** What a search found in the music: album artists, albums (by name, then by those artists) and songs. */
data class MusicResults(
    val artists: List<Artist>,
    val albums: List<Album>,
    val songs: List<Track>,
) {
    val isEmpty get() = artists.isEmpty() && albums.isEmpty() && songs.isEmpty()
    val count get() = artists.size + albums.size + songs.size
}

data class Genre(
    val id: UUID,
    val name: String,
)

data class Track(
    val id: UUID,
    val name: String,
    val artist: String?,
    val album: String?,
    val albumId: UUID?,
    // Its (first) artist, for "more by the same artist" after a single.
    val artistId: UUID? = null,
    // The album's cover (a track rarely has its own).
    val coverId: UUID?,
    val number: Int?,
    val disc: Int?,
    val durationMs: Long?,
    // When it was last played (Recently played only).
    val playedAt: java.time.LocalDateTime? = null,
)

/** Albums and the rest in pages: one page, and how many there are in all. */
data class MusicPage<T>(
    val items: List<T>,
    val total: Int,
)

/**
 * Jellyfin's music libraries (NextPVR has none): albums, album artists and genres to browse,
 * an album's tracks, and each track's stream (the server converts what the TV can't play, WMA
 * and Musepack, to MP3 on the way).
 */
object Music {
    /** The server's music libraries, read with the others when the app comes to the front; none on NextPVR. */
    var libraries by mutableStateOf<List<Library>>(emptyList())

    val available: Boolean get() = !Jdvr.isNextPvr && libraries.isNotEmpty()

    private val api: ApiClient get() = Jdvr.api ?: error("Not signed in")

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    suspend fun refreshLibraries() {
        libraries =
            if (Jdvr.isNextPvr || Jdvr.api == null) {
                emptyList()
            } else {
                attempt {
                    io {
                        api.userViewsApi
                            .getUserViews(userId = Jdvr.userId)
                            .content.items
                            .filter { it.collectionType?.serialName == "music" }
                            .map { Library(it.id, it.name ?: "Music", "music") }
                    }
                } ?: libraries
            }
    }

    // Albums in every music library at once (most servers have one).
    private val parent: UUID? get() = libraries.singleOrNull()?.id

    suspend fun albums(
        newest: Boolean,
        start: Int,
        count: Int,
    ): MusicPage<Album> =
        io {
            val r =
                api.itemsApi
                    .getItems(
                        userId = Jdvr.userId,
                        parentId = parent,
                        recursive = true,
                        includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                        sortBy = if (newest) listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME) else listOf(ItemSortBy.SORT_NAME),
                        sortOrder = if (newest) listOf(SortOrder.DESCENDING, SortOrder.ASCENDING) else listOf(SortOrder.ASCENDING),
                        startIndex = start,
                        limit = count,
                        imageTypeLimit = 1,
                        enableUserData = false,
                        enableTotalRecordCount = true,
                    ).content
            MusicPage(r.items.map { it.toAlbum() }, r.totalRecordCount ?: r.items.size)
        }

    suspend fun artists(
        start: Int,
        count: Int,
    ): MusicPage<Artist> =
        io {
            val r =
                api.artistsApi
                    .getAlbumArtists(
                        userId = Jdvr.userId,
                        parentId = parent,
                        startIndex = start,
                        limit = count,
                        sortBy = listOf(ItemSortBy.SORT_NAME),
                        sortOrder = listOf(SortOrder.ASCENDING),
                        imageTypeLimit = 1,
                        enableUserData = false,
                        enableTotalRecordCount = true,
                    ).content
            MusicPage(r.items.map { Artist(it.id, it.name ?: "", it.imageTags?.containsKey(ImageType.PRIMARY) == true) }, r.totalRecordCount ?: r.items.size)
        }

    suspend fun genres(): List<Genre> =
        io {
            api.genresApi
                .getGenres(
                    userId = Jdvr.userId,
                    parentId = parent,
                    sortBy = listOf(ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.ASCENDING),
                    enableImages = false,
                    enableTotalRecordCount = false,
                ).content.items
                .map { Genre(it.id, it.name ?: "") }
                .filter { it.name.isNotBlank() }
        }

    /** An album artist's albums, newest first. */
    suspend fun albumsBy(artistId: UUID): List<Album> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                    albumArtistIds = listOf(artistId),
                    sortBy = listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.DESCENDING, SortOrder.ASCENDING),
                    imageTypeLimit = 1,
                    enableUserData = false,
                ).content.items
                .map { it.toAlbum() }
        }

    suspend fun albumsIn(genreId: UUID): List<Album> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    parentId = parent,
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                    genreIds = listOf(genreId),
                    sortBy = listOf(ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.ASCENDING),
                    imageTypeLimit = 1,
                    enableUserData = false,
                ).content.items
                .map { it.toAlbum() }
        }

    /** Every album's letter (A–Z order, as the grid), for the Albums tab's letter strip. */
    suspend fun albumLetters(): List<String> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    parentId = parent,
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                    sortBy = listOf(ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.ASCENDING),
                    fields = listOf(ItemFields.SORT_NAME),
                    enableImages = false,
                    enableUserData = false,
                ).content.items
                .map { letterOf(it.sortName ?: it.name) }
        }

    /** Every album artist's letter (A–Z order, as the grid), for the Artists tab's letter strip. */
    suspend fun artistLetters(): List<String> =
        io {
            api.artistsApi
                .getAlbumArtists(
                    userId = Jdvr.userId,
                    parentId = parent,
                    sortBy = listOf(ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.ASCENDING),
                    fields = listOf(ItemFields.SORT_NAME),
                    enableImages = false,
                    enableUserData = false,
                    enableTotalRecordCount = false,
                ).content.items
                .map { letterOf(it.sortName ?: it.name) }
        }

    /**
     * The tracks played last (Jellyfin marks a track played as it starts), latest first: those of
     * the last [days] days (0: up to [limit]). Nothing that recent: the latest 50, so it's never empty.
     */
    suspend fun recentlyPlayed(
        days: Int,
        limit: Int = 200,
    ): List<Track> {
        val all = playedTracks(limit)
        if (days <= 0) return all
        val since = java.time.LocalDateTime.now().minusDays(days.toLong())
        return all.filter { it.playedAt?.isAfter(since) == true }.ifEmpty { all.take(50) }
    }

    private suspend fun playedTracks(limit: Int): List<Track> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    parentId = parent,
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.AUDIO),
                    filters = listOf(ItemFilter.IS_PLAYED),
                    sortBy = listOf(ItemSortBy.DATE_PLAYED),
                    sortOrder = listOf(SortOrder.DESCENDING),
                    limit = limit,
                    imageTypeLimit = 1,
                    enableUserData = true,
                ).content.items
                .map { it.toTrack().copy(playedAt = it.userData?.lastPlayedDate) }
        }

    /** An album's tracks in disc and track order. */
    suspend fun tracks(albumId: UUID): List<Track> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    parentId = albumId,
                    includeItemTypes = listOf(BaseItemKind.AUDIO),
                    sortBy = listOf(ItemSortBy.PARENT_INDEX_NUMBER, ItemSortBy.INDEX_NUMBER, ItemSortBy.SORT_NAME),
                    sortOrder = listOf(SortOrder.ASCENDING),
                    enableImages = false,
                    enableUserData = false,
                ).content.items
                .map { it.toTrack() }
        }

    /**
     * What to play for one track picked from a list of loose tracks (Recently played): its album from
     * that track, or, for a single (no album, or an album of one), the track then more by its artist
     * shuffled, or (nothing else by them) the track then Jellyfin's Instant Mix from it. The list and
     * where to start in it.
     */
    suspend fun around(t: Track): Pair<List<Track>, Int> {
        // A track with no album name still gets an album from Jellyfin (its folder's, e.g. "Unknown
        // Album", shared with other artists' untagged songs): that's no album to play through.
        val album = t.albumId?.takeUnless { t.album.isNullOrBlank() }?.let { attempt { tracks(it) } }.orEmpty()
        val at = album.indexOfFirst { it.id == t.id }
        if (album.size > 1 && at >= 0) return album to at
        val more = t.artistId?.let { attempt { byArtist(it) } }.orEmpty().filter { it.id != t.id }
        if (more.isNotEmpty()) return (listOf(t) + more) to 0
        return (listOf(t) + (attempt { instantMix(t) }.orEmpty().filter { it.id != t.id })) to 0
    }

    /** Up to [limit] tracks an artist sings on or is the album artist of, in random order. */
    suspend fun byArtist(
        artistId: UUID,
        limit: Int = 100,
    ): List<Track> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    parentId = parent,
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.AUDIO),
                    artistIds = listOf(artistId),
                    sortBy = listOf(ItemSortBy.RANDOM),
                    limit = limit,
                    enableImages = false,
                    enableUserData = false,
                ).content.items
                .map { it.toTrack() }
        }

    /** Jellyfin's Instant Mix from a track: songs sharing its genres and artist, picked by the server. */
    suspend fun instantMix(
        t: Track,
        limit: Int = 50,
    ): List<Track> =
        io {
            api.instantMixApi
                .getInstantMixFromSong(itemId = t.id, userId = Jdvr.userId, limit = limit, enableImages = false, enableUserData = false)
                .content.items
                .map { it.toTrack() }
        }

    /** Up to [limit] tracks by an album artist or in a genre, in random order (Shuffle on its page). */
    suspend fun shuffled(
        artistId: UUID? = null,
        genreId: UUID? = null,
        limit: Int = 300,
    ): List<Track> =
        io {
            api.itemsApi
                .getItems(
                    userId = Jdvr.userId,
                    parentId = if (genreId != null) parent else null,
                    recursive = true,
                    includeItemTypes = listOf(BaseItemKind.AUDIO),
                    albumArtistIds = artistId?.let { listOf(it) },
                    genreIds = genreId?.let { listOf(it) },
                    sortBy = listOf(ItemSortBy.RANDOM),
                    limit = limit,
                    enableImages = false,
                    enableUserData = false,
                ).content.items
                .map { it.toTrack() }
        }

    /**
     * Music for [term]: album artists and songs whose names match, and albums whose names match
     * followed by the albums of the first artists found (those with a picture first) (Jellyfin matches names only, so "marley"
     * alone wouldn't bring up Legend).
     */
    suspend fun search(term: String): MusicResults =
        io {
            val artists =
                api.artistsApi
                    .getAlbumArtists(
                        userId = Jdvr.userId,
                        parentId = parent,
                        searchTerm = term,
                        limit = 24,
                        imageTypeLimit = 1,
                        enableUserData = false,
                    ).content.items
                    .map { Artist(it.id, it.name ?: "", it.imageTags?.containsKey(ImageType.PRIMARY) == true) }
                    // Jellyfin's matches come in no useful order: the real artists (with a picture)
                    // first, shorter names before "X feat. Y" ones.
                    .sortedWith(compareBy({ !it.hasImage }, { it.name.length }))
            val named =
                api.itemsApi
                    .getItems(
                        userId = Jdvr.userId,
                        parentId = parent,
                        recursive = true,
                        searchTerm = term,
                        includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                        limit = 30,
                        imageTypeLimit = 1,
                        enableUserData = false,
                    ).content.items
                    .map { it.toAlbum() }
            val byArtists =
                if (artists.isEmpty() || named.size >= 30) {
                    emptyList()
                } else {
                    api.itemsApi
                        .getItems(
                            userId = Jdvr.userId,
                            parentId = parent,
                            recursive = true,
                            includeItemTypes = listOf(BaseItemKind.MUSIC_ALBUM),
                            albumArtistIds = artists.take(8).map { it.id },
                            sortBy = listOf(ItemSortBy.PRODUCTION_YEAR, ItemSortBy.SORT_NAME),
                            limit = 30,
                            imageTypeLimit = 1,
                            enableUserData = false,
                        ).content.items
                        .map { it.toAlbum() }
                }
            val songs =
                api.itemsApi
                    .getItems(
                        userId = Jdvr.userId,
                        parentId = parent,
                        recursive = true,
                        searchTerm = term,
                        includeItemTypes = listOf(BaseItemKind.AUDIO),
                        limit = 40,
                        imageTypeLimit = 1,
                        enableUserData = false,
                    ).content.items
                    .map { it.toTrack() }
            // The artists' own albums first: name matches include compilations that only mention them.
            MusicResults(artists, (byArtists + named).distinctBy { it.id }.take(30), songs)
        }

    /** An artist's wide picture (fanart), as Jellyfin's artist metadata has it; missing ones fail to load. */
    fun backdropUrl(id: UUID): String = api.imageApi.getItemImageUrl(id, ImageType.BACKDROP, maxWidth = 1280)

    /** An artist's name logo (a transparent picture of the name). */
    fun logoUrl(id: UUID): String = api.imageApi.getItemImageUrl(id, ImageType.LOGO, maxWidth = 600)

    fun coverUrl(
        id: UUID,
        size: Int = 400,
    ): String = api.imageApi.getItemImageUrl(id, ImageType.PRIMARY, maxWidth = size, maxHeight = size)

    /**
     * A track's stream: the file as it is when the TV plays its format, else MP3 made by the server
     * as it plays (WMA, Musepack). The key rides in the address, as the player can't add headers.
     */
    fun streamUrl(track: Track): String =
        api.createUrl(
            "/Audio/{itemId}/universal",
            mapOf("itemId" to track.id),
            mapOf(
                "UserId" to Jdvr.userId,
                "DeviceId" to api.deviceInfo.id,
                "Container" to "mp3,aac,m4a|aac,m4b|aac,flac,alac,m4a|alac,wav,ogg,opus,webma,webm|webma",
                "TranscodingContainer" to "mp3",
                "TranscodingProtocol" to "http",
                "AudioCodec" to "mp3",
                "MaxStreamingBitrate" to 140_000_000,
                "ApiKey" to api.accessToken,
            ),
        )

    /** Tells Jellyfin a track started or finished, so its play count and Recently played follow. */
    suspend fun report(
        track: Track,
        started: Boolean,
        positionMs: Long,
    ) {
        attempt {
            io {
                if (started) {
                    api.playStateApi.onPlaybackStart(track.id)
                } else {
                    api.playStateApi.onPlaybackStopped(track.id, positionTicks = positionMs * 10_000L)
                }
            }
        }
    }

    private fun BaseItemDto.toAlbum() =
        Album(
            id = id,
            name = name ?: "",
            artist = albumArtist ?: artists?.firstOrNull(),
            artistId = albumArtists?.firstOrNull()?.id,
            year = productionYear,
            hasCover = imageTags?.containsKey(ImageType.PRIMARY) == true,
        )

    private fun BaseItemDto.toTrack() =
        Track(
            id = id,
            name = name ?: "",
            artist = artists?.joinToString(", ")?.takeIf { it.isNotBlank() } ?: albumArtist,
            album = album,
            albumId = albumId,
            artistId = artistItems?.firstOrNull()?.id ?: albumArtists?.firstOrNull()?.id,
            coverId = if (imageTags?.containsKey(ImageType.PRIMARY) == true) id else albumId,
            number = indexNumber,
            disc = parentIndexNumber,
            durationMs = runTimeTicks?.let { it / 10_000L },
        )
}
