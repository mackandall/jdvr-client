package com.mackandall.jdvr.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.ui.Jc
import com.mackandall.jdvr.ui.overlay
import kotlinx.coroutines.delay
import timber.log.Timber
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

/** The last remote button pressed anywhere in the app (MainActivity.dispatchKeyEvent). */
internal object UserInput {
    @Volatile var lastMs: Long = SystemClock.elapsedRealtime()
        private set

    fun touch() {
        lastMs = SystemClock.elapsedRealtime()
    }
}

/**
 * Live TV's "Still watching?" (Settings › Live TV): after the set hours with no button pressed, it
 * asks as the next programme starts; with no answer in [ANSWER_SECS] live TV stops, so a TV
 * switched off with JDVR still playing doesn't hold a tuner forever. Only the live picture stops:
 * recordings are the server's and carry on.
 */
internal object LiveStillWatching {
    const val ANSWER_SECS = 120

    var asking by mutableStateOf(false)
        private set
    var secondsLeft by mutableIntStateOf(ANSWER_SECS)
        private set

    // 0: Keep watching, 1: Stop.
    var selected by mutableIntStateOf(0)
        private set

    // What the card was answered with: null until it is.
    private var answer: Boolean? = null

    // The key pressed to answer: its release is swallowed too, so it doesn't reach the screen below.
    private var swallowUp: Int? = null

    // Debug builds: `--ei stillWatchingTestSecs N` asks after N seconds, and within 20 s of that
    // rather than at the next programme.
    @Volatile var testLimitSecs = 0

    /**
     * A key while the card is up: ◄ ► pick, OK does it, any other button keeps watching. True when
     * the key was used here (not passed on). Volume keys still change the volume.
     */
    fun onKey(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_UP && swallowUp == e.keyCode) {
            swallowUp = null
            return true
        }
        if (!asking || e.action != KeyEvent.ACTION_DOWN) return false
        val volume = e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || e.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (volume) {
            answer(true)
            return false
        }
        swallowUp = e.keyCode
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> selected = 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> selected = 1
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> answer(selected == 0)
            else -> answer(true)
        }
        return true
    }

    private fun answer(keep: Boolean) {
        answer = keep
        asking = false
    }

    /** Asks, and waits for the answer: true to keep watching. No answer in time: false. */
    suspend fun ask(): Boolean {
        answer = null
        selected = 0
        secondsLeft = ANSWER_SECS
        asking = true
        try {
            while (asking && secondsLeft > 0) {
                delay(1000)
                if (asking) secondsLeft--
            }
            return answer ?: false
        } finally {
            asking = false
        }
    }
}

/**
 * Watches live TV for [LiveStillWatching] while [liveOn] (full screen, the guide's picture or
 * Multiview), and calls [onStop] when nobody answers. Also stops when the TV's HDMI goes away for
 * 30 s (some TVs drop it in standby; many don't, so the question is the main way).
 */
@Composable
internal fun LiveStillWatchingWatch(
    liveOn: Boolean,
    onStop: () -> Unit,
) {
    val stop by rememberUpdatedState(onStop)
    val hours = Jdvr.prefs.liveStillWatchingHours
    val test = LiveStillWatching.testLimitSecs
    val on = liveOn && (hours > 0 || test > 0)
    LaunchedEffect(on, hours, test) {
        if (!on) return@LaunchedEffect
        val limitMs = if (test > 0) test * 1000L else hours * 3_600_000L
        while (true) {
            // The set time with no button pressed.
            while (true) {
                val idle = SystemClock.elapsedRealtime() - UserInput.lastMs
                if (idle >= limitMs) break
                delay(minOf(limitMs - idle, 60_000L))
            }
            // Then the next programme's start (at most an hour on), unless a button is pressed first.
            val since = UserInput.lastMs
            val at = nextProgrammeStart(test > 0)
            Timber.i("Still watching: %d min with no button pressed; asking in %d s", limitMs / 60_000, (at - SystemClock.elapsedRealtime()) / 1000)
            while (SystemClock.elapsedRealtime() < at && UserInput.lastMs == since) delay(minOf(at - SystemClock.elapsedRealtime(), 15_000L).coerceAtLeast(1L))
            if (UserInput.lastMs != since) continue
            if (LiveStillWatching.ask()) {
                UserInput.touch()
                Timber.i("Still watching: kept watching")
                continue
            }
            Timber.i("Still watching: no answer, stopping live TV")
            stop()
            return@LaunchedEffect
        }
    }
    // HDMI gone (TV off, on TVs that drop it in standby): stop after 30 s unless it comes back.
    val context = LocalContext.current
    DisposableEffect(on) {
        if (!on) return@DisposableEffect onDispose {}
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val gone = Runnable {
            Timber.i("Still watching: TV's HDMI gone for 30 s, stopping live TV")
            stop()
        }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    c: Context,
                    i: Intent,
                ) {
                    if (isInitialStickyBroadcast) return
                    val plugged = i.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1) == 1
                    Timber.i("Still watching: HDMI %s", if (plugged) "back" else "gone")
                    handler.removeCallbacks(gone)
                    if (!plugged) handler.postDelayed(gone, 30_000L)
                }
            }
        val registered = runCatching { context.registerReceiver(receiver, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG)) }.isSuccess
        onDispose {
            handler.removeCallbacks(gone)
            if (registered) runCatching { context.unregisterReceiver(receiver) }
        }
    }
}

/**
 * When the programme on the channel watched ends (elapsed-realtime ms): at most an hour from now
 * (a long sports block or a channel with all-day entries), or the next :00 / :30 when there's no
 * guide data. Debug test: within 20 s.
 */
private suspend fun nextProgrammeStart(test: Boolean): Long {
    val nowMs = SystemClock.elapsedRealtime()
    val cap = if (test) 20_000L else 3_600_000L
    val channel: UUID? = LivePictures.main?.channelId ?: Multiview.channels.firstOrNull()?.id
    val now = LocalDateTime.now()
    val end =
        channel?.let { id ->
            attempt { Jdvr.backend.programs(listOf(id), now, now.plusMinutes(1)) }
                ?.firstOrNull { !it.start.isAfter(now) && it.end.isAfter(now) }
                ?.end
        } ?: now.withSecond(0).withNano(0).let { t -> t.plusMinutes((30 - t.minute % 30).toLong()) }
    // A few seconds in, so the next programme has started.
    val wait = Duration.between(now, end).toMillis() + 5_000L
    return nowMs + wait.coerceIn(0L, cap)
}

/** The question, over whatever is on screen. */
@Composable
internal fun LiveStillWatchingCard() {
    if (!LiveStillWatching.asking) return
    val hours = Jdvr.prefs.liveStillWatchingHours
    val left = LiveStillWatching.secondsLeft
    Box(Modifier.fillMaxSize().background(Jc.Ink.overlay(0.82f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Still watching?", color = Jc.Text, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
            Text(
                (if (hours > 0) "No button pressed for $hours hours · " else "") + "live TV stops in ${left / 60}:${"%02d".format(left % 60)}",
                color = Jc.Muted,
                fontSize = 17.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CardButton("▶  Keep watching", LiveStillWatching.selected == 0)
                CardButton("Stop", LiveStillWatching.selected == 1)
            }
            Text("Any button keeps watching. Recordings carry on either way.", color = Jc.Muted, fontSize = 14.sp)
        }
    }
}
