package com.matazonic.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

// ---------------------------------------------------------------- Themes

data class Palette(
    val name: String,
    val bg: Color,
    val panel: Color,
    val panelHi: Color,
    val accent: Color,
    val onAccent: Color,
    val accent2: Color,
    val highlight: Color,
    val muted: Color,
    val ink: Color,
    val wordmark: Brush,
    val backdrop: Brush? = null,
    val dark: Boolean = true,
    val backdropImage: Int? = null,
)

object Themes {
    val retro = Palette(
        "Retro", Color(0xA60B0420), Color(0xFF1C0D3A), Color(0xFF2B1555),
        Color(0xFFFF2975), Color.White, Color(0xFFFF6AD5), Color(0xFF7EE8FF), Color(0xFFB7A8D6), Color.White,
        Brush.verticalGradient(0f to Color.White, 0.46f to Color(0xFF7EE8FF), 0.54f to Color(0xFFFF6AD5), 1f to Color(0xFFB94CFF)),
        backdropImage = R.drawable.bg_retro,
    )
    val dark = Palette(
        "Dark", Color(0xB8121212), Color(0xFF1F1F1F), Color(0xFF2E2E2E),
        Color(0xFFFFFFFF), Color(0xFF121212), Color(0xFFD0D0D0), Color(0xFF9EC1FF), Color(0xFFA7A7A7), Color.White,
        Brush.verticalGradient(listOf(Color.White, Color(0xFFBDBDBD))),
        backdropImage = R.drawable.bg_dark,
    )
    val light = Palette(
        "Light", Color(0xB8F3F3F7), Color(0xFFFFFFFF), Color(0xFFE3E3EC),
        Color(0xFF5B3DF5), Color.White, Color(0xFF8A2BE2), Color(0xFF5B3DF5), Color(0xFF5E5E6E), Color(0xFF15151C),
        Brush.verticalGradient(listOf(Color(0xFF5B3DF5), Color(0xFFD6336C))), dark = false,
        backdropImage = R.drawable.bg_light,
    )
    val cool = Palette(
        "Cool", Color(0xA606141F), Color(0xFF0E2433), Color(0xFF16364A),
        Color(0xFF2EC4F1), Color(0xFF00121C), Color(0xFF3DDBD9), Color(0xFF8DEBFF), Color(0xFF8FB3C4), Color.White,
        Brush.verticalGradient(listOf(Color(0xFFE6FBFF), Color(0xFF2EC4F1), Color(0xFF3DDBD9))),
        backdropImage = R.drawable.bg_cool,
    )
    val warm = Palette(
        "Warm", Color(0xA61A0F0A), Color(0xFF2A1A12), Color(0xFF3B2519),
        Color(0xFFFF8A3D), Color(0xFF1A0F0A), Color(0xFFFFC56B), Color(0xFFFFC56B), Color(0xFFC9A88F), Color(0xFFFFF4EA),
        Brush.verticalGradient(listOf(Color(0xFFFFE3B0), Color(0xFFFF8A3D), Color(0xFFE0453A))),
        backdropImage = R.drawable.bg_warm,
    )
    val glass = Palette(
        "Glass", Color(0x990E1024), Color(0x1FFFFFFF), Color(0x38FFFFFF),
        Color(0xFFFFFFFF), Color(0xFF1A1030), Color(0xFFFFD6A5), Color(0xFFFFD6A5), Color(0xFFE6DDF0), Color.White,
        Brush.verticalGradient(listOf(Color.White, Color(0xFFFFD6A5))),
        backdropImage = R.drawable.bg_glass,
    )
    val suzi = Palette(
        "Suzi Mode", Color(0xB01E1108), Color(0xCC2B1A0C), Color(0xE6452A14),
        Color(0xFFFF3E9A), Color.White, Color(0xFFF2C14E), Color(0xFFFFD27A), Color(0xFFEBD3AE), Color(0xFFFFF6E8),
        Brush.verticalGradient(listOf(Color(0xFFFFE08A), Color(0xFFF2C14E), Color(0xFFFF3E9A))),
        backdropImage = R.drawable.leopard,
    )
    val spoti = Palette(
        "Spoti", Color(0xA60C1410), Color(0xFF15241B), Color(0xFF1F3628),
        Color(0xFF1ED760), Color(0xFF07130B), Color(0xFF7CF0A6), Color(0xFFA8F5C4), Color(0xFF9DB8A6), Color.White,
        Brush.verticalGradient(listOf(Color(0xFFC8FFD9), Color(0xFF1ED760))),
        backdropImage = R.drawable.bg_spoti,
    )
    val applify = Palette(
        "Applify", Color(0xA60A0506), Color(0xFF1E0C0F), Color(0xFF3A1419),
        Color(0xFFFA2D48), Color.White, Color(0xFFFF6F7F), Color(0xFFFF9AA6), Color(0xFFBFA0A4), Color.White,
        Brush.verticalGradient(listOf(Color.White, Color(0xFFFF6F7F), Color(0xFFFA2D48))),
        backdropImage = R.drawable.bg_applify,
    )
    val bhoys = Palette(
        "Bhoys", Color(0xCC03311B), Color(0xE6064A2A), Color(0xF20A6A3C),
        Color.White, Color(0xFF00703C), Color(0xFFE8FFF1), Color(0xFF7DFFB0), Color(0xFFCDE8D8), Color.White,
        Brush.verticalGradient(listOf(Color.White, Color(0xFFB9F5CF))),
        backdropImage = R.drawable.bg_bhoys,
    )
    val xmas = Palette(
        "Xmas", Color(0xA00A1A14), Color(0xCC0F2E22), Color(0xE61F4D37),
        Color(0xFFE53935), Color.White, Color(0xFFFFC857), Color(0xFFFFD27A), Color(0xFFD6E5DA), Color.White,
        Brush.verticalGradient(listOf(Color.White, Color(0xFFFFD27A), Color(0xFFE53935))),
        backdropImage = R.drawable.xmas,
    )
    val all = listOf(retro, dark, light, cool, warm, glass, suzi, spoti, applify, bhoys, xmas)
    fun byName(name: String) = all.firstOrNull { it.name == name } ?: retro
}

object ThemeState {
    var current by mutableStateOf(Themes.retro)
}

// Read through the current theme, so changing it repaints everything.
val Bg: Color get() = ThemeState.current.bg
val Panel: Color get() = ThemeState.current.panel
val PanelHi: Color get() = ThemeState.current.panelHi
val Pink: Color get() = ThemeState.current.accent
val OnAccent: Color get() = ThemeState.current.onAccent
val Magenta: Color get() = ThemeState.current.accent2
val Cyan: Color get() = ThemeState.current.highlight
val Muted: Color get() = ThemeState.current.muted
val Ink: Color get() = ThemeState.current.ink

@Composable
fun MatazonicTheme(content: @Composable () -> Unit) {
    val p = ThemeState.current
    MaterialTheme(
        colorScheme = if (p.dark) darkColorScheme(
            primary = p.accent, secondary = p.highlight, background = p.bg, surface = p.panel,
            onPrimary = p.onAccent, onBackground = p.ink, onSurface = p.ink,
        ) else lightColorScheme(
            primary = p.accent, secondary = p.highlight, background = p.bg, surface = p.panel,
            onPrimary = p.onAccent, onBackground = p.ink, onSurface = p.ink,
        ),
        content = content,
    )
}

@Composable
fun Wordmark(size: Int) {
    Text(
        "MATAZONIC",
        style = TextStyle(brush = ThemeState.current.wordmark, fontSize = size.sp, fontWeight = FontWeight.Black, letterSpacing = (size / 10).sp),
    )
}

// ---------------------------------------------------------------- Remote-friendly building blocks

/** A focusable surface: grows and gets an accent outline when the remote lands on it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    focusRequester: FocusRequester? = null,
    focusScale: Float = 1.06f,
    background: (Boolean) -> Color = { if (it) PanelHi else Panel },
    onLongClick: (() -> Unit)? = null,
    /** What a screen reader (TalkBack) says for this control, when its text doesn't say it already. */
    label: String? = null,
    /** Extra state a screen reader announces, e.g. "Selected". */
    state: String? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusScale else 1f, label = "focus")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(
                if (label == null && state == null) Modifier
                else Modifier.semantics(mergeDescendants = true) {
                    label?.let { contentDescription = it }
                    state?.let { stateDescription = it }
                    role = androidx.compose.ui.semantics.Role.Button
                }
            )
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(background(focused))
            .then(if (focused) Modifier.border(3.dp, Pink, shape) else Modifier)
            .then(
                if (onLongClick == null) Modifier.clickable(onClick = onClick)
                else Modifier
                    .onPreviewKeyEvent {
                        // The remote's Menu (≡) button opens the same options as a long press.
                        if (it.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MENU) {
                            if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onLongClick()
                            true
                        } else false
                    }
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            ),
    ) { content(focused) }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, focusRequester: FocusRequester? = null, selected: Boolean = false, onClick: () -> Unit) {
    Focusable(
        onClick, modifier, RoundedCornerShape(50), focusRequester,
        background = { when { it -> Pink; selected -> PanelHi; else -> Panel } },
        label = text, state = if (selected) "Selected" else null,
    ) { f ->
        Text(
            if (selected && !f) "✓  $text" else text,
            Modifier.padding(horizontal = 22.dp, vertical = 11.dp),
            color = if (f) OnAccent else if (selected) Cyan else Ink,
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
    }
}

enum class Glyph { Play, Pause, Next, Prev, Rewind, Forward }

@Composable
fun GlyphIcon(glyph: Glyph, dim: Dp, color: Color) {
    Canvas(Modifier.size(dim)) {
        val w = size.width
        val h = size.height
        fun tri(x0: Float, x1: Float, y0: Float = 0.18f, y1: Float = 0.82f) = Path().apply {
            moveTo(w * x0, h * y0); lineTo(w * x1, h * 0.5f); lineTo(w * x0, h * y1); close()
        }
        fun bar(x: Float, wd: Float) = drawRect(color, Offset(w * x, h * 0.18f), Size(w * wd, h * 0.64f))
        when (glyph) {
            Glyph.Play -> drawPath(tri(0.28f, 0.84f), color)
            Glyph.Pause -> { bar(0.25f, 0.17f); bar(0.58f, 0.17f) }
            Glyph.Next -> { drawPath(tri(0.18f, 0.66f), color); bar(0.68f, 0.12f) }
            Glyph.Prev -> { bar(0.2f, 0.12f); drawPath(tri(0.82f, 0.34f), color) }
            Glyph.Forward -> { drawPath(tri(0.12f, 0.52f, 0.25f, 0.75f), color); drawPath(tri(0.48f, 0.88f, 0.25f, 0.75f), color) }
            Glyph.Rewind -> { drawPath(tri(0.52f, 0.12f, 0.25f, 0.75f), color); drawPath(tri(0.88f, 0.48f, 0.25f, 0.75f), color) }
        }
    }
}

@Composable
fun RoundButton(glyph: Glyph, size: Dp, focusRequester: FocusRequester? = null, primary: Boolean = false, label: String? = null, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier.size(size), CircleShape, focusRequester, focusScale = 1.12f,
        background = { if (it) Pink else if (primary) PanelHi else Color.Transparent },
        label = label ?: when (glyph) {
            Glyph.Play -> "Play"; Glyph.Pause -> "Pause"; Glyph.Next -> "Next track"
            Glyph.Prev -> "Previous track"; Glyph.Rewind -> "Rewind"; Glyph.Forward -> "Fast forward"
        },
    ) { f ->
        Box(Modifier.align(Alignment.Center)) { GlyphIcon(glyph, size * 0.46f, if (f) OnAccent else Ink) }
    }
}

/** Seek bar drawn as waveform-style bars (a pattern per track, not real audio analysis). */
@Composable
fun WaveBar(seed: String, progress: Float, focused: Boolean, modifier: Modifier = Modifier) {
    val played = Cyan
    val rest = Muted.copy(alpha = 0.35f)
    val glow = Pink
    Canvas(modifier) {
        val n = 64
        val gap = 3.dp.toPx()
        val bw = (size.width - gap * (n - 1)) / n
        val rnd = java.util.Random(seed.hashCode().toLong())
        for (i in 0 until n) {
            val shape = (0.55f + 0.45f * sin(PI * i / n).toFloat())
            val hgt = size.height * (0.18f + 0.82f * shape * (0.35f + 0.65f * rnd.nextFloat()))
            val isPlayed = (i + 0.5f) / n <= progress
            drawRoundRect(
                if (isPlayed) (if (focused) glow else played) else rest,
                Offset(i * (bw + gap), (size.height - hgt) / 2), Size(bw, hgt), CornerRadius(bw / 2),
            )
        }
    }
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
