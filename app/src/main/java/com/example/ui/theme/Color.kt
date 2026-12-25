package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

enum class AccentPreset(
    val key: String,
    val label: String,
    val labelBn: String,
    val deep: Color,
    val primary: Color,
    val secondary: Color,
    val sky: Color,
    val cyan: Color,
    val purple: Color,
    val bgLight: Color,
    val borderLight: Color,
    val containerLight: Color,
    val secondaryContainerLight: Color,
    val surfaceVariantLight: Color,
    val darkBg: Color,
    val darkSurface: Color,
    val darkElevated: Color,
    val darkBorder: Color,
    val darkTextSecondary: Color,
    val swatchColor: Color = primary,
    val onSwatchIcon: Color = Color.White
) {
    // 1. ক্লাসিক মেরুন (#8C0D18) — keeps key "deep_blue" for seamless preference migration
    DEEP_BLUE(
        key = "deep_blue",
        label = "Classic Maroon",
        labelBn = "ক্লাসিক মেরুন",
        deep = Color(0xFF8C0D18),
        primary = Color(0xFF8C0D18),
        secondary = Color(0xFF8C0D18),
        sky = Color(0xFFFCA5A5),
        cyan = Color(0xFFFDA4AF),
        purple = Color(0xFF8C0D18),
        bgLight = Color(0xFFFCF8F8),
        borderLight = Color(0xFFF2D4D7),
        containerLight = Color(0xFFFCE7E9),
        secondaryContainerLight = Color(0xFFFFE4E6),
        surfaceVariantLight = Color(0xFFFDF2F3),
        darkBg = Color(0xFF160607),
        darkSurface = Color(0xFF240B0D),
        darkElevated = Color(0xFF341013),
        darkBorder = Color(0xFF5E1B20),
        darkTextSecondary = Color(0xFFD9B8BC),
        swatchColor = Color(0xFF8C0D18)
    ),
    // 2. সফট রোজ রেড (#C04A60)
    SOFT_ROSE_RED(
        key = "soft_rose_red",
        label = "Soft Rose Red",
        labelBn = "সফট রোজ রেড",
        deep = Color(0xFFC04A60),
        primary = Color(0xFFC04A60),
        secondary = Color(0xFFC04A60),
        sky = Color(0xFFF9A8B8),
        cyan = Color(0xFFFBCFE8),
        purple = Color(0xFFC04A60),
        bgLight = Color(0xFFFEF7F8),
        borderLight = Color(0xFFF5D5DC),
        containerLight = Color(0xFFFBE6EA),
        secondaryContainerLight = Color(0xFFFCE7F3),
        surfaceVariantLight = Color(0xFFFDF2F4),
        darkBg = Color(0xFF1A090D),
        darkSurface = Color(0xFF2A1016),
        darkElevated = Color(0xFF3B1821),
        darkBorder = Color(0xFF692B3B),
        darkTextSecondary = Color(0xFFE5BEC8),
        swatchColor = Color(0xFFC04A60)
    ),
    // 3. কোরাল রেড (#C95B48)
    CORAL_RED(
        key = "coral_red",
        label = "Coral Red",
        labelBn = "কোরাল রেড",
        deep = Color(0xFFC95B48),
        primary = Color(0xFFC95B48),
        secondary = Color(0xFFC95B48),
        sky = Color(0xFFF8B4A7),
        cyan = Color(0xFFFED7AA),
        purple = Color(0xFFC95B48),
        bgLight = Color(0xFFFEF8F6),
        borderLight = Color(0xFFF5DAD3),
        containerLight = Color(0xFFFCE9E4),
        secondaryContainerLight = Color(0xFFFFEDD5),
        surfaceVariantLight = Color(0xFFFDF3F0),
        darkBg = Color(0xFF1A0C09),
        darkSurface = Color(0xFF2A1410),
        darkElevated = Color(0xFF3B1D17),
        darkBorder = Color(0xFF69352A),
        darkTextSecondary = Color(0xFFE5C4BC),
        swatchColor = Color(0xFFC95B48)
    ),
    // 4. সুইট ব্লু (#3B82F6)
    ROYAL_BLUE(
        key = "royal_blue",
        label = "Sweet Blue",
        labelBn = "সুইট ব্লু",
        deep = Color(0xFF3B82F6),
        primary = Color(0xFF3B82F6),
        secondary = Color(0xFF3B82F6),
        sky = Color(0xFF93C5FD),
        cyan = Color(0xFF7DD3FC),
        purple = Color(0xFF3B82F6),
        bgLight = Color(0xFFF6F9FE),
        borderLight = Color(0xFFD5E5FC),
        containerLight = Color(0xFFDBEAFE),
        secondaryContainerLight = Color(0xFFE0F2FE),
        surfaceVariantLight = Color(0xFFEFF6FF),
        darkBg = Color(0xFF070F1F),
        darkSurface = Color(0xFF0F1B33),
        darkElevated = Color(0xFF182A4D),
        darkBorder = Color(0xFF2A4A80),
        darkTextSecondary = Color(0xFFBBCDE9),
        swatchColor = Color(0xFF3B82F6)
    ),
    // 5. স্কাই ব্লু (#0EA5E9)
    SKY_AZURE(
        key = "sky_azure",
        label = "Sky Blue",
        labelBn = "স্কাই ব্লু",
        deep = Color(0xFF0EA5E9),
        primary = Color(0xFF0EA5E9),
        secondary = Color(0xFF0EA5E9),
        sky = Color(0xFF7DD3FC),
        cyan = Color(0xFF38BDF8),
        purple = Color(0xFF0EA5E9),
        bgLight = Color(0xFFF3FAFE),
        borderLight = Color(0xFFCBE8FA),
        containerLight = Color(0xFFE0F2FE),
        secondaryContainerLight = Color(0xFFBAE6FD),
        surfaceVariantLight = Color(0xFFF0F9FF),
        darkBg = Color(0xFF05131E),
        darkSurface = Color(0xFF0A2133),
        darkElevated = Color(0xFF11314A),
        darkBorder = Color(0xFF1F537A),
        darkTextSecondary = Color(0xFFB5D8F0),
        swatchColor = Color(0xFF0EA5E9)
    ),
    // 6. স্লেট ব্লু (#4A6FA5)
    SLATE_BLUE(
        key = "slate_blue",
        label = "Slate Blue",
        labelBn = "স্লেট ব্লু",
        deep = Color(0xFF4A6FA5),
        primary = Color(0xFF4A6FA5),
        secondary = Color(0xFF4A6FA5),
        sky = Color(0xFF9EBBE0),
        cyan = Color(0xFFBFD4EE),
        purple = Color(0xFF4A6FA5),
        bgLight = Color(0xFFF6F8FC),
        borderLight = Color(0xFFD5DFED),
        containerLight = Color(0xFFE4ECF7),
        secondaryContainerLight = Color(0xFFEBF1F8),
        surfaceVariantLight = Color(0xFFF1F5FA),
        darkBg = Color(0xFF0A1019),
        darkSurface = Color(0xFF121C2A),
        darkElevated = Color(0xFF1B2A3E),
        darkBorder = Color(0xFF30496B),
        darkTextSecondary = Color(0xFFBCCBDF),
        swatchColor = Color(0xFF4A6FA5)
    ),
    // 7. সফট পার্পল (#7C5CBF)
    INDIGO_VIOLET(
        key = "indigo_violet",
        label = "Soft Purple",
        labelBn = "সফট পার্পল",
        deep = Color(0xFF7C5CBF),
        primary = Color(0xFF7C5CBF),
        secondary = Color(0xFF7C5CBF),
        sky = Color(0xFFCBB9EE),
        cyan = Color(0xFFE9D5FF),
        purple = Color(0xFF7C5CBF),
        bgLight = Color(0xFFF9F7FD),
        borderLight = Color(0xFFE3DBF5),
        containerLight = Color(0xFFEEE9FA),
        secondaryContainerLight = Color(0xFFF3E8FF),
        surfaceVariantLight = Color(0xFFF5F2FC),
        darkBg = Color(0xFF110C1D),
        darkSurface = Color(0xFF1C142F),
        darkElevated = Color(0xFF2A1E44),
        darkBorder = Color(0xFF493473),
        darkTextSecondary = Color(0xFFCDC2E5),
        swatchColor = Color(0xFF7C5CBF)
    ),
    // 8. অরিজিনাল ইয়েলো (#FACC15 swatch paired with deep readable amber-gold surfaces)
    AMBER_GOLD(
        key = "amber_gold",
        label = "Original Yellow",
        labelBn = "অরিজিনাল ইয়েলো",
        deep = Color(0xFFB8860B),
        primary = Color(0xFFB8860B),
        secondary = Color(0xFFB8860B),
        sky = Color(0xFFFDE047),
        cyan = Color(0xFFFEF08A),
        purple = Color(0xFFB8860B),
        bgLight = Color(0xFFFFFDF4),
        borderLight = Color(0xFFF6E7A8),
        containerLight = Color(0xFFFEF9C3),
        secondaryContainerLight = Color(0xFFFEF08A),
        surfaceVariantLight = Color(0xFFFFFBEB),
        darkBg = Color(0xFF181203),
        darkSurface = Color(0xFF271E07),
        darkElevated = Color(0xFF3A2C0B),
        darkBorder = Color(0xFF664E15),
        darkTextSecondary = Color(0xFFE8D7A8),
        swatchColor = Color(0xFFFACC15),
        onSwatchIcon = Color(0xFF1C1917)
    ),
    // 9. সফট গ্রিন (#2D8A68)
    EMERALD_GREEN(
        key = "emerald_green",
        label = "Soft Green",
        labelBn = "সফট গ্রিন",
        deep = Color(0xFF2D8A68),
        primary = Color(0xFF2D8A68),
        secondary = Color(0xFF2D8A68),
        sky = Color(0xFF8CD9BC),
        cyan = Color(0xFFA7F3D0),
        purple = Color(0xFF2D8A68),
        bgLight = Color(0xFFF4FBF8),
        borderLight = Color(0xFFCCE8DC),
        containerLight = Color(0xFFDDF5EB),
        secondaryContainerLight = Color(0xFFD1FAE5),
        surfaceVariantLight = Color(0xFFEDF8F3),
        darkBg = Color(0xFF061610),
        darkSurface = Color(0xFF0C261C),
        darkElevated = Color(0xFF143729),
        darkBorder = Color(0xFF235C46),
        darkTextSecondary = Color(0xFFB3D9CA),
        swatchColor = Color(0xFF2D8A68)
    ),
    // 10. কাম টিল (#2A8C82)
    OCEAN_CYAN(
        key = "ocean_cyan",
        label = "Calm Teal",
        labelBn = "কাম টিল",
        deep = Color(0xFF2A8C82),
        primary = Color(0xFF2A8C82),
        secondary = Color(0xFF2A8C82),
        sky = Color(0xFF88D9D1),
        cyan = Color(0xFF99F6E4),
        purple = Color(0xFF2A8C82),
        bgLight = Color(0xFFF3FAFA),
        borderLight = Color(0xFFC8E7E4),
        containerLight = Color(0xFFDAF4F1),
        secondaryContainerLight = Color(0xFFCCFBF1),
        surfaceVariantLight = Color(0xFFECF8F7),
        darkBg = Color(0xFF061615),
        darkSurface = Color(0xFF0B2523),
        darkElevated = Color(0xFF123734),
        darkBorder = Color(0xFF215B56),
        darkTextSecondary = Color(0xFFB1DAD6),
        swatchColor = Color(0xFF2A8C82)
    )
}

/**
 * Reactive palette holder updated by HisabNexaTheme so every screen referencing
 * top-level theme tokens (PrimaryBlue, DeepNavy, RoyalBlue, SkyBlue, BorderLight, etc.)
 * updates instantaneously when the user selects and saves any of the 10 themes.
 */
object ActiveThemeState {
    var currentPreset by mutableStateOf(AccentPreset.DEEP_BLUE)
        private set

    fun apply(preset: AccentPreset) {
        if (currentPreset != preset) {
            currentPreset = preset
        }
    }
}

// Reactive HisabNexa Brand Palette Tokens (backed by ActiveThemeState)
val DeepNavy: Color get() = ActiveThemeState.currentPreset.deep
val PrimaryBlue: Color get() = ActiveThemeState.currentPreset.primary
val RoyalBlue: Color get() = ActiveThemeState.currentPreset.secondary
val SkyBlue: Color get() = ActiveThemeState.currentPreset.sky
val CyanAccent: Color get() = ActiveThemeState.currentPreset.cyan
val PurpleAccent: Color get() = ActiveThemeState.currentPreset.purple

val BackgroundIce: Color get() = ActiveThemeState.currentPreset.bgLight
val CardWhite = Color(0xFFFFFFFF)
val PrimaryTextNavy = Color(0xFF1C1917)
val SecondaryTextSlate = Color(0xFF57534E)
val BorderLight: Color get() = ActiveThemeState.currentPreset.borderLight

val SuccessGreen = Color(0xFF16A34A)
val WarningAmber = Color(0xFFF59E0B)
val ErrorRed = Color(0xFFDC2626)

// Dark Mode Surfaces (harmonized per active theme)
val DarkBackgroundNavy: Color get() = ActiveThemeState.currentPreset.darkBg
val DarkSurfaceNavy: Color get() = ActiveThemeState.currentPreset.darkSurface
val DarkSurfaceElevated: Color get() = ActiveThemeState.currentPreset.darkElevated
val DarkBorderNavy: Color get() = ActiveThemeState.currentPreset.darkBorder
val DarkTextPrimary = Color(0xFFFAF5F5)
val DarkTextSecondary: Color get() = ActiveThemeState.currentPreset.darkTextSecondary

