package com.columbina.pet.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 1:1 aligned with PC pet.py Moonlight Control Panel palette
val MoonBg = Color(0xFFF4F0FC)             // Cool lilac-mist page background
val MoonSurface = Color(0xFFFAF8FF)        // Pearl white card (rgba(250, 248, 255, 244))
val MoonSurfaceAlt = Color(0xFFE6E0F4)     // Unchecked switch track / cool lavender tint
val MoonRowBg = Color(0xFFF0ECFC)          // Permission / quote row cool lavender-white
val MoonPrimary = Color(0xFF9D92D8)        // Soft lavender-periwinkle (blend of #9FB5F2 & #C68FB2)
val MoonPrimarySoft = Color(0xFFB48CC8)    // Lavender border accent
val MoonLilac = Color(0xFF9FB5F2)          // Ice-periwinkle accent
val MoonOnPrimary = Color(0xFFFFFFFF)
val MoonTextPrimary = Color(0xFF3B264D)    // PC #3B264D deep plum charcoal
val MoonTextSecondary = Color(0xFF7D6992)  // PC #7D6992 muted lilac-gray
val MoonBorder = Color(0xFFD9CCF5)         // PC #D9CCF5 card border
val MoonUnselectedBorder = Color(0xFFDFD5F5) // PC #DFD5F5 ActionPill border
val MoonSelectedBg = Color(0xFFEDE8FA)     // PC #E6EAFF -> #F5E6F4 blend
val MoonSelectedBorder = Color(0xFFB86E90) // PC #B86E90 ActionPill:checked border
val MoonSelectedText = Color(0xFF3B264D)   // PC #3B264D ActionPill:checked text
val MoonDangerBg = Color(0xFFFCF3F7)       // PC QuitBtn background
val MoonDangerText = Color(0xFF6B364F)     // PC QuitBtn text
val MoonDangerBorder = Color(0xFFE8CBD8)   // PC QuitBtn border

private val ColumbinaColorScheme = lightColorScheme(
    primary = MoonPrimary,
    onPrimary = MoonOnPrimary,
    secondary = MoonLilac,
    onSecondary = Color.White,
    background = MoonBg,
    onBackground = MoonTextPrimary,
    surface = MoonSurface,
    onSurface = MoonTextPrimary,
    surfaceVariant = MoonSurfaceAlt,
    onSurfaceVariant = MoonTextSecondary,
    outline = MoonBorder
)

@Composable
fun MoonlightTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColumbinaColorScheme,
        content = content
    )
}
