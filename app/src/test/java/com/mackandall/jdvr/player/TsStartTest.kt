package com.mackandall.jdvr.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Finding the first TS packet in a file that begins with something else. */
class TsStartTest {
    private fun file(
        junk: Int,
        packets: Int,
    ) = ByteArray(junk) { 'G'.code.toByte().takeIf { _ -> it % 50 == 0 } ?: 'x'.code.toByte() } +
        ByteArray(packets * 188) { if (it % 188 == 0) 0x47 else 0 }

    private fun start(data: ByteArray) = tsStart(data, data.size)

    @Test
    fun cleanFile() = assertEquals(0, start(file(0, 20)))

    @Test
    fun textBeforeTheVideo() = assertEquals(317, start(file(317, 20)))

    @Test
    fun exactlyEnoughPackets() = assertEquals(317, start(file(317, 8)))

    @Test
    fun tooFewPackets() = assertEquals(-1, start(file(317, 7)))

    @Test
    fun notTs() = assertEquals(-1, start(ByteArray(8192)))

    @Test
    fun shorterThanAPacket() = assertEquals(-1, start(ByteArray(100)))
}
