package vn.namtran.chitieu

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

@Composable
internal fun CashFlowIcon(kind: Kind, description: String?, modifier: Modifier = Modifier) {
    val incoming = kind == Kind.INCOME
    val dark = isSystemInDarkTheme()
    val tint = if (incoming) {
        if (dark) Color(0xFF9CE5AA) else Color(0xFF176D39)
    } else {
        if (dark) Color(0xFFFFB4A9) else Color(0xFFB3261E)
    }
    Icon(if (incoming) Icons.Rounded.SouthWest else Icons.Rounded.NorthEast, description, modifier, tint)
}

@Composable
internal fun cashFlowIconBackground(kind: Kind): Color {
    val dark = isSystemInDarkTheme()
    return if (kind == Kind.INCOME) {
        if (dark) Color(0xFF284535) else Color(0xFFE5F5E7)
    } else {
        if (dark) Color(0xFF532C2B) else Color(0xFFFCE8E4)
    }
}
