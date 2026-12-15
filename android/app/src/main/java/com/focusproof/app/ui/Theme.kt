package com.focusproof.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusproof.app.ws.FocusState

/**
 * FocusProof design system, 0.3 "calm / dark / focused".
 *
 * Calm, premium meditation-app look: near-black canvas, elevated cards with a
 * hairline border, one accent colour per screen, generous whitespace.
 * Orb state colours are unchanged (kept in sync with res/values/colors.xml).
 */
object AppColors {
    /** Near-black app canvas. */
    val Background = Color(0xFF0B0F1A)

    /** Elevated card. */
    val Surface = Color(0xFF141B2D)

    /** Slightly brighter card / pressed state / inset field. */
    val SurfaceHigh = Color(0xFF1B2338)

    /** Hairline card border. */
    val Border = Color(0xFF222B40)

    /** Primary text. */
    val OnBackground = Color(0xFFE8EEFF)

    /** Secondary / muted text. */
    val Muted = Color(0xFF8A97B8)

    /** Single accent for actions and highlights. */
    val Accent = Color(0xFF2F6BFF)

    /** Soft accent wash for selected cards / chips. */
    val AccentSoft = Color(0x1F2F6BFF)

    /** Destructive (hold-to-cancel) but calm. */
    val Danger = Color(0xFFE5484D)
    val DangerSoft = Color(0x1FE5484D)

    /** Positive state (connected / granted / done). */
    val Success = Color(0xFF35C48A)
    val SuccessSoft = Color(0x1F35C48A)

    /** Amber for "in progress" states (connecting, drifting). */
    val Warning = Color(0xFFF5A524)
    val WarningSoft = Color(0x1FF5A524)
}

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

/** 4-based spacing scale. */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** Corner radii: cards 20–24dp, pills fully round. */
object Radius {
    val sm = 12.dp
    val card = 22.dp
    val hero = 24.dp
    val pill = 100.dp
}

/** Typography: large quiet numbers, small letter-spaced uppercase labels. */
object Type {
    val Label = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.4.sp,
        color = AppColors.Muted,
    )

    val Timer = TextStyle(
        fontSize = 58.sp,
        lineHeight = 64.sp,
        fontWeight = FontWeight.Light,
        letterSpacing = (-1.5).sp,
        color = AppColors.OnBackground,
    )

    val HeroNumber = TextStyle(
        fontSize = 72.sp,
        lineHeight = 80.sp,
        fontWeight = FontWeight.Light,
        letterSpacing = (-2).sp,
        color = AppColors.OnBackground,
    )

    val HeroTitle = TextStyle(
        fontSize = 38.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.8).sp,
        color = AppColors.OnBackground,
    )

    val Title = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = AppColors.OnBackground,
    )

    val SectionTitle = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = AppColors.OnBackground,
    )

    val Body = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        color = AppColors.OnBackground,
    )

    val Subtle = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = AppColors.Muted,
    )

    val Caption = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = AppColors.Muted,
        textAlign = TextAlign.Center,
    )
}

private val FocusProofScheme = darkColorScheme(
    primary = AppColors.Accent,
    onPrimary = Color.White,
    primaryContainer = AppColors.AccentSoft,
    onPrimaryContainer = AppColors.OnBackground,
    secondary = OrbColors.Break,
    onSecondary = Color.White,
    background = AppColors.Background,
    onBackground = AppColors.OnBackground,
    surface = AppColors.Surface,
    onSurface = AppColors.OnBackground,
    surfaceVariant = AppColors.SurfaceHigh,
    onSurfaceVariant = AppColors.Muted,
    surfaceContainer = AppColors.Surface,
    surfaceContainerHigh = AppColors.SurfaceHigh,
    error = AppColors.Danger,
    onError = Color.White,
    errorContainer = AppColors.DangerSoft,
    outline = AppColors.Border,
    outlineVariant = AppColors.Border,
    scrim = Color(0xCC05080F),
)

private val FocusProofTypography = Typography(
    displayLarge = Type.HeroNumber,
    displayMedium = Type.Timer,
    headlineLarge = Type.Title,
    headlineMedium = Type.Title,
    titleLarge = Type.SectionTitle,
    titleMedium = Type.SectionTitle,
    bodyLarge = Type.Body,
    bodyMedium = Type.Body,
    bodySmall = Type.Subtle,
    labelLarge = Type.Body.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = Type.Label,
    labelSmall = Type.Label.copy(fontSize = 11.sp),
)

private val FocusProofShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(Radius.sm),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(Radius.card),
    extraLarge = RoundedCornerShape(Radius.hero),
)

@Composable
fun FocusProofTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FocusProofScheme,
        typography = FocusProofTypography,
        shapes = FocusProofShapes,
        content = content,
    )
}
