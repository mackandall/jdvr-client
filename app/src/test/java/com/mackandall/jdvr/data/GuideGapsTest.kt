package com.mackandall.jdvr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.UUID

class GuideGapsTest {
    private val ch = UUID.randomUUID()
    private val from = LocalDateTime.of(2026, 11, 29, 16, 0)
    private val to = from.plusHours(4)

    private fun show(
        start: LocalDateTime,
        end: LocalDateTime,
    ) = Program.noGuide(ch, start, end).copy(id = UUID.randomUUID(), name = "Show", noGuide = false)

    private fun gaps(vararg shows: Program) = Program.fillGaps(shows.toList(), ch, from, to).filter { it.noGuide }.map { it.start to it.end }

    @Test
    fun noListingsIsOneGap() = assertEquals(listOf(from to to), gaps())

    @Test
    fun fullListingsHaveNone() = assertTrue(gaps(show(from.minusHours(1), from.plusHours(2)), show(from.plusHours(2), to.plusHours(1))).isEmpty())

    @Test
    fun listingsThatEndEarly() = assertEquals(listOf(from.plusHours(1) to to), gaps(show(from, from.plusHours(1))))

    @Test
    fun listingsThatStartLate() = assertEquals(listOf(from to from.plusHours(3)), gaps(show(from.plusHours(3), to)))

    @Test
    fun aHoleBetween() = assertEquals(listOf(from.plusHours(1) to from.plusHours(2)), gaps(show(from, from.plusHours(1)), show(from.plusHours(2), to)))

    @Test
    fun aFewMinutesIsNoGap() = assertTrue(gaps(show(from, from.plusHours(1)), show(from.plusHours(1).plusMinutes(4), to)).isEmpty())

    @Test
    fun overlapsAndListingsOutsideTheBlock() = assertEquals(listOf(from.plusHours(3) to to), gaps(show(from, from.plusHours(3)), show(from.plusHours(1), from.plusHours(2)), show(to, to.plusHours(1))))
}
