package com.mackandall.jdvr.player

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.CueEncoder
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.ElementaryStreamReader
import androidx.media3.extractor.ts.PesReader
import androidx.media3.extractor.ts.TsPayloadReader

/**
 * DVB Teletext subtitles in a broadcast TS (Australia, Europe: page 801…), which Media3 skips:
 * [TeletextDecoder] reads the pages; each update becomes on-screen cues, one text track per
 * subtitle page in the stream's Teletext descriptor.
 */
@OptIn(UnstableApi::class)
class TeletextPayloadReaderFactory(
    private val inner: DefaultTsPayloadReaderFactory,
) : TsPayloadReader.Factory {
    override fun createInitialPayloadReaders() = inner.createInitialPayloadReaders()

    override fun createPayloadReader(
        streamType: Int,
        esInfo: TsPayloadReader.EsInfo,
    ): TsPayloadReader? {
        // Private data (PMT type 0x06) with a Teletext descriptor listing subtitle pages. Media3
        // passes -1 for private data it doesn't recognise, which is how Teletext arrives.
        if (streamType == 0x06 || streamType == -1) {
            val pages = TeletextDescriptor.subtitlePages(esInfo.descriptorBytes)
            if (pages.isNotEmpty()) return PesReader(TeletextReader(pages))
        }
        return inner.createPayloadReader(streamType, esInfo)
    }
}

@OptIn(UnstableApi::class)
/** Settings › Playback › Teletext colours: false (the default) draws every line white on a black box. */
internal object TeletextStyle {
    @Volatile var colours = false
}

private class TeletextReader(
    private val pages: List<TeletextPage>,
) : ElementaryStreamReader {
    private val decoders = pages.map { TeletextDecoder(it) }
    private val outputs = mutableListOf<TrackOutput>()
    private val encoder = CueEncoder()
    private var buffer = ByteArray(4096)
    private var size = 0
    private var timeUs = C.TIME_UNSET

    override fun seek() {
        decoders.forEach { it.reset() }
        size = 0
    }

    override fun createTracks(
        output: ExtractorOutput,
        idGenerator: TsPayloadReader.TrackIdGenerator,
    ) {
        for (page in pages) {
            idGenerator.generateNewId()
            val track = output.track(idGenerator.trackId, C.TRACK_TYPE_TEXT)
            track.format(
                Format
                    .Builder()
                    .setId(idGenerator.formatId)
                    .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                    .setLanguage(page.language)
                    // Several pages: tell them apart; one: the language says it.
                    .setLabel(if (pages.size > 1) "Teletext ${page.number}" + (if (page.hearingImpaired) " (HI)" else "") else null)
                    .setRoleFlags(if (page.hearingImpaired) C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND else 0)
                    // Each page update replaces what's on screen.
                    .setCueReplacementBehavior(Format.CUE_REPLACEMENT_BEHAVIOR_REPLACE)
                    .build(),
            )
            outputs += track
        }
    }

    override fun packetStarted(
        pesTimeUs: Long,
        flags: Int,
    ) {
        timeUs = pesTimeUs
        size = 0
    }

    override fun consume(data: ParsableByteArray) {
        val n = data.bytesLeft()
        if (size + n > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + n))
        data.readBytes(buffer, size, n)
        size += n
    }

    override fun packetFinished() {
        if (timeUs == C.TIME_UNSET || size == 0) return
        decoders.forEachIndexed { i, decoder ->
            for (update in decoder.feed(buffer, size, timeUs)) {
                val bytes = encoder.encode(cues(update.rows), C.TIME_UNSET)
                val out = outputs.getOrNull(i) ?: continue
                out.sampleData(ParsableByteArray(bytes), bytes.size)
                out.sampleMetadata(update.timeUs, C.BUFFER_FLAG_KEY_FRAME, bytes.size, 0, null)
            }
        }
    }

    /** Rows next to each other make one cue, placed where it is on the Teletext page (top for sport scores, bottom usually). */
    private fun cues(rows: List<TeletextRow>): List<Cue> {
        val blocks = mutableListOf<MutableList<TeletextRow>>()
        for (row in rows) {
            val last = blocks.lastOrNull()?.lastOrNull()
            val next = last?.let { it.row + if (it.doubleHeight) 2 else 1 }
            if (next != null && row.row <= next + 1) blocks.last() += row else blocks += mutableListOf(row)
        }
        return blocks.map { block ->
            val text = SpannableStringBuilder()
            block.forEachIndexed { i, row ->
                if (i > 0) text.append('\n')
                val rowFrom = text.length
                for (run in row.runs) {
                    val from = text.length
                    text.append(run.text)
                    // Always our own colour: left unset, the TV's caption style picks it, and its black
                    // text (the "black on white" style) vanishes in the black box.
                    val colour = if (TeletextStyle.colours) COLOURS[run.colour] ?: WHITE else WHITE
                    if (text.length > from) text.setSpan(ForegroundColorSpan(colour), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                // Teletext subtitles sit in a black box: readable on a white picture, whatever the TV's caption style.
                if (text.length > rowFrom) text.setSpan(BackgroundColorSpan(0xFF000000.toInt()), rowFrom, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val bottom = block.last().let { it.row + if (it.doubleHeight) 2 else 1 }
            Cue
                .Builder()
                .setText(text)
                .setTextAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                .setLine(bottom / 25f, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_END)
                .setPosition(0.5f)
                .setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE)
                .build()
        }
    }

    companion object {
        private const val WHITE = 0xFFFFFFFF.toInt()

        // Teletext's colours, a little softened to read on any picture; white and black (unreadable in the box) draw white.
        private val COLOURS =
            mapOf(
                1 to 0xFFFF5A5A.toInt(),
                2 to 0xFF5AFF5A.toInt(),
                3 to 0xFFFFF25A.toInt(),
                4 to 0xFF7A9CFF.toInt(),
                5 to 0xFFFF6AFF.toInt(),
                6 to 0xFF5AFFFF.toInt(),
            )
    }
}
