package com.mackandall.jdvr.player

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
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
fun broadcastExtractors(searchBytes: Int): DefaultExtractorsFactory =
    DefaultExtractorsFactory()
        .setTsExtractorTimestampSearchBytes(searchBytes)
        .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_OVERRIDE_CAPTION_DESCRIPTORS)
        .setTsSubtitleFormats(listOf(cc1))
