package vn.namtran.chitieu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle

internal const val TOUCH_MS = 110
internal const val TAB_ENTER_MS = 220
internal const val TAB_EXIT_MS = 140
internal const val CHART_MS = 410
internal val SettleEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
internal fun MotionText(text: String, style: TextStyle, color: Color = Color.Unspecified) {
    val opacity = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        if (text != previous) {
            previous = text
            opacity.snapTo(.68f)
            opacity.animateTo(1f, tween(TAB_ENTER_MS, easing = SettleEasing))
        }
    }
    Text(text, Modifier.graphicsLayer { alpha = opacity.value }, color = color, style = style)
}
