package vn.namtran.chitieu

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal data class BalancePalette(
    val scheme: ColorScheme, val heroStart: Color, val heroEnd: Color, val heroText: Color
)

private fun amberPalette(dark: Boolean): BalancePalette {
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

internal enum class ThemeSwatch(val label: String, val hex: String?) {
    AMBER("Cam mặc định", null),
    JADE("Xanh lá", "26846A"),
    OCEAN("Xanh dương", "3278BD"),
    PLUM("Tím", "8357B5"),
    ROSE("Hồng", "BE557E"),
    CORAL("San hô", "DB625A"),
    GOLD("Vàng", "C18C28"),
    OLIVE("Ô liu", "758346"),
    TEAL("Xanh ngọc", "23858E"),
    INDIGO("Chàm", "505CBA"),
    BRICK("Đỏ gạch", "A14535"),
    COCOA("Nâu", "8C644F"),
    MINT("Bạc hà", "53A587"),
    SKY("Xanh da trời", "5797C2"),
    SLATE("Xám đá", "65758D");

    val previewHex get() = hex ?: "FFB53B"
    val color get() = themeSeed(previewHex)
}

internal fun normalizeThemeHex(text: String?): String? =
    text?.trim()?.removePrefix("#")?.uppercase()?.takeIf { it.length == 6 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } }

internal fun themeSeed(hex: String) = Color(0xFF000000L or hex.toLong(16))

internal fun balancePalette(dark: Boolean, color: String?): BalancePalette {
    val seed = color?.let(::themeSeed) ?: return amberPalette(dark)
    val ink = lerp(seed, Color.Black, .86f)
    val paper = lerp(seed, Color.White, .95f)
    val scheme = if (dark) {
        darkColorScheme(
            primary = lerp(seed, Color.White, .66f),
            onPrimary = ink,
            background = lerp(seed, Color.Black, .87f),
            onBackground = paper,
            surface = lerp(seed, Color.Black, .79f),
            onSurface = paper,
            surfaceVariant = lerp(seed, Color.Black, .68f),
            onSurfaceVariant = lerp(seed, Color.White, .8f),
            surfaceContainer = lerp(seed, Color.Black, .78f),
            surfaceContainerHigh = lerp(seed, Color.Black, .72f),
            secondaryContainer = lerp(seed, Color.Black, .58f),
            onSecondaryContainer = paper,
            outline = lerp(seed, Color.White, .50f)
        )
    } else {
        lightColorScheme(
            primary = lerp(seed, Color.Black, .52f),
            onPrimary = Color.White,
            background = paper,
            onBackground = ink,
            surface = lerp(seed, Color.White, .98f),
            onSurface = ink,
            surfaceVariant = lerp(seed, Color.White, .84f),
            onSurfaceVariant = lerp(seed, Color.Black, .68f),
            surfaceContainer = lerp(seed, Color.White, .90f),
            surfaceContainerHigh = lerp(seed, Color.White, .87f),
            secondaryContainer = lerp(seed, Color.White, .70f),
            onSecondaryContainer = ink,
            outline = lerp(seed, Color.Black, .38f)
        )
    }
    return BalancePalette(scheme, lerp(seed, Color.White, .78f), lerp(seed, Color.White, .54f), ink)
}
