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
internal val AlderDark = darkColorScheme(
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

internal val AlderLight = lightColorScheme(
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
val LocalSkin = staticCompositionLocalOf<Skin> { error("no theme") }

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
    val skin = skinOf(Look.palette, dark)
    CompositionLocalProvider(LocalDark provides dark, LocalSkin provides skin) {
        MaterialTheme(colorScheme = skin.scheme, typography = Type, content = content)
    }
}

// ------------------------------------------------------------- category look

/** A soft tint and the colour of what is written on it. */
@Immutable
data class Tint(val bg: Color, val fg: Color)

@Immutable
data class CatLook(val icon: ImageVector, val bg: Color, val fg: Color)

private enum class Hue { RED, ORANGE, YELLOW, GREEN, AQUA, BLUE, PURPLE, GREY }

private fun Skin.tint(h: Hue) = when (h) {
    Hue.RED -> red; Hue.ORANGE -> orange; Hue.YELLOW -> yellow; Hue.GREEN -> green
    Hue.AQUA -> aqua; Hue.BLUE -> blue; Hue.PURPLE -> purple; Hue.GREY -> grey
}

private val spare = listOf(Hue.AQUA, Hue.BLUE, Hue.PURPLE, Hue.ORANGE, Hue.GREEN, Hue.YELLOW, Hue.RED)

@Composable
@ReadOnlyComposable
fun catLook(name: String): CatLook = LocalSkin.current.catLook(name)

fun Skin.catLook(name: String): CatLook {
    val (icon, hue) = when (name) {
        "New" -> Icons.Rounded.AutoAwesome to Hue.GREEN
        "Mathematics" -> Icons.Rounded.Calculate to Hue.BLUE
        "Chemistry" -> Icons.Rounded.Science to Hue.AQUA
        "EC" -> Icons.Rounded.Memory to Hue.ORANGE
        "AI" -> Icons.Rounded.Psychology to Hue.PURPLE
        "C Programming" -> Icons.Rounded.Code to Hue.GREEN
        "Kannada" -> Icons.Rounded.Translate to Hue.RED
        "Design Thinking" -> Icons.Rounded.Lightbulb to Hue.YELLOW
        "Other Subjects" -> Icons.Rounded.MenuBook to Hue.GREY
        "Timetables" -> Icons.Rounded.CalendarMonth to Hue.BLUE
        "Exams & Results" -> Icons.Rounded.EmojiEvents to Hue.RED
        "Courses & Certificates" -> Icons.Rounded.WorkspacePremium to Hue.YELLOW
        "Circulars & Notices" -> Icons.Rounded.Campaign to Hue.ORANGE
        "Projects & Hackathons" -> Icons.Rounded.RocketLaunch to Hue.PURPLE
        "Events & Clubs" -> Icons.Rounded.Celebration to Hue.RED
        "Student Lists" -> Icons.Rounded.Groups to Hue.AQUA
        "Admissions" -> Icons.Rounded.School to Hue.BLUE
        "Fees & Payments" -> Icons.Rounded.Payments to Hue.GREEN
        "Forms & Applications" -> Icons.Rounded.Assignment to Hue.GREY
        "Placements & Internships" -> Icons.Rounded.Work to Hue.PURPLE
        "Personal" -> Icons.Rounded.Person to Hue.AQUA
        "Other" -> Icons.Rounded.Folder to Hue.GREY
        "Favorites" -> Icons.Rounded.Star to Hue.YELLOW
        else -> Icons.Rounded.Folder to spare[(name.hashCode() and 0x7fffffff) % spare.size]
    }
    return tint(hue).let { CatLook(icon, it.bg, it.fg) }
}

/** Marks files that Claude on the laptop renamed and sorted. */
val ClaudeColor: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.claude

val StarColor: Color
    @Composable @ReadOnlyComposable get() = LocalSkin.current.star

@Composable
@ReadOnlyComposable
fun kindColor(k: Kind): Color = LocalSkin.current.run {
    when (k) {
        Kind.PDF -> pdf; Kind.WORD -> word; Kind.SHEET -> sheet; Kind.SLIDES -> slides; Kind.IMAGE -> image
        Kind.TEXT, Kind.OTHER -> plain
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
