package vn.namtran.chitieu

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal data class BalancePalette(
    val scheme: ColorScheme, val heroStart: Color, val heroEnd: Color, val heroText: Color
)

internal fun balancePalette(tone: BalanceTone, dark: Boolean): BalancePalette {
    val role = when (tone) {
        BalanceTone.POSITIVE -> if (dark) darkColorScheme(
            primary = Color(0xFF9EE1A3), onPrimary = Color(0xFF11371F),
            background = Color(0xFF101D15), onBackground = Color(0xFFE0F5E5),
            surface = Color(0xFF1C2B21), onSurface = Color(0xFFE0F5E5),
            surfaceVariant = Color(0xFF293F2D), onSurfaceVariant = Color(0xFFD0E8D2),
            secondaryContainer = Color(0xFF365B3C), onSecondaryContainer = Color(0xFFE2F8E3),
            outline = Color(0xFF8AA994)
        ) else lightColorScheme(
            primary = Color(0xFF24633A), onPrimary = Color.White,
            background = Color(0xFFEFF8F0), onBackground = Color(0xFF142B1B),
            surface = Color(0xFFF8FDF7), onSurface = Color(0xFF142B1B),
            surfaceVariant = Color(0xFFDEEFDF), onSurfaceVariant = Color(0xFF334D39),
            secondaryContainer = Color(0xFFBCE8BE), onSecondaryContainer = Color(0xFF163A24),
            outline = Color(0xFF678372)
        )
        BalanceTone.NEGATIVE -> if (dark) darkColorScheme(
            primary = Color(0xFFFFB4AE), onPrimary = Color(0xFF501D1B),
            background = Color(0xFF261414), onBackground = Color(0xFFFFE4DE),
            surface = Color(0xFF321F20), onSurface = Color(0xFFFFE4DE),
            surfaceVariant = Color(0xFF482A2C), onSurfaceVariant = Color(0xFFF5CEC8),
            secondaryContainer = Color(0xFF693738), onSecondaryContainer = Color(0xFFFFE4DE),
            outline = Color(0xFFBA9291)
        ) else lightColorScheme(
            primary = Color(0xFF9C312C), onPrimary = Color.White,
            background = Color(0xFFFFF1EF), onBackground = Color(0xFF3D201F),
            surface = Color(0xFFFFFAF8), onSurface = Color(0xFF3D201F),
            surfaceVariant = Color(0xFFFBE1DD), onSurfaceVariant = Color(0xFF633838),
            secondaryContainer = Color(0xFFFFD0C8), onSecondaryContainer = Color(0xFF522623),
            outline = Color(0xFF9A6E6C)
        )
        BalanceTone.NEUTRAL -> if (dark) darkColorScheme(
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
    }
    val (start, end, ink) = when (tone) {
        BalanceTone.POSITIVE -> Triple(Color(0xFFA5E5AF), Color(0xFF5AB978), Color(0xFF122C1A))
        BalanceTone.NEGATIVE -> Triple(Color(0xFFFFBCB3), Color(0xFFE87C73), Color(0xFF3D201F))
        BalanceTone.NEUTRAL -> Triple(Color(0xFFFFC44D), Color(0xFFF5842A), Color(0xFF2B1A12))
    }
    return BalancePalette(role, start, end, ink)
}
