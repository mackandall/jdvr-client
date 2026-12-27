package com.mackandall.jdvr.ui

import com.mackandall.jdvr.data.CutJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutLabelTest {
    @Test
    fun `the program-start check isn't called a cut`() {
        val job = CutJob(kind = "program-start", phase = "checking")
        assertTrue(job.lookingForStart)
        assertEquals("Looking for program start", job.label())
    }

    @Test
    fun `once it cuts it says so`() {
        val job = CutJob(kind = "program-start", phase = "cutting", bytes = 200, doneBytes = 84)
        assertFalse(job.lookingForStart)
        assertEquals("Cutting 42%", job.label())
    }

    @Test
    fun `other kinds still say checking`() {
        assertEquals("Checking", CutJob(kind = "audio-format").label())
        assertEquals("Checking", CutJob(kind = "commercials").label())
    }
}
