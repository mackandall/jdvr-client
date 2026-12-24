package com.mackandall.jdvr.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The action icons' colours show on dark buttons, white selections and coloured ones. */
class ActionIconColourTest {
    private val dark = Color(0xFF20232B)
    private val white = Color(0xFFE5E5EA)
    private val ink = Color(0xFF14161B)

    @Test
    fun colouredOnDarkAndWhite() {
        for (i in ActionIcon.entries.filter { it != ActionIcon.Close }) {
            assertEquals("$i", i.colour, iconTint(i, Color.White, dark))
            val onWhite = iconTint(i, ink, white)
            assertTrue("$i", onWhite != ink && contrast(onWhite, white) >= 3f)
        }
    }

    @Test
    fun closeKeepsTheLabelsColour() = assertEquals(Color.White, iconTint(ActionIcon.Close, Color.White, dark))

    @Test
    fun labelsColourWhereItWouldNotShow() = assertEquals(Color.White, iconTint(ActionIcon.Scan, Color.White, Color(0xFFFFC94D)))
}
