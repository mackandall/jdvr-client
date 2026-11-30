package com.mackandall.jdvr.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.Player

/** Playing, or about to (buffering): not paused, ended or stopped by an error. */
internal fun wantsAwake(
    playWhenReady: Boolean,
    playbackState: Int,
): Boolean = playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

/**
 * Whether the screen should stay on for [player], for its view's keepScreenOn (PlayerView doesn't do
 * it itself): without it the device's screensaver comes on over the video, which stops live TV.
 */
@Composable
internal fun rememberKeepAwake(player: Player): Boolean {
    var awake by remember(player) { mutableStateOf(wantsAwake(player.playWhenReady, player.playbackState)) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    awake = wantsAwake(player.playWhenReady, player.playbackState)
                }
            }
        player.addListener(listener)
        awake = wantsAwake(player.playWhenReady, player.playbackState)
        onDispose { player.removeListener(listener) }
    }
    return awake
}
