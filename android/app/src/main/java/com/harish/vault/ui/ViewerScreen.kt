package com.harish.vault.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.os.Build
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresExtension
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.harish.vault.Doc
import com.harish.vault.Favorites
import com.harish.vault.Incoming
import com.harish.vault.Kind
import com.harish.vault.OfficeEngine
import com.harish.vault.SlideClip
import com.harish.vault.SlideMedia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/** A document another app asked Alder to open. */
@Composable
fun OpenedFile(uri: Uri, type: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val result by produceState<Result<Doc>?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { Incoming.load(ctx, uri, type) } }
    }
    val r = result
    val doc = r?.getOrNull()
    if (doc != null) { ViewerScreen(doc, onBack); return }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        if (r == null) CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Couldn't open this file", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onBack, shape = RoundedCornerShape(14.dp)) { Text("Go back") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(doc: Doc, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var info by remember { mutableStateOf(false) }
    val canRebuild = doc.ext in PHONE_REBUILD_EXTS || OfficeEngine.supports(doc)
    val hasLaptopCopy = remember(doc) { doc.exactPdf?.isFile == true && doc.kind != Kind.PDF }
    // Office files without a laptop copy yet (e.g. arrived at college) are rebuilt on the phone right away.
    var onPhone by remember(doc.id) { mutableStateOf(canRebuild && doc.kind != Kind.PDF && !hasLaptopCopy) }
    var rebuildKey by remember(doc.id) { mutableIntStateOf(0) }
    val insets = WindowInsets.systemBars.asPaddingValues()
    val top = insets.calculateTopPadding() + 60.dp
    val bottom = insets.calculateBottomPadding() + 16.dp

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f))) {
        when {
            onPhone -> key(rebuildKey) { PhoneCopyView(doc, top, bottom) }
            doc.exactPdf?.isFile == true -> PdfView(doc, doc.exactPdf, top, bottom)
            doc.kind == Kind.IMAGE -> ImageView(doc, top)
            doc.preview?.isFile == true && doc.preview.name.endsWith(".html") -> HtmlView(doc.preview, top, bottom)
            doc.kind == Kind.TEXT -> PlainTextView(doc, top, bottom)
            doc.text.isNotBlank() -> TextView(doc, top, bottom)
            else -> NoPreview(doc, top)
        }

        if (onPhone && hasLaptopCopy) {
            AssistChip(
                onClick = { onPhone = false },
                label = { Text("Rebuilt on phone · show laptop copy") },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 8.dp),
                colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }

        // Top bar
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.92f))
                .windowInsetsPadding(WindowInsets.statusBars)
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            if (doc.exactPdf?.isFile != true) {
                DocThumb(doc, Modifier.size(28.dp, 36.dp).sharedEl("thumb-${doc.id}"), corner = 6.dp, iconSize = 16.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(
                doc.title, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            val fav = Favorites.has(doc)
            IconButton(onClick = { Favorites.toggle(ctx, doc) }) {
                Icon(
                    if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    if (fav) "Remove from favorites" else "Add to favorites",
                    tint = if (fav) StarColor else MaterialTheme.colorScheme.onBackground,
                )
            }
            IconButton(onClick = { share(ctx, doc) }) { Icon(Icons.Rounded.Share, "Share", tint = MaterialTheme.colorScheme.onBackground) }
            Box {
                var more by remember { mutableStateOf(false) }
                IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onBackground) }
                DropdownMenu(more, { more = false }, shape = RoundedCornerShape(16.dp)) {
                    if (canRebuild) DropdownMenuItem(
                        text = { Text("Rebuild on phone") }, leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null) },
                        onClick = { more = false; onPhone = true; rebuildKey++ },
                    )
                    DropdownMenuItem(
                        text = { Text("Open with…") }, leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
                        onClick = { more = false; openWith(ctx, doc) },
                    )
                    DropdownMenuItem(
                        text = { Text("Details") }, leadingIcon = { Icon(Icons.Rounded.Info, null) },
                        onClick = { more = false; info = true },
                    )
                }
            }
        }
    }

    if (info) {
        ModalBottomSheet(onDismissRequest = { info = false }) {
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
                Text(doc.title, style = MaterialTheme.typography.titleLarge)
                if (doc.summary.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(doc.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(18.dp))
                InfoLine("Renamed", if (doc.claude) "Yes, by Claude" else "Not yet")
                if (doc.original.isNotBlank() && doc.original != doc.file.name) InfoLine("Original name", doc.original)
                InfoLine("Folder", doc.category)
                InfoLine("Came from", doc.source)
                InfoLine("Received", friendlyDate(doc.added))
                InfoLine("Type", "${doc.kind.label} · ${humanSize(doc.size)}")
                InfoLine("File", doc.relPath)
            }
        }
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    Row(Modifier.padding(vertical = 6.dp)) {
        Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
        Text(v, style = MaterialTheme.typography.bodyMedium)
    }
}

// ================================================================== PDF

/** The PDF engine: Android's normal one, or its back-ported twin that knows passwords on Android 12-14. */
private interface Engine {
    val pages: Int
    fun size(i: Int): Pair<Int, Int>
    fun draw(i: Int, b: Bitmap, m: Matrix?)
    fun close()
}

private class NormalEngine(private val r: PdfRenderer) : Engine {
    override val pages get() = r.pageCount
    override fun size(i: Int) = r.openPage(i).use { it.width to it.height }
    override fun draw(i: Int, b: Bitmap, m: Matrix?) = r.openPage(i).use { it.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
    override fun close() = r.close()
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private class PreVEngine(private val r: PdfRendererPreV) : Engine {
    private val params = RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).build()
    override val pages get() = r.pageCount
    override fun size(i: Int) = r.openPage(i).use { it.width to it.height }
    override fun draw(i: Int, b: Bitmap, m: Matrix?) = r.openPage(i).use { it.render(b, null, m, params) }
    override fun close() = r.close()
}

/** Passwords that worked, kept only in memory until the app closes (never written to storage). */
private object PdfPasswords {
    private val worked = LinkedHashSet<String>()
    @Synchronized fun all(): List<String> = worked.toList().asReversed()
    @Synchronized fun add(p: String) { worked.remove(p); worked.add(p) }
}

private class UnlockUnsupported : Exception()

private class PdfDoc private constructor(private val pfd: ParcelFileDescriptor, private val r: Engine) {
    /** What the list shows: a page, or a strip of a very tall one (a long Excel sheet is a single page). */
    private class Part(val page: Int, val top: Int, val w: Int, val h: Int, val pageH: Int)

    private val parts: List<Part> = (0 until r.pages).flatMap { i ->
        val (w, h) = r.size(i)
        val strip = (w * 1.4f).toInt().coerceAtLeast(1)
        if (h <= w * 2.2f) listOf(Part(i, 0, w, h, h))
        else (0 until h step strip).map { Part(i, it, w, minOf(strip, h - it), h) }
    }
    val sizes: List<Pair<Int, Int>> = parts.map { it.w to it.h }

    /** Strips of one page join up without a gap. */
    fun first(i: Int) = parts[i].top == 0
    fun last(i: Int) = parts[i].let { it.top + it.h >= it.pageH }
    private val mutex = Mutex()
    private var closed = false
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(i: Int, w: Int): Bitmap? = cache.get("${i}_$w")

    suspend fun render(i: Int, w: Int): Bitmap? = cache.get("${i}_$w") ?: withContext(Dispatchers.IO) {
        mutex.withLock {
            if (closed) return@withLock null
            cache.get("${i}_$w") ?: run {
                val (pw, ph) = sizes[i]
                val h = (w.toLong() * ph / pw).toInt().coerceAtLeast(1)
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                b.eraseColor(AColor.WHITE)
                val part = parts[i]
                r.draw(part.page, b, if (part.h == part.pageH) null else Matrix().apply {
                    val s = w.toFloat() / part.w
                    setScale(s, s); postTranslate(0f, -part.top * s)
                })
                // Straight into graphics memory from this background thread: no upload hitch while scrolling.
                val hw = b.copy(Bitmap.Config.HARDWARE, false)?.also { b.recycle() } ?: b
                cache.put("${i}_$w", hw)
                hw
            }
        }
    }

    suspend fun close() = mutex.withLock {
        if (!closed) { closed = true; r.close(); pfd.close(); cache.evictAll() }
    }

    companion object {
        /** Throws SecurityException when the PDF is locked and [password] is missing or wrong. */
        fun open(f: File, password: String?): PdfDoc {
            if (password != null) return openWith(f, password).also { PdfPasswords.add(password) }
            try {
                return openWith(f, null)
            } catch (e: SecurityException) {
                // Colleges often reuse one password: try the ones that already worked.
                for (p in PdfPasswords.all()) {
                    try { return openWith(f, p) } catch (_: SecurityException) { }
                }
                throw e
            }
        }

        private fun openWith(f: File, password: String?): PdfDoc {
            val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            var engine: Engine? = null
            try {
                engine = engine(pfd, password)
                return PdfDoc(pfd, engine)
            } catch (e: Throwable) {
                runCatching { engine?.close() }
                runCatching { pfd.close() }
                throw e
            }
        }

        private fun engine(pfd: ParcelFileDescriptor, password: String?): Engine {
            if (password == null) return NormalEngine(PdfRenderer(pfd))
            if (Build.VERSION.SDK_INT >= 35) {
                return NormalEngine(PdfRenderer(pfd, LoadParams.Builder().setPassword(password).build()))
            }
            if (Build.VERSION.SDK_INT >= 31 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13) {
                return PreVEngine(PdfRendererPreV(pfd, LoadParams.Builder().setPassword(password).build()))
            }
            throw UnlockUnsupported()
        }
    }
}

@Composable
private fun PdfView(doc: Doc, file: File, top: Dp, bottom: Dp) {
    var failed by remember { mutableStateOf(false) }
    var password by remember(file) { mutableStateOf<String?>(null) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    var locked by remember(file) { mutableStateOf(false) }
    var checking by remember(file) { mutableStateOf(false) }
    var problem by remember(file) { mutableStateOf<String?>(null) }
    val pdf by produceState<PdfDoc?>(null, file, attempt) {
        val result = withContext(Dispatchers.IO) { runCatching { PdfDoc.open(file, password) } }
        val p = result.getOrNull()
        checking = false
        when (result.exceptionOrNull()) {
            null -> { locked = false; problem = null }
            is SecurityException -> { locked = true; problem = if (password != null) "Wrong password. Try again." else null }
            is UnlockUnsupported -> { locked = true; problem = "This phone's Android version can't unlock PDFs. Use “Open with” instead." }
            else -> failed = true
        }
        password = null
        value = p
        awaitDispose { CoroutineScope(Dispatchers.IO).launch { p?.close() } }
    }
    if (failed) { NoPreview(doc, top); return }
    if (locked) {
        PasswordPrompt(doc, top, problem, checking) { password = it; checking = true; attempt++ }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val sidePad = 10.dp
        val pageWidthPx = with(density) { (maxWidth - sidePad * 2).roundToPx() }
        val viewW = constraints.maxWidth.toFloat()
        val viewH = constraints.maxHeight.toFloat()

        var scale by remember { mutableFloatStateOf(1f) }
        var offX by remember { mutableFloatStateOf(0f) }
        var offY by remember { mutableFloatStateOf(0f) }
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()

        fun clampOffsets() {
            val mx = (scale - 1f) * viewW / 2f
            val my = (scale - 1f) * viewH / 2f
            offX = offX.coerceIn(-mx, mx)
            offY = offY.coerceIn(-my, my)
        }

        // Re-render sharper when zoomed in (in steps, so pinching stays smooth).
        val bucket by remember { derivedStateOf { if (scale > 2.2f) 3f else if (scale > 1.25f) 2f else 1f } }
        val renderW = (pageWidthPx * bucket).toInt().coerceAtMost(4096)

        val p = pdf
        // Videos and GIFs of a PowerPoint, played on top of its still PDF copy.
        val clips by produceState(emptyMap<Int, List<SlideClip>>(), p) {
            value = if (p == null || doc.ext != "pptx") emptyMap() else withContext(Dispatchers.IO) {
                runCatching { SlideMedia.find(doc.file, p.sizes.size) }.getOrDefault(emptyMap())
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
                val atTop = !list.canScrollBackward
                val atEnd = !list.canScrollForward
                val done = when {
                    atTop -> 0f
                    atEnd -> 1f
                    else -> (first.index.toFloat() / (total - shown.size + 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                }
                val line = info.viewportStartOffset + with(density) { top.toPx() } +
                    done * (viewH - with(density) { (top + bottom).toPx() })
                shown.minByOrNull { abs(it.offset + it.size / 2f - line) }?.index ?: -1
            }.collect { focus.page = it }
        }
        LazyColumn(
            flingBehavior = glideFling(),
            state = list,
            contentPadding = PaddingValues(top = top, bottom = bottom, start = sidePad, end = sidePad),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { _ ->
                        scope.launch {
                            val target = if (scale > 1.1f) 1f else 2.5f
                            animate(scale, target, animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f)) { v, _ ->
                                scale = v; clampOffsets()
                            }
                        }
                    })
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val fingers = ev.changes.count { it.pressed }
                            fingers2 = fingers >= 2
                            if (fingers >= 2 || scale > 1.01f) {
                                val zoom = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                offX += pan.x
                                val wantY = offY + pan.y
                                val my = (scale - 1f) * viewH / 2f
                                val clampedY = wantY.coerceIn(-my, my)
                                val overflow = wantY - clampedY
                                if (overflow != 0f) list.dispatchRawDelta(-overflow / scale)
                                offY = clampedY
                                clampOffsets()
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                        fingers2 = false
                        if (scale < 1.03f) { scale = 1f; offX = 0f; offY = 0f }
                    }
                }
                .graphicsLayer {
                    scaleX = scale; scaleY = scale
                    translationX = offX; translationY = offY
                },
        ) {
            val count = p?.sizes?.size ?: 1
            items(count, key = { it }) { i ->
                val (w, h) = p?.sizes?.getOrNull(i) ?: (1 to 1414)
                val ratio = if (p == null) 0.7071f else w.toFloat() / h
                val f = if (p == null || p.first(i)) 6.dp else 0.dp
                val l = if (p == null || p.last(i)) 6.dp else 0.dp
                val shape = RoundedCornerShape(f, f, l, l)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (l > 0.dp) 10.dp else 0.dp)
                        .aspectRatio(ratio)
                        .then(if (i == 0) Modifier.sharedEl("thumb-${doc.id}") else Modifier)
                        .shadow(if (f > 0.dp && l > 0.dp) 2.dp else 0.dp, shape)
                        .clip(shape)
                        .background(Color.White),
                ) {
                    if (i == 0) DocThumb(doc, Modifier.fillMaxSize(), corner = 0.dp)
                    if (p != null) PdfPage(p, i, renderW, pageWidthPx)
                    clips[i]?.forEach { c -> key(c) { SlideClipView(doc.file, c, focus) } }
                }
            }
        }
        PageIndicator(list, pdf?.sizes?.size ?: 0, bottom)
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
private fun PdfPage(p: PdfDoc, i: Int, w: Int, baseW: Int) {
    // Show the sharp version if ready, otherwise the base one, never blank once rendered.
    var bmp by remember(p, i) { mutableStateOf(p.cached(i, w) ?: p.cached(i, baseW)) }
    LaunchedEffect(p, i, w) {
        if (bmp == null || bmp!!.width != w) {
            if (w != baseW && bmp == null) bmp = p.render(i, baseW)
            if (w != baseW) delay(120) // still pinching: wait for the size to settle
            p.render(i, w)?.let { bmp = it }
        }
    }
    bmp?.let {
        Image(it.asImageBitmap(), null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun BoxScope.PageIndicator(list: LazyListState, total: Int, bottom: Dp) {
    if (total <= 1) return
    val page by remember { derivedStateOf { if (!list.canScrollForward && list.canScrollBackward) total else (list.firstVisibleItemIndex + 1).coerceAtMost(total) } }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(page, list.isScrollInProgress) {
        visible = true
        if (!list.isScrollInProgress) { delay(1400); visible = false }
    }
    AnimatedVisibility(
        visible, enter = fadeIn(), exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 8.dp),
    ) {
        Text(
            "$page / $total",
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

// ================================================================== other kinds

@Composable
private fun ImageView(doc: Doc, top: Dp) {
    val bmp by produceState<Bitmap?>(null, doc.file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(doc.file.path, o)
                var s = 1
                while (o.outWidth / (s * 2) >= 2400) s *= 2
                BitmapFactory.decodeFile(doc.file.path, BitmapFactory.Options().apply { inSampleSize = s })
            }.getOrNull()
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Box(
        Modifier.fillMaxSize().padding(top = top)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        scale = (scale * ev.calculateZoom()).coerceIn(1f, 6f)
                        off = if (scale > 1f) off + ev.calculatePan() else androidx.compose.ui.geometry.Offset.Zero
                    } while (ev.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b == null) DocThumb(doc, Modifier.fillMaxWidth(0.8f).aspectRatio(0.75f))
        else Image(
            b.asImageBitmap(), null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = off.x; translationY = off.y
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlView(file: File, top: Dp, bottom: Dp) {
    AndroidView(
        factory = { c ->
            WebView(c).apply {
                settings.allowFileAccess = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.loadWithOverviewMode = false
                setBackgroundColor(AColor.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                loadUrl("file://${file.absolutePath}")
            }
        },
        modifier = Modifier.fillMaxSize().padding(top = top),
    )
}

/** The phone's own exact copy (LibreOffice engine); the simple web rebuild only if that isn't possible. */
@Composable
private fun PhoneCopyView(doc: Doc, top: Dp, bottom: Dp) {
    if (!OfficeEngine.supports(doc)) { PhoneRebuildView(doc, top, bottom); return }
    val ctx = LocalContext.current
    val result by produceState<Result<File?>?>(null, doc.file) { value = Result.success(OfficeEngine.pdf(ctx, doc)) }
    val r = result
    val pdf = r?.getOrNull()
    when {
        r == null -> Column(
            Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            Spacer(Modifier.height(12.dp))
            Text("Preparing document…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        pdf != null -> PdfView(doc, pdf, top, bottom)
        doc.ext in PHONE_REBUILD_EXTS -> PhoneRebuildView(doc, top, bottom)
        else -> NoPreview(doc, top)
    }
}

/** Office files the phone can rebuild by itself (Word, Excel, PowerPoint). */
val PHONE_REBUILD_EXTS = setOf("docx", "xlsx", "xlsm", "xls", "ods", "csv", "pptx")

/**
 * Rebuilds a Word/Excel/PowerPoint file on the phone: a WebView runs document libraries bundled in the
 * app (docx-preview, SheetJS, pptx-preview). The file is fed by the app itself; every other address is
 * refused, so nothing ever leaves the phone.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PhoneRebuildView(doc: Doc, top: Dp, bottom: Dp) {
    var loading by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = false
                    setBackgroundColor(AColor.parseColor("#232A2E"))
                    addJavascriptInterface(object {
                        @android.webkit.JavascriptInterface
                        fun done(ok: Boolean) { post { loading = false } }
                    }, "Vault")
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView, request: android.webkit.WebResourceRequest,
                        ): android.webkit.WebResourceResponse {
                            val u = request.url
                            val path = u.path ?: ""
                            fun resp(mime: String, data: java.io.InputStream) =
                                android.webkit.WebResourceResponse(mime, "utf-8", data)
                            if (u.host == "vault.local") {
                                if (path == "/doc") return resp("application/octet-stream", doc.file.inputStream().buffered())
                                if (path.startsWith("/render/") && !path.contains("..")) {
                                    val name = path.removePrefix("/")
                                    val mime = if (name.endsWith(".html")) "text/html" else "application/javascript"
                                    runCatching { return resp(mime, c.assets.open(name)) }
                                }
                            }
                            return android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                        }
                    }
                    loadUrl("https://vault.local/render/render.html?ext=${doc.ext}")
                }
            },
            onRelease = { it.destroy() },
            modifier = Modifier.fillMaxSize().padding(top = top),
        )
        if (loading) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                Spacer(Modifier.height(12.dp))
                Text("Rebuilding on your phone…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TextView(doc: Doc, top: Dp, bottom: Dp) {
    val paras = remember(doc) { doc.text.split(Regex("\n{2,}")).filter { it.isNotBlank() } }
    LazyColumn(
            flingBehavior = glideFling(),
        contentPadding = PaddingValues(top = top + 8.dp, bottom = bottom, start = 20.dp, end = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Text preview · open the original for full formatting", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(paras.size) { i -> Text(paras[i].trim(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground) }
    }
}

/** A .txt file, read from the file itself (line by line, so long ones scroll smoothly). */
@Composable
private fun PlainTextView(doc: Doc, top: Dp, bottom: Dp) {
    val lines by produceState<List<String>?>(null, doc.file) {
        value = withContext(Dispatchers.IO) {
            runCatching { doc.file.bufferedReader().useLines { it.take(50_000).toList() } }.getOrDefault(emptyList())
        }
    }
    val l = lines ?: return
    if (l.all { it.isBlank() }) { NoPreview(doc, top); return }
    LazyColumn(
        flingBehavior = glideFling(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = top + 8.dp, bottom = bottom, start = 20.dp, end = 20.dp),
    ) {
        items(l.size) { i -> Text(l[i], style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground) }
    }
}

@Composable
private fun NoPreview(doc: Doc, top: Dp) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(top = top, start = 40.dp, end = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        DocThumb(doc, Modifier.size(120.dp, 156.dp), corner = 18.dp, iconSize = 44.dp)
        Spacer(Modifier.height(20.dp))
        Text("No preview for this file yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text("Alder can't show this one by itself. You can open it in another app.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Button(onClick = { openWith(ctx, doc) }, shape = RoundedCornerShape(14.dp)) { Text("Open with…") }
    }
}
