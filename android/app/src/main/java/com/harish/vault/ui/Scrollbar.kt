package com.harish.vault.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** What a scrollbar needs to know about a list or a grid. Read only while placing and drawing. */
class ScrollPort(
    val total: () -> Int, private val first: () -> Triple<Int, Int, Int>, val shown: () -> Float,
    val back: () -> Boolean, val ahead: () -> Boolean, val moving: () -> Boolean,
    val jump: suspend (Int, Int) -> Unit,
) {
    /** The thumb is being dragged. Items must not animate then: jumping a list restarts their animations, which hides them. */
    var held by mutableStateOf(false)
    val scrolls get() = back() || ahead()
    private fun span() = (total() - shown()).coerceAtLeast(0.01f)

    /** 0 at the top, 1 at the very end. */
    fun part(): Float {
        if (!back()) return 0f
        if (!ahead()) return 1f
        val (i, off, size) = first()
        return ((i + off.toFloat() / size.coerceAtLeast(1)) / span()).coerceIn(0f, 1f)
    }

    fun index(part: Float) = (part * span()).toInt().coerceIn(0, (total() - 1).coerceAtLeast(0))

    suspend fun to(part: Float) {
        if (part >= 0.999f) { jump(total() - 1, 0); return }
        val x = part * span()
        jump(x.toInt(), ((x - x.toInt()) * first().third).toInt())
    }
}

@Composable
fun rememberScrollPort(s: LazyListState): ScrollPort = remember(s) {
    ScrollPort(
        total = { s.layoutInfo.totalItemsCount },
        first = { Triple(s.firstVisibleItemIndex, s.firstVisibleItemScrollOffset, s.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 1) },
        shown = {
            val i = s.layoutInfo
            i.visibleItemsInfo.sumOf { v ->
                val from = maxOf(v.offset, i.viewportStartOffset + i.beforeContentPadding); val to = minOf(v.offset + v.size, i.viewportEndOffset)
                ((to - from).coerceAtLeast(0).toDouble() / v.size.coerceAtLeast(1))
            }.toFloat()
        },
        back = { s.canScrollBackward }, ahead = { s.canScrollForward }, moving = { s.isScrollInProgress },
        jump = { i, o -> s.scrollToItem(i, o) },
    )
}

@Composable
fun rememberScrollPort(s: LazyGridState, columns: Int): ScrollPort = remember(s, columns) {
    ScrollPort(
        total = { s.layoutInfo.totalItemsCount },
        first = {
            val row = s.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 1
            // One row is [columns] items, so an offset counts for that many.
            Triple(s.firstVisibleItemIndex, s.firstVisibleItemScrollOffset, (row / columns).coerceAtLeast(1))
        },
        shown = {
            val i = s.layoutInfo
            i.visibleItemsInfo.sumOf { v ->
                val from = maxOf(v.offset.y, i.viewportStartOffset); val to = minOf(v.offset.y + v.size.height, i.viewportEndOffset)
                ((to - from).coerceAtLeast(0).toDouble() / v.size.height.coerceAtLeast(1))
            }.toFloat()
        },
        back = { s.canScrollBackward }, ahead = { s.canScrollForward }, moving = { s.isScrollInProgress },
        jump = { i, o -> s.scrollToItem(i, o) },
    )
}

private val THUMB = 60.dp

/**
 * A scrollbar to see where you are and to drag. It is always faintly there, clearer while the list moves, and while
 * dragged it says what lies there. The list's position is only read when placing the thumb, so scrolling stays free.
 */
@Composable
fun BoxScope.FastScrollbar(port: ScrollPort, top: Dp = 0.dp, bottom: Dp = 0.dp, label: ((Int) -> String?)? = null) {
    val scrolls by remember(port) { derivedStateOf { port.scrolls } }
    if (!scrolls && !port.held) return
    val c = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var finger by remember { mutableFloatStateOf(0f) }
    val jumps = remember(port) { Channel<Float>(Channel.CONFLATED) }
    LaunchedEffect(jumps) { for (p in jumps) port.to(p) }
    var awake by remember { mutableStateOf(true) }
    LaunchedEffect(port) {
        snapshotFlow { port.moving() || port.held }.collect { if (it) awake = true else { delay(900); awake = false } }
    }
    val seen by animateFloatAsState(if (port.held) 1f else if (awake) 0.75f else 0.38f, label = "bar")
    val wide by animateFloatAsState(if (port.held) 1f else 0f, label = "wide")
    BoxWithConstraints(Modifier.align(Alignment.TopEnd).padding(top = top, bottom = bottom).fillMaxHeight()) {
        val room = with(LocalDensity.current) { (maxHeight - THUMB).toPx() }.coerceAtLeast(1f)
        val text by remember(port, label) { derivedStateOf { if (port.held) label?.invoke(port.index(finger)) else null } }
        LaunchedEffect(text) { if (text != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        Row(
            Modifier.align(Alignment.TopEnd).offset { IntOffset(0, ((if (port.held) finger else port.part()) * room).roundToInt()) }.height(THUMB),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            text?.let {
                Text(
                    it, style = MaterialTheme.typography.titleMedium, color = c.onPrimary, maxLines = 1,
                    modifier = Modifier.padding(end = 14.dp).clip(RoundedCornerShape(50)).background(c.primary).padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
            Box(
                Modifier
                    .width(26.dp).fillMaxHeight()
                    .pointerInput(port, room) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            finger = port.part()
                            port.held = true
                            try {
                                drag(down.id) { ch ->
                                    // The thumb moves with the finger, so what counts is the movement inside it.
                                    finger = (finger + (ch.position.y - down.position.y) / room).coerceIn(0f, 1f)
                                    ch.consume()
                                    jumps.trySend(finger)
                                }
                            } finally { port.held = false }
                        }
                    }
                    .graphicsLayer { alpha = seen }
                    .drawBehind {
                        val w = (5 + 4 * wide).dp.toPx()
                        drawRoundRect(
                            if (port.held) c.primary else c.onSurfaceVariant,
                            Offset(size.width - w - 3.dp.toPx(), 0f), Size(w, size.height), CornerRadius(w / 2),
                        )
                    },
            )
        }
    }
}
