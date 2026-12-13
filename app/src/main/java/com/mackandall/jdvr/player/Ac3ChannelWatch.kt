package com.mackandall.jdvr.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableBitArray
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Ac3Util
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.EOFException

/**
 * A Matroska file's AC3 track as the frames say it is. The file's header gives one channel count, but
 * the stream can change: Alien: Romulus opens in stereo and turns 5.1 five seconds in (2026-12-13).
 * The FFmpeg decoder (a Shield without a receiver) then put out 6 channels into a stereo sink: each
 * frame played three times as long, the audio broke up and the picture crawled. Broadcast TS doesn't
 * have this: its reader reads each frame's header and says when it changes. Here the same is done for
 * AC3 in Matroska, so the player sets up the decoder and sink again at the change. (E-AC3 is left as
 * the file says: its first substream can say 5.1 for a 7.1 track.)
 */
@OptIn(UnstableApi::class)
class Ac3ChannelWatch(
    private val inner: Extractor,
) : Extractor by inner {
    override fun init(output: ExtractorOutput) {
        inner.init(
            object : ExtractorOutput {
                override fun track(
                    id: Int,
                    type: Int,
                ): TrackOutput = output.track(id, type).let { if (type == C.TRACK_TYPE_AUDIO) Ac3Track(it) else it }

                override fun endTracks() = output.endTracks()

                override fun seekMap(seekMap: SeekMap) = output.seekMap(seekMap)
            },
        )
    }

    override fun getUnderlyingImplementation(): Extractor = inner.underlyingImplementation
}

/** Passes everything on; for AC3, a new format when a frame's channels or sample rate differ. */
@OptIn(UnstableApi::class)
private class Ac3Track(
    private val out: TrackOutput,
) : TrackOutput {
    private var format: Format? = null
    private val ac3 get() = format?.sampleMimeType == MimeTypes.AUDIO_AC3

    // The start of the sample being written (the frame header), up to HEADER bytes.
    private val head = ByteArray(HEADER)
    private var headSize = 0
    private var copy = ByteArray(0)

    override fun format(format: Format) {
        this.format = format
        out.format(format)
    }

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int,
    ): Int {
        if (!ac3) return out.sampleData(input, length, allowEndOfInput, sampleDataPart)
        if (copy.size < length) copy = ByteArray(length)
        val read = input.read(copy, 0, length)
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw EOFException()
        }
        keepHead(copy, 0, read)
        out.sampleData(ParsableByteArray(copy, read), read, sampleDataPart)
        return read
    }

    override fun sampleData(
        data: ParsableByteArray,
        length: Int,
        sampleDataPart: Int,
    ) {
        if (ac3) keepHead(data.data, data.position, length)
        out.sampleData(data, length, sampleDataPart)
    }

    private fun keepHead(
        bytes: ByteArray,
        from: Int,
        length: Int,
    ) {
        val n = minOf(length, HEADER - headSize)
        if (n > 0) {
            System.arraycopy(bytes, from, head, headSize, n)
            headSize += n
        }
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) {
        val f = format
        if (ac3 && f != null && headSize >= 8 && head[0] == 0x0B.toByte() && head[1] == 0x77.toByte()) {
            runCatching { Ac3Util.parseAc3SyncframeInfo(ParsableBitArray(head.copyOf(headSize))) }.getOrNull()?.let { info ->
                if (info.mimeType == MimeTypes.AUDIO_AC3 && (info.channelCount != f.channelCount || info.sampleRate != f.sampleRate)) {
                    format(f.buildUpon().setChannelCount(info.channelCount).setSampleRate(info.sampleRate).build())
                }
            }
        }
        headSize = 0
        out.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }

    private companion object {
        const val HEADER = 32
    }
}
