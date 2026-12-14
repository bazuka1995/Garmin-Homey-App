package dev.garminhomey.companion.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.materialkolor.rememberDynamicColorScheme
import dev.garminhomey.companion.DEFAULT_THEME_COLOUR

/** Phone colours (Material You) exist from Android 12. */
val systemColoursAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

private val shapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Material 3 Expressive, following the phone's light or dark mode. Colours
 * come from the wallpaper ([useSystemColours]) or are built from [seed], the
 * colour picked in Settings. Every colour role is generated, so Material's
 * default purple never shows.
 */
@Composable
fun HomeyTheme(
    useSystemColours: Boolean = true,
    seed: Color = Color(DEFAULT_THEME_COLOUR),
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val colors = if (useSystemColours && systemColoursAvailable) {
        val context = LocalContext.current
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        rememberDynamicColorScheme(seedColor = seed, isDark = dark)
    }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        shapes = shapes,
        content = content,
    )
}
