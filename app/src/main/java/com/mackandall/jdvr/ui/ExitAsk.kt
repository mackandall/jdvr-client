package com.mackandall.jdvr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text

/**
 * Holding Back, from anywhere: "Exit JDVR?" with Exit and Stay. The Back still held when it opens
 * (its repeats and release) does nothing here; a fresh Back press stays.
 */
@Composable
fun ExitAsk(
    onExit: () -> Unit,
    onStay: () -> Unit,
) {
    val exit = remember { FocusRequester() }
    LaunchedEffect(Unit) { exit.focusSoon(withinMs = 1500) }
    var fresh by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onStay, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).onPreviewKeyEvent { k ->
                if (k.key != Key.Back) return@onPreviewKeyEvent false
                when {
                    k.type == KeyEventType.KeyDown && k.nativeKeyEvent.repeatCount == 0 -> fresh = true
                    k.type == KeyEventType.KeyUp && fresh -> onStay()
                }
                true
            },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .width(420.dp)
                    .background(Jc.Sheet, RoundedCornerShape(16.dp))
                    .border(1.dp, Jc.Line, RoundedCornerShape(16.dp))
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text("Exit JDVR?", color = Jc.Text, fontSize = 24.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button("Exit", primary = true, modifier = Modifier.focusRequester(exit), onClick = onExit)
                    Button("Stay", onClick = onStay)
                }
                Text("Hold Back anywhere to get here.", color = Jc.Muted, fontSize = 13.sp)
            }
        }
    }
}
