package app.calm.nashub.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.calm.nashub.data.Settings

private val Light = lightColorScheme(
    primary = Color(0xFF2F6F73),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC6ECEE),
    onPrimaryContainer = Color(0xFF0B3437),
    secondary = Color(0xFF8A6A3A),
    secondaryContainer = Color(0xFFF3E2C7),
    onSecondaryContainer = Color(0xFF3A2A10),
    background = Color(0xFFF6F7F8),
    surface = Color(0xFFF6F7F8),
    surfaceVariant = Color(0xFFE3E8EA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F3F4),
    surfaceContainer = Color(0xFFEAEEEF),
    surfaceContainerHigh = Color(0xFFE4E9EA),
    surfaceContainerHighest = Color(0xFFDDE3E5),
    onSurfaceVariant = Color(0xFF41494C),
    outlineVariant = Color(0xFFC3CBCE),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF85CED1),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF1F4F53),
    onPrimaryContainer = Color(0xFFC6ECEE),
    secondary = Color(0xFFE7C08A),
    secondaryContainer = Color(0xFF4F3D1E),
    onSecondaryContainer = Color(0xFFF3E2C7),
    background = Color(0xFF111416),
    surface = Color(0xFF111416),
    surfaceVariant = Color(0xFF2A3134),
    surfaceContainerLowest = Color(0xFF0C0F10),
    surfaceContainerLow = Color(0xFF171B1D),
    surfaceContainer = Color(0xFF1B2022),
    surfaceContainerHigh = Color(0xFF22282A),
    surfaceContainerHighest = Color(0xFF2B3134),
    onSurfaceVariant = Color(0xFFBFC8CB),
    outlineVariant = Color(0xFF3F484B),
)

val StatusUp = Color(0xFF3FAE5A)
val StatusDown = Color(0xFFD9534F)
val StatusRemote = Color(0xFFE0A030)

@Composable
fun NasHubTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
