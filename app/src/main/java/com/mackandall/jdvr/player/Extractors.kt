package com.mackandall.jdvr.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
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
 */
@OptIn(UnstableApi::class)
fun broadcastExtractors(searchBytes: Int): ExtractorsFactory = BroadcastExtractors(searchBytes)

/**
 * [DefaultExtractorsFactory] as above, with its TS extractor swapped for one that also reads DVB
 * Teletext subtitles (Australia, Europe: [TeletextPayloadReaderFactory]), which Media3 skips, and its
 * Matroska one watching AC3 channel changes ([Ac3ChannelWatch]).
 */
@OptIn(UnstableApi::class)
private class BroadcastExtractors(
    private val searchBytes: Int,
) : ExtractorsFactory {
    private val flags = DefaultTsPayloadReaderFactory.FLAG_OVERRIDE_CAPTION_DESCRIPTORS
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
                    is TsExtractor -> ts()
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
