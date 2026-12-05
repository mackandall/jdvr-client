package com.mackandall.jdvr.ui

import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.player.LivePictures

/**
 * Navigation sounds: Android TV's own ticks (the ones its home screen and settings make) when a
 * press moves focus or selects something. Android plays them only while the TV's System sounds
 * are on; Settings › Navigation sounds can keep JDVR quiet anyway. Never over a picture: the
 * player, Multiview, or the guide's live picture.
 */
object NavSounds {
    // Set by the app shell: a player (or Multiview) is up.
    @Volatile var playerUp = false
    private var lastAt = 0L

    /** After the key went through the app: [handled] = something took it (focus moved, a button ran). */
    fun after(
        view: View,
        event: KeyEvent,
        handled: Boolean,
    ) {
        if (!handled || event.action != KeyEvent.ACTION_DOWN) return
        if (!Jdvr.prefs.navSounds || playerUp || LivePictures.main != null) return
        val effect =
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> SoundEffectConstants.NAVIGATION_UP
                KeyEvent.KEYCODE_DPAD_DOWN -> SoundEffectConstants.NAVIGATION_DOWN
                KeyEvent.KEYCODE_DPAD_LEFT -> SoundEffectConstants.NAVIGATION_LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> SoundEffectConstants.NAVIGATION_RIGHT
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> SoundEffectConstants.CLICK
                else -> return
            }
        // A held key scrolls quickly: a tick at most every 90 ms, not a buzz.
        val now = android.os.SystemClock.uptimeMillis()
        if (event.repeatCount > 0 && now - lastAt < 90) return
        lastAt = now
        view.playSoundEffect(effect)
    }
}
