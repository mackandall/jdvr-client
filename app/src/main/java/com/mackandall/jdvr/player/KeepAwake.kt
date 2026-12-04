package com.mackandall.jdvr.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Prefs
import kotlinx.coroutines.delay

/** Something loaded to play on from: not ended, and not stopped by an error. */
internal fun canPlayOn(playbackState: Int): Boolean = playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING

/** Playing, or about to (buffering): not paused, ended or stopped by an error. */
internal fun wantsAwake(
    playWhenReady: Boolean,
    playbackState: Int,
): Boolean = playWhenReady && canPlayOn(playbackState)

/** How long to stay on once paused, with Settings' [minutes]: null for as long as it's paused, 0 not at all. */
internal fun pauseAwakeMs(minutes: Int): Long? = if (minutes == Prefs.AWAKE_ALWAYS) null else minutes * 60_000L

/**
 * Whether the screen should stay on for [player], for its view's keepScreenOn (PlayerView doesn't do
 * it itself): without it the device's screensaver comes on over the video, which stops live TV.
 * Paused, it stays on as long as Settings › Playback says.
 */
@Composable
internal fun rememberKeepAwake(player: Player): Boolean {
    var playing by remember(player) { mutableStateOf(wantsAwake(player.playWhenReady, player.playbackState)) }
    var paused by remember(player) { mutableStateOf(!player.playWhenReady && canPlayOn(player.playbackState)) }
    var pausedAwake by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        fun read() {
            playing = wantsAwake(player.playWhenReady, player.playbackState)
            paused = !player.playWhenReady && canPlayOn(player.playbackState)
        }
        val listener =
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) = read()
            }
        player.addListener(listener)
        read()
        onDispose { player.removeListener(listener) }
    }
    val minutes = Jdvr.prefs.pauseAwakeMinutes
    LaunchedEffect(player, paused, minutes) {
        val left = if (paused) pauseAwakeMs(minutes) else 0L
        pausedAwake = left != 0L
        if (left != null && left > 0) {
            delay(left)
            pausedAwake = false
        }
    }
    // A Bluetooth speaker that switches itself off after a while with no sound: a faint second of it now and then.
    val nudgeMinutes = Jdvr.prefs.speakerNudgeMinutes
    LaunchedEffect(player, paused && pausedAwake, nudgeMinutes, Jdvr.prefs.speakerNudgeAnywhere) {
        // With "whenever JDVR is open", SpeakerKeepAlive covers pauses too.
        if (!(paused && pausedAwake) || nudgeMinutes <= 0 || Jdvr.prefs.speakerNudgeAnywhere) return@LaunchedEffect
        while (true) {
            delay(nudgeMinutes * 60_000L)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { playFaintTone() }
        }
    }
    return playing || (paused && pausedAwake)
}

/**
 * Settings' speaker sound "whenever JDVR is open": while JDVR is on screen (started), a faint second of
 * sound once nothing has played for the chosen minutes, in menus, the guide or paused alike.
 */
@Composable
internal fun SpeakerKeepAlive() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var started by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, _ -> started = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }
    val minutes = Jdvr.prefs.speakerNudgeMinutes
    val anywhere = Jdvr.prefs.speakerNudgeAnywhere
    LaunchedEffect(started, minutes, anywhere) {
        if (!started || !anywhere || minutes <= 0) return@LaunchedEffect
        val audio = context.getSystemService(android.media.AudioManager::class.java) ?: return@LaunchedEffect
        var quietSince = System.currentTimeMillis()
        while (true) {
            delay(SPEAKER_CHECK_MS)
            val now = System.currentTimeMillis()
            when {
                // Something is playing (JDVR or not): that keeps the speaker on by itself.
                audio.isMusicActive -> quietSince = now
                now - quietSince >= minutes * 60_000L -> {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { playFaintTone() }
                    quietSince = System.currentTimeMillis()
                }
            }
        }
    }
}

private const val SPEAKER_CHECK_MS = 15_000L

private const val TONE_RATE = 48_000

/**
 * [ms] of a faint low tone (about −46 dBFS, [hz]) that fades in and out, as 16-bit mono samples: quiet
 * enough not to be heard over a paused room, enough for a speaker to count as sound.
 */
internal fun faintTone(
    ms: Int = 1200,
    hz: Double = 220.0,
    level: Double = 0.005,
    rate: Int = TONE_RATE,
): ShortArray {
    val n = rate * ms / 1000
    val fade = (rate / 5).coerceAtMost(n / 2).coerceAtLeast(1)
    return ShortArray(n) { i ->
        val ramp = minOf(1.0, i.toDouble() / fade, (n - 1 - i).toDouble() / fade)
        (Short.MAX_VALUE * level * ramp * kotlin.math.sin(2 * Math.PI * hz * i / rate)).toInt().toShort()
    }
}

/** Plays [faintTone] once, on its own (the paused player's audio stays as it was). */
private suspend fun playFaintTone() {
    val samples = faintTone()
    val track =
        runCatching {
            android.media.AudioTrack
                .Builder()
                .setAudioAttributes(
                    android.media.AudioAttributes
                        .Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setAudioFormat(
                    android.media.AudioFormat
                        .Builder()
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(TONE_RATE)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                ).setTransferMode(android.media.AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
        }.getOrNull() ?: return
    try {
        track.write(samples, 0, samples.size)
        track.play()
        delay(samples.size * 1000L / TONE_RATE + 200)
    } catch (_: Exception) {
    } finally {
        runCatching { track.stop() }
        track.release()
    }
}
