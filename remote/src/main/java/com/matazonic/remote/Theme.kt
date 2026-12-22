package com.matazonic.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

/** The colours of the TV's current theme, so the remote matches it. */
data class Palette(
    val name: String = "Retro",
    val bg: Color = Color(0xFF0B0420),
    val panel: Color = Color(0xFF1A0B3A),
    val panelHi: Color = Color(0xFF2A1556),
    val accent: Color = Color(0xFFFF3EA5),
    val onAccent: Color = Color(0xFF1A0420),
    val accent2: Color = Color(0xFF3DE7FF),
    val ink: Color = Color(0xFFF4EEFF),
    val muted: Color = Color(0xFFB7A8D9),
    val dark: Boolean = true,
) {
    companion object {
        private fun c(o: JSONObject, k: String, d: Color): Color =
            runCatching { Color(android.graphics.Color.parseColor(o.getString(k))) }.getOrDefault(d)

        fun from(o: JSONObject?): Palette {
            if (o == null) return Palette()
            val d = Palette()
            return Palette(
                o.optString("name", d.name), c(o, "bg", d.bg), c(o, "panel", d.panel), c(o, "panelHi", d.panelHi),
                c(o, "accent", d.accent), c(o, "onAccent", d.onAccent), c(o, "accent2", d.accent2), c(o, "ink", d.ink),
                c(o, "muted", d.muted), o.optBoolean("dark", true),
            )
        }
    }
}

object T { var p by mutableStateOf(Palette()) }

val Wordmark: Brush get() = Brush.verticalGradient(
    0f to Color.White, 0.46f to Color(0xFF7EE8FF), 0.54f to Color(0xFFFF6AD5), 1f to Color(0xFFB94CFF),
)

/** A pressable surface: shrinks slightly and buzzes when tapped. */
@Composable
fun Press(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    color: Color = T.p.panel,
    border: Color? = null,
    label: String? = null,
    content: @Composable () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .scale(if (pressed) 0.94f else 1f)
            .clip(shape)
            .background(color)
            .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .clickable(src, indication = null, role = Role.Button, onClickLabel = label) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun RoundBtn(icon: Icon, label: String, size: Dp = 52.dp, primary: Boolean = false, onClick: () -> Unit) {
    Press(onClick, Modifier.size(size), CircleShape, if (primary) T.p.accent else T.p.panel, label = label) {
        IconView(icon, if (primary) T.p.onAccent else T.p.ink, size * 0.42f)
    }
}

@Composable
fun PillBtn(text: String, modifier: Modifier = Modifier, primary: Boolean = false, icon: Icon? = null, onClick: () -> Unit) {
    Press(onClick, modifier, RoundedCornerShape(24.dp), if (primary) T.p.accent else T.p.panel) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            icon?.let { IconView(it, if (primary) T.p.onAccent else T.p.ink, 18.dp) }
            Text(text, color = if (primary) T.p.onAccent else T.p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = T.p.ink, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)

@Composable
fun Note(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = T.p.muted, fontSize = 14.sp, lineHeight = 20.sp)

@Composable
fun Avatar(name: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(end = 10.dp)) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), color = T.p.bg, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        }
        Text(name, color = T.p.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
    }
}

fun fmt(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

typealias Icon = androidx.compose.ui.graphics.vector.ImageVector

@Composable
fun IconView(icon: Icon, tint: Color, size: Dp) =
    androidx.compose.material3.Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
