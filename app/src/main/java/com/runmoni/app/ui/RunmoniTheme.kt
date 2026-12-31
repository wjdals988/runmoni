package com.runmoni.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Semantic UI roles. The palette is scoped to this composition, never global state.
 * Capture a role before entering Canvas, remember or native callbacks. */
internal object RunmoniColors {
    val Chalk: Color @Composable get() = MaterialTheme.colorScheme.background
    val Paper: Color @Composable get() = MaterialTheme.colorScheme.surface
    val Ink: Color @Composable get() = MaterialTheme.colorScheme.onBackground
    val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val Ocean: Color @Composable get() = MaterialTheme.colorScheme.primary
    val Mist: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
    val Cream: Color @Composable get() = Chalk
    val Primary: Color @Composable get() = Ocean
    val OnPrimary: Color @Composable get() = MaterialTheme.colorScheme.onPrimary
    val PrimarySoft: Color @Composable get() = Mist
    val OnPrimarySoft: Color @Composable get() = MaterialTheme.colorScheme.onPrimaryContainer
    val Navy: Color @Composable get() = Ink
    val Line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val Outline: Color @Composable get() = MaterialTheme.colorScheme.outline
    val Mint: Color @Composable get() = MintWash
    val Green: Color @Composable get() = EnvironmentGood
    val Lime: Color @Composable get() = Mist
    val Coral: Color @Composable get() = LocalRunmoniAccents.current.coral
    val OnDark: Color get() = RunmoniTrack.OnBoard
    val OnDarkMuted: Color get() = RunmoniTrack.Detail
    val DeepGreen: Color @Composable get() = Ocean
    val MintWash: Color @Composable get() = LocalRunmoniAccents.current.mintWash
    val SecondaryMint: Color @Composable get() = MaterialTheme.colorScheme.secondaryContainer
    val LimeWash: Color @Composable get() = Chalk
    val CoralWash: Color @Composable get() = MaterialTheme.colorScheme.errorContainer
    val CoralInk: Color @Composable get() = MaterialTheme.colorScheme.onErrorContainer
    val TrackClay: Color @Composable get() = Mist
    val RouteBlue: Color @Composable get() = MaterialTheme.colorScheme.tertiary
    val BlueWash: Color @Composable get() = MaterialTheme.colorScheme.tertiaryContainer
    val EnvironmentGood: Color @Composable get() = LocalRunmoniAccents.current.good
    val EnvironmentGoodWash: Color @Composable get() = LocalRunmoniAccents.current.goodWash
    val EnvironmentCaution: Color @Composable get() = LocalRunmoniAccents.current.caution
    val EnvironmentCautionWash: Color @Composable get() = LocalRunmoniAccents.current.cautionWash
    val EnvironmentPoor: Color @Composable get() = LocalRunmoniAccents.current.poor
    val EnvironmentPoorWash: Color @Composable get() = LocalRunmoniAccents.current.poorWash
    val IsDark: Boolean @Composable get() = LocalRunmoniAccents.current.dark
}

/** Both themes use the same high-contrast running surface for a quick glance outside. */
internal object RunmoniTrack {
    val Board = Color(0xFF101010)
    val OnBoard = Color(0xFFFFFFFF)
    val Detail = Color(0xFFCBCBCB)
    val Highlight = Color(0xFFFFFFFF)
    val Recovery = Color(0xFFDADADA)
    val Attention = Color(0xFFF3CC7C)
    val Stage: Color @Composable get() = if (RunmoniColors.IsDark) Color(0xFF303030) else Color(0xFFE6E6E6)
}

private data class RunmoniAccents(
    val dark: Boolean,
    val mintWash: Color,
    val coral: Color,
    val good: Color,
    val goodWash: Color,
    val caution: Color,
    val cautionWash: Color,
    val poor: Color,
    val poorWash: Color,
)

private val DayAccents = RunmoniAccents(
    dark = false,
    mintWash = Color(0xFFEDEDED),
    coral = Color(0xFF9D3E36),
    good = Color(0xFF27664C),
    goodWash = Color(0xFFE4F1E8),
    caution = Color(0xFF775016),
    cautionWash = Color(0xFFFAEED1),
    poor = Color(0xFF9D3E36),
    poorWash = Color(0xFFF9E9E4),
)
private val NightAccents = RunmoniAccents(
    dark = true,
    mintWash = Color(0xFF303030),
    coral = Color(0xFFFF7355),
    good = Color(0xFF9EDEBB),
    goodWash = Color(0xFF223C30),
    caution = Color(0xFFECCC80),
    cautionWash = Color(0xFF443921),
    poor = Color(0xFFFFB4A5),
    poorWash = Color(0xFF48302B),
)
private val LocalRunmoniAccents = staticCompositionLocalOf { DayAccents }

private val DayColors = lightColorScheme(
    primary = Color(0xFF111111), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E5E5), onPrimaryContainer = Color(0xFF151515),
    secondary = Color(0xFF393939), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEFEFEF), onSecondaryContainer = Color(0xFF212121),
    tertiary = Color(0xFF404040), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE9E9E9), onTertiaryContainer = Color(0xFF191919),
    background = Color(0xFFF6F6F6), onBackground = Color(0xFF111111),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF111111),
    surfaceBright = Color(0xFFFFFFFF), surfaceDim = Color(0xFFE0E0E0),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF0F0F0), surfaceContainerHigh = Color(0xFFEAEAEA),
    surfaceContainerHighest = Color(0xFFE0E0E0), surfaceVariant = Color(0xFFE0E0E0),
    onSurfaceVariant = Color(0xFF535353), outline = Color(0xFF737373), outlineVariant = Color(0xFFD7D7D7),
    surfaceTint = Color(0xFF111111), inverseSurface = Color(0xFF202020),
    inverseOnSurface = Color(0xFFFAFAFA), inversePrimary = Color(0xFFFFFFFF),
    error = DayAccents.poor, onError = Color.White,
    errorContainer = DayAccents.poorWash, onErrorContainer = DayAccents.poor,
)
private val NightColors = darkColorScheme(
    primary = Color(0xFFFFFFFF), onPrimary = Color(0xFF111111),
    primaryContainer = Color(0xFF353535), onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFDADADA), onSecondary = Color(0xFF191919),
    secondaryContainer = Color(0xFF303030), onSecondaryContainer = Color(0xFFF2F2F2),
    tertiary = Color(0xFFCFCFCF), onTertiary = Color(0xFF171717),
    tertiaryContainer = Color(0xFF383838), onTertiaryContainer = Color(0xFFF5F5F5),
    background = Color(0xFF0C0D0F), onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF181818), onSurface = Color(0xFFFAFAFA),
    surfaceBright = Color(0xFF393939), surfaceDim = Color(0xFF0C0D0F),
    surfaceContainerLowest = Color(0xFF070707), surfaceContainerLow = Color(0xFF121212),
    surfaceContainer = Color(0xFF181818), surfaceContainerHigh = Color(0xFF242424),
    surfaceContainerHighest = Color(0xFF323232), surfaceVariant = Color(0xFF323232),
    onSurfaceVariant = Color(0xFFBDBDBD), outline = Color(0xFF979797), outlineVariant = Color(0xFF414141),
    surfaceTint = Color(0xFFFFFFFF), inverseSurface = Color(0xFFF5F5F5),
    inverseOnSurface = Color(0xFF111111), inversePrimary = Color(0xFF111111),
    error = NightAccents.poor, onError = Color(0xFF4F251D),
    errorContainer = NightAccents.poorWash, onErrorContainer = NightAccents.poor,
)

/** Shared geometry: readable controls and contained surfaces, without pill chrome. */
internal object RunmoniShapes {
    val Action = RoundedCornerShape(8.dp)
    val Input = RoundedCornerShape(8.dp)
    val Surface = RoundedCornerShape(12.dp)
    val Status = RoundedCornerShape(4.dp)
    val Dialog = RoundedCornerShape(16.dp)
}

internal object RunmoniLayout {
    val ContentWidth = 640.dp
    val DialogWidth = 560.dp
    val Gutter = 24.dp
    val NarrowGutter = 20.dp
    val WideGutter = 32.dp
    val PageGap = 32.dp
    val SectionGap = 24.dp
    val ContentGap = 16.dp
    val RowGap = 16.dp
    val TopInset = 24.dp
    val TightGap = 8.dp
    val ActionHeight = 56.dp
}

private val AlignedText = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

@Composable
internal fun RunmoniTheme(content: @Composable () -> Unit) = RunmoniTheme(darkTheme = null, content = content)

@Composable
internal fun RunmoniTheme(darkTheme: Boolean?, content: @Composable () -> Unit) {
    val mode = rememberAppearanceMode()
    val dark = darkTheme ?: mode.isDark(isSystemInDarkTheme())
    val oled = dark && rememberJournal().prefs.getBoolean("oled",false)
    val scheme = when {
        oled -> NightColors.copy(background=Color.Black,surface=Color(0xff101010),surfaceDim=Color.Black,surfaceContainerLowest=Color.Black)
        dark -> NightColors
        else -> DayColors
    }
    val view = LocalView.current
    val context = LocalContext.current
    SideEffect {
        context.findAppearanceActivity()?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            // In manual dark mode the OS may still have a light appearance.
            // Its automatic navigation contrast scrim must not stay light over
            // our dark canvas; Compose already paints the safe drawing area.
            window.isNavigationBarContrastEnforced = false
            window.setBackgroundDrawable(ColorDrawable(scheme.background.toArgb()))
        }
    }
    val motionEnabled = rememberPageAnimationsEnabled()
    CompositionLocalProvider(LocalRunmoniAccents provides if (dark) NightAccents else DayAccents,
        LocalRunmoniMotionEnabled provides motionEnabled) {
    MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(extraSmall = RunmoniShapes.Status, small = RunmoniShapes.Action,
            medium = RunmoniShapes.Surface, large = RunmoniShapes.Dialog, extraLarge = RunmoniShapes.Dialog),
        typography = Typography(
            displayLarge = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp, lineHeight = 72.sp),
            displayMedium = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.ExtraBold, fontSize = 48.sp, lineHeight = 56.sp),
            displaySmall = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 48.sp),
            headlineLarge = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp),
            headlineMedium = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
            headlineSmall = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
            titleLarge = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
            titleMedium = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
            titleSmall = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
            bodyLarge = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
            bodySmall = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 22.sp),
            labelLarge = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
            labelMedium = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
            labelSmall = AlignedText.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
        ),
        content = content,
    )
}
}

private tailrec fun Context.findAppearanceActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.findAppearanceActivity()
    else -> null
}

internal val RunNumberFont = FontFamily(androidx.compose.ui.text.font.Font(
    com.runmoni.app.R.font.barlow_condensed_bold_italic))
internal val RunCoral = Color(0xFFFF7355)
