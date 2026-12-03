package com.mackandall.jdvr.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import java.util.WeakHashMap

/**
 * A paused live channel moves over to the copy it can rewind in (Jellyfin's HLS copy, NextPVR's
 * buffer file) at the paused moment. That's a new source: the player drops the caption on screen
 * and has none until the next line, after Play. [across] marks such a change, and a picture
 * ([attach]) then keeps the last caption up until the new source shows its own, playback has run
 * on a few seconds, someone seeks, or captions are turned off.
 */
@OptIn(UnstableApi::class)
internal object CaptionHold {
    private val marked = WeakHashMap<Player, Long>()

    /** [player] is about to change source, staying at the moment on screen. */
    fun across(player: Player) {
        marked[player] = SystemClock.elapsedRealtime()
    }

    // A mark is for the change that follows straight away, not a later clear.
    private fun take(player: Player): Boolean {
        val at = marked.remove(player) ?: return false
        return SystemClock.elapsedRealtime() - at < 3_000
    }

    /** Keeps [view]'s caption across a marked change of [player]'s source. Returns the undo. */
    fun attach(
        view: PlayerView,
        player: Player,
    ): () -> Unit {
        val handler = Handler(Looper.getMainLooper())
        var last: List<Cue> = emptyList()
        var holding = false
        val drop =
            Runnable {
                if (holding) {
                    holding = false
                    view.subtitleView?.setCues(emptyList())
                }
            }

        fun letGo() {
            handler.removeCallbacks(drop)
            drop.run()
        }
        val listener =
            object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    if (cueGroup.cues.isEmpty() && last.isNotEmpty() && take(player)) {
                        holding = true
                        val keep = last
                        // After PlayerView's own listener has cleared it.
                        handler.post { if (holding) view.subtitleView?.setCues(keep) }
                        return
                    }
                    // The new source clears again as it gets ready: nothing has played since, so keep it.
                    if (holding && cueGroup.cues.isEmpty() && !player.isPlaying) {
                        val keep = last
                        handler.post { if (holding) view.subtitleView?.setCues(keep) }
                        return
                    }
                    // The new source's own caption (or clear) takes over.
                    holding = false
                    handler.removeCallbacks(drop)
                    last = cueGroup.cues
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    if (reason == Player.DISCONTINUITY_REASON_SEEK) letGo()
                }

                override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                    if (C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes) letGo()
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    // Playing again: the next line replaces it; don't leave an old one up for long.
                    if (isPlaying && holding) handler.postDelayed(drop, 4_000)
                }
            }
        player.addListener(listener)
        return {
            player.removeListener(listener)
            handler.removeCallbacks(drop)
        }
    }
}
