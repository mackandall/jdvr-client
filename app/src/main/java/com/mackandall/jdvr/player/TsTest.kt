package com.mackandall.jdvr.player

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Jdvr

/**
 * Debug builds: `--es tsTest http://host/file.ts` plays a raw broadcast TS with the app's
 * extractors and subtitles on (sample broadcasts: Teletext from Australia, captions from here),
 * with the text tracks and the cues on screen listed in a corner. Back closes it.
 */
object TsTest {
    var url by mutableStateOf<String?>(null)
}

@OptIn(UnstableApi::class)
@Composable
fun TsTestScreen(
    url: String,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var info by remember { mutableStateOf("loading…") }
    val player =
        remember(url) {
            ExoPlayer
                .Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(Jdvr.http), broadcastExtractors(8 * 1024 * 1024, recording = true)))
                .build()
                .apply {
                    trackSelectionParameters =
                        trackSelectionParameters
                            .buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setPreferredTextLanguage("en")
                            .setSelectUndeterminedTextLanguage(true) // CC1 carries no language
                            .build()
                    volume = 0f
                    setMediaItem(MediaItem.fromUri(url))
                    prepare()
                    playWhenReady = true
                }
        }
    DisposableEffect(player) {
        var tracks = ""
        var cues = ""
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(t: Tracks) {
                    tracks =
                        t.groups.filter { it.type == C.TRACK_TYPE_TEXT }.joinToString("\n") { g ->
                            val f = g.getTrackFormat(0)
                            "${if (g.isSelected) "▶" else "·"} ${f.sampleMimeType} ${f.language ?: ""} ${f.label ?: ""}"
                        }
                    android.util.Log.i("JdvrTsTest", "tracks:\n$tracks")
                    info = tracks + "\n" + cues
                }

                override fun onCues(c: CueGroup) {
                    cues = c.cues.joinToString(" | ") { "${it.text} @${it.line}" }
                    android.util.Log.i("JdvrTsTest", "cues: $cues")
                    info = tracks + "\n" + cues
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    BackHandler { onExit() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                this.player = player
            }
        }, modifier = Modifier.fillMaxSize())
        Text(info, color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.TopStart).padding(16.dp).background(Color.Black.copy(alpha = 0.6f)).padding(8.dp))
    }
}
