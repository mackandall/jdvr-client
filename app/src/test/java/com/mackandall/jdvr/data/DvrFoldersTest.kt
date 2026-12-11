package com.mackandall.jdvr.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DvrFoldersTest {
    private val ours = listOf("/mnt/Internal/JellyFinRecordings/Other", "/mnt/Internal/JellyFinRecordings/Movies", "/mnt/Internal/JellyFinRecordings/TV")

    @Test
    fun setFolders() {
        assertTrue(isInDvrFolders("/mnt/Internal/JellyFinRecordings/TV/Ghosts/Season 6/x.ts", ours))
        assertFalse(isInDvrFolders("/mnt/dvr_storage/TV/Elsbeth/Season 4/x.ts", ours))
        assertFalse(isInDvrFolders("/mnt/Internal/JellyFinRecordings/TVOld/x.ts", ours))
    }

    @Test
    fun trailingSlashAndWindows() {
        assertTrue(isInDvrFolders("/srv/dvr/News/x.ts", listOf("/srv/dvr/")))
        assertTrue(isInDvrFolders("d:\\DVR\\News\\x.ts", listOf("D:\\DVR")))
    }

    @Test
    fun defaultFolder() {
        assertTrue(isInDvrFolders("/var/lib/jellyfin/data/livetv/recordings/NBC/x.ts", listOf("")))
        assertTrue(isInDvrFolders("/config/data/livetv/recordings/NBC/x.ts", emptyList()))
        assertFalse(isInDvrFolders("/media/tv/NBC/x.ts", listOf("")))
        // Main folder empty, movies set elsewhere: both count.
        assertTrue(isInDvrFolders("/media/dvrmovies/x.ts", listOf("", "/media/dvrmovies")))
        assertTrue(isInDvrFolders("/config/data/livetv/recordings/x.ts", listOf("", "/media/dvrmovies")))
        // Main folder set: the data folder no longer counts.
        assertFalse(isInDvrFolders("/config/data/livetv/recordings/x.ts", listOf("/srv/dvr")))
    }
}
