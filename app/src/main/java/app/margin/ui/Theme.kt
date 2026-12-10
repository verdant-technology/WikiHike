package app.margin.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF2E5A44), secondary = Color(0xFF8A5A2B),
    background = Color(0xFFFBF8F3), surface = Color(0xFFFBF8F3),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9CCFB3), secondary = Color(0xFFE3B98A),
    background = Color(0xFF161715), surface = Color(0xFF161715),
)

/** Follows the system light/dark setting. Uses Material You colors where available. */
@Composable
fun MarginTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
