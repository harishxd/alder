package com.harish.vault.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.harish.vault.Palette

/** The few colours a theme is made of; everything else is worked out from them. */
private class Seeds(
    bg: Long, card: Long, high: Long, text: Long, sub: Long, accent: Long,
    red: Long, orange: Long, yellow: Long, green: Long, aqua: Long, blue: Long, purple: Long,
) {
    val bg = Color(0xFF000000 or bg); val card = Color(0xFF000000 or card); val high = Color(0xFF000000 or high)
    val text = Color(0xFF000000 or text); val sub = Color(0xFF000000 or sub); val accent = Color(0xFF000000 or accent)
    val red = Color(0xFF000000 or red); val orange = Color(0xFF000000 or orange); val yellow = Color(0xFF000000 or yellow)
    val green = Color(0xFF000000 or green); val aqua = Color(0xFF000000 or aqua)
    val blue = Color(0xFF000000 or blue); val purple = Color(0xFF000000 or purple)
}

/** One finished look: the app's colours, the folder tints and the colours of the file types. */
@Immutable
class Skin(
    val dark: Boolean, val scheme: ColorScheme,
    val red: Tint, val orange: Tint, val yellow: Tint, val green: Tint, val aqua: Tint, val blue: Tint, val purple: Tint, val grey: Tint,
    val claude: Color, val star: Color,
    val pdf: Color, val word: Color, val sheet: Color, val slides: Color, val image: Color, val plain: Color,
)

fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f; val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

/** [c], moved towards black or white just as far as needed to read well on every one of [on]. */
private fun readable(c: Color, on: Color, on2: Color = on, on3: Color = on, min: Float = 4.6f): Color {
    val to = if (on.luminance() < 0.18f) Color.White else Color.Black
    var t = 0f
    while (t < 1f) {
        val x = lerp(c, to, t)
        if (minOf(contrast(x, on), contrast(x, on2), contrast(x, on3)) >= min) return x
        t += 0.04f
    }
    return to
}

private fun onColor(bg: Color, dark: Color, light: Color) = if (contrast(dark, bg) >= contrast(light, bg)) dark else light

private fun skin(s: Seeds, dark: Boolean): Skin {
    val text = readable(s.text, s.bg, s.card, min = 7f)
    val sub = readable(s.sub, s.bg, s.card, s.high)
    val accent = readable(s.accent, s.bg, s.card)
    val ink = if (dark) lerp(s.bg, Color.Black, 0.35f) else Color.Black
    val onAccent = onColor(accent, ink, Color.White)
    fun tint(c: Color): Tint {
        val bg = if (dark) lerp(s.card, c, 0.24f) else lerp(s.card, c, 0.24f)
        return Tint(bg, readable(lerp(c, if (dark) Color.White else Color.Black, 0.3f), bg, min = 5f))
    }
    fun mark(c: Color) = readable(c, s.bg, s.card)
    val error = mark(s.red)
    val soft = lerp(s.card, s.accent, 0.26f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return Skin(
        dark,
        base.copy(
            primary = accent, onPrimary = onAccent, primaryContainer = soft, onPrimaryContainer = readable(s.accent, soft),
            secondary = mark(s.aqua), onSecondary = onColor(mark(s.aqua), ink, Color.White),
            secondaryContainer = accent, onSecondaryContainer = onAccent,
            tertiary = mark(s.purple), onTertiary = onColor(mark(s.purple), ink, Color.White),
            background = s.bg, onBackground = text, surface = s.bg, onSurface = text,
            surfaceVariant = s.card, onSurfaceVariant = sub, surfaceTint = accent,
            surfaceDim = s.bg, surfaceBright = s.high,
            surfaceContainerLowest = lerp(s.bg, if (dark) Color.Black else Color.White, 0.4f),
            surfaceContainerLow = lerp(s.bg, s.card, 0.6f), surfaceContainer = s.card, surfaceContainerHigh = s.card,
            surfaceContainerHighest = s.high,
            outline = lerp(s.sub, s.bg, 0.25f), outlineVariant = lerp(s.high, s.sub, 0.2f),
            inverseSurface = text, inverseOnSurface = s.bg, inversePrimary = lerp(accent, s.bg, 0.4f),
            error = error, onError = onColor(error, ink, Color.White),
        ),
        red = tint(s.red), orange = tint(s.orange), yellow = tint(s.yellow), green = tint(s.green),
        aqua = tint(s.aqua), blue = tint(s.blue), purple = tint(s.purple), grey = tint(s.sub),
        claude = mark(s.orange), star = mark(s.yellow),
        pdf = mark(s.red), word = mark(s.blue), sheet = mark(s.green), slides = mark(s.orange), image = mark(s.purple), plain = sub,
    )
}

private fun c(v: Long) = Color(v)

/** Alder keeps its own hand-picked colours: forest greens and warm paper, after the Everforest palette. */
private val alderDark = Skin(
    true, AlderDark,
    red = Tint(c(0xFF543A48), c(0xFFF3B9B4)), orange = Tint(c(0xFF55443A), c(0xFFF2C09C)), yellow = Tint(c(0xFF4D4C43), c(0xFFEBCF95)),
    green = Tint(c(0xFF425047), c(0xFFC6D8A6)), aqua = Tint(c(0xFF35504B), c(0xFFB0DEC6)), blue = Tint(c(0xFF3A515D), c(0xFFB2DAE0)),
    purple = Tint(c(0xFF4C4358), c(0xFFE3C2E0)), grey = Tint(c(0xFF3D484D), c(0xFFD3CDB8)),
    claude = c(0xFFE69875), star = c(0xFFDBBC7F),
    pdf = c(0xFFF08A8C), word = c(0xFF8CC4D6), sheet = c(0xFFA7C080), slides = c(0xFFE69875), image = c(0xFFD699B6), plain = c(0xFF9DA9A0),
)
private val alderLight = Skin(
    false, AlderLight,
    red = Tint(c(0xFFFBDCD5), c(0xFF8F2F2B)), orange = Tint(c(0xFFFBE0C6), c(0xFF85420F)), yellow = Tint(c(0xFFF6E4AC), c(0xFF6B4F00)),
    green = Tint(c(0xFFDFE8B8), c(0xFF455600)), aqua = Tint(c(0xFFCFE9D8), c(0xFF1C5942)), blue = Tint(c(0xFFD0E7F0), c(0xFF1D5268)),
    purple = Tint(c(0xFFEFDAEC), c(0xFF743467)), grey = Tint(c(0xFFE2DDC5), c(0xFF46525A)),
    claude = c(0xFFA84A1C), star = c(0xFF946A00),
    pdf = c(0xFFB3312D), word = c(0xFF1F6380), sheet = c(0xFF4C6600), slides = c(0xFF9C4714), image = c(0xFF8A3F74), plain = c(0xFF59666C),
)

private val made = HashMap<Pair<Palette, Boolean>, Skin>()

/** Built once per theme, on first use. */
fun skinOf(p: Palette, dark: Boolean): Skin = made.getOrPut(p to dark) {
    when (p) {
        Palette.ALDER -> if (dark) alderDark else alderLight
        // The dark crimson of design option 1 ("Kadata"), with folder colours that stay in the family.
        Palette.CRIMSON -> skin(
            if (dark) Seeds(0x1B0A10, 0x2A1018, 0x3A1822, 0xFFF1F3, 0xE3B4BE, 0xFF6B81, 0xFF6B81, 0xF29A6B, 0xE9BE7C, 0xA9BF86, 0x86BDB0, 0x93A9DB, 0xD58BC8)
            else Seeds(0xFBEFF0, 0xFFFBFB, 0xF1DADD, 0x2C0D15, 0x7C525B, 0xB3152F, 0xB3152F, 0xB4551C, 0x99690A, 0x5C7426, 0x2C7468, 0x3B5BA5, 0x93408A), dark)
        Palette.ROSE -> skin(
            if (dark) Seeds(0x191724, 0x26233A, 0x403D52, 0xE0DEF4, 0x908CAA, 0xEBBCBA, 0xEB6F92, 0xEA9A97, 0xF6C177, 0x95B1AC, 0x9CCFD8, 0x3E8FB0, 0xC4A7E7)
            else Seeds(0xFAF4ED, 0xFFFAF3, 0xF2E9E1, 0x464261, 0x797593, 0xB4637A, 0xB4637A, 0xD7827E, 0xEA9D34, 0x6D8F89, 0x56949F, 0x286983, 0x907AA9), dark)
        Palette.CATPPUCCIN -> skin(
            if (dark) Seeds(0x1E1E2E, 0x313244, 0x45475A, 0xCDD6F4, 0xA6ADC8, 0xCBA6F7, 0xF38BA8, 0xFAB387, 0xF9E2AF, 0xA6E3A1, 0x94E2D5, 0x89B4FA, 0xCBA6F7)
            else Seeds(0xE6E9EF, 0xF7F8FA, 0xDCE0E8, 0x4C4F69, 0x6C6F85, 0x8839EF, 0xD20F39, 0xFE640B, 0xDF8E1D, 0x40A02B, 0x179299, 0x1E66F5, 0x8839EF), dark)
        Palette.GRUVBOX -> skin(
            if (dark) Seeds(0x282828, 0x3C3836, 0x504945, 0xEBDBB2, 0xBDAE93, 0xFE8019, 0xFB4934, 0xFE8019, 0xFABD2F, 0xB8BB26, 0x8EC07C, 0x83A598, 0xD3869B)
            else Seeds(0xF2E5BC, 0xFBF1C7, 0xEBDBB2, 0x3C3836, 0x665C54, 0xAF3A03, 0x9D0006, 0xAF3A03, 0xB57614, 0x79740E, 0x427B58, 0x076678, 0x8F3F71), dark)
        Palette.KANAGAWA -> skin(
            if (dark) Seeds(0x1F1F28, 0x2A2A37, 0x363646, 0xDCD7BA, 0xA6A28C, 0x7E9CD8, 0xE46876, 0xFFA066, 0xE6C384, 0x98BB6C, 0x7AA89F, 0x7E9CD8, 0x957FB8)
            else Seeds(0xF2ECBC, 0xFAF6DA, 0xE5DDB0, 0x545464, 0x716E61, 0x4D699B, 0xC84053, 0xCC6D00, 0xDE9800, 0x6F894E, 0x4E8CA2, 0x4D699B, 0x624C83), dark)
        Palette.NORD -> skin(
            if (dark) Seeds(0x2E3440, 0x3B4252, 0x4C566A, 0xECEFF4, 0xB4BDCC, 0x88C0D0, 0xBF616A, 0xD08770, 0xEBCB8B, 0xA3BE8C, 0x8FBCBB, 0x81A1C1, 0xB48EAD)
            else Seeds(0xE5E9F0, 0xF6F8FA, 0xD8DEE9, 0x2E3440, 0x4C566A, 0x4A6D97, 0xBF616A, 0xD08770, 0xC79A3A, 0x7C9A62, 0x5A9493, 0x5E81AC, 0xB48EAD), dark)
        Palette.TOKYO -> skin(
            if (dark) Seeds(0x1A1B26, 0x24283B, 0x343A55, 0xC0CAF5, 0x9AA5CE, 0xBB9AF7, 0xF7768E, 0xFF9E64, 0xE0AF68, 0x9ECE6A, 0x7DCFFF, 0x7AA2F7, 0xBB9AF7)
            else Seeds(0xE1E2E7, 0xF1F2F6, 0xD0D5E3, 0x343B58, 0x68709A, 0x7847BD, 0xC64343, 0xB15C00, 0x8C6C3E, 0x587539, 0x007197, 0x2E7DE9, 0x7847BD), dark)
        // True black for OLED screens; the light side is plain white paper.
        Palette.MIDNIGHT -> skin(
            if (dark) Seeds(0x000000, 0x141416, 0x232327, 0xF2F2F4, 0xA0A0A8, 0xE4E4E9, 0xF0808A, 0xEBA071, 0xE3C27A, 0x93C48B, 0x7FC7BC, 0x85AEE8, 0xBD9BE3)
            else Seeds(0xF2F2F4, 0xFFFFFF, 0xE2E2E6, 0x151517, 0x5C5C64, 0x1D1D21, 0xBE3A45, 0xB55A1E, 0x967015, 0x4A7A3F, 0x2D7A70, 0x3466AE, 0x7A4CAB), dark)
    }
}
