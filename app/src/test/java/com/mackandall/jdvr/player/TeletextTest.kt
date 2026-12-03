package com.mackandall.jdvr.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * DVB Teletext subtitles against real Australian broadcasts (TSDuck's Melbourne samples, kept
 * outside the repo: ~/Desktop/Australia Samples). Skipped when the files aren't there.
 */
class TeletextTest {
    private val samples = File(System.getProperty("user.home"), "Desktop/Australia Samples")

    @Test
    fun descriptorListsSubtitlePages() {
        // "eng", type 2 (subtitles), magazine 8, page 0x01; then type 1 (initial page), skipped.
        val d = byteArrayOf(0x56, 10, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), (2 shl 3).toByte(), 0x01, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), ((1 shl 3) or 1).toByte(), 0x00)
        assertEquals(listOf(TeletextPage(8, 0x01, "eng", false)), TeletextDescriptor.subtitlePages(d))
        assertEquals(801, TeletextDescriptor.subtitlePages(d)[0].number)
    }

    @Test
    fun abc() = check("ABC.ts")

    @Test
    fun nine() = check("Nine.ts")

    @Test
    fun seven() = check("Seven.ts")

    @Test
    fun ten() = check("Ten.ts")

    @Test
    fun sbs() = check("SBS.ts")

    private fun check(name: String) {
        val file = File(samples, name)
        assumeTrue("no sample $file", file.exists())
        val ts = Demux(file.readBytes())
        var total = 0
        for ((pid, pages) in ts.teletext) {
            for (page in pages) {
                val decoder = TeletextDecoder(page)
                val shown = mutableListOf<String>()
                var lateMs = 0L
                ts.pes(pid) { payload, size, ptsUs ->
                    for (u in decoder.feed(payload, size, ptsUs)) {
                        lateMs = maxOf(lateMs, (ptsUs - u.timeUs) / 1000)
                        // TELETEXT_TIMES: each update with its time on the stream's clock, for checking against the audio.
                        if (System.getenv("TELETEXT_TIMES") != null) println("TT\t$name\t0x${pid.toString(16)}\t${u.timeUs / 1e6}\t" + u.rows.joinToString(" / ") { it.text })
                        shown += u.rows.joinToString("  /  ") { r -> "[r${r.row}${if (r.doubleHeight) " dh" else ""}] " + r.runs.joinToString("") { "{${it.colour}}${it.text}" } }
                    }
                }
                total += shown.size
                println("== $name PID 0x${pid.toString(16)} page ${page.number}${if (page.hearingImpaired) " (HI)" else ""} ${page.language}: ${shown.size} updates, completed up to $lateMs ms after the page started")
                if (System.getenv("TELETEXT_ALL") != null) shown.forEach { println("     $it") } else shown.filter { it.isNotEmpty() }.let { s -> listOfNotNull(s.getOrNull(0), s.getOrNull(s.size / 2), s.lastOrNull()).forEach { println("     $it") } }
            }
        }
        assertTrue("no subtitle text decoded from $name", total > 0)
    }

    /** A just-enough MPEG-TS demuxer: PAT, PMTs, and PES payloads of one PID. */
    private class Demux(
        val data: ByteArray,
    ) {
        val teletext = linkedMapOf<Int, List<TeletextPage>>()

        init {
            val pmts = mutableSetOf<Int>()
            sections(0) { s -> pmts += pat(s) }
            for (pmt in pmts) sections(pmt) { s -> pmt(s) }
        }

        private fun u(i: Int) = data[i].toInt() and 0xFF

        private fun packets(pid: Int, each: (start: Boolean, from: Int, to: Int) -> Unit) {
            var o = 0
            while (o + 188 <= data.size) {
                if (u(o) == 0x47 && (((u(o + 1) and 0x1F) shl 8) or u(o + 2)) == pid) {
                    val start = u(o + 1) and 0x40 != 0
                    val afc = (u(o + 3) shr 4) and 3
                    var p = o + 4
                    if (afc == 2 || afc == 0) {
                        o += 188
                        continue
                    }
                    if (afc == 3) p += 1 + u(p)
                    if (p < o + 188) each(start, p, o + 188)
                }
                o += 188
            }
        }

        private fun sections(pid: Int, each: (ByteArray) -> Unit) {
            val seen = mutableSetOf<String>()
            packets(pid) { start, from, to ->
                if (!start) return@packets
                val p = from + 1 + u(from)
                if (p + 3 > to) return@packets
                val len = ((u(p + 1) and 0x0F) shl 8) or u(p + 2)
                if (p + 3 + len > to) return@packets
                val s = data.copyOfRange(p, p + 3 + len)
                if (seen.add(s.contentToString())) each(s)
            }
        }

        private fun pat(s: ByteArray): List<Int> {
            val out = mutableListOf<Int>()
            var i = 8
            while (i + 4 <= s.size - 4) {
                val prog = ((s[i].toInt() and 0xFF) shl 8) or (s[i + 1].toInt() and 0xFF)
                val pid = ((s[i + 2].toInt() and 0x1F) shl 8) or (s[i + 3].toInt() and 0xFF)
                if (prog != 0) out += pid
                i += 4
            }
            return out
        }

        private fun pmt(s: ByteArray) {
            val infoLen = ((s[10].toInt() and 0x0F) shl 8) or (s[11].toInt() and 0xFF)
            var i = 12 + infoLen
            while (i + 5 <= s.size - 4) {
                val type = s[i].toInt() and 0xFF
                val pid = ((s[i + 1].toInt() and 0x1F) shl 8) or (s[i + 2].toInt() and 0xFF)
                val len = ((s[i + 3].toInt() and 0x0F) shl 8) or (s[i + 4].toInt() and 0xFF)
                val desc = s.copyOfRange(i + 5, i + 5 + len)
                if (type == 0x06) {
                    val pages = TeletextDescriptor.subtitlePages(desc)
                    if (pages.isNotEmpty()) teletext.putIfAbsent(pid, pages)
                }
                i += 5 + len
            }
        }

        fun pes(pid: Int, each: (ByteArray, Int, Long) -> Unit) {
            val buf = java.io.ByteArrayOutputStream()
            fun finish() {
                val b = buf.toByteArray()
                buf.reset()
                if (b.size < 9 || b[0].toInt() != 0 || b[1].toInt() != 0 || b[2].toInt() != 1) return
                val flags = b[7].toInt() and 0xFF
                val hlen = b[8].toInt() and 0xFF
                var pts = -1L
                if (flags and 0x80 != 0) {
                    val p = 9
                    pts = (((b[p].toLong() and 0x0E) shl 29) or ((b[p + 1].toLong() and 0xFF) shl 22) or ((b[p + 2].toLong() and 0xFE) shl 14) or ((b[p + 3].toLong() and 0xFF) shl 7) or ((b[p + 4].toLong() and 0xFE) shr 1))
                }
                val start = 9 + hlen
                if (start < b.size) each(b.copyOfRange(start, b.size), b.size - start, pts * 100 / 9)
            }
            packets(pid) { start, from, to ->
                if (start) finish()
                buf.write(data, from, to - from)
            }
            finish()
        }
    }
}
