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
}
