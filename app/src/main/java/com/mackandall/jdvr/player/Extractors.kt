package com.mackandall.jdvr.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory

/** US broadcast captions (CEA-608 CC1), carried inside the video of every captioned channel. */
@OptIn(UnstableApi::class)
private val cc1: Format =
    Format
        .Builder()
        .setSampleMimeType(MimeTypes.APPLICATION_CEA608)
        .setAccessibilityChannel(1)
        .build()

/**
 * Extractors for broadcast TS: [searchBytes] for finding timestamps (sparse PCR), and closed captions
 * read from the video whether or not the stream announces them. Media3 only makes a caption track when
 * the PMT carries a caption-service descriptor, and many don't (CBS 9.1 from the HDHomeRun QUATRO has
 * captions but no descriptor, 2026-12-02): no track, no Subtitles button. Like the HDHomeRun and
 * Channels apps, CC1 is always offered instead (608, which every US broadcast still carries beside 708).
 * [recording]: also take plain I-frames as keyframes. Some H.264 recordings (NextPVR, Barry season 4) have
 * no IDR frame at all, and without a keyframe the player waits at 0:00 for ever.
 */
@OptIn(UnstableApi::class)
fun broadcastExtractors(
    searchBytes: Int,
    recording: Boolean = false,
): ExtractorsFactory = BroadcastExtractors(searchBytes, recording)

/**
 * [DefaultExtractorsFactory] as above, with its TS extractor swapped for one that also reads DVB
 * Teletext subtitles (Australia, Europe: [TeletextPayloadReaderFactory]), which Media3 skips, and its
 * Matroska one watching AC3 channel changes ([Ac3ChannelWatch]).
 */
@OptIn(UnstableApi::class)
private class BroadcastExtractors(
    private val searchBytes: Int,
    recording: Boolean,
) : ExtractorsFactory {
    private val flags =
        DefaultTsPayloadReaderFactory.FLAG_OVERRIDE_CAPTION_DESCRIPTORS or
            (if (recording) DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES else 0)
    private val inner =
        DefaultExtractorsFactory()
            .setTsExtractorTimestampSearchBytes(searchBytes)
            .setTsExtractorFlags(flags)
            .setTsSubtitleFormats(listOf(cc1))
    private var transcodeText = true
    private var parsers: SubtitleParser.Factory = DefaultSubtitleParserFactory()

    override fun experimentalSetTextTrackTranscodingEnabled(enabled: Boolean): ExtractorsFactory {
        transcodeText = enabled
        inner.experimentalSetTextTrackTranscodingEnabled(enabled)
        return this
    }

    override fun setSubtitleParserFactory(factory: SubtitleParser.Factory): ExtractorsFactory {
        parsers = factory
        inner.setSubtitleParserFactory(factory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecFlags: Int): ExtractorsFactory {
        inner.experimentalSetCodecsToParseWithinGopSampleDependencies(codecFlags)
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        inner.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    override fun createExtractors(): Array<Extractor> = swap(inner.createExtractors())

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
    ): Array<Extractor> = swap(inner.createExtractors(uri, responseHeaders))

    private fun swap(extractors: Array<Extractor>): Array<Extractor> =
        extractors
            .map {
                when (it) {
                    is TsExtractor -> LateStartTs(ts())
                    is MatroskaExtractor -> Ac3ChannelWatch(it)
                    else -> it
                }
            }.toTypedArray()

    private fun ts(): TsExtractor =
        TsExtractor(
            TsExtractor.MODE_SINGLE_PMT,
            if (transcodeText) 0 else TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
            parsers,
            TimestampAdjuster(0),
            TeletextPayloadReaderFactory(DefaultTsPayloadReaderFactory(flags, listOf(cc1))),
            searchBytes,
        )
}

private const val TS_PACKET = 188
private const val SYNC_PACKETS = 8
private const val LATE_START_BYTES = 8 * 1024

/** Where TS packets begin in the first [size] bytes of [data] ([SYNC_PACKETS] sync bytes in step), or -1. */
internal fun tsStart(
    data: ByteArray,
    size: Int,
): Int =
    (0..size - TS_PACKET * (SYNC_PACKETS - 1) - 1).firstOrNull { start ->
        (0 until SYNC_PACKETS).all { data[start + it * TS_PACKET] == 0x47.toByte() }
    } ?: -1

/**
 * [ts], also recognising a file with something else before its first packet. Media3 looks only at the
 * first 188 bytes; NextPVR can leave its tuning script's output (317 bytes, Barry S04E01) ahead of the video.
 */
@OptIn(UnstableApi::class)
private class LateStartTs(
    private val ts: TsExtractor,
) : Extractor by ts {
    override fun sniff(input: ExtractorInput): Boolean {
        if (ts.sniff(input)) return true
        input.resetPeekPosition()
        val head = ByteArray(LATE_START_BYTES)
        var size = 0
        while (size < head.size) {
            val n = input.peek(head, size, head.size - size)
            if (n < 0) break
            size += n
        }
        val start = tsStart(head, size)
        if (start < 0) return false
        input.skipFully(start)
        return true
    }

    // Java default methods, which "by" leaves alone.
    override fun getSniffFailureDetails() = ts.sniffFailureDetails

    override fun getUnderlyingImplementation(): Extractor = ts.underlyingImplementation
}
