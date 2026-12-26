package com.harish.vault.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harish.vault.GOOGLE
import com.harish.vault.PageColor
import com.harish.vault.ReadAloud
import com.harish.vault.Reading
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The floating bar of a PDF: tools, or what can be done with the selected text, or the voice. */
@Composable
fun BoxScope.ReaderBar(reader: Reader, voice: ReadAloud, bottom: Dp) {
    val ctx = LocalContext.current
    val pdf = reader.pdf ?: return
    val c = MaterialTheme.colorScheme
    val picked = reader.picked
    if (picked != null) BackHandler { reader.unpick() }

    LaunchedEffect(reader.resumed) { if (reader.resumed != null) { delay(4500); reader.resumed = null } }
    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom), horizontalAlignment = Alignment.CenterHorizontally) {
        val scope = rememberCoroutineScope()
        AnimatedVisibility(reader.resumed != null && picked == null, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.padding(bottom = 10.dp).pill().padding(start = 18.dp, end = 6.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Continued on page ${(reader.resumed ?: 0) + 1}", style = MaterialTheme.typography.labelLarge, color = c.onSurface)
                TextButton(onClick = { reader.resumed = null; scope.launch { reader.go(0) } }) { Text("Start over") }
            }
        }
        // Small page number while the bars are hidden.
        val moving by remember { derivedStateOf { reader.list.isScrollInProgress } }
        AnimatedVisibility(!reader.bars && moving && picked == null && !voice.on && pdf.pageCount > 1, enter = fadeIn(), exit = fadeOut()) {
            Text(
                "${reader.page + 1} / ${pdf.pageCount}", style = MaterialTheme.typography.labelLarge, color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
        when {
            picked != null -> PickedBar(reader, picked, voice)
            voice.on -> VoiceBar(voice)
            else -> AnimatedVisibility(
                reader.bars && !reader.finding, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 },
            ) {
                Row(Modifier.pill().height(58.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tool(Icons.Rounded.Search, "Find in document") { reader.finding = true }
                    Tool(Icons.Rounded.GridView, "All pages") { reader.pages = true }
                    Text(
                        "${reader.page + 1} / ${pdf.pageCount}", style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1,
                        modifier = Modifier.pressable { reader.asksPage = true }.semantics { contentDescription = "Go to page" }
                            .clip(RoundedCornerShape(50)).background(c.surfaceContainerHighest).padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                    val here = reader.page
                    val marked = here in Reading.bookmarks(reader.doc)
                    Tool(if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (marked) "Remove bookmark" else "Bookmark this page", if (marked) Color(0xFFE5484D) else null) {
                        Reading.toggleBookmark(ctx, reader.doc, here)
                    }
                    ColorTool()
                    Tool(Icons.Rounded.Headphones, "Read aloud") {
                        voice.start(here, pdf.pageCount, reader::spoken) { p -> scope.launch { reader.go(p) } }
                    }
                }
            }
        }
    }
    voice.problem?.let { Toast(it) { voice.problem = null } }
    if (voice.noVoice) {
        val off = voice.voiceOn() == false
        AlertDialog(
            onDismissRequest = { voice.noVoice = false }, title = { Text("A voice is needed") },
            text = {
                Text(
                    if (off) "Google's voice app, “Speech Recognition & Synthesis”, is switched off on this phone. Tap Open, then Enable, and come back."
                    else "Install Google's free voice app, “Speech Recognition & Synthesis”, to have documents read to you.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    voice.noVoice = false
                    val i = if (off) Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$GOOGLE"))
                    else Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$GOOGLE"))
                    runCatching { ctx.startActivity(i) }
                }) { Text(if (off) "Open" else "Get it") }
            },
            dismissButton = { TextButton(onClick = { voice.noVoice = false }) { Text("Not now") } },
        )
    }
    if (reader.asksPage) PageDialog(reader, pdf.pageCount)
}

@Composable
private fun Modifier.pill() = shadow(10.dp, RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(50))
    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(50))

@Composable
private fun Tool(icon: ImageVector, what: String, tint: Color? = null, onClick: () -> Unit) =
    IconButton(onClick = onClick) { Icon(icon, what, tint = tint ?: MaterialTheme.colorScheme.onSurface) }

@Composable
private fun ColorTool() {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        Tool(Icons.Rounded.Contrast, "Page colour", if (Reading.color != PageColor.NORMAL) MaterialTheme.colorScheme.primary else null) { open = true }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp)) {
            PageColor.entries.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.label) }, onClick = { open = false; Reading.choose(ctx, p) },
                    leadingIcon = { Box(Modifier.size(22.dp).background(p.paper(), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)) },
                    trailingIcon = { if (Reading.color == p) Icon(Icons.Rounded.Check, "Chosen") },
                )
            }
        }
    }
}

/** What to do with the text under the finger: mark it, copy it, look it up… */
@Composable
private fun PickedBar(reader: Reader, k: Picked, voice: ReadAloud) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.padding(horizontal = 16.dp).shadow(10.dp, RoundedCornerShape(24.dp)).background(c.surfaceContainer, RoundedCornerShape(24.dp)).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MARKERS.forEachIndexed { i, m ->
                val chosen = reader.pickedMark?.color == i
                IconButton(onClick = { reader.highlight(ctx, i) }) {
                    Box(
                        Modifier.size(28.dp).background(m, CircleShape).border(if (chosen) 3.dp else 0.dp, if (chosen) c.onSurface else Color.Transparent, CircleShape)
                            .semantics { contentDescription = "Highlight, colour ${i + 1}" },
                    )
                }
            }
            reader.pickedMark?.let { m -> Tool(Icons.Rounded.DeleteOutline, "Remove highlight", c.error) { Reading.unmark(ctx, reader.doc, m); reader.unpick() } }
        }
        Row {
            Labelled(Icons.Rounded.ContentCopy, "Copy") { copy(ctx, k.text); reader.unpick() }
            Labelled(Icons.Rounded.TravelExplore, "Look up") { lookUp(ctx, k.text) }
            Labelled(Icons.Rounded.Search, "Find") { reader.unpick(); reader.finding = true; reader.find(k.text.replace('\n', ' ').take(80)) }
            Labelled(Icons.Rounded.VolumeUp, "Listen") { reader.unpick(); voice.say(k.text) }
            Labelled(Icons.Rounded.Share, "Share") { shareText(ctx, k.text) }
        }
    }
}

@Composable
private fun Labelled(icon: ImageVector, text: String, onClick: () -> Unit) = Column(
    Modifier.pressable(onClick = onClick).widthIn(min = 62.dp).padding(horizontal = 6.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(4.dp))
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun VoiceBar(v: ReadAloud) {
    Row(Modifier.pill().height(58.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.Rounded.SkipPrevious, "Page before") { v.skip(-1) }
        Tool(if (v.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (v.paused) "Go on" else "Pause", MaterialTheme.colorScheme.primary) { if (v.paused) v.resume() else v.pause() }
        Tool(Icons.Rounded.SkipNext, "Next page") { v.skip(1) }
        TextButton(onClick = v::faster) { Text("${if (v.speed % 1f == 0f) v.speed.toInt().toString() else v.speed.toString()}×") }
        Tool(Icons.Rounded.Close, "Stop") { v.stop() }
    }
}

@Composable
private fun PageDialog(reader: Reader, count: Int) {
    var text by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val n = text.toIntOrNull()
    val ok = n != null && n in 1..count
    val go = { if (ok) { reader.asksPage = false; scope.launch { reader.go(n!! - 1) } } }
    LaunchedEffect(Unit) { delay(120); runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = { reader.asksPage = false },
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(
                text, { text = it.filter(Char::isDigit).take(5) }, singleLine = true, label = { Text("1 to $count") }, isError = text.isNotEmpty() && !ok,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go() }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = go, enabled = ok) { Text("Go") } },
        dismissButton = { TextButton(onClick = { reader.asksPage = false }) { Text("Cancel") } },
    )
}

/** Takes the place of the title bar while searching inside the document. */
@Composable
fun FindBar(reader: Reader) {
    val c = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler { reader.stopFinding() }
    LaunchedEffect(Unit) { if (reader.query.isEmpty()) { delay(60); runCatching { focus.requestFocus() } } }
    Row(
        Modifier.fillMaxWidth().background(c.background.copy(alpha = 0.97f)).windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { keyboard?.hide(); reader.stopFinding() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close search", tint = c.onBackground) }
        Box(Modifier.weight(1f)) {
            if (reader.query.isEmpty()) Text("Find in this document", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
            BasicTextField(
                reader.query, reader::find, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onBackground), cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); reader.step(1) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        val status = when {
            reader.query.trim().length < 2 -> ""
            reader.found.isNotEmpty() -> "${reader.current + 1} of ${reader.found.size}"
            reader.searching -> "…"
            else -> "None"
        }
        Text(status, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        IconButton(onClick = { keyboard?.hide(); reader.step(-1) }, enabled = reader.found.isNotEmpty()) { Icon(Icons.Rounded.KeyboardArrowUp, "Previous", tint = c.onBackground) }
        IconButton(onClick = { keyboard?.hide(); reader.step(1) }, enabled = reader.found.isNotEmpty()) { Icon(Icons.Rounded.KeyboardArrowDown, "Next", tint = c.onBackground) }
    }
}

private enum class PageTab(val label: String) { PAGES("Pages"), BOOKMARKS("Bookmarks"), MARKS("Highlights") }

/** All pages at a glance, plus bookmarks and highlights. */
@Composable
fun PagesOverview(reader: Reader) {
    val pdf = reader.pdf ?: return
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(PageTab.PAGES) }
    val bookmarks = Reading.bookmarks(reader.doc).filter { it < pdf.pageCount }
    val marks = Reading.marks(reader.doc)
    val open: (Int, Float) -> Unit = { p, y -> reader.pages = false; scope.launch { reader.go(p, y) } }
    BackHandler { reader.pages = false }
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.height(56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { reader.pages = false }) { Icon(Icons.Rounded.Close, "Close", tint = c.onBackground) }
            Text(reader.doc.title, style = MaterialTheme.typography.titleMedium, color = c.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 16.dp))
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PageTab.entries.forEach { t ->
                val n = when (t) { PageTab.PAGES -> pdf.pageCount; PageTab.BOOKMARKS -> bookmarks.size; PageTab.MARKS -> marks.size }
                SoftChip("${t.label}  $n", tab == t, { tab = t })
            }
        }
        val end = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 20.dp
        if (tab == PageTab.MARKS) {
            if (marks.isEmpty()) Hint("Hold your finger on a word, then pick a colour to highlight it.")
            val list = rememberLazyListState()
            Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(16.dp, 6.dp, 16.dp, end), verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = glideFling()) {
                    items(marks) { m ->
                        Row(
                            Modifier.fillMaxWidth().pressable(scaleTo = 0.98f) { open(m.page, m.rects.firstOrNull()?.top ?: 0f) }.clip(RoundedCornerShape(16.dp)).background(c.surfaceContainer)
                                .padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(14.dp).background(MARKERS[m.color % MARKERS.size], CircleShape))
                            Column(Modifier.weight(1f).padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
                                Text(m.text, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                Text("Page ${m.page + 1}", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                            }
                            IconButton(onClick = { Reading.unmark(ctx, reader.doc, m) }) { Icon(Icons.Rounded.DeleteOutline, "Remove highlight", tint = c.onSurfaceVariant) }
                        }
                    }
                }
                FastScrollbar(rememberScrollPort(list))
            }
            if (marks.isNotEmpty()) Button(
                onClick = { shareText(ctx, marks.joinToString("\n\n", "${reader.doc.title}\n\n") { "• ${it.text} (page ${it.page + 1})" }) },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = end), shape = RoundedCornerShape(14.dp),
            ) { Text("Share all highlights") }
        } else key(tab) {
            val pages = if (tab == PageTab.PAGES) (0 until pdf.pageCount).toList() else bookmarks
            if (pages.isEmpty()) Hint("Tap the bookmark while reading to keep a page here.")
            val grid = rememberLazyGridState(if (tab == PageTab.PAGES) (reader.page - 3).coerceAtLeast(0) else 0)
            val w = with(LocalDensity.current) { 104.dp.roundToPx() }
            Box(Modifier.weight(1f)) {
                LazyVerticalGrid(
                    GridCells.Fixed(3), Modifier.fillMaxSize(), grid, PaddingValues(16.dp, 6.dp, 16.dp, end), flingBehavior = glideFling(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(pages.size, key = { pages[it] }) { k ->
                        val i = pages[k]
                        val here = i == reader.page
                        Column(Modifier.pressable { open(i, 0f) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).background(Reading.color.paper())
                                    .border(if (here) 3.dp else 1.dp, if (here) c.primary else c.outlineVariant, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val part = pdf.parts[pdf.partOf(i)]
                                Box(Modifier.fillMaxWidth().aspectRatio(part.w.toFloat() / part.h)) { PdfPage(pdf, pdf.partOf(i), w, w) }
                                if (i in bookmarks) Icon(Icons.Rounded.Bookmark, "Bookmarked", Modifier.align(Alignment.TopEnd).size(24.dp), tint = Color(0xFFE5484D))
                            }
                            Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = if (here) c.primary else c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                FastScrollbar(rememberScrollPort(grid, 3)) { pages.getOrNull(it)?.let { p -> "${p + 1}" } }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(
    text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
)

@Composable
fun Toast(text: String, done: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(text) { android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show(); done() }
}

private fun copy(ctx: Context, text: String) = ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Alder", text))

private fun lookUp(ctx: Context, text: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(text.replace('\n', ' ').take(200))))) }
}

fun shareText(ctx: Context, text: String) =
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
