package com.harish.vault.ui

import androidx.compose.runtime.remember
import com.harish.vault.Palette
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.harish.vault.Look
import com.harish.vault.Mode
import com.harish.vault.Style

@Composable
fun ThemesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).verticalScroll(rememberScrollState())) {
        IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onBackground)
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Themes", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mode.entries.forEach { m -> SoftChip(m.label, Look.mode == m, { Look.choose(ctx, m) }) }
            }
            Spacer(Modifier.height(16.dp))
            Palette.entries.chunked(3).forEach { row ->
                Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { p -> PaletteCard(p, Look.palette == p, Modifier.weight(1f)) { Look.choose(ctx, p) } }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Folders", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Style.entries.forEach { s -> StyleCard(s, Look.style == s, Modifier.weight(1f)) { Look.choose(ctx, s) } }
            }
        }
        BuiltBy(Modifier.align(Alignment.CenterHorizontally).padding(top = 36.dp, bottom = 16.dp))
    }
}

/** A small picture of the app in that theme's own colours. */
@Composable
private fun PaletteCard(p: Palette, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val dark = LocalDark.current
    val k = remember(p, dark) { skinOf(p, dark) }
    val c = k.scheme
    val ring by animateFloatAsState(if (chosen) 1f else 0f, label = "ring")
    Column(
        modifier.pressable(onClick = onClick).semantics(mergeDescendants = true) { role = Role.RadioButton; selected = chosen }
            .clip(RoundedCornerShape(18.dp)).background(c.background)
            .border((1 + 2 * ring).dp, androidx.compose.ui.graphics.lerp(c.outlineVariant, MaterialTheme.colorScheme.primary, ring), RoundedCornerShape(18.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp, 9.dp).background(c.primary, CircleShape))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(18.dp).graphicsLayer { alpha = ring }.background(c.primary, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = c.onPrimary) }
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(12.dp).background(c.surfaceContainer, RoundedCornerShape(5.dp)))
        listOf(k.blue to k.aqua, k.orange to k.purple).forEach { (a, b) ->
            Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.weight(1f).height(26.dp).background(a.bg, RoundedCornerShape(7.dp)).padding(5.dp)) { Box(Modifier.size(9.dp).background(a.fg, CircleShape)) }
                Box(Modifier.weight(1f).height(26.dp).background(b.bg, RoundedCornerShape(7.dp)).padding(5.dp)) { Box(Modifier.size(9.dp).background(b.fg, CircleShape)) }
            }
        }
        Text(p.label, style = MaterialTheme.typography.labelLarge, color = c.onBackground, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun StyleCard(s: Style, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ring by animateFloatAsState(if (chosen) 1f else 0f, label = "ring")
    Column(
        modifier
            .pressable(onClick = onClick)
            .semantics { role = Role.RadioButton; selected = chosen }
            .clip(RoundedCornerShape(22.dp))
            .background(c.surfaceContainer)
            .border(2.5.dp, c.primary.copy(alpha = ring), RoundedCornerShape(22.dp))
            .padding(10.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(196.dp).clip(RoundedCornerShape(14.dp)).background(c.background)) {
            if (s == Style.TILES) TilesSketch() else StackSketch()
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp)
                    .graphicsLayer { alpha = ring; scaleX = 0.6f + 0.4f * ring; scaleY = scaleX }
                    .background(c.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = c.onPrimary) }
        }
        Text(s.label, style = MaterialTheme.typography.titleMedium, color = c.onBackground, modifier = Modifier.padding(start = 6.dp, top = 12.dp))
        Text(s.about, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, minLines = 3, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

private val SAMPLE = listOf("Mathematics", "Chemistry", "EC", "AI", "C Programming", "Timetables")

@Composable
private fun TilesSketch() = Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
    SAMPLE.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            row.forEach { Box(Modifier.weight(1f).height(54.dp).background(catLook(it).bg, RoundedCornerShape(12.dp))) }
        }
    }
}

@Composable
private fun StackSketch() = Box(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
    SAMPLE.take(4).forEachIndexed { i, n ->
        val look = catLook(n)
        Box(Modifier.padding(top = (12 + i * 44).dp).fillMaxWidth().height(120.dp)) {
            Row(Modifier.align(Alignment.TopEnd).padding(end = 9.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { p ->
                    Box(
                        Modifier.padding(top = listOf(3, 6, 1)[p].dp).size(20.dp, 28.dp)
                            .graphicsLayer { rotationZ = listOf(-4f, 3f, -2f)[p] }
                            .background(Color(0xFFFBF7E8), RoundedCornerShape(2.dp)),
                    )
                }
            }
            Box(Modifier.padding(top = 11.dp).size(40.dp, 20.dp).background(look.bg, RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp)))
            Box(Modifier.padding(top = 18.dp).fillMaxSize().background(look.bg, RoundedCornerShape(topEnd = 10.dp)))
        }
    }
}

/** The maker's Instagram, in very small print. */
@Composable
fun BuiltBy(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Text(
        "Built by @techie_harish",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.pressable { openInstagram(ctx) }.padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

private fun openInstagram(ctx: Context) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/techie_harish/")))
    } catch (_: ActivityNotFoundException) { }
}
