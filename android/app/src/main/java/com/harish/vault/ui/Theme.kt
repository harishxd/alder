package com.harish.vault.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.harish.vault.Kind
import com.harish.vault.Look
import com.harish.vault.Mode
import com.harish.vault.R

/** Alder: forest greens and warm paper, after the Everforest palette. */
private val Dark = darkColorScheme(
    primary = Color(0xFFA7C080),
    onPrimary = Color(0xFF232A2E),
    primaryContainer = Color(0xFF425047),
    onPrimaryContainer = Color(0xFFC6D8A6),
    secondary = Color(0xFF83C092),
    onSecondary = Color(0xFF232A2E),
    secondaryContainer = Color(0xFFA7C080),
    onSecondaryContainer = Color(0xFF232A2E),
    background = Color(0xFF232A2E),
    onBackground = Color(0xFFE9DFC4),
    surface = Color(0xFF232A2E),
    onSurface = Color(0xFFE9DFC4),
    surfaceVariant = Color(0xFF323C41),
    onSurfaceVariant = Color(0xFFA9B5AE),
    surfaceContainerLowest = Color(0xFF1E2326),
    surfaceContainerLow = Color(0xFF2B3439),
    surfaceContainer = Color(0xFF323C41),
    surfaceContainerHigh = Color(0xFF323C41),
    surfaceContainerHighest = Color(0xFF3D484D),
    outline = Color(0xFF7A8478),
    outlineVariant = Color(0xFF475258),
    error = Color(0xFFF08A8C),
    onError = Color(0xFF232A2E),
)

private val Light = lightColorScheme(
    primary = Color(0xFF55701F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6B8),
    onPrimaryContainer = Color(0xFF33450F),
    secondary = Color(0xFF2F6E52),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF55701F),
    onSecondaryContainer = Color.White,
    background = Color(0xFFEFEBD4),
    onBackground = Color(0xFF2F3B40),
    surface = Color(0xFFEFEBD4),
    onSurface = Color(0xFF2F3B40),
    surfaceVariant = Color(0xFFFFFBEF),
    onSurfaceVariant = Color(0xFF59666C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F3DF),
    surfaceContainer = Color(0xFFFFFBEF),
    surfaceContainerHigh = Color(0xFFFFFBEF),
    surfaceContainerHighest = Color(0xFFE3DEC6),
    outline = Color(0xFF7F8A84),
    outlineVariant = Color(0xFFD5D0B8),
    error = Color(0xFFB3312D),
    onError = Color.White,
)

@OptIn(ExperimentalTextApi::class)
private fun gabarito(w: Int) = Font(R.font.gabarito, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val Gabarito = FontFamily(gabarito(400), gabarito(500), gabarito(600), gabarito(700))

private val Type = Typography().let { t ->
    fun TextStyle.g(w: FontWeight? = null, ls: Float = 0f) =
        copy(fontFamily = Gabarito, fontWeight = w ?: fontWeight, letterSpacing = ls.sp)
    t.copy(
        displayLarge = t.displayLarge.g(), displayMedium = t.displayMedium.g(),
        displaySmall = t.displaySmall.g(FontWeight.Bold, -0.6f),
        headlineLarge = t.headlineLarge.g(FontWeight.Bold, -0.4f),
        headlineMedium = t.headlineMedium.g(FontWeight.Bold, -0.3f),
        headlineSmall = t.headlineSmall.g(FontWeight.Bold, -0.2f),
        titleLarge = t.titleLarge.g(FontWeight.Bold),
        titleMedium = t.titleMedium.g(FontWeight.SemiBold),
        titleSmall = t.titleSmall.g(FontWeight.SemiBold).copy(fontSize = 15.sp),
        bodyLarge = t.bodyLarge.g(), bodyMedium = t.bodyMedium.g(), bodySmall = t.bodySmall.g().copy(fontSize = 13.sp),
        labelLarge = t.labelLarge.g(FontWeight.SemiBold), labelMedium = t.labelMedium.g(FontWeight.SemiBold),
        labelSmall = TextStyle(fontFamily = Gabarito, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    )
}

val LocalDark = staticCompositionLocalOf { true }

@Composable
fun VaultTheme(content: @Composable () -> Unit) {
    val phoneDark = isSystemInDarkTheme()
    val dark = when (Look.mode) { Mode.LIGHT -> false; Mode.DARK -> true; Mode.PHONE -> phoneDark }
    // The windows stay open when the phone switches between light and dark: recolour the status bar icons too.
    val activity = LocalContext.current as? Activity
    LaunchedEffect(dark) {
        val w = activity?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(w, w.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalDark provides dark) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
    }
}

// ------------------------------------------------------------- category look

/** A soft tint and the colour of what is written on it. */
@Immutable
data class Tint(val bg: Color, val fg: Color)

@Immutable
data class CatLook(val icon: ImageVector, val bg: Color, val fg: Color)

private enum class Hue(val dark: Tint, val light: Tint) {
    RED(Tint(Color(0xFF543A48), Color(0xFFF3B9B4)), Tint(Color(0xFFFBDCD5), Color(0xFF8F2F2B))),
    ORANGE(Tint(Color(0xFF55443A), Color(0xFFF2C09C)), Tint(Color(0xFFFBE0C6), Color(0xFF85420F))),
    YELLOW(Tint(Color(0xFF4D4C43), Color(0xFFEBCF95)), Tint(Color(0xFFF6E4AC), Color(0xFF6B4F00))),
    GREEN(Tint(Color(0xFF425047), Color(0xFFC6D8A6)), Tint(Color(0xFFDFE8B8), Color(0xFF455600))),
    AQUA(Tint(Color(0xFF35504B), Color(0xFFB0DEC6)), Tint(Color(0xFFCFE9D8), Color(0xFF1C5942))),
    BLUE(Tint(Color(0xFF3A515D), Color(0xFFB2DAE0)), Tint(Color(0xFFD0E7F0), Color(0xFF1D5268))),
    PURPLE(Tint(Color(0xFF4C4358), Color(0xFFE3C2E0)), Tint(Color(0xFFEFDAEC), Color(0xFF743467))),
    GREY(Tint(Color(0xFF3D484D), Color(0xFFD3CDB8)), Tint(Color(0xFFE2DDC5), Color(0xFF46525A))),
}

private val spare = listOf(Hue.AQUA, Hue.BLUE, Hue.PURPLE, Hue.ORANGE, Hue.GREEN, Hue.YELLOW, Hue.RED)

@Composable
@ReadOnlyComposable
private fun look(icon: ImageVector, hue: Hue) = (if (LocalDark.current) hue.dark else hue.light).let { CatLook(icon, it.bg, it.fg) }

@Composable
@ReadOnlyComposable
fun catLook(name: String): CatLook = when (name) {
    "New" -> look(Icons.Rounded.AutoAwesome, Hue.GREEN)
    "Exams & Results" -> look(Icons.Rounded.EmojiEvents, Hue.RED)
    "Timetables" -> look(Icons.Rounded.CalendarMonth, Hue.BLUE)
    "Circulars & Notices" -> look(Icons.Rounded.Campaign, Hue.ORANGE)
    "Question Papers" -> look(Icons.Rounded.Quiz, Hue.PURPLE)
    "Notes & Study Material" -> look(Icons.Rounded.MenuBook, Hue.YELLOW)
    "Assignments & Lab" -> look(Icons.Rounded.Science, Hue.AQUA)
    "Syllabus" -> look(Icons.Rounded.ListAlt, Hue.BLUE)
    "Certificates" -> look(Icons.Rounded.WorkspacePremium, Hue.YELLOW)
    "Fees & Payments" -> look(Icons.Rounded.Payments, Hue.GREEN)
    "Forms & Applications" -> look(Icons.Rounded.Assignment, Hue.GREY)
    "Placements & Internships" -> look(Icons.Rounded.Work, Hue.PURPLE)
    "Events & Clubs" -> look(Icons.Rounded.Celebration, Hue.RED)
    "Personal" -> look(Icons.Rounded.Person, Hue.AQUA)
    "Other" -> look(Icons.Rounded.Folder, Hue.GREY)
    "Favorites" -> look(Icons.Rounded.Star, Hue.YELLOW)
    else -> look(Icons.Rounded.Folder, spare[(name.hashCode() and 0x7fffffff) % spare.size])
}

/** Marks files that Claude on the laptop renamed and sorted. */
val ClaudeColor: Color
    @Composable @ReadOnlyComposable get() = if (LocalDark.current) Color(0xFFE69875) else Color(0xFFA84A1C)

val StarColor: Color
    @Composable @ReadOnlyComposable get() = if (LocalDark.current) Color(0xFFDBBC7F) else Color(0xFF946A00)

@Composable
@ReadOnlyComposable
fun kindColor(k: Kind): Color {
    val d = LocalDark.current
    return when (k) {
        Kind.PDF -> if (d) Color(0xFFF08A8C) else Color(0xFFB3312D)
        Kind.WORD -> if (d) Color(0xFF8CC4D6) else Color(0xFF1F6380)
        Kind.SHEET -> if (d) Color(0xFFA7C080) else Color(0xFF4C6600)
        Kind.SLIDES -> if (d) Color(0xFFE69875) else Color(0xFF9C4714)
        Kind.IMAGE -> if (d) Color(0xFFD699B6) else Color(0xFF8A3F74)
        Kind.TEXT, Kind.OTHER -> if (d) Color(0xFF9DA9A0) else Color(0xFF59666C)
    }
}

fun kindIcon(k: Kind): ImageVector = when (k) {
    Kind.PDF -> Icons.Rounded.PictureAsPdf
    Kind.WORD -> Icons.Rounded.Description
    Kind.SHEET -> Icons.Rounded.TableChart
    Kind.SLIDES -> Icons.Rounded.Slideshow
    Kind.IMAGE -> Icons.Rounded.Image
    Kind.TEXT -> Icons.Rounded.Notes
    Kind.OTHER -> Icons.Rounded.InsertDriveFile
}
