package com.minipass.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import com.minipass.feature.vault.domain.model.ThemePreference
import java.io.File

val MiniPassFontFamily: FontFamily by lazy {
    val segoeVar = File("C:\\Windows\\Fonts\\SegUIVar.ttf")
    if (segoeVar.isFile) {
        try {
            FontFamily(
                Font(segoeVar, weight = FontWeight.Normal),
                Font(segoeVar, weight = FontWeight.Medium),
                Font(segoeVar, weight = FontWeight.SemiBold),
                Font(segoeVar, weight = FontWeight.Bold),
            )
        } catch (_: Throwable) {
            FontFamily.SansSerif
        }
    } else {
        FontFamily.SansSerif
    }
}

val MiniPassMonoFontFamily: FontFamily by lazy {
    val regular = File("C:\\Windows\\Fonts\\CascadiaCode-Regular.ttf")
    val medium = File("C:\\Windows\\Fonts\\CascadiaCode-Medium.ttf")
    val semiBold = File("C:\\Windows\\Fonts\\CascadiaCode-SemiBold.ttf")
    val bold = File("C:\\Windows\\Fonts\\CascadiaCode-Bold.ttf")
    val variable = File("C:\\Windows\\Fonts\\CascadiaCode.ttf")
    try {
        when {
            regular.isFile && medium.isFile && semiBold.isFile && bold.isFile -> FontFamily(
                Font(regular, weight = FontWeight.Normal),
                Font(medium, weight = FontWeight.Medium),
                Font(semiBold, weight = FontWeight.SemiBold),
                Font(bold, weight = FontWeight.Bold),
            )

            variable.isFile -> FontFamily(
                Font(variable, weight = FontWeight.Normal),
                Font(variable, weight = FontWeight.Medium),
                Font(variable, weight = FontWeight.SemiBold),
                Font(variable, weight = FontWeight.Bold),
            )

            else -> FontFamily.Monospace
        }
    } catch (_: Throwable) {
        FontFamily.Monospace
    }
}

private val MiniPassTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = MiniPassFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
    ),
)

@Immutable
data class MiniPassPalette(
    val isDark: Boolean,
    val windowBg: Color,
    val sidebarBg: Color,
    val canvasBg: Color,
    val inputBg: Color,
    val readOnlyBg: Color,
    val buttonBg: Color,
    val buttonHoverBg: Color,
    val headerBg: Color,
    val rowHoverBg: Color,
    val rowSelectedBg: Color,
    val border: Color,
    val divider: Color,
    val focusBorder: Color,
    val primaryBg: Color,
    val primaryHoverBg: Color,
    val onPrimary: Color,
    val pillSelectedBg: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val danger: Color,
    val statusGreen: Color,
    val addIcon: Color,
    val editIcon: Color,
    val removeIcon: Color,
    val keyIcon: Color,
    val themeIcon: Color,
    val lockIcon: Color,
)

private val FlatLightPalette = MiniPassPalette(
    isDark = false,
    windowBg = Color(0xFFF3F5F9),
    sidebarBg = Color(0xFFFAFBFD),
    canvasBg = Color(0xFFFFFFFF),
    inputBg = Color(0xFFFFFFFF),
    readOnlyBg = Color(0xFFF7F8FB),
    buttonBg = Color(0xFFFFFFFF),
    buttonHoverBg = Color(0xFFEDF1F7),
    headerBg = Color(0xFFF7F9FC),
    rowHoverBg = Color(0xFFF1F6FD),
    rowSelectedBg = Color(0xFFE3EEFF),
    border = Color(0xFFD6DCE6),
    divider = Color(0xFFE4E8F0),
    focusBorder = Color(0xFF2E7CF6),
    primaryBg = Color(0xFF2E7CF6),
    primaryHoverBg = Color(0xFF256BE0),
    onPrimary = Color(0xFFFFFFFF),
    pillSelectedBg = Color(0xFFE5EFFD),
    textPrimary = Color(0xFF161B26),
    textMuted = Color(0xFF667085),
    danger = Color(0xFFD92D20),
    statusGreen = Color(0xFF16A34A),
    addIcon = Color(0xFF2E7CF6),
    editIcon = Color(0xFF2E7CF6),
    removeIcon = Color(0xFFD92D20),
    keyIcon = Color(0xFFF59E0B),
    themeIcon = Color(0xFFF59E0B),
    lockIcon = Color(0xFFEAB308),
)

private val DeepNavyDarkPalette = MiniPassPalette(
    isDark = true,
    windowBg = Color(0xFF0E1118),
    sidebarBg = Color(0xFF11151E),
    canvasBg = Color(0xFF141821),
    inputBg = Color(0xFF181D28),
    readOnlyBg = Color(0xFF1C212E),
    buttonBg = Color(0xFF1C2230),
    buttonHoverBg = Color(0xFF252C3D),
    headerBg = Color(0xFF191E2A),
    rowHoverBg = Color(0xFF1B212E),
    rowSelectedBg = Color(0xFF1A3152),
    border = Color(0xFF2A3142),
    divider = Color(0xFF232938),
    focusBorder = Color(0xFF2E7CF6),
    primaryBg = Color(0xFF2E7CF6),
    primaryHoverBg = Color(0xFF3B87FA),
    onPrimary = Color(0xFFFFFFFF),
    pillSelectedBg = Color(0xFF162C4D),
    textPrimary = Color(0xFFE8ECF4),
    textMuted = Color(0xFF8C96A8),
    danger = Color(0xFFEF5350),
    statusGreen = Color(0xFF22C55E),
    addIcon = Color(0xFF38BDF8),
    editIcon = Color(0xFF9BA5B8),
    removeIcon = Color(0xFF9BA5B8),
    keyIcon = Color(0xFF9BA5B8),
    themeIcon = Color(0xFFFACC15),
    lockIcon = Color(0xFFF5C518),
)

val LocalMiniPassPalette = staticCompositionLocalOf { DeepNavyDarkPalette }

private val LightColors = lightColorScheme(
    primary = FlatLightPalette.primaryBg,
    onPrimary = FlatLightPalette.onPrimary,
    primaryContainer = FlatLightPalette.pillSelectedBg,
    onPrimaryContainer = FlatLightPalette.textPrimary,
    secondary = Color(0xFF5C6670),
    onSecondary = Color(0xFFFFFFFF),
    background = FlatLightPalette.windowBg,
    onBackground = FlatLightPalette.textPrimary,
    surface = FlatLightPalette.canvasBg,
    onSurface = FlatLightPalette.textPrimary,
    surfaceVariant = FlatLightPalette.windowBg,
    onSurfaceVariant = FlatLightPalette.textMuted,
    outline = FlatLightPalette.border,
    error = FlatLightPalette.danger,
)

private val DarkColors = darkColorScheme(
    primary = DeepNavyDarkPalette.primaryBg,
    onPrimary = DeepNavyDarkPalette.onPrimary,
    primaryContainer = DeepNavyDarkPalette.pillSelectedBg,
    onPrimaryContainer = DeepNavyDarkPalette.textPrimary,
    secondary = Color(0xFF9EA2AB),
    onSecondary = Color(0xFF1D1E22),
    background = DeepNavyDarkPalette.windowBg,
    onBackground = DeepNavyDarkPalette.textPrimary,
    surface = DeepNavyDarkPalette.canvasBg,
    onSurface = DeepNavyDarkPalette.textPrimary,
    surfaceVariant = DeepNavyDarkPalette.buttonBg,
    onSurfaceVariant = DeepNavyDarkPalette.textMuted,
    outline = DeepNavyDarkPalette.border,
    error = DeepNavyDarkPalette.danger,
)

@Composable
fun MiniPassTheme(
    themePreference: ThemePreference,
    content: @Composable () -> Unit,
) {
    val useDark = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val palette = if (useDark) DeepNavyDarkPalette else FlatLightPalette

    CompositionLocalProvider(LocalMiniPassPalette provides palette) {
        MaterialTheme(
            colorScheme = if (useDark) DarkColors else LightColors,
            typography = MiniPassTypography,
            content = content,
        )
    }
}
