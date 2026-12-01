package com.mackandall.jdvr.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/** How much a player may buffer ahead: a quarter of the app's memory, 16 to 64 MB. */
internal fun bufferBytes(maxHeap: Long): Int = (maxHeap / 4).coerceIn(16L * 1024 * 1024, 64L * 1024 * 1024).toInt()

/**
 * The usual 50 s ahead, but never more than the app has memory for: Media3's own limit is about
 * 140 MB, and an onn stick gives an app 128. Playing live never fills it; paused, the picture went
 * on loading until JDVR ran out of memory and closed (2026-12-01).
 */
@OptIn(UnstableApi::class)
internal fun bufferControl(): DefaultLoadControl =
    DefaultLoadControl
        .Builder()
        .setTargetBufferBytes(bufferBytes(Runtime.getRuntime().maxMemory()))
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
