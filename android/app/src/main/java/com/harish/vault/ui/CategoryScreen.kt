package com.harish.vault.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.harish.vault.DOC_TYPES
import com.harish.vault.Look
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.harish.vault.Doc
import com.harish.vault.Favorites
import com.harish.vault.VaultViewModel

private enum class Sort(val label: String) { NEW("Newest"), OLD("Oldest"), AZ("A–Z"), BIG("Largest") }

@Composable
fun CategoryScreen(vm: VaultViewModel, name: String, onOpen: (Doc) -> Unit, onBack: () -> Unit) {
    val docs = remember(vm.docs, name) { vm.docs.filter { it.category == name } }
    val ctx = LocalContext.current
    var sending by remember { mutableStateOf(false) }
    // Files that are only on this phone: the laptop can name and sort them too.
    val waiting = remember(docs) { if (name == "New" && !vm.readerMode) docs.filter { !it.inLibrary } else emptyList() }
    DocsScreen(name, docs, onOpen, onBack, extra = if (waiting.isEmpty()) null else ({
        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
            Text("${waiting.size} of these are only on your phone", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Send them to your laptop and Claude names them and puts them in the right folder. The originals stay where they are.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
            Button(
                onClick = { sending = true; vm.sendToLaptop(waiting) { n -> sending = false; toast(ctx, "Sent $n files. They move out of New once sorted.") } },
                enabled = !sending, shape = RoundedCornerShape(14.dp),
            ) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (sending) "Sending…" else "Sort with Claude") }
        }
    }))
}

/** Starred documents, from every folder and whatever the home screen is showing. */
@Composable
fun FavoritesScreen(vm: VaultViewModel, onOpen: (Doc) -> Unit, onBack: () -> Unit) {
    val docs by remember { derivedStateOf { Favorites.of(vm.allDocs) } }
    DocsScreen("Favorites", docs, onOpen, onBack, date = Favorites::since) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No favorites yet", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(8.dp))
            Text(
                "Open a document and tap the star at the top, or hold your finger on any document and choose \"Add to favorites\".",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DocsScreen(
    name: String, all: List<Doc>, onOpen: (Doc) -> Unit, onBack: () -> Unit,
    date: (Doc) -> Long = { it.added }, extra: (@Composable () -> Unit)? = null, empty: (@Composable () -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val look = catLook(name)
    var sort by remember { mutableStateOf(Sort.NEW) }
    // Inside a subject: only its question banks, notes, lab work…
    val types = remember(all) { DOC_TYPES.map { t -> t to all.count { it.type == t } }.filter { it.second > 0 } }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    val docs = remember(all, sort, type) {
        val all = if (type == null || types.none { it.first == type }) all else all.filter { it.type == type }
        when (sort) {
            Sort.NEW -> all.sortedByDescending(date)
            Sort.OLD -> all.sortedBy(date)
            Sort.AZ -> all.sortedBy { it.title.lowercase() }
            Sort.BIG -> all.sortedByDescending { it.size }
        }
    }
    val list = rememberLazyGridState()
    val port = rememberScrollPort(list, if (Look.rows) 1 else 2)
    val collapsed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val insets = WindowInsets.systemBars.asPaddingValues()
    val rows = Look.rows
    var selecting by remember { mutableStateOf(false) }
    val ticked = remember { mutableStateMapOf<String, Boolean>() }
    val stop = { selecting = false; ticked.clear() }
    fun tick(d: Doc) { selecting = true; if (ticked.remove(d.id) == null) ticked[d.id] = true }
    if (selecting) BackHandler { stop() }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = list,
            flingBehavior = glideFling(),
            contentPadding = PaddingValues(bottom = insets.calculateBottomPadding() + if (selecting) 150.dp else 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                        .background(look.bg)
                        .padding(top = insets.calculateTopPadding() + 56.dp, start = 20.dp, end = 20.dp, bottom = 22.dp),
                ) {
                    Column {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape).background(look.fg.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(look.icon, null, tint = look.fg, modifier = Modifier.size(28.dp)) }
                        Spacer(Modifier.height(14.dp))
                        Text(name, style = MaterialTheme.typography.headlineLarge, color = look.fg)
                        Text(
                            "${docs.size} ${if (docs.size == 1) "document" else "documents"}",
                            style = MaterialTheme.typography.bodyMedium, color = look.fg.copy(alpha = 0.9f),
                        )
                    }
                }
            }
            if (docs.isEmpty() && empty != null) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { empty() }
            if (extra != null) item(key = "extra", span = { GridItemSpan(maxLineSpan) }) { extra() }
            if (types.size > 1) item(key = "types", span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { SoftChip("All  ${all.size}", type == null, { type = null }) }
                    items(types) { (t, n) -> SoftChip("$t  $n", type == t, { type = if (type == t) null else t }) }
                }
            }
            if (docs.isNotEmpty()) item(key = "sort", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        SoftChip(sort.label, false, { open = true }, icon = Icons.Rounded.SwapVert, iconTint = MaterialTheme.colorScheme.onSurfaceVariant)
                        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp)) {
                            Sort.entries.forEach { s ->
                                DropdownMenuItem(text = { Text(s.label) }, onClick = { sort = s; open = false }, trailingIcon = { if (sort == s) Icon(Icons.Rounded.Check, "Chosen") })
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val c = MaterialTheme.colorScheme.onSurfaceVariant
                    IconButton(onClick = { selecting = true }) { Icon(Icons.Rounded.Checklist, "Select", tint = c) }
                    IconButton(onClick = { Look.chooseRows(ctx, !rows) }) { Icon(if (rows) Icons.Rounded.GridView else Icons.Rounded.ViewAgenda, if (rows) "Show as pages" else "Show as a list", tint = c) }
                }
            }
            if (rows) items(docs, key = { "r" + it.id }, span = { GridItemSpan(maxLineSpan) }) { d ->
                DocRow(d, onOpen, Modifier.padding(horizontal = 16.dp).then(if (port.held) Modifier else Modifier.animateItem()), ticked = if (selecting) d.id in ticked else null, onSelect = { tick(d) })
            } else itemsIndexed(docs, key = { _, d -> d.id }) { i, d ->
                // Outer gutters only; the gap between the two columns comes from horizontalArrangement.
                val pad = if (i % 2 == 0) Modifier.padding(start = 16.dp) else Modifier.padding(end = 16.dp)
                DocGridCard(d, onOpen, if (port.held) pad else pad.animateItem(), ticked = if (selecting) d.id in ticked else null, onSelect = { tick(d) })
            }
        }
        CompactBar(name, collapsed) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                    tint = if (collapsed) MaterialTheme.colorScheme.onBackground else look.fg,
                )
            }
        }
        // Says the date, letter or size where the thumb is.
        val lead = 1 + (if (extra != null) 1 else 0) + (if (types.size > 1) 1 else 0) + 1
        FastScrollbar(port, top = insets.calculateTopPadding() + 56.dp, bottom = insets.calculateBottomPadding() + if (selecting) 140.dp else 12.dp) { i ->
            docs.getOrNull((i - lead).coerceAtLeast(0))?.let { d ->
                when (sort) { Sort.AZ -> d.title.take(1).uppercase(); Sort.BIG -> humanSize(d.size); else -> friendlyDate(date(d)) }
            }
        }
        if (selecting) SelectBar(docs.filter { it.id in ticked }, docs, onAll = { if (ticked.size == docs.size) ticked.clear() else docs.forEach { ticked[it.id] = true } }, onDone = stop)
    }
}
