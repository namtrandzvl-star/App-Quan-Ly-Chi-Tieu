package vn.namtran.chitieu

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal data class BalancePalette(
    val scheme: ColorScheme, val heroStart: Color, val heroEnd: Color, val heroText: Color
)

internal fun amberPalette(dark: Boolean): BalancePalette {
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFFFFC44D), onPrimary = Color(0xFF2B1A12),
        background = Color(0xFF211611), onBackground = Color(0xFFFFF7EC),
        surface = Color(0xFF30211A), onSurface = Color(0xFFFFF7EC),
        surfaceVariant = Color(0xFF412C21), onSurfaceVariant = Color(0xFFFFDCC5),
        secondaryContainer = Color(0xFF6D391B), onSecondaryContainer = Color(0xFFFFF7EC),
        outline = Color(0xFFBA9278)
    ) else lightColorScheme(
        primary = Color(0xFF95400E), onPrimary = Color.White,
        background = Color(0xFFFFF7EC), onBackground = Color(0xFF2B1A12),
        surface = Color(0xFFFFFCF7), onSurface = Color(0xFF2B1A12),
        surfaceVariant = Color(0xFFFFE8D4), onSurfaceVariant = Color(0xFF573627),
        secondaryContainer = Color(0xFFFFD88C), onSecondaryContainer = Color(0xFF2B1A12),
        outline = Color(0xFF936D58)
    )
    return BalancePalette(scheme, Color(0xFFFFC44D), Color(0xFFF5842A), Color(0xFF2B1A12))
}
