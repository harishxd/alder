package com.harish.vault.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.harish.vault.Doc
import com.harish.vault.PageColor
import com.harish.vault.Reading
import com.harish.vault.SlideClip
import com.harish.vault.SlideMedia
import com.harish.vault.ui.Reader.Companion.near
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

private val SIDE = 10.dp

@OptIn(FlowPreview::class)
@Composable
fun PdfView(doc: Doc, file: File, reader: Reader, top: Dp, bottom: Dp) {
    val ctx = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    var password by remember(file) { mutableStateOf<String?>(null) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    var locked by remember(file) { mutableStateOf(false) }
    var checking by remember(file) { mutableStateOf(false) }
    var problem by remember(file) { mutableStateOf<String?>(null) }
    LaunchedEffect(file, attempt) {
        val result = withContext(Dispatchers.IO) { runCatching { PdfDoc.open(file, password) } }
        checking = false
        when (result.exceptionOrNull()) {
            null -> { locked = false; problem = null }
            is SecurityException -> { locked = true; problem = if (password != null) "Wrong password. Try again." else null }
            is UnlockUnsupported -> { locked = true; problem = "This phone's Android version can't unlock PDFs. Use “Open with” instead." }
            else -> failed = true
        }
        password = null
        reader.pdf = result.getOrNull()
    }
    DisposableEffect(file) {
        onDispose { val p = reader.pdf; reader.pdf = null; CoroutineScope(Dispatchers.IO).launch { p?.close() } }
    }
    if (failed) { NoPreview(doc, top); return }
    if (locked) {
        PasswordPrompt(doc, top, problem, checking) { password = it; checking = true; attempt++ }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val pageWidthPx = with(density) { (maxWidth - SIDE * 2).roundToPx() }
        val list = reader.list
        reader.viewW = constraints.maxWidth.toFloat()
        reader.viewH = constraints.maxHeight.toFloat()
        reader.side = with(density) { SIDE.toPx() }
        reader.pageW = pageWidthPx.toFloat()
        val viewH = reader.viewH

        // Re-render sharper when zoomed in (in steps, so pinching stays smooth).
        val bucket by remember { derivedStateOf { if (reader.scale > 2.2f) 3f else if (reader.scale > 1.25f) 2f else 1f } }
        val renderW = (pageWidthPx * bucket).toInt().coerceAtMost(4096)

        val p = reader.pdf
        // Back to where reading stopped, then remember the place whenever scrolling rests.
        LaunchedEffect(p) {
            if (p == null) return@LaunchedEffect
            val was = Reading.place(doc)
            if (was != null && was.total == p.parts.size && was.page in p.parts.indices && (was.page > 0 || was.offset > 200)) {
                list.scrollToItem(was.page, was.offset)
                if (was.page > 0) reader.resumed = p.parts[was.page].page
            }
            fun store() = Reading.save(ctx, doc, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, p.parts.size)
            store()
            try {
                snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.drop(1).debounce(500).collect { store() }
            } finally { store() }
        }
        // Reading on hides the bars, going back brings them out.
        LaunchedEffect(list) {
            var last = 0L
            var turn = 0L
            snapshotFlow { list.firstVisibleItemIndex * 100_000L + list.firstVisibleItemScrollOffset }.collect { now ->
                if (!list.isScrollInProgress) { last = now; turn = now; return@collect }
                if ((now > last) != (last > turn)) turn = last
                last = now
                if (!reader.finding && abs(now - turn) > 160) reader.bars = now < turn
            }
        }

        // Videos and GIFs of a PowerPoint, played on top of its still PDF copy.
        val clips by produceState(emptyMap<Int, List<SlideClip>>(), p) {
            value = if (p == null || doc.ext != "pptx") emptyMap() else withContext(Dispatchers.IO) {
                runCatching { SlideMedia.find(doc.file, p.parts.size) }.getOrDefault(emptyMap())
            }
        }
        val focus = remember { SlideFocus() }
        var fingers2 by remember { mutableStateOf(false) }
        if (clips.isNotEmpty()) LaunchedEffect(list) {
            snapshotFlow {
                if (list.isScrollInProgress || fingers2) return@snapshotFlow -1
                // The slide being looked at: first one at the top of the document, last one at the end,
                // and in between the line moves down the screen with the scroll position.
                val info = list.layoutInfo
                val shown = info.visibleItemsInfo
                val first = shown.firstOrNull() ?: return@snapshotFlow -1
                val total = info.totalItemsCount
                val done = when {
                    !list.canScrollBackward -> 0f
                    !list.canScrollForward -> 1f
                    else -> (first.index.toFloat() / (total - shown.size + 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                }
                val line = info.viewportStartOffset + with(density) { top.toPx() } + done * (viewH - with(density) { (top + bottom).toPx() })
                shown.minByOrNull { abs(it.offset + it.size / 2f - line) }?.index ?: -1
            }.collect { focus.page = it }
        }

        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val web = LocalUriHandler.current
        val look = Reading.color
        LazyColumn(
            flingBehavior = glideFling(),
            state = list,
            contentPadding = PaddingValues(top = top, bottom = bottom, start = SIDE, end = SIDE),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(reader) {
                    detectTapGestures(
                        onDoubleTap = { reader.zoomAt(it) },
                        onLongPress = { at ->
                            val pdf = reader.pdf
                            val (page, spot) = reader.pageAt(at) ?: return@detectTapGestures
                            if (pdf?.reads == true) reader.pick(page, spot, spot) { if (it) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); reader.bars = true } }
                        },
                        onTap = { at ->
                            if (reader.picked != null) { reader.unpick(); return@detectTapGestures }
                            val hit = reader.pageAt(at)
                            val mark = hit?.let { reader.markAt(it.first, it.second) }
                            if (mark != null) {
                                reader.picked = Picked(mark.page, mark.text, mark.rects); reader.pickedMark = mark; reader.bars = true
                                return@detectTapGestures
                            }
                            scope.launch {
                                val link = hit?.let { h -> reader.pdf?.links(h.first)?.firstOrNull { l -> l.rects.any { it.near(h.second) } } }
                                when {
                                    link?.uri != null -> runCatching { web.openUri(link.uri.toString()) }
                                    link != null -> reader.go(link.page)
                                    !reader.finding -> reader.bars = !reader.bars
                                }
                            }
                        },
                    )
                }
                .pointerInput(reader) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val fingers = ev.changes.count { it.pressed }
                            fingers2 = fingers >= 2
                            if (fingers >= 2 || reader.scale > 1.01f) {
                                val zoom = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                reader.scale = (reader.scale * zoom).coerceIn(1f, 5f)
                                reader.offX += pan.x
                                val wantY = reader.offY + pan.y
                                val my = (reader.scale - 1f) * viewH / 2f
                                val clampedY = wantY.coerceIn(-my, my)
                                val overflow = wantY - clampedY
                                if (overflow != 0f) list.dispatchRawDelta(-overflow / reader.scale)
                                reader.offY = clampedY
                                reader.clamp()
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        fingers2 = false
                        if (reader.scale < 1.03f) { reader.scale = 1f; reader.offX = 0f; reader.offY = 0f }
                    }
                }
                .graphicsLayer {
                    scaleX = reader.scale; scaleY = reader.scale
                    translationX = reader.offX; translationY = reader.offY
                },
        ) {
            val count = p?.parts?.size ?: 1
            items(count, key = { it }) { i ->
                val part = p?.parts?.getOrNull(i)
                val ratio = if (part == null) 0.7071f else part.w.toFloat() / part.h
                val f = if (p == null || p.first(i)) 6.dp else 0.dp
                val l = if (p == null || p.last(i)) 6.dp else 0.dp
                val shape = RoundedCornerShape(f, f, l, l)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (l > 0.dp) 10.dp else 0.dp)
                        .aspectRatio(ratio)
                        .shadow(if (f > 0.dp && l > 0.dp) 2.dp else 0.dp, shape)
                        .clip(shape)
                        .background(look.paper())
                        .then(if (part == null) Modifier else Modifier.drawWithContent {
                            drawContent()
                            drawMarks(reader, part, look == PageColor.NIGHT)
                        }),
                ) {
                    if (i == 0 && look != PageColor.NIGHT) DocThumb(doc, Modifier.fillMaxSize(), corner = 0.dp)
                    if (p != null) PdfPage(p, i, renderW, pageWidthPx)
                    clips[i]?.forEach { c -> key(c) { SlideClipView(doc.file, c, focus) } }
                    if (part != null && part.top == 0 && part.page in Reading.bookmarks(doc)) Icon(
                        Icons.Rounded.Bookmark, "Bookmarked", Modifier.align(Alignment.TopEnd).padding(end = 14.dp).size(30.dp).graphicsLayer { translationY = -5.dp.toPx() },
                        tint = Color(0xFFE5484D),
                    )
                }
            }
        }
        if (reader.pickedMark == null) reader.picked?.let { Handles(reader, it) }
        val port = rememberScrollPort(list)
        FastScrollbar(port, top = top, bottom = bottom) { i -> p?.parts?.getOrNull(i)?.let { "${it.page + 1} / ${p.pageCount}" } }
    }
}

/** Highlights, found words and the selection, drawn over a page like a marker pen. */
private fun DrawScope.drawMarks(reader: Reader, part: PdfDoc.Part, night: Boolean) {
    val s = size.width / part.w
    // On dark pages "multiply" would vanish, so the marker shines instead.
    val blend = if (night) BlendMode.Screen else BlendMode.Multiply
    fun box(r: android.graphics.RectF, c: Color, grow: Float = 0f) {
        if (r.bottom < part.top || r.top > part.top + part.h) return
        drawRect(c, Offset((r.left - grow) * s, (r.top - part.top - grow) * s), Size((r.width() + 2 * grow) * s, (r.height() + 2 * grow) * s), blendMode = blend)
    }
    val dim = if (night) 0.45f else 0.6f
    for (m in Reading.marks(reader.doc)) if (m.page == part.page) m.rects.forEach { box(it, MARKERS[m.color % MARKERS.size].copy(alpha = dim)) }
    if (reader.found.isNotEmpty()) {
        val now = reader.found.getOrNull(reader.current)
        for (f in reader.found) if (f.page == part.page) f.rects.forEach { box(it, if (f === now) Color(0xFFFF8A00).copy(alpha = 0.75f) else Color(0xFFFFE066).copy(alpha = dim), 1f) }
    }
    reader.picked?.let { k -> if (k.page == part.page) k.rects.forEach { box(it, Color(0xFF5B9BFF).copy(alpha = 0.5f)) } }
}

/** The two drops at the ends of a selection. */
@Composable
private fun Handles(reader: Reader, k: Picked) {
    val start = k.rects.first(); val end = k.rects.last()
    val a = Offset(start.left + 0.5f, start.centerY()); val b = Offset(end.right - 0.5f, end.centerY())
    val now by rememberUpdatedState(a to b)
    Handle({ reader.onScreen(k.page, start.left, start.bottom) }, true) { at -> reader.pageAt(at)?.takeIf { it.first == k.page }?.let { reader.pick(k.page, it.second, now.second) } }
    Handle({ reader.onScreen(k.page, end.right, end.bottom) }, false) { at -> reader.pageAt(at)?.takeIf { it.first == k.page }?.let { reader.pick(k.page, now.first, it.second) } }
}

@Composable
private fun Handle(at: () -> Offset?, left: Boolean, onDrag: (Offset) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val spot by rememberUpdatedState(at)
    val moved by rememberUpdatedState(onDrag)
    val lift = with(LocalDensity.current) { 14.dp.toPx() }
    Box(
        Modifier
            .offset {
                val o = spot() ?: Offset(-1000f, -1000f)
                IntOffset((o.x - 22.dp.toPx() + (if (left) -7 else 7).dp.toPx()).roundToInt(), (o.y - 12.dp.toPx()).roundToInt())
            }
            .size(44.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var pos = spot() ?: return@awaitEachGesture
                    var last = down.position
                    var origin = pos
                    drag(down.id) { c ->
                        // The box itself moves along with the text, so add up where it has gone.
                        val here = spot() ?: pos
                        pos += c.position - last + (here - origin)
                        origin = here; last = c.position
                        c.consume()
                        moved(Offset(pos.x, pos.y - lift))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(20.dp).background(color, if (left) RoundedCornerShape(10.dp, 0.dp, 10.dp, 10.dp) else RoundedCornerShape(0.dp, 10.dp, 10.dp, 10.dp)))
    }
}

@Composable
private fun PasswordPrompt(doc: Doc, top: Dp, problem: String?, checking: Boolean, onUnlock: (String) -> Unit) {
    var text by remember(doc.id) { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val go = { if (text.isNotEmpty() && !checking) onUnlock(text) }
    Column(
        Modifier.fillMaxSize().padding(top = top).imePadding().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        Icon(Icons.Rounded.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("This PDF is locked", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(6.dp))
        Text("Enter its password to read it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            label = { Text("Password") },
            isError = problem != null,
            supportingText = problem?.let { { Text(it) } },
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { go() }),
            trailingIcon = {
                IconButton(onClick = { show = !show }) {
                    Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "Hide password" else "Show password")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = go, enabled = text.isNotEmpty() && !checking, shape = RoundedCornerShape(14.dp)) {
            Text(if (checking) "Unlocking…" else "Unlock")
        }
    }
}

@Composable
fun PdfPage(p: PdfDoc, i: Int, w: Int, baseW: Int) {
    // Show the sharp version if ready, otherwise the base one, never blank once rendered.
    var bmp by remember(p, i) { mutableStateOf<Bitmap?>(p.cached(i, w) ?: p.cached(i, baseW)) }
    LaunchedEffect(p, i, w) {
        if (bmp == null || bmp!!.width != w) {
            if (w != baseW && bmp == null) bmp = p.render(i, baseW)
            if (w != baseW) delay(120) // still pinching: wait for the size to settle
            p.render(i, w)?.let { bmp = it }
        }
    }
    bmp?.let {
        Image(it.asImageBitmap(), null, contentScale = ContentScale.FillBounds, colorFilter = Reading.color.filter(), modifier = Modifier.fillMaxSize())
    }
}
