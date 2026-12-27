@file:OptIn(ExperimentalTextApi::class)

package dk.lifelist.app

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * White, ink, and one strong colour per kind of life.
 *
 * The photographs are the colour in this app, and the old cream-and-rust paper tinted every one
 * of them. Colour now means exactly one thing: which group you are looking at. Anything you can
 * press is ink, so a red button never has to be told apart from a crustacean.
 *
 * Light only, still. It is used outdoors in daylight.
 */
object Look {
    val Ink = Color(0xFF15181C)
    val Soft = Color(0xFF525A63)
    val Line = Color(0xFFDDE1E5)
    val Sunk = Color(0xFFF1F3F5)
    /** The edge of anything that can be pressed or typed in. 3:1 on white. */
    val Edge = Color(0xFF858D96)
    /** Something waiting for you. */
    val Note = Color(0xFFFFF4D6)
    val Unsure = Color(0xFF4A5158)
    val Dark = Color(0xFF0D0F11)
    val Bad = Color(0xFFA32A22)

    val Clears = Color(0xFF2C6636)
    val Near = Color(0xFF9A6A00)
    val Short = Color(0xFFA32A22)

    /** How a score stands against the bar it had to clear (§75). */
    fun standing(standing: dk.lifelist.core.Standing): Color = when (standing) {
        dk.lifelist.core.Standing.CLEARS -> Clears
        dk.lifelist.core.Standing.NEAR -> Near
        dk.lifelist.core.Standing.SHORT -> Short
    }

    private val groups = mapOf(
        "Birds" to Color(0xFF17527F), "Insects" to Color(0xFF8F5200),
        "Plants" to Color(0xFF2C6636), "Fungi" to Color(0xFF7A2F52),
        "Mammals" to Color(0xFF8A3F22), "Arachnids" to Color(0xFF5E3B78),
        "Fish" to Color(0xFF2B4C9B), "Molluscs" to Color(0xFF74563A),
        "Amphibians" to Color(0xFF0F665F), "Reptiles" to Color(0xFF5B6320),
        "Crustaceans" to Color(0xFFA33838), "Worms" to Color(0xFF8C4A5E),
    )

    /** White text on any of these is 5:1 or better. */
    fun group(label: String?): Color = groups[label] ?: Unsure
}

private fun grotesk(weight: Int) = Font(
    R.font.schibsted, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Sans = FontFamily(grotesk(400), grotesk(500), grotesk(600), grotesk(700))

/** Scientific names, and nothing else. */
val Serif = FontFamily(
    Font(
        R.font.newsreader_italic, FontWeight.Normal, FontStyle.Italic,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    )
)

private val Scheme = lightColorScheme(
    primary = Look.Ink, onPrimary = Color.White,
    primaryContainer = Look.Sunk, onPrimaryContainer = Look.Ink,
    secondary = Look.Ink, onSecondary = Color.White,
    secondaryContainer = Look.Sunk, onSecondaryContainer = Look.Ink,
    tertiary = Look.Near, onTertiary = Color.White,
    tertiaryContainer = Look.Note, onTertiaryContainer = Look.Ink,
    background = Color.White, onBackground = Look.Ink,
    surface = Color.White, onSurface = Look.Ink,
    surfaceVariant = Look.Sunk, onSurfaceVariant = Look.Soft,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Look.Sunk,
    outline = Look.Soft, outlineVariant = Look.Line,
    error = Look.Bad, errorContainer = Color(0xFFFBE4E1), onErrorContainer = Color(0xFF5C160C),
)

private fun text(size: Int, line: Int, weight: Int, tight: Float = 0f) = TextStyle(
    fontFamily = Sans, fontSize = size.sp, lineHeight = line.sp,
    fontWeight = FontWeight(weight), letterSpacing = tight.em,
)

private val Type = Typography(
    displaySmall = text(34, 36, 700, -0.02f),
    headlineLarge = text(30, 33, 700, -0.02f),
    headlineMedium = text(30, 33, 700, -0.02f),
    headlineSmall = text(25, 29, 700, -0.015f),
    titleLarge = text(22, 26, 700, -0.01f),
    titleMedium = text(18, 24, 600),
    titleSmall = text(16, 22, 600),
    bodyLarge = text(16, 23, 400),
    bodyMedium = text(16, 23, 400),
    bodySmall = text(14, 19, 400),
    labelLarge = text(16, 20, 600),
    labelMedium = text(14, 18, 600),
    labelSmall = text(13, 17, 500),
)

/** Scientific names. Set a little larger, because this face is small for its size. */
val LatinStyle = TextStyle(
    fontFamily = Serif, fontStyle = FontStyle.Italic, fontSize = 17.sp, lineHeight = 21.sp,
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(3.dp), small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
)

@Composable
fun LifeListTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, shapes = Corners, content = content)
}
