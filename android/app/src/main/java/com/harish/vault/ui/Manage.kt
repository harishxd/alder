package com.harish.vault.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.harish.vault.Bin
import com.harish.vault.CATEGORY_ORDER
import com.harish.vault.Doc
import com.harish.vault.Favorites
import com.harish.vault.VaultViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The library, for menus deep inside a screen; null for a file opened from another app. */
val LocalVault = staticCompositionLocalOf<VaultViewModel?> { null }

private fun files(n: Int) = if (n == 1) "1 file" else "$n files"

@Composable
fun RenameDialog(doc: Doc, done: () -> Unit) {
    val vm = LocalVault.current ?: return
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(TextFieldValue(doc.title, TextRange(doc.title.length))) }
    val go = {
        val t = text.text.trim()
        done()
        if (t.isNotEmpty() && t != doc.title) vm.rename(doc, t) { toast(ctx, if (it == 1) "Renamed" else "Couldn't rename this file") }
    }
    AlertDialog(
        onDismissRequest = done, title = { Text("Rename") },
        text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), maxLines = 4) },
        confirmButton = { TextButton(onClick = go, enabled = text.text.isNotBlank()) { Text("Rename") } },
        dismissButton = { TextButton(onClick = done) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoveSheet(docs: List<Doc>, done: (Boolean) -> Unit) {
    val vm = LocalVault.current ?: return
    val ctx = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var newName by remember { mutableStateOf<String?>(null) }
    val folders = remember(vm.allDocs) {
        (CATEGORY_ORDER.drop(1) + vm.allDocs.map { it.category }.distinct().sorted()).distinct() - "New" - "College stuff"
    }
    val go: (String) -> Unit = { f ->
        vm.move(docs.filter { it.category != f }, f) { n -> toast(ctx, if (n > 0) "Moved ${files(n)} to $f" else "Already in $f") }
        done(true)
    }
    ModalBottomSheet(onDismissRequest = { done(false) }, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text("Move ${files(docs.size)} to", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            folders.forEach { f ->
                val look = catLook(f)
                Row(Modifier.fillMaxWidth().clickable { go(f) }.padding(horizontal = 24.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).background(look.bg, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(look.icon, null, Modifier.size(21.dp), tint = look.fg) }
                    Text(f, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp))
                }
            }
            Row(Modifier.fillMaxWidth().clickable { newName = "" }.padding(horizontal = 24.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.CreateNewFolder, null, tint = MaterialTheme.colorScheme.primary) }
                Text("New folder", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
    newName?.let { n ->
        val clean = n.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "").trim().trimStart('_', '.').take(40)
        AlertDialog(
            onDismissRequest = { newName = null }, title = { Text("New folder") },
            text = { OutlinedTextField(n, { newName = it }, singleLine = true, label = { Text("Name, e.g. Physics") }) },
            confirmButton = { TextButton(onClick = { newName = null; go(clean) }, enabled = clean.isNotEmpty()) { Text("Move here") } },
            dismissButton = { TextButton(onClick = { newName = null }) { Text("Cancel") } },
        )
    }
}

/** Bins right away: nothing is lost, it can be put back for 30 days. */
fun toBin(vm: VaultViewModel, ctx: android.content.Context, docs: List<Doc>) =
    vm.bin(docs) { n -> toast(ctx, if (n > 0) "Moved ${files(n)} to the bin" else "Couldn't move to the bin") }

/** What can be done with the ticked documents. */
@Composable
fun BoxScope.SelectBar(picked: List<Doc>, all: List<Doc>, onAll: () -> Unit, onDone: () -> Unit) {
    val vm = LocalVault.current
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var moving by remember { mutableStateOf(false) }
    val mine = picked.isNotEmpty() && picked.all { it.inLibrary }
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(c.surfaceContainerHighest)
            .clickable(enabled = false) {}.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) { Icon(Icons.Rounded.Close, "Stop selecting", tint = c.onSurface) }
            Text("${picked.size} selected", style = MaterialTheme.typography.titleMedium, color = c.onSurface, modifier = Modifier.weight(1f))
            TextButton(onClick = onAll) { Text(if (picked.size == all.size) "None" else "All") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Act(Icons.Rounded.Share, "Share", picked.isNotEmpty()) { share(ctx, picked) }
            Act(Icons.Rounded.Star, "Favorite", picked.isNotEmpty()) { picked.filter { !Favorites.has(it) }.forEach { Favorites.toggle(ctx, it) }; onDone() }
            Act(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", mine) { moving = true }
            Act(Icons.Rounded.DeleteOutline, "Bin", mine) { vm?.let { toBin(it, ctx, picked) }; onDone() }
        }
    }
    if (moving) MoveSheet(picked) { moved -> moving = false; if (moved) onDone() }
}

@Composable
private fun Act(icon: ImageVector, text: String, on: Boolean, onClick: () -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 1f else 0.38f)
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = on, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = tint)
        Text(text, style = MaterialTheme.typography.labelMedium, color = tint, modifier = Modifier.padding(top = 4.dp))
    }
}

/** A plain page with a back arrow and a big title. */
@Composable
private fun Page(title: String, about: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
        IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.onBackground) }
        Text(title, style = MaterialTheme.typography.headlineLarge, color = c.primary, modifier = Modifier.padding(horizontal = 20.dp))
        Text(about, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 12.dp))
        content()
    }
}

@Composable
private fun ColumnScope.Nothing(text: String) = Text(
    text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(40.dp),
)

@Composable
fun BinScreen(vm: VaultViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Bin.Item>?>(null) }
    var asks by remember { mutableStateOf<List<Bin.Item>?>(null) }
    LaunchedEffect(vm.allDocs) { items = withContext(Dispatchers.IO) { Bin.items() } }
    Page("Bin", "Files stay here for ${Bin.DAYS} days, then they are deleted for good.", onBack) {
        val list = items ?: return@Page
        if (list.isEmpty()) { Nothing("The bin is empty"); return@Page }
        val state = rememberLazyListState()
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp), flingBehavior = glideFling()) {
                items(list, key = { it.file.name }) { i ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceContainer).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(i.title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val left = Bin.DAYS - ((System.currentTimeMillis() - i.at) / 86_400_000L).toInt()
                            Text("${humanSize(i.file.length())} · $left days left", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.restore(listOf(i)) { n -> toast(ctx, if (n == 1) "Put back" else "Couldn't put it back") } }) { Icon(Icons.Rounded.RestoreFromTrash, "Put back", tint = c.primary) }
                        IconButton(onClick = { asks = listOf(i) }) { Icon(Icons.Rounded.DeleteForever, "Delete for good", tint = c.error) }
                    }
                }
            }
            FastScrollbar(rememberScrollPort(state))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp).windowInsetsPadding(WindowInsets.navigationBars), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { vm.restore(list) { n -> toast(ctx, "Put back ${files(n)}") } }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Put all back") }
            OutlinedButton(onClick = { asks = list }, Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Empty bin") }
        }
    }
    asks?.let { gone ->
        AlertDialog(
            onDismissRequest = { asks = null }, title = { Text("Delete ${files(gone.size)} for good?") }, text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { asks = null; scope.launch { items = withContext(Dispatchers.IO) { Bin.erase(gone); Bin.items() } } }) { Text("Delete", color = c.error) }
            },
            dismissButton = { TextButton(onClick = { asks = null }) { Text("Cancel") } },
        )
    }
}

/** Documents that say exactly the same, oldest first. */
private fun sameText(docs: List<Doc>): List<List<Doc>> =
    docs.filter { it.inLibrary && it.textL.length > 300 }.groupBy { Triple(it.kind, it.textL.length, it.textL.hashCode()) }.values
        .filter { it.size > 1 }.map { g -> g.sortedBy { it.added } }.sortedByDescending { g -> g.drop(1).sumOf { it.size } }

@Composable
fun CleanScreen(vm: VaultViewModel, onOpen: (Doc) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    var groups by remember { mutableStateOf<List<List<Doc>>?>(null) }
    val ticked = remember { mutableStateMapOf<String, Doc>() }
    LaunchedEffect(vm.allDocs) {
        groups = withContext(Dispatchers.Default) { sameText(vm.allDocs) }
        ticked.keys.retainAll(groups!!.flatten().map { it.id }.toSet())
    }
    Page("Clean up", "Documents with exactly the same text. Tick the copies you don't need; they go to the bin, so nothing is lost.", onBack) {
        val list = groups ?: return@Page
        if (list.isEmpty()) { Nothing("No duplicates. Everything is tidy."); return@Page }
        val state = rememberLazyListState()
        Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val extra = remember(list) { list.flatMap { it.drop(1) }.filter { !Favorites.has(it) } }
            SoftChip("Tick all ${extra.size} copies", ticked.size == extra.size, { if (ticked.size == extra.size) ticked.clear() else extra.forEach { ticked[it.id] = it } })
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(16.dp, 4.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = glideFling()) {
                items(list, key = { it[0].id }) { g ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceContainer).padding(vertical = 6.dp)) {
                        g.forEachIndexed { k, d ->
                            Row(Modifier.fillMaxWidth().clickable { onOpen(d) }.padding(start = 12.dp, end = 4.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                DocThumb(d, Modifier.size(40.dp, 52.dp), corner = 8.dp, iconSize = 18.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(d.title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${d.category} · ${friendlyDate(d.added)} · ${humanSize(d.size)}", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                }
                                if (k == 0) Text("Oldest", style = MaterialTheme.typography.labelMedium, color = c.primary)
                                Checkbox(d.id in ticked, { on -> if (on) ticked[d.id] = d else ticked.remove(d.id) })
                            }
                        }
                    }
                }
            }
            FastScrollbar(rememberScrollPort(state))
        }
        // Never lets every copy of a document go.
        val whole = list.any { g -> g.all { it.id in ticked } }
        if (ticked.isNotEmpty()) Button(
            onClick = { toBin(vm, ctx, ticked.values.toList()); ticked.clear() }, enabled = !whole, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(16.dp).windowInsetsPadding(WindowInsets.navigationBars).height(50.dp),
        ) { Text(if (whole) "Keep at least one of each" else "Move ${files(ticked.size)} to the bin · ${humanSize(ticked.values.sumOf { it.size })}") }
    }
}

val Danger: Color @Composable get() = MaterialTheme.colorScheme.error
