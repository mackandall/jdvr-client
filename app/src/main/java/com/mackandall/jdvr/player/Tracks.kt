package com.mackandall.jdvr.player

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Prefs
import com.mackandall.jdvr.ui.Button
import java.util.Locale

/** One audio or subtitle track the player can switch to. */
private data class TrackOption(
    val group: Tracks.Group,
    val index: Int,
    val label: String,
    val selected: Boolean,
)

private fun languageName(code: String?): String? = code?.takeIf { it.isNotBlank() && it != "und" }?.let { Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }

@OptIn(UnstableApi::class)
private fun options(
    player: Player,
    type: Int,
): List<TrackOption> =
    player.currentTracks.groups.filter { it.type == type && it.isSupported }.let { groups ->
        // CC1 is offered on every channel (US captions, often unannounced); where the stream has
        // its own subtitles (DVB Teletext: Australia, Europe), that empty CC would only be in the way.
        val cea = { g: Tracks.Group -> g.getTrackFormat(0).sampleMimeType?.contains("cea", ignoreCase = true) == true }
        if (type == C.TRACK_TYPE_TEXT && groups.any { !cea(it) }) groups.filterNot(cea) else groups
    }.flatMap { g ->
        (0 until g.length).filter { g.isTrackSupported(it) }.map { i ->
            val f = g.getTrackFormat(i)
            val kind =
                when {
                    f.sampleMimeType?.contains("cea", ignoreCase = true) == true -> "CC"
                    f.channelCount == 6 -> "5.1"
                    f.channelCount == 2 -> "Stereo"
                    else -> null
                }
            val label = listOfNotNull(f.label ?: languageName(f.language), kind).joinToString(" ").ifBlank { "Track ${i + 1}" }
            TrackOption(g, i, label, g.isTrackSelected(i))
        }
    }

/**
 * Applies Settings › Subtitles when something starts: "on" picks a subtitle or caption track
 * when there is one (the device's language first, else any), "off" leaves them off.
 */
@OptIn(UnstableApi::class)
fun applySubtitlePreference(player: ExoPlayer) {
    val on = Jdvr.prefs.subtitles == Prefs.ON
    player.trackSelectionParameters =
        player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on)
            .setPreferredTextLanguage(if (on) Locale.getDefault().language else null)
            .setSelectUndeterminedTextLanguage(on)
            .build()
}

/** Redraws its caller when the player's tracks change (a new channel, a file's tracks once known). */
@Composable
private fun tracksVersion(player: Player): Int {
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    version++
                }

                override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) {
                    version++
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    // Returned (not read in here) so the caller is the one that redraws when it changes.
    return version
}

/**
 * Audio and Subtitles buttons for a player's controls row, each shown only when there's a choice
 * (more than one audio track; any subtitle or caption track). OK steps to the next option;
 * subtitles go Off → each track → Off. Subtitles first: last in a long row it was off screen.
 */
@Composable
fun TrackButtons(player: Player) {
    SubtitlesButton(player)
    AudioButton(player)
}

/** Short codec name for the audio badge ("DD", "AAC"…), from the track's MIME type. */
private fun codecShort(mime: String?, codecs: String?): String =
    when (mime) {
        MimeTypes.AUDIO_AC3 -> "DD"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "DD+"
        MimeTypes.AUDIO_AC4 -> "AC-4"
        MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MP4, "audio/mp4a-latm" -> "AAC"
        MimeTypes.AUDIO_MPEG_L2 -> "MP2"
        MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L1 -> "MP3"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X -> "DTS"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_RAW -> "PCM"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        else -> mime?.substringAfter('/')?.uppercase()?.take(6) ?: codecs ?: "Audio"
    }

/** Long codec name for the caption above the row. */
private fun codecLong(short: String): String =
    when (short) {
        "DD" -> "Dolby Digital"
        "DD+" -> "Dolby Digital Plus"
        "MP2" -> "MPEG audio"
        else -> short
    }

private fun channelsShort(n: Int): String? =
    when (n) {
        Format.NO_VALUE, 0 -> null
        1 -> "1.0"
        2 -> "2.0"
        3 -> "2.1"
        6 -> "5.1"
        8 -> "7.1"
        else -> "${n}ch"
    }

/**
 * The audio button, only when there's more than one track to choose from (the info bar's format
 * badge already says what's playing): a badge with the current one ("DD | 5.1"); OK steps to the
 * next. The language shows when the tracks differ in it. [always]: live TV's slim strip, which has
 * no format badges, shows it for one track too (a Magewell input, a paused channel's HLS copy).
 */
@Composable
fun AudioButton(
    player: Player,
    always: Boolean = false,
) {
    tracksVersion(player).let { }
    val audio = options(player, C.TRACK_TYPE_AUDIO)
    if (audio.isEmpty() || (audio.size < 2 && !always)) return
    val current = audio.indexOfFirst { it.selected }.coerceAtLeast(0)
    val track = audio[current]
    val f = track.group.getTrackFormat(track.index)
    val codec = codecShort(f.sampleMimeType, f.codecs)
    val channels = channelsShort(f.channelCount)
    val languages = audio.map { it.group.getTrackFormat(it.index).language }.distinct()
    val lang = if (languages.size > 1) f.language?.takeIf { it.isNotBlank() && it != "und" }?.take(2)?.uppercase() else null
    val what = listOfNotNull(languageName(f.language), codecLong(codec) + (channels?.let { " $it" } ?: "")).joinToString(" · ")
    val caption = if (audio.size < 2) "Audio: $what · the only track" else "Audio: $what · OK for next (${current + 1} of ${audio.size})"
    OptionButton(caption, onClick = {
        if (audio.size < 2) return@OptionButton
        val next = audio[(current + 1).mod(audio.size)]
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setOverrideForType(TrackSelectionOverride(next.group.mediaTrackGroup, next.index))
                .build()
    }) { AudioBadge(codec, channels, lang) }
}

/** Whether captions or subtitles are showing (for the info bar's CC tag). */
@Composable
fun captionsOn(player: Player): Boolean {
    tracksVersion(player).let { }
    if (C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes) return false
    return options(player, C.TRACK_TYPE_TEXT).any { it.selected }
}

@Composable
fun SubtitlesButton(player: Player) {
    tracksVersion(player).let { }
    val text = options(player, C.TRACK_TYPE_TEXT)
    if (text.isNotEmpty()) {
        val disabled = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes
        val current = if (disabled) -1 else text.indexOfFirst { it.selected }
        val on = text.getOrNull(current)
        OptionButton(OptionGlyph.Captions, "Subtitles: " + (on?.label ?: "Off") + " · OK to change", lit = on != null) {
            val nextIndex = current + 1
            val params = player.trackSelectionParameters.buildUpon()
            if (nextIndex >= text.size) {
                params.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            } else {
                val next = text[nextIndex]
                params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(next.group.mediaTrackGroup, next.index))
            }
            player.trackSelectionParameters = params.build()
        }
    }
}
