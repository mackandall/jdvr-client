package com.mackandall.jdvr.player

/**
 * DVB Teletext subtitles (EN 300 472 / EN 300 706), as broadcast in Australia and Europe: the
 * subtitles are a Teletext page (801, 888…) carried in a PES stream beside the video.
 *
 * Pure Kotlin (no Android), so it's tested against real broadcasts on the JVM; [TeletextReader]
 * turns its pages into on-screen cues.
 */

/** A subtitle page listed in the stream's Teletext descriptor: magazine 1–8, page "01" as 0x01. */
data class TeletextPage(
    val magazine: Int,
    val page: Int,
    val language: String?,
    // Type 5: subtitles for the hard of hearing (sound descriptions).
    val hearingImpaired: Boolean,
) {
    /** The number people know it by: 801, 888. */
    val number: Int get() = magazine * 100 + (page shr 4) * 10 + (page and 0xF)
}

object TeletextDescriptor {
    private const val TELETEXT = 0x56
    private const val VBI_TELETEXT = 0x46

    /** The subtitle pages in a PMT entry's descriptors (empty: not Teletext, or no subtitles). */
    fun subtitlePages(descriptors: ByteArray?): List<TeletextPage> {
        val d = descriptors ?: return emptyList()
        val pages = mutableListOf<TeletextPage>()
        var i = 0
        while (i + 2 <= d.size) {
            val tag = d[i].toInt() and 0xFF
            val len = d[i + 1].toInt() and 0xFF
            val end = minOf(i + 2 + len, d.size)
            if (tag == TELETEXT || tag == VBI_TELETEXT) {
                var j = i + 2
                while (j + 5 <= end) {
                    val type = (d[j + 3].toInt() and 0xFF) shr 3
                    if (type == 2 || type == 5) {
                        val lang = String(d, j, 3, Charsets.ISO_8859_1).trim().lowercase().takeIf { it.isNotBlank() }
                        val mag = (d[j + 3].toInt() and 0x7).let { if (it == 0) 8 else it }
                        pages += TeletextPage(mag, d[j + 4].toInt() and 0xFF, lang, type == 5)
                    }
                    j += 5
                }
            }
            i = end
        }
        return pages.distinctBy { it.magazine to it.page }
    }
}

/** One run of text in one colour (0 black … 7 white, Teletext's eight). */
data class TeletextRun(
    val text: String,
    val colour: Int,
)

/** A row of the subtitle as shown: its runs, and whether it's double height (it then also takes the row below). */
data class TeletextRow(
    val row: Int,
    val runs: List<TeletextRun>,
    val doubleHeight: Boolean,
) {
    val text: String get() = runs.joinToString("") { it.text }
}

/**
 * Follows one subtitle page through a Teletext stream. Feed it each PES packet's payload
 * ([feed]); it returns the page's new content each time the page is completed (empty: cleared).
 */
class TeletextDecoder(
    private val wanted: TeletextPage,
) {
    private val rows = arrayOfNulls<ByteArray>(24)
    private var receiving = false
    private var charset = 0
    private var startUs = 0L
    private var shown: List<TeletextRow> = emptyList()

    /** A page as completed, to be shown from [timeUs]. */
    data class Update(
        val timeUs: Long,
        val rows: List<TeletextRow>,
    )

    fun reset() {
        rows.fill(null)
        receiving = false
        shown = emptyList()
    }

    /** One PES payload (data_identifier, then data units), and its presentation time. */
    fun feed(
        payload: ByteArray,
        size: Int,
        timeUs: Long,
    ): List<Update> {
        val out = mutableListOf<Update>()
        if (size < 1) return out
        val id = payload[0].toInt() and 0xFF
        // EBU data: 0x10–0x1F (0x99–0x9B carry other EBU data, not Teletext).
        if (id !in 0x10..0x1F) return out
        var i = 1
        val packet = ByteArray(42)
        while (i + 2 <= size) {
            val unit = payload[i].toInt() and 0xFF
            val len = payload[i + 1].toInt() and 0xFF
            if (i + 2 + len > size) break
            // 0x02: Teletext, 0x03: Teletext subtitles; 44 bytes each (line, framing code, 42 bytes).
            if ((unit == 0x02 || unit == 0x03) && len == 0x2C) {
                for (k in 0 until 42) packet[k] = REVERSE[payload[i + 4 + k].toInt() and 0xFF]
                packet(packet, timeUs)?.let { out += it }
            }
            i += 2 + len
        }
        return out
    }

    private fun packet(
        p: ByteArray,
        timeUs: Long,
    ): Update? {
        val address = (unham(p[1]) shl 4) or unham(p[0])
        if (address < 0) return null
        val magazine = (address and 0x7).let { if (it == 0) 8 else it }
        val y = address shr 3
        if (y == 0) {
            val units = unham(p[2])
            val tens = unham(p[3])
            val c11c14 = unham(p[9])
            if (units < 0 || tens < 0 || c11c14 < 0) return null
            val page = (tens shl 4) or units
            val serial = (c11c14 and 0x1) != 0
            var done: Update? = null
            // A header in the page's magazine (any magazine, in serial mode) ends the page.
            if (receiving && (serial || magazine == wanted.magazine)) {
                receiving = false
                done = complete()
            }
            if (magazine == wanted.magazine && page == wanted.page) {
                receiving = true
                startUs = timeUs
                val erase = (unham(p[5]).takeIf { it >= 0 } ?: 0) and 0x8 != 0
                if (erase) rows.fill(null)
                charset = (c11c14 shr 1) and 0x7
            }
            return done
        }
        if (receiving && magazine == wanted.magazine && y in 1..23) {
            rows[y] = p.copyOfRange(2, 42)
        }
        return null
    }

    private fun complete(): Update? {
        // Subtitles show only what's boxed (Start Box … End Box); a page with no boxes at all shows everything.
        val boxed = (1..23).any { r -> rows[r]?.any { (it.toInt() and 0x7F) == 0x0B } == true }
        val now = (1..23).mapNotNull { r -> rows[r]?.let { decodeRow(r, it, boxed) } }
        if (now == shown) return null
        shown = now
        return Update(startUs, now)
    }

    /** A row's text: only what's boxed, when [boxedOnly]. */
    private fun decodeRow(
        row: Int,
        data: ByteArray,
        boxedOnly: Boolean,
    ): TeletextRow? {
        val runs = mutableListOf<TeletextRun>()
        val text = StringBuilder()
        var colour = 7
        var boxed = false
        var doubleHeight = false
        fun flush() {
            if (text.isNotEmpty()) {
                runs += TeletextRun(text.toString(), colour)
                text.clear()
            }
        }
        for (b in data) {
            val c = b.toInt() and 0x7F
            if (c < 0x20) {
                // Spacing attributes show as a space.
                when (c) {
                    in 0x00..0x07 -> {
                        if (boxed || !boxedOnly) text.append(' ')
                        flush()
                        colour = c
                        continue
                    }
                    0x0A -> boxed = false
                    0x0B -> boxed = true
                    0x0D -> doubleHeight = true
                }
                if (boxed || !boxedOnly) text.append(' ')
                continue
            }
            if (boxed || !boxedOnly) text.append(glyph(c))
        }
        flush()
        val trimmed = trim(runs)
        return if (trimmed.isEmpty()) null else TeletextRow(row, trimmed, doubleHeight)
    }

    private fun trim(runs: List<TeletextRun>): List<TeletextRun> {
        val r = runs.toMutableList()
        while (r.isNotEmpty() && r.first().text.isBlank()) r.removeAt(0)
        while (r.isNotEmpty() && r.last().text.isBlank()) r.removeAt(r.size - 1)
        if (r.isEmpty()) return r
        r[0] = r[0].copy(text = r[0].text.trimStart())
        r[r.size - 1] = r[r.size - 1].copy(text = r[r.size - 1].text.trimEnd())
        // Runs of spaces inside a line (left by attributes) down to one.
        return r.map { it.copy(text = it.text.replace(Regex(" {2,}"), " ")) }.filter { it.text.isNotEmpty() }
    }

    /** A G0 character, with the national option set's replacements (English and the common Latin ones). */
    private fun glyph(c: Int): Char {
        val set = NATIONAL[charset] ?: NATIONAL[0]!!
        val at = NATIONAL_POSITIONS.indexOf(c)
        return if (at >= 0) set[at] else c.toChar()
    }

    companion object {
        private val REVERSE = ByteArray(256) { b -> (Integer.reverse(b) ushr 24).toByte() }

        /** Hamming 8/4: the four data bits (1, 3, 5, 7), or -1 when two bits are wrong. */
        private val UNHAM =
            IntArray(256) { v ->
                val d = ((v shr 1) and 1) or (((v shr 3) and 1) shl 1) or (((v shr 5) and 1) shl 2) or (((v shr 7) and 1) shl 3)
                // Recompute the code word for d; one bit off is fine, more isn't.
                val p1 = 1 xor (d and 1) xor ((d shr 2) and 1) xor ((d shr 3) and 1)
                val p2 = 1 xor (d and 1) xor ((d shr 1) and 1) xor ((d shr 3) and 1)
                val p3 = 1 xor (d and 1) xor ((d shr 1) and 1) xor ((d shr 2) and 1)
                val p4 = 1 xor p1 xor (d and 1) xor p2 xor ((d shr 1) and 1) xor p3 xor ((d shr 2) and 1) xor ((d shr 3) and 1)
                val code = p1 or ((d and 1) shl 1) or (p2 shl 2) or (((d shr 1) and 1) shl 3) or (p3 shl 4) or (((d shr 2) and 1) shl 5) or (p4 shl 6) or (((d shr 3) and 1) shl 7)
                if (Integer.bitCount(code xor v) <= 1) d else correct(v)
            }

        // A single wrong bit in a data position: the nearest code word.
        private fun correct(v: Int): Int {
            for (bit in 0 until 8) {
                val w = v xor (1 shl bit)
                val d = ((w shr 1) and 1) or (((w shr 3) and 1) shl 1) or (((w shr 5) and 1) shl 2) or (((w shr 7) and 1) shl 3)
                val p1 = 1 xor (d and 1) xor ((d shr 2) and 1) xor ((d shr 3) and 1)
                val p2 = 1 xor (d and 1) xor ((d shr 1) and 1) xor ((d shr 3) and 1)
                val p3 = 1 xor (d and 1) xor ((d shr 1) and 1) xor ((d shr 2) and 1)
                val p4 = 1 xor p1 xor (d and 1) xor p2 xor ((d shr 1) and 1) xor p3 xor ((d shr 2) and 1) xor ((d shr 3) and 1)
                val code = p1 or ((d and 1) shl 1) or (p2 shl 2) or (((d shr 1) and 1) shl 3) or (p3 shl 4) or (((d shr 2) and 1) shl 5) or (p4 shl 6) or (((d shr 3) and 1) shl 7)
                if (code == w) return d
            }
            return -1
        }

        private fun unham(b: Byte): Int = UNHAM[b.toInt() and 0xFF]

        // G0 positions a national option set replaces, and each set's characters (EN 300 706 table 36).
        private val NATIONAL_POSITIONS = intArrayOf(0x23, 0x24, 0x40, 0x5B, 0x5C, 0x5D, 0x5E, 0x5F, 0x60, 0x7B, 0x7C, 0x7D, 0x7E)
        private val NATIONAL =
            mapOf(
                0 to "£\$@←½→↑#—¼‖¾÷", // English
                1 to "#\$§ÄÖÜ^_°äöüß", // German
                2 to "#¤ÉÄÖÅÜ_éäöåü", // Swedish/Finnish
                3 to "£\$é°ç→↑#ùàòèì", // Italian
                4 to "éïàëêùî#èâôûç", // French
                5 to "ç\$¡áéíóú¿üñèà", // Portuguese/Spanish
            )
    }
}
