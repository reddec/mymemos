package net.reddec.mymemos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Warm paper, ink, soft cards, one calm accent. Quiet enough to write in, structured enough to
// read: the notes are the only thing that should draw the eye.
private val Paper = Color(0xFFFAF8F4)
private val Card = Color(0xFFFFFFFF)
private val Ink = Color(0xFF23262B)
private val Muted = Color(0xFF74797F)
private val Hairline = Color(0xFFEDEAE3)
private val MemoBlue = Color(0xFF4A5BC4)
private val MemoBlueSoft = Color(0xFFEDEFFB)

private val Night = Color(0xFF131416)
private val NightCard = Color(0xFF1B1D20)
private val NightDeep = Color(0xFF232629)
private val NightInk = Color(0xFFE8E6E1)
private val NightMuted = Color(0xFF9AA0A6)
private val NightHairline = Color(0xFF2A2D31)
private val NightAccent = Color(0xFFA8B4F0)
private val NightAccentSoft = Color(0xFF232840)

private val LightScheme = lightColorScheme(
    primary = MemoBlue,
    onPrimary = Card,
    primaryContainer = MemoBlueSoft,
    onPrimaryContainer = MemoBlue,
    secondary = Ink,
    onSecondary = Card,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Card,
    onSurfaceVariant = Muted,
    surfaceContainerLowest = Paper,
    surfaceContainerLow = Card,
    surfaceContainer = Card,
    surfaceContainerHigh = Card,
    surfaceContainerHighest = Card,
    outline = Muted,
    outlineVariant = Hairline,
    error = Color(0xFF9C4530),
    onError = Card,
    scrim = Color(0x6615171A),
)

private val DarkScheme = darkColorScheme(
    primary = NightAccent,
    onPrimary = Color(0xFF12172B),
    primaryContainer = NightAccentSoft,
    onPrimaryContainer = NightAccent,
    secondary = NightInk,
    onSecondary = Night,
    background = Night,
    onBackground = NightInk,
    surface = Night,
    onSurface = NightInk,
    surfaceVariant = NightDeep,
    onSurfaceVariant = NightMuted,
    surfaceContainerLowest = Night,
    surfaceContainerLow = NightCard,
    surfaceContainer = NightCard,
    surfaceContainerHigh = NightCard,
    surfaceContainerHighest = NightCard,
    outline = NightMuted,
    outlineVariant = NightHairline,
    error = Color(0xFFE39C86),
    onError = Color(0xFF12172B),
    scrim = Color(0xCC000000),
)

/**
 * Notes are user text, so the body stays sans: serif goes to the display sizes and day
 * separators, small sans to timestamps and tags. Nothing is uppercase — a shout is not a label.
 */
private val SoftTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 33.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 21.sp,
        lineHeight = 27.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 23.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        letterSpacing = 0.1.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        letterSpacing = 1.1.sp,
    ),
)

/** Roles the layout needs that Material's scale has no slot for. */
object Editorial {
    val kicker = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
    )
    val day = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        letterSpacing = 0.2.sp,
    )
    val meta = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
    )
    val brand = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        letterSpacing = 3.5.sp,
    )
}

/** Everything rounded: cards, chips, sheets, buttons. Corners are the calm. */
private val SoftShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun MyMemosTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = SoftTypography,
        shapes = SoftShapes,
        content = content,
    )
}

// ------------------------------------------------------------------ memo colours

/**
 * Memo colours. Memos has no colour field on the server, so a colour is a local tint: the card and
 * the reader paint with [memoTint], the picker shows the stronger [memoDot]. The names are the
 * stored value, so they must not change without a migration.
 */
val memoColors = listOf("rose", "amber", "sage", "sky", "lilac", "stone")

private val MemoDots = mapOf(
    "rose" to Color(0xFFC0707B),
    "amber" to Color(0xFFC4973F),
    "sage" to Color(0xFF7D9B75),
    "sky" to Color(0xFF6E93B8),
    "lilac" to Color(0xFF8F7FBF),
    "stone" to Color(0xFF8C8B86),
)

private val MemoTintsLight = mapOf(
    "rose" to Color(0xFFFAEDEE),
    "amber" to Color(0xFFFBF2E2),
    "sage" to Color(0xFFEBF2E8),
    "sky" to Color(0xFFE8F1F8),
    "lilac" to Color(0xFFEFEDFA),
    "stone" to Color(0xFFF1EFEB),
)

private val MemoTintsDark = mapOf(
    "rose" to Color(0xFF2B1F22),
    "amber" to Color(0xFF2B2318),
    "sage" to Color(0xFF1F261F),
    "sky" to Color(0xFF1B242C),
    "lilac" to Color(0xFF232030),
    "stone" to Color(0xFF242420),
)

fun memoDot(name: String?): Color? = name?.let(MemoDots::get)

/** The card tint for [name], or null when the memo has no colour this build knows. */
@Composable
fun memoTint(name: String?): Color? =
    name?.let { (if (isSystemInDarkTheme()) MemoTintsDark else MemoTintsLight)[it] }
