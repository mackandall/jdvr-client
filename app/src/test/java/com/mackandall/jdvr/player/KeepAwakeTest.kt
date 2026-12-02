package com.mackandall.jdvr.player

import androidx.media3.common.Player
import com.mackandall.jdvr.data.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAwakeTest {
    @Test
    fun playingAndBufferingKeepTheScreenOn() {
        assertTrue(wantsAwake(true, Player.STATE_READY))
        assertTrue(wantsAwake(true, Player.STATE_BUFFERING))
    }

    @Test
    fun pausedEndedAndStoppedDoNot() {
        assertFalse(wantsAwake(false, Player.STATE_READY))
        assertFalse(wantsAwake(true, Player.STATE_ENDED))
        assertFalse(wantsAwake(true, Player.STATE_IDLE))
    }

    @Test
    fun pausedStaysOnAsLongAsSettingsSay() {
        assertEquals(0L, pauseAwakeMs(0))
        assertEquals(3_600_000L, pauseAwakeMs(60))
        assertNull(pauseAwakeMs(Prefs.AWAKE_ALWAYS))
    }

    @Test
    fun theSpeakerToneIsFaintAndFadesInAndOut() {
        val t = faintTone(ms = 1000, rate = 48_000)
        assertEquals(48_000, t.size)
        val peak = t.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("audible enough to count: $peak", peak > 100)
        assertTrue("faint: $peak", peak <= (Short.MAX_VALUE * 0.005).toInt())
        assertEquals(0, t.first().toInt())
        assertTrue(kotlin.math.abs(t.last().toInt()) <= 1)
    }
}
