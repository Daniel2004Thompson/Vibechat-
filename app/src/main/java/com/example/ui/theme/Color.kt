package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// VibeChat Core Palette (Crisp White, Royal Blue, Sky Blue & Deep Navy)
val VibeBlue = Color(0xFF0066E6)
val VibeBlueDark = Color(0xFF0052CC)
val VibeBlueLight = Color(0xFF1DA1FF)
val VibeSkyBlue = Color(0xFF38BDF8)
val VibeBlueContainer = Color(0xFFE6F1FF)
val VibeOnBlueContainer = Color(0xFF082F63)
val VibeBlueTint = Color(0xFFEAF3FE)

// Compatibility aliases mapped strictly to the new pure-blue VibeChat palette
val VibeEmerald = VibeBlue
val VibeEmeraldDark = VibeBlueDark
val VibeEmeraldLight = VibeBlueLight
val VibeEmeraldContainer = VibeBlueContainer
val VibeOnEmeraldContainer = VibeOnBlueContainer
val VibeEmeraldTint = VibeBlueTint

val VibeNavy = Color(0xFF0B1F44)
val VibeSlateText = Color(0xFF536B87)
val VibePlaceholder = Color(0xFF7B90A8)
val VibeBorder = Color(0xFFD4E0EE)

val VibeCyan = Color(0xFF0088FF)
val VibeCyanDark = Color(0xFF005EC4)
val VibeViolet = Color(0xFF6366F1)
val VibeCoral = Color(0xFFE53955)
val VibeAmber = Color(0xFFF59E0B)

// Dark Theme Surfaces (when user explicitly switches to Dark Mode)
val DarkBackground = Color(0xFF081426)
val DarkSurface = Color(0xFF0F1E36)
val DarkSurfaceVariant = Color(0xFF162A47)
val DarkSurfaceElevated = Color(0xFF1E3659)
val DarkOnSurface = Color(0xFFF4F8FC)
val DarkOnSurfaceVariant = Color(0xFF9BB2CC)
val DarkOutline = Color(0xFF2B4568)

// Light Theme Surfaces (default VibeChat aesthetic from reference design)
val LightBackground = Color(0xFFFFFFFF)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFF3F7FC)
val LightSurfaceElevated = Color(0xFFEAF3FE)
val LightOnSurface = Color(0xFF0B1F44)
val LightOnSurfaceVariant = Color(0xFF536B87)
val LightOutline = Color(0xFFD4E0EE)

// Avatar & Status Gradient Palettes
val AvatarColors = listOf(
    "#0066E6", // VibeChat Royal Blue
    "#0088FF", // VibeChat Sky Blue
    "#06B6D4", // Cyan
    "#4F46E5", // Indigo
    "#7C3AED", // Violet
    "#EC4899", // Pink
    "#F43F5E", // Rose
    "#F59E0B"  // Amber
)

val StatusBackgroundColors = listOf(
    "#0B1F44", // Deep Navy
    "#0052CC", // VibeChat Royal Blue
    "#0077E6", // VibeChat Ocean Blue
    "#0C4A6E", // Deep Sky
    "#3730A3", // Royal Indigo
    "#831843", // Crimson Rose
    "#78350F", // Warm Amber
    "#1E3A8A"  // Midnight Blue
)

enum class ChatAccentTheme(
    val id: String,
    val label: String,
    val primary: Color,
    val secondary: Color,
    val outgoingBubbleDark: Color,
    val outgoingBubbleLight: Color
) {
    EMERALD(
        id = "emerald",
        label = "Vibe Blue",
        primary = Color(0xFF0066E6),
        secondary = Color(0xFF1DA1FF),
        outgoingBubbleDark = Color(0xFF0E4A8A),
        outgoingBubbleLight = Color(0xFFE3F0FF)
    ),
    CYBER_CYAN(
        id = "cyan",
        label = "Sky Blue",
        primary = Color(0xFF0088FF),
        secondary = Color(0xFF38BDF8),
        outgoingBubbleDark = Color(0xFF0C4A6E),
        outgoingBubbleLight = Color(0xFFE0F2FE)
    ),
    ELECTRIC_INDIGO(
        id = "indigo",
        label = "Indigo",
        primary = Color(0xFF4F46E5),
        secondary = Color(0xFF0066E6),
        outgoingBubbleDark = Color(0xFF312E81),
        outgoingBubbleLight = Color(0xFFE0E7FF)
    ),
    SUNSET_ROSE(
        id = "rose",
        label = "Coral",
        primary = Color(0xFFE53955),
        secondary = Color(0xFFFB923C),
        outgoingBubbleDark = Color(0xFF881337),
        outgoingBubbleLight = Color(0xFFFFE4E6)
    ),
    ROYAL_AMETHYST(
        id = "amethyst",
        label = "Amethyst",
        primary = Color(0xFF7C3AED),
        secondary = Color(0xFFEC4899),
        outgoingBubbleDark = Color(0xFF4C1D95),
        outgoingBubbleLight = Color(0xFFEDE9FE)
    );

    companion object {
        fun fromId(id: String): ChatAccentTheme =
            entries.find { it.id == id } ?: EMERALD
    }
}
