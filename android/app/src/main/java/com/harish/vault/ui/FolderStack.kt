package com.harish.vault.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.harish.vault.CategoryInfo

/** Distance from one folder to the next, and how far each one reaches under the next. */
private val PITCH = 116.dp
private val UNDER = 64.dp
private val TAB_TOP = 24.dp
private val TAB = 20.dp

/** Room above and beside the folder for its soft shadow. */
private val SHADE = 10.dp

/** A folder with a tab at the top left. */
private fun folderPath(d: Density, w: Float, h: Float) = with(d) {
    val tabW = 116.dp.toPx(); val tab = TAB.toPx(); val r = 14.dp.toPx(); val big = 22.dp.toPx()
    Path().apply {
        moveTo(0f, r)
        quadraticTo(0f, 0f, r, 0f)
        lineTo(tabW - r, 0f)
        cubicTo(tabW, 0f, tabW, tab, tabW + r * 1.2f, tab)
        lineTo(w - big, tab)
        quadraticTo(w, tab, w, tab + big)
        lineTo(w, h - big)
        quadraticTo(w, h, w - big, h)
        lineTo(big, h)
        quadraticTo(0f, h, 0f, h - big)
        close()
    }
}

/** Where a folder is on its way over the screen. */
private class Travel(val enter: Float, val past: Float)

/**
 * One folder of the pile. Everything that moves is worked out from the list's scroll position while drawing, so
 * scrolling never rebuilds a folder:
 * - coming up from the bottom, it rises into place and its pages slide out and fan open;
 * - at the top it slows down and shrinks a little, its pages slip back in and the next folder slides over it.
 */
@Composable
fun StackFolder(c: CategoryInfo, itemKey: Any, list: LazyListState, last: Boolean, onClick: () -> Unit) {
    val look = catLook(c.name)
    val density = LocalDensity.current
    val status = WindowInsets.statusBars.getTop(density)
    val travel: () -> Travel = remember(list, itemKey, density, status) {
        val pitch = with(density) { PITCH.toPx() }
        val pin = status + with(density) { 40.dp.toPx() };
        {
            val info = list.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == itemKey }
            if (item == null) Travel(0f, 0f) else {
                val y = (item.offset - info.viewportStartOffset).toFloat()
                val h = info.viewportSize.height.toFloat()
                val e = ((h - y) / (h * 0.32f)).coerceIn(0f, 1f)
                Travel(e * (2f - e), ((pin - y) / pitch).coerceAtLeast(0f))
            }
        }
    }
    Box(
        Modifier
            .padding(horizontal = 14.dp - SHADE)
            .fillMaxWidth()
            // Takes PITCH of the list but is drawn taller, so the next folder covers its lower part.
            .layout { m, k ->
                val full = (PITCH + UNDER).roundToPx()
                val p = m.measure(Constraints.fixed(k.maxWidth, full))
                layout(p.width, if (last) full else PITCH.roundToPx()) { p.place(0, 0) }
            }
            .graphicsLayer {
                val t = travel()
                val s = 1f - 0.06f * (1f - t.enter) - 0.05f * t.past.coerceAtMost(1.5f)
                scaleX = s; scaleY = s
                transformOrigin = TransformOrigin(0.5f, 0f)
                translationY = (1f - t.enter) * 34.dp.toPx() + t.past * PITCH.toPx() * 0.55f
            }
            .pressable(scaleTo = 0.98f, onClick = onClick),
    ) {
        Row(
            Modifier.align(Alignment.TopEnd).padding(end = 18.dp + SHADE),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            c.top.forEachIndexed { i, d ->
                Box(
                    Modifier
                        .padding(top = PAPER_TOP[i])
                        .size(58.dp, 80.dp)
                        .graphicsLayer {
                            val t = travel()
                            // One after the other, and back in again when the folder leaves at the top.
                            val out = (t.enter * 1.4f - i * 0.2f).coerceIn(0f, 1f) * (1f - t.past).coerceIn(0f, 1f)
                            translationY = (1f - out) * 62.dp.toPx()
                            rotationZ = PAPER_TURN[i] * out
                        }
                        .border(1.dp, Color.Black.copy(alpha = 0.18f), RoundedCornerShape(6.dp)),
                ) { DocThumb(d, Modifier.fillMaxSize(), corner = 6.dp, iconSize = 20.dp, fill = true) }
            }
        }
        Box(
            Modifier
                .padding(top = TAB_TOP - SHADE).fillMaxSize()
                // Kept as one finished picture: scrolling only moves it, the shape and shadow are never redrawn.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val top = SHADE.toPx()
                    val path = folderPath(this, size.width - 2 * top, size.height - top)
                    val line = Stroke(1.dp.toPx())
                    val soft = List(4) { Stroke((it + 1) * 4.dp.toPx(), join = StrokeJoin.Round) }
                    onDrawBehind {
                        translate(left = top, top = top) {
                            soft.forEach { drawPath(path, Color.Black.copy(alpha = 0.045f), style = it) }
                            drawPath(path, look.bg)
                            drawPath(path, look.fg.copy(alpha = 0.16f), style = line)
                        }
                    }
                }
                .padding(start = SHADE, top = SHADE, end = SHADE),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 20.dp, top = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(look.icon, null, Modifier.size(22.dp), tint = look.fg)
                Spacer(Modifier.width(10.dp))
                Text(
                    c.name, style = MaterialTheme.typography.titleLarge, color = look.fg,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Text("${c.count}", style = MaterialTheme.typography.titleLarge, color = look.fg)
            }
        }
    }
}

private val PAPER_TOP = listOf(8.dp, 14.dp, 4.dp)
private val PAPER_TURN = listOf(-4f, 3f, -2f)
