package com.mackandall.jdvr.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class GuideAnchorTest {
    private fun at(
        h: Int,
        m: Int,
    ) = LocalDateTime.of(2026, 11, 30, h, m)

    private val window = at(20, 0)
    private val now = at(20, 20)

    @Test
    fun `a programme on now keeps to now`() {
        assertEquals(now, guideAnchor(at(19, 30), at(21, 0), window, now))
        assertEquals(now, guideAnchor(at(20, 15), at(21, 0), window, now))
    }

    @Test
    fun `one that has ended keeps to its own time`() = assertEquals(window, guideAnchor(at(19, 30), at(20, 15), window, now))

    @Test
    fun `a later one keeps to its start`() = assertEquals(at(21, 0), guideAnchor(at(21, 0), at(22, 0), window, now))

    @Test
    fun `a window later than now starts at the window`() = assertEquals(at(22, 0), guideAnchor(at(20, 0), at(23, 0), at(22, 0), now))
}
