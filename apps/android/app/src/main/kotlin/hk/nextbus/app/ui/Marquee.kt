package hk.nextbus.app.ui

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** What a name slides in a second, however long it is. */
private val PACE = 30.dp
private const val FIRST_LOOK_MS = 1400L
private const val LAST_LOOK_MS = 1600L

/**
 * One line. A name too long for it slides to its end and back once, and again each time [asked] changes.
 * With animations turned off it is cut short instead.
 */
@Composable
fun Marquee(text: String, style: TextStyle, asked: Int, color: Color = Color.Unspecified) {
    val resolver = LocalContext.current.contentResolver
    val still = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    if (still) Text(text, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    else key(text) { Sliding(text, style, asked, color) }
}

@Composable
private fun Sliding(text: String, style: TextStyle, asked: Int, color: Color) {
    val slid = rememberScrollState()
    val pace = with(LocalDensity.current) { PACE.toPx() }
    val over = slid.maxValue.takeIf { it != Int.MAX_VALUE } ?: 0
    LaunchedEffect(over, asked) {
        if (over == 0) return@LaunchedEffect
        val slide = tween<Float>((over / pace * 1000).toInt(), easing = LinearEasing)
        if (asked == 0) delay(FIRST_LOOK_MS)
        slid.animateScrollTo(over, slide)
        delay(LAST_LOOK_MS)
        slid.animateScrollTo(0, slide)
    }
    Text(
        text,
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // It fades at an edge only while there is more of it beyond.
                val fade = 20.dp.toPx()
                val before = (slid.value / fade).coerceIn(0f, 1f)
                val after = ((over - slid.value) / fade).coerceIn(0f, 1f)
                fun edge(shut: Float, from: Float, to: Float) = drawRect(
                    Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1 - shut), Color.Black), from, to),
                    blendMode = BlendMode.DstIn,
                )
                if (before > 0f) edge(before, 0f, fade)
                if (after > 0f) edge(after, size.width, size.width - fade)
            }
            .horizontalScroll(slid, enabled = false),
        color = color,
        style = style,
        maxLines = 1,
        softWrap = false,
    )
}
