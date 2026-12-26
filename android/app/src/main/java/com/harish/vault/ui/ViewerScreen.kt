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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import com.harish.vault.ReadAloud
import com.harish.vault.Reading
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Print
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
    val scope = rememberCoroutineScope()
    val reader = remember(doc.id) { Reader(doc, scope) }
    val voice = remember(doc.id) { ReadAloud(ctx, scope) }
    DisposableEffect(voice) { onDispose { voice.close() } }
    val view = LocalView.current
    DisposableEffect(Reading.keepOn) { view.keepScreenOn = Reading.keepOn; onDispose { view.keepScreenOn = false } }
    val insets = WindowInsets.systemBars.asPaddingValues()
    val top = insets.calculateTopPadding() + 60.dp
    val bottom = insets.calculateBottomPadding() + 16.dp

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f))) {
        when {
            onPhone -> key(rebuildKey) { PhoneCopyView(doc, reader, top, bottom + 70.dp) }
            doc.exactPdf?.isFile == true -> PdfView(doc, doc.exactPdf, reader, top, bottom + 70.dp)
            doc.kind == Kind.IMAGE -> ImageView(doc, top)
            doc.preview?.isFile == true && doc.preview.name.endsWith(".html") -> HtmlView(doc.preview, top, bottom)
            doc.kind == Kind.TEXT -> PlainTextView(doc, top, bottom)
            doc.text.isNotBlank() -> TextView(doc, top, bottom)
            else -> NoPreview(doc, top)
        }

        ReaderBar(reader, voice, bottom)

        // Top bar
        val hide by animateFloatAsState(if (reader.bars || reader.pdf == null) 0f else 1f, tween(220), label = "bars")
        if (reader.finding) FindBar(reader) else Row(
            Modifier
                .graphicsLayer { translationY = -size.height * hide }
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
            IconButton(onClick = { share(ctx, listOf(doc)) }) { Icon(Icons.Rounded.Share, "Share", tint = MaterialTheme.colorScheme.onBackground) }
            Box {
                var more by remember { mutableStateOf(false) }
                IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onBackground) }
                DropdownMenu(more, { more = false }, shape = RoundedCornerShape(16.dp)) {
                    if (canRebuild) DropdownMenuItem(
                        text = { Text("Rebuild on phone") }, leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null) },
                        onClick = { more = false; onPhone = true; rebuildKey++ },
                    )
                    if (onPhone && hasLaptopCopy) DropdownMenuItem(
                        text = { Text("Show laptop copy") }, leadingIcon = { Icon(Icons.Rounded.Computer, null) },
                        onClick = { more = false; onPhone = false },
                    )
                    reader.pdf?.let { pdf ->
                        DropdownMenuItem(
                            text = { Text("Share page as picture") }, leadingIcon = { Icon(Icons.Rounded.Image, null) },
                            onClick = { more = false; scope.launch { sharePage(ctx, doc, pdf, reader.at) } },
                        )
                        val file = if (doc.exactPdf?.isFile == true && !onPhone) doc.exactPdf else null
                        if (file != null && !pdf.locked) DropdownMenuItem(
                            text = { Text("Print") }, leadingIcon = { Icon(Icons.Rounded.Print, null) },
                            onClick = { more = false; printPdf(ctx, doc.title, file) },
                        )
                    }
                    if (doc.file.path.startsWith("/storage")) DropdownMenuItem(
                        text = { Text("Add to home screen") }, leadingIcon = { Icon(Icons.Rounded.AddToHomeScreen, null) },
                        onClick = { more = false; pinToHome(ctx, doc) },
                    )
                    DropdownMenuItem(
                        text = { Text("Keep screen on") }, leadingIcon = { Icon(Icons.Rounded.LightMode, null) },
                        trailingIcon = { if (Reading.keepOn) Icon(Icons.Rounded.Check, "On") },
                        onClick = { more = false; Reading.keepOn(ctx, !Reading.keepOn) },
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

    AnimatedVisibility(reader.pages, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) { PagesOverview(reader) }

    if (info) InfoSheet(doc) { info = false }
}

/** Everything known about a document, and the only place that shows Claude's search keywords. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoSheet(doc: Doc, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text(doc.title, style = MaterialTheme.typography.titleLarge)
            if (doc.summary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(doc.summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(18.dp))
            InfoLine("Renamed", if (doc.claude) "Yes, by Claude" else "Not yet")
            if (doc.original.isNotBlank() && doc.original != doc.file.name) InfoLine("Original name", doc.original)
            InfoLine("Folder", doc.category)
            if (doc.type.isNotBlank()) InfoLine("Kind", doc.type)
            Reading.place(doc)?.let { InfoLine("Read", "Page ${it.page + 1} of ${it.total}") }
            InfoLine("Came from", doc.source)
            InfoLine("Received", friendlyDate(doc.added))
            InfoLine("Type", "${doc.kind.label} · ${humanSize(doc.size)}")
            InfoLine("File", doc.relPath)
            if (doc.keywords.isNotBlank()) {
                Text("Search keywords by Claude", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
                Text(doc.keywords, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun PhoneCopyView(doc: Doc, reader: Reader, top: Dp, bottom: Dp) {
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
        pdf != null -> PdfView(doc, pdf, reader, top, bottom)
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
    val back = MaterialTheme.colorScheme.background.toArgb()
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
                    setBackgroundColor(back)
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
internal fun NoPreview(doc: Doc, top: Dp) {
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
