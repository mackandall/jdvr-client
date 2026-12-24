package com.mackandall.jdvr.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.CaptionBadge
import com.mackandall.jdvr.data.CaptionBadges
import com.mackandall.jdvr.data.attempt
import com.mackandall.jdvr.data.toUuid
import kotlinx.coroutines.delay

/** Violet: the AI captions badge's own colour, apart from the scissors' green, amber, blue and red. */
val CaptionViolet = Color(0xFF6D28D9)
private val WaitingLine = Color(0xFF8B7FC7)

// Its own captions (broadcast CC, or a subtitle file): a light "CC" pill, as the classic CC mark.
private val OwnFill = Color(0xFFECEFF1)
private val OwnText = Color(0xFF15181D)
private val WaitingText = Color(0xFFC4B8F5)

/**
 * The AI captions badge of item [id], beside the scissors: a subtitles box whose two lines draw
 * in while captions are written ("42%"), an outline while they wait, "AI" once written, red "!"
 * if they failed, and a light "CC" once found to have its own captions (broadcast ones or a
 * subtitle file: no need to write any). Nothing for an item not checked yet. While one writes
 * or waits it asks again every 10 s.
 */
@Composable
fun CaptionPill(
    id: String,
    large: Boolean = false,
    words: Boolean = false,
) {
    val badge = CaptionBadges.of(id) ?: return
    if (badge.busy) {
        LaunchedEffect(id, badge) {
            delay(10_000)
            id.toUuid()?.let { attempt { Jdvr.backend.commercialBadges(listOf(it)) } }
        }
    }
    CaptionPillOf(badge, large, words)
}

@Composable
fun CaptionPillOf(
    badge: CaptionBadge,
    large: Boolean = false,
    words: Boolean = false,
) {
    val summary = badge.total != null
    val text =
        if (words) {
            when (badge.state) {
                "writing" -> if (summary) "Writing captions · ${badge.done} of ${badge.total}" else "Writing captions… ${badge.percent ?: 0}%"
                "waiting" -> if (summary) "Captions waiting · ${badge.done} of ${badge.total}" else "Waiting to write captions"
                "failed" -> "Captions failed"
                "done" -> if (summary) "AI captions · ${badge.done} of ${badge.total}" else "AI captions"
                "own" -> if (summary) (if (badge.own == badge.total) "Captions of their own" else "Own captions · ${badge.own} of ${badge.total}") else if (badge.message.orEmpty().let { "closed captions" in it || "Broadcast" in it }) "Broadcast captions" else "Has captions"
                else -> "AI captions"
            }
        } else {
            when (badge.state) {
                "writing" -> if (summary) "${badge.done}/${badge.total}" else "${badge.percent ?: 0}%"
                "waiting" -> if (summary) "${badge.done}/${badge.total}" else ""
                "failed" -> "!"
                "done" -> if (summary) "AI ${badge.done}/${badge.total}" else "AI"
                "own" -> if (summary && badge.own != badge.total) "CC ${badge.own}/${badge.total}" else "CC"
                else -> "AI"
            }
        }
    val waiting = badge.state == "waiting"
    val own = badge.state == "own"
    val fill = if (badge.state == "failed") Jc.Recording else if (own) OwnFill else CaptionViolet
    val fg = if (waiting) WaitingText else if (own) OwnText else Color.White
    val shape = RoundedCornerShape(if (large) 7.dp else 6.dp)
    val glyph: Dp = if (large) 15.dp else 13.dp
    val font: TextUnit = if (large) 13.sp else 12.sp
    Row(
        modifier =
            if (waiting) {
                Modifier.background(Color(0xBF101010), shape).border(1.5.dp, WaitingLine, shape).padding(horizontal = 6.dp, vertical = 2.dp)
            } else {
                Modifier.background(fill.copy(alpha = 0.95f), shape).padding(horizontal = 7.dp, vertical = 2.dp)
            },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CaptionGlyph(fg, glyph, drawing = badge.state == "writing")
        if (text.isNotEmpty()) Text(text, color = fg, fontSize = font, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        // A show: some episodes with AI captions, others with their own.
        if (summary && !own && (badge.own ?: 0) > 0) {
            Text(
                "CC",
                color = OwnText,
                fontSize = if (large) 10.sp else 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.background(OwnFill, RoundedCornerShape(50)).padding(horizontal = 4.dp),
            )
        }
    }
}

/** A box with two text lines; with [drawing], the lines draw in from the left, over and over. */
@Composable
private fun CaptionGlyph(
    color: Color,
    size: Dp,
    drawing: Boolean,
) {
    val progress =
        if (drawing) {
            val t = rememberInfiniteTransition(label = "captions")
            t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "lines").value
        } else {
            1f
        }
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        val stroke = 2.2f * u
        drawRoundRect(color, Offset(3 * u, 5 * u), Size(18 * u, 14 * u), CornerRadius(3 * u), style = Stroke(stroke))
        // First line over the first 60% of the cycle, the second from 25% to 85%.
        val a = (progress / 0.6f).coerceIn(0f, 1f)
        val b = ((progress - 0.25f) / 0.6f).coerceIn(0f, 1f)
        drawLine(color, Offset(7 * u, 11 * u), Offset((7 + 10 * a) * u, 11 * u), stroke, StrokeCap.Round)
        if (b > 0f) drawLine(color, Offset(7 * u, 15 * u), Offset((7 + 6 * b) * u, 15 * u), stroke, StrokeCap.Round)
    }
}
