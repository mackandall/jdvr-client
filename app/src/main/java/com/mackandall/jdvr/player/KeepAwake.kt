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
    return playing || (paused && pausedAwake)
}
