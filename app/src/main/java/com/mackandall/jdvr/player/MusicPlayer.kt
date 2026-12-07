package com.mackandall.jdvr.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.mackandall.jdvr.MainActivity
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.Music
import com.mackandall.jdvr.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * JDVR's music: one player for the whole app, its queue, and what the screens show of it (the
 * track, playing or not, where it is). It plays on while JDVR is in the background ([MusicService]
 * holds the media session), and the remote's play/pause and the TV's "now playing" reach it there.
 * Live TV, a recording or Multiview starting pauses it ([pauseForVideo]); it never starts again by itself.
 */
@OptIn(UnstableApi::class)
object MusicPlayer {
    private lateinit var app: Context
    private var exo: ExoPlayer? = null
    private var controller: ListenableFuture<MediaController>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    /** What's queued, in play order, and which one is playing (-1: nothing). */
    var queue by mutableStateOf<List<Track>>(emptyList())
        private set
    var index by mutableIntStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set

    /** Stopped with Stop: back at the start of the track, the queue kept (Play starts it again). */
    var stopped by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set

    /** A track that wouldn't play (skipped), for the Now playing screen to say. */
    var problem by mutableStateOf<String?>(null)
        private set

    val current: Track? get() = queue.getOrNull(index)
    val active: Boolean get() = queue.isNotEmpty()

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** The player, made the first time music plays (the media session's too). */
    internal fun player(): ExoPlayer =
        exo ?: ExoPlayer
            .Builder(app)
            .setRenderersFactory(renderersFactory(app))
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(Jdvr.http)))
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                // Another app playing (YouTube) pauses the music.
                true,
            ).setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also {
                exo = it
                it.repeatMode = repeat
                it.addListener(listener)
            }

    private var reported: Track? = null

    // Tracks that failed one after another: after three, stop rather than run through the queue.
    private var failures = 0

    private val listener =
        object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) {
                    failures = 0
                    stopped = false
                    // Started again after Stop: Jellyfin hears of it as a new play.
                    report(current)
                    tick()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) {
                    report(null)
                    playing = false
                    // The last track is over: the queue goes, and with it Home's Now playing tile,
                    // the corner card and the menu's marker.
                    main.post { if (exo?.playbackState == Player.STATE_ENDED) clear() }
                    return
                }
                update()
            }

            override fun onMediaItemTransition(
                item: MediaItem?,
                reason: Int,
            ) {
                index = exo?.currentMediaItemIndex ?: -1
                problem = null
                // Paused (Next or a pick while paused): the one before ends, but the new one hasn't
                // started; Jellyfin hears of it when it plays (onIsPlayingChanged).
                report(current.takeIf { exo?.playWhenReady == true })
                update()
                keepGoing()
            }

            override fun onPlayerError(error: PlaybackException) {
                val p = exo ?: return
                failures++
                timber.log.Timber.w(error, "Music: couldn't play %s", current?.name)
                if (failures >= 3) {
                    problem = "The server isn't playing the music (three tracks in a row failed). Try again later."
                    p.stop()
                    return
                }
                problem = "Couldn't play ${current?.name ?: "this track"}: skipped it."
                if (p.hasNextMediaItem()) {
                    p.seekToNextMediaItem()
                    p.prepare()
                    p.play()
                } else {
                    p.stop()
                }
            }
        }

    // Jellyfin's play counts: the one that finished, and the one starting.
    private fun report(now: Track?) {
        val before = reported
        if (before?.id == now?.id) return
        reported = now
        val endedAt = positionMs
        scope.launch {
            before?.let { Music.report(it, started = false, positionMs = endedAt) }
            now?.let { Music.report(it, started = true, positionMs = 0) }
        }
    }

    private fun update() {
        val p = exo ?: return
        positionMs = p.currentPosition.coerceAtLeast(0)
        durationMs = p.duration.takeIf { it != C.TIME_UNSET } ?: (current?.durationMs ?: 0L)
    }

    private val ticker =
        object : Runnable {
            override fun run() {
                update()
                if (exo?.isPlaying == true) main.postDelayed(this, 500)
            }
        }

    private fun tick() {
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun itemOf(t: Track): MediaItem =
        MediaItem
            .Builder()
            .setMediaId(t.id.toString())
            .setUri(Music.streamUrl(t))
            .setMediaMetadata(
                MediaMetadata
                    .Builder()
                    .setTitle(t.name)
                    .setArtist(t.artist)
                    .setAlbumTitle(t.album)
                    .setArtworkUri(t.coverId?.let { Music.coverUrl(it, 600).toUri() })
                    .build(),
            ).build()

    // The media session's service, kept bound while there's music, so it can play in the background.
    private fun connect() {
        if (controller != null) return
        controller = MediaController.Builder(app, SessionToken(app, ComponentName(app, MusicService::class.java))).buildAsync()
    }

    /** Plays [tracks] from [start], in place of what was queued. */
    fun play(
        tracks: List<Track>,
        start: Int = 0,
    ) {
        if (tracks.isEmpty()) return
        val p = player()
        connect()
        problem = null
        failures = 0
        shuffleOn = false
        queue = tracks
        p.setMediaItems(tracks.map { itemOf(it) }, start.coerceIn(0, tracks.lastIndex), 0L)
        index = start.coerceIn(0, tracks.lastIndex)
        p.prepare()
        p.play()
        keepGoing()
    }

    /** Shuffle (Now playing): the tracks after the one playing are in random order; off puts them back. */
    var shuffleOn by mutableStateOf(false)
        private set

    /** Repeat (Now playing): Player.REPEAT_MODE_OFF, _ALL (the queue) or _ONE (this track). */
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set

    // The queue as it was before Shuffle, to put the rest back in that order.
    private var unshuffled: List<Track> = emptyList()

    fun toggleShuffle() {
        val p = exo ?: return
        if (index !in queue.indices) return
        val head = queue.take(index + 1)
        val rest = queue.drop(index + 1)
        val newRest =
            if (!shuffleOn) {
                unshuffled = queue
                rest.shuffled()
            } else {
                val order = unshuffled.withIndex().associate { it.value.id to it.index }
                rest.sortedBy { order[it.id] ?: Int.MAX_VALUE }
            }
        shuffleOn = !shuffleOn
        if (rest.isNotEmpty()) {
            p.removeMediaItems(index + 1, queue.size)
            p.addMediaItems(newRest.map { itemOf(it) })
        }
        queue = head + newRest
    }

    /** Off → the whole queue → this track → off. */
    fun cycleRepeat() {
        repeat =
            when (repeat) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        exo?.repeatMode = repeat
        keepGoing()
    }

    private var extending = false

    /**
     * Keep playing (Settings › Playback): on the queue's last track, Jellyfin's Instant Mix from it
     * goes on the end (what's queued already left out), so the music doesn't stop at the end.
     */
    private fun keepGoing() {
        if (!Jdvr.prefs.musicKeepPlaying || repeat != Player.REPEAT_MODE_OFF || extending || index < 0 || index != queue.lastIndex) return
        val seed = current ?: return
        extending = true
        scope.launch {
            val mix = attempt { Music.instantMix(seed) }.orEmpty()
            extending = false
            val have = queue.map { it.id }.toSet()
            val add = mix.filter { it.id !in have }
            if (add.isNotEmpty() && active && index == queue.lastIndex) addToQueue(add)
        }
    }

    /** Puts [tracks] right after the one playing (or plays them, with nothing queued). */
    fun playNext(tracks: List<Track>) {
        if (!active) return play(tracks)
        val at = (index + 1).coerceAtMost(queue.size)
        queue = queue.take(at) + tracks + queue.drop(at)
        player().addMediaItems(at, tracks.map { itemOf(it) })
    }

    /** Adds [tracks] at the end of the queue (or plays them, with nothing queued). */
    fun addToQueue(tracks: List<Track>) {
        if (!active) return play(tracks)
        queue = queue + tracks
        player().addMediaItems(tracks.map { itemOf(it) })
    }

    fun toggle() {
        val p = exo ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0, 0L)
            if (p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
    }

    fun next() {
        val p = exo ?: return
        if (p.hasNextMediaItem()) p.seekToNextMediaItem()
    }

    /** Back to the start of this track, or (in its first seconds) the one before. */
    fun previous() {
        val p = exo ?: return
        if (p.currentPosition > 3_000 || !p.hasPreviousMediaItem()) p.seekTo(0L) else p.seekToPreviousMediaItem()
    }

    fun seekBy(ms: Long) {
        val p = exo ?: return
        p.seekTo((p.currentPosition + ms).coerceIn(0L, (p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE)))
        update()
    }

    /** To [ms] into the track playing (Home's scrub bar). */
    fun seekTo(ms: Long) {
        val p = exo ?: return
        p.seekTo(ms.coerceIn(0L, (p.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE)))
        update()
    }

    fun jumpTo(i: Int) {
        val p = exo ?: return
        if (i !in queue.indices) return
        p.seekTo(i, 0L)
        if (!p.isPlaying) p.play()
    }

    /** Takes a track out of the queue (the one playing: on to the next). */
    fun remove(i: Int) {
        val p = exo ?: return
        if (i !in queue.indices) return
        if (queue.size == 1) return clear()
        queue = queue.filterIndexed { j, _ -> j != i }
        p.removeMediaItem(i)
        index = p.currentMediaItemIndex
        keepGoing()
    }

    /** Live TV, a recording or Multiview is starting: the music pauses (and stays paused). */
    fun pauseForVideo() {
        exo?.takeIf { it.isPlaying }?.pause()
    }

    /**
     * Stop: the music stops and goes back to the start of the track, and the queue stays (Home's
     * tile with it). Play starts it again; [clear] is what closes the music.
     */
    fun stop() {
        val p = exo ?: return
        report(null)
        p.pause()
        p.seekTo(0L)
        stopped = true
        update()
    }

    /** Moves queued track [i] to right after the one playing (Home's queue: Play next). */
    fun moveNext(i: Int) {
        val p = exo ?: return
        if (i !in queue.indices || i == index) return
        val to = if (i > index) index + 1 else index
        if (to == i) return
        val list = queue.toMutableList()
        list.add(to, list.removeAt(i))
        queue = list
        p.moveMediaItem(i, to)
        index = p.currentMediaItemIndex
    }

    /** Stops and forgets the queue (Exit on Home's tile, the last track ending, signing out, switching server). */
    fun clear() {
        report(null)
        // The queue goes first: emptying the player moves it to item 0, and with the old queue still
        // here that read as its first track starting (Jellyfin heard it played, so it topped Recently played).
        queue = emptyList()
        index = -1
        exo?.run {
            stop()
            clearMediaItems()
        }
        index = -1
        playing = false
        stopped = false
        shuffleOn = false
        positionMs = 0
        durationMs = 0
        problem = null
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
    }

    internal fun sessionActivity(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/** Holds the music's media session, so the music plays on in the background with the TV knowing what's playing. */
@OptIn(UnstableApi::class)
class MusicService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        MusicPlayer.init(this)
        session =
            MediaSession
                .Builder(this, MusicPlayer.player())
                .setSessionActivity(MusicPlayer.sessionActivity(this))
                .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // JDVR swiped away from recents with the music paused: nothing left to keep running.
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}
