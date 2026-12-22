package com.matazonic.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Four-digit PIN pad for the remote. Number keys on the remote work too.
 * [check] returns an error message to show, or null when the PIN is accepted.
 */
@Composable
fun PinDialog(title: String, subtitle: String, onDismiss: () -> Unit, length: Int = 4, check: (String) -> String?) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    fun press(d: String) {
        if (pin.length >= length) return
        pin += d
        if (pin.length == length) {
            val e = check(pin)
            if (e != null) { error = e; pin = "" }
        }
    }
    MenuDialog(title, subtitle, onDismiss) {
        Column(
            Modifier.onPreviewKeyEvent {
                val k = it.nativeKeyEvent.keyCode
                if (it.type == KeyEventType.KeyUp && k in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) {
                    press((k - android.view.KeyEvent.KEYCODE_0).toString()); true
                } else false
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 10.dp)) {
                repeat(length) { i ->
                    Box(Modifier.size(20.dp).background(if (i < pin.length) Pink else PanelHi, CircleShape))
                }
            }
            Text(error ?: " ", color = Pink, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            val keys = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✕"))
            keys.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    row.forEach { k ->
                        Focusable(
                            {
                                when (k) {
                                    "⌫" -> pin = pin.dropLast(1)
                                    "✕" -> onDismiss()
                                    else -> press(k)
                                }
                            },
                            Modifier.width(84.dp).height(58.dp), RoundedCornerShape(14.dp), if (k == "1") first else null,
                            background = { if (it) Pink else PanelHi },
                        ) { f ->
                            Text(k, Modifier.align(Alignment.Center), color = if (f) OnAccent else Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(120); runCatching { first.requestFocus() } }
}

/** Set a new PIN: type it twice. */
@Composable
fun NewPinDialog(onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var firstPin by remember { mutableStateOf<String?>(null) }
    val step = firstPin
    if (step == null) PinDialog("Set a PIN", "Choose 4 digits", onDismiss) { firstPin = it; null }
    else androidx.compose.runtime.key("confirm") {
        PinDialog("Set a PIN", "Type it again to confirm", onDismiss) {
            if (it == step) { onSet(it); null } else { firstPin = null; "Didn't match, start again" }
        }
    }
}
