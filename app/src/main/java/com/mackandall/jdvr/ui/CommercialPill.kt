package com.mackandall.jdvr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** The mark on a commercials badge: scissors only when they were cut out of the file, else the timeline with its breaks. */
internal fun commercialIcon(state: String?): ActionIcon = if (state == "cut") ActionIcon.Cut else ActionIcon.Scan

/** A commercials badge: "4m ads", "scanning", "8/10 scanned"… ([label], empty for the mark alone); [small] in the episode lists. */
@Composable
fun CommercialPill(
    label: String,
    state: String?,
    anyFailed: Boolean = false,
    small: Boolean = false,
) {
    val (color, dark) = commercialColor(state, anyFailed)
    val ink = badgeText(color, dark)
    Row(
        modifier = Modifier.background(color.copy(alpha = 0.92f), RoundedCornerShape(if (small) 5.dp else 6.dp)).padding(horizontal = if (small) 6.dp else 7.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActionGlyph(commercialIcon(state), ink, if (small) 13.dp else 14.dp)
        // Always there, so the mark alone is as tall as the badges beside it.
        Text(label, color = ink, fontSize = if (small) 11.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}
