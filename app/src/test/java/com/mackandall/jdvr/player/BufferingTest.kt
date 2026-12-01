package com.mackandall.jdvr.player

import org.junit.Assert.assertEquals
import org.junit.Test

class BufferingTest {
    private val mb = 1024L * 1024

    @Test
    fun aQuarterOfTheAppsMemoryWithinLimits() {
        assertEquals((32 * mb).toInt(), bufferBytes(128 * mb))
        assertEquals((48 * mb).toInt(), bufferBytes(192 * mb))
        assertEquals((16 * mb).toInt(), bufferBytes(48 * mb))
        assertEquals((64 * mb).toInt(), bufferBytes(512 * mb))
    }
}
