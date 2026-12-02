package app.tabletkiosk.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import app.tabletkiosk.config.Config

fun parseColor(hex: String, fallback: Color): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

/**
 * Administrator interface theme (spec 17.1): neutral surfaces, one accent colour from settings,
 * no dynamic colours so every tablet looks the same.
 */
@Composable
fun KioskTheme(cfg: Config, content: @Composable () -> Unit) {
    val dark = when (cfg.str("ui.theme")) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val accent = parseColor(cfg.str("ui.accentColor"), Color(0xFF3B6FD4))
    val scheme = if (dark) {
        darkColorScheme(
            primary = accent, onPrimary = Color.White,
            primaryContainer = accent.copy(alpha = 0.28f), onPrimaryContainer = Color.White,
            secondary = accent, background = Color(0xFF111316), surface = Color(0xFF16191D),
            surfaceVariant = Color(0xFF22262B), onSurfaceVariant = Color(0xFFB9BEC6),
            surfaceContainer = Color(0xFF1B1E22), surfaceContainerHigh = Color(0xFF22262B),
            outline = Color(0xFF3A3F46), outlineVariant = Color(0xFF2C3036),
            error = Color(0xFFFF8A80),
        )
    } else {
        lightColorScheme(
            primary = accent, onPrimary = Color.White,
            primaryContainer = accent.copy(alpha = 0.14f), onPrimaryContainer = Color(0xFF0D1B33),
            secondary = accent, background = Color(0xFFF4F5F7), surface = Color.White,
            surfaceVariant = Color(0xFFECEEF1), onSurfaceVariant = Color(0xFF555B64),
            surfaceContainer = Color(0xFFF7F8FA), surfaceContainerHigh = Color(0xFFEEF0F3),
            outline = Color(0xFFCBD0D7), outlineVariant = Color(0xFFE1E4E8),
            error = Color(0xFFC62828),
        )
    }
    val base = Typography()
    val typography = base.copy(
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp),
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp),
        titleLarge = base.titleLarge.copy(fontSize = 22.sp),
        labelLarge = TextStyle(fontSize = 15.sp),
    )
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}

object StatusColors {
    val ok = Color(0xFF2E7D32)
    val warn = Color(0xFFB26A00)
    val bad = Color(0xFFC62828)
}
