package com.mackandall.jdvr.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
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
}
