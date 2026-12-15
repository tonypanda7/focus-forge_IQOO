package com.focusproof.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.focusproof.app.ws.FocusState

/** Orb palette (kept in sync with res/values/colors.xml). */
object OrbColors {
    val Focused = Color(0xFF1B3FD6)
    val Drifting = Color(0xFFF5A524)
    val Distracted = Color(0xFFE5484D)
    val Break = Color(0xFF7C6CFF)

    fun forState(state: FocusState): Color = when (state) {
        FocusState.FOCUSED -> Focused
        FocusState.DRIFTING -> Drifting
        FocusState.DISTRACTED -> Distracted
        FocusState.BREAK -> Break
    }
}

object AppColors {
    val Background = Color(0xFF0B0D17)
    val Surface = Color(0xFF161A2B)
    val SurfaceHigh = Color(0xFF1F2438)
    val OnBackground = Color(0xFFEDEFF7)
    val Muted = Color(0xFF9AA1B9)
    val Accent = Color(0xFF4F7DFF)
}

private val FocusProofScheme = darkColorScheme(
    primary = AppColors.Accent,
    onPrimary = Color.White,
    secondary = OrbColors.Break,
    background = AppColors.Background,
    onBackground = AppColors.OnBackground,
    surface = AppColors.Surface,
    onSurface = AppColors.OnBackground,
    surfaceVariant = AppColors.SurfaceHigh,
    onSurfaceVariant = AppColors.OnBackground,
    error = OrbColors.Distracted,
    onError = Color.White,
    outline = AppColors.Muted,
)

@Composable
fun FocusProofTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = FocusProofScheme, content = content)
}
