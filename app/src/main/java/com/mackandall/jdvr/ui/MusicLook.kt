package com.mackandall.jdvr.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.mackandall.jdvr.data.Jdvr
import com.mackandall.jdvr.data.Music
import com.mackandall.jdvr.player.MusicPlayer
import java.util.UUID

/**
 * Behind Music's album, artist and Now playing pages (Settings › Playback › Music backgrounds):
 * the artist's fanart at the top right, fading into the page, as on movie pages; with no fanart
 * (none, or "Blurred cover only") the [coverId] picture fills the screen, blurred and darkened.
 * [key] changes the picture with a fade (the artist playing, on Now playing).
 */
@Composable
internal fun MusicBackdrop(
    key: Any?,
    artistId: UUID?,
    coverId: UUID?,
) {
    val mode = Jdvr.prefs.musicBackgrounds
    if (mode == "off") return
    val wide = if (mode == "fanart") artistId?.let { Music.backdropUrl(it) } else null
    val poster = coverId?.let { Music.coverUrl(it, 200) }
    if (wide == null && poster == null) return
    FadingBackdrop(key ?: (wide to poster), wide, poster, strength = 0.85f)
}

/** Track rows over a background picture: see-through, so the picture shows and the words stay readable. */
internal val musicRowFill: Color
    @Composable get() = if (Jdvr.prefs.musicBackgrounds == "off") Color.Transparent else Jc.Ink.copy(alpha = 0.5f)

/**
 * Now playing's buttons: round icons as on Home's tile and the video player — Shuffle, back 10 s,
 * Previous, Play/Pause (bigger), Next, forward 30 s, Repeat — the focused one's name under it.
 */
@Composable
internal fun PlayerControls(playModifier: Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        val small = 46.dp
        val mid = 54.dp
        ControlButton(TileIcon.Shuffle, if (MusicPlayer.shuffleOn) "Shuffle: on" else "Shuffle: off", small, on = MusicPlayer.shuffleOn) { MusicPlayer.toggleShuffle() }
        ControlButton(TileIcon.Back, "Back 10 s", mid, badge = "10") { MusicPlayer.seekBy(-10_000) }
        ControlButton(TileIcon.Previous, "Previous", mid) { MusicPlayer.previous() }
        ControlButton(if (MusicPlayer.playing) TileIcon.Pause else TileIcon.Play, if (MusicPlayer.playing) "Pause" else "Play", 64.dp, modifier = playModifier) { MusicPlayer.toggle() }
        ControlButton(TileIcon.Next, "Next", mid) { MusicPlayer.next() }
        ControlButton(TileIcon.Forward, "Forward 30 s", mid, badge = "30") { MusicPlayer.seekBy(30_000) }
        val r = MusicPlayer.repeat
        ControlButton(
            TileIcon.Repeat,
            when (r) {
                Player.REPEAT_MODE_ALL -> "Repeat: the queue"
                Player.REPEAT_MODE_ONE -> "Repeat: this track"
                else -> "Repeat: off"
            },
            small,
            on = r != Player.REPEAT_MODE_OFF,
            corner = if (r == Player.REPEAT_MODE_ONE) "1" else null,
        ) { MusicPlayer.cycleRepeat() }
    }
}

@Composable
private fun ControlButton(
    icon: TileIcon,
    label: String,
    size: Dp,
    on: Boolean = false,
    // Written over the icon: the seconds of a skip, the 1 of repeating one track.
    badge: String? = null,
    // A small mark on the button's corner (Repeat's 1).
    corner: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(size), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
        Surface(
            onClick = onClick,
            modifier = modifier.size(size).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors =
                ClickableSurfaceDefaults.colors(
                    containerColor = if (on) Jc.FocusFill else Jc.Panel2.copy(alpha = 0.85f),
                    focusedContainerColor = Jc.Focus,
                    contentColor = if (on) Jc.Focus else Jc.Text,
                    focusedContentColor = Jc.OnFocus,
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val color = LocalContentColor.current
                Canvas(Modifier.fillMaxSize().padding(size * 0.29f)) { drawTileIcon(icon, color) }
                badge?.let { Text(it, color = color, fontSize = (size.value * 0.19f).sp, fontWeight = FontWeight.Bold) }
            }
        }
        corner?.let {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(18.dp).background(Jc.Amber, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(it, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        }
        // Wider than the button ("Repeat: this track"): centred under it, over its neighbours' empty space.
        Text(
            if (focused) label else "",
            color = Jc.Text,
            fontSize = 14.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 6.dp).wrapContentWidth(unbounded = true),
        )
    }
}

/**
 * Music's search box. Like the app's other text boxes it takes typing only after OK (then the
 * on-screen keyboard opens), so moving onto it or past it, between the tabs and the results,
 * doesn't pop the keyboard up. ▲▼, Back or the keyboard's Search end typing.
 */
@Composable
internal fun MusicSearchField(
    text: String,
    hint: String,
    modifier: Modifier = Modifier,
    // Where ▼ goes (the first result) when it's on screen; else the nearest thing below.
    down: FocusRequester? = null,
    onChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    fun goDown() {
        if (down?.tryFocus() != true) focusManager.moveFocus(FocusDirection.Down)
    }
    var editing by remember { mutableStateOf(false) }
    // Typing ends when the field loses focus, but only once it has had it.
    var hadFocus by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    if (!editing) {
        Surface(
            onClick = {
                hadFocus = false
                editing = true
            },
            modifier =
                modifier.focusRequester(box).onPreviewKeyEvent { e ->
                    if (down != null && e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown) {
                        goDown()
                        true
                    } else {
                        false
                    }
                },
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
            colors = ClickableSurfaceDefaults.colors(containerColor = Jc.Panel2, focusedContainerColor = Jc.Panel2, contentColor = Jc.Text, focusedContentColor = Jc.Text),
            border =
                ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(2.dp, Jc.Line)),
                    focusedBorder = Border(BorderStroke(2.dp, Jc.Focus)),
                ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Text(
                text.ifEmpty { hint },
                color = if (text.isEmpty()) Jc.Muted else Jc.Text,
                fontSize = 18.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    } else {
        BasicTextField(
            value = text,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = Jc.Text, fontSize = 18.sp),
            cursorBrush = SolidColor(Jc.Focus),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions =
                KeyboardActions(onSearch = {
                    editing = false
                    goDown()
                }),
            modifier =
                modifier
                    .focusRequester(field)
                    .onFocusChanged {
                        if (it.isFocused) {
                            hadFocus = true
                        } else if (hadFocus) {
                            editing = false
                        }
                    }.onPreviewKeyEvent { e ->
                        val dir =
                            when (e.key) {
                                Key.DirectionDown -> FocusDirection.Down
                                Key.DirectionUp -> FocusDirection.Up
                                else -> null
                            }
                        if (dir != null && e.type == KeyEventType.KeyDown) {
                            if (dir == FocusDirection.Down) goDown() else focusManager.moveFocus(dir)
                            true
                        } else {
                            false
                        }
                    }.border(BorderStroke(2.dp, Jc.Focus), RoundedCornerShape(10.dp))
                    .background(Jc.Panel2, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            decorationBox = { inner ->
                if (text.isEmpty()) Text(hint, color = Jc.Muted, fontSize = 18.sp)
                inner()
            },
        )
        LaunchedEffect(Unit) { field.focusSoon() }
        // Back with the keyboard already down: stop typing, focus stays on the box.
        androidx.activity.compose.BackHandler {
            editing = false
            box.tryFocus()
        }
    }
}
