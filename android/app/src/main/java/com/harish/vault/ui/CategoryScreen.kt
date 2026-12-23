package com.harish.vault.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.harish.vault.Doc
import com.harish.vault.Favorites
import com.harish.vault.VaultViewModel

private enum class Sort(val label: String) { NEW("Newest"), OLD("Oldest"), AZ("A–Z") }

@Composable
fun CategoryScreen(vm: VaultViewModel, name: String, onOpen: (Doc) -> Unit, onBack: () -> Unit) {
    val docs = remember(vm.docs, name) { vm.docs.filter { it.category == name } }
    DocsScreen(name, docs, onOpen, onBack)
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
    date: (Doc) -> Long = { it.added }, empty: (@Composable () -> Unit)? = null,
) {
    val look = catLook(name)
    var sort by remember { mutableStateOf(Sort.NEW) }
    val docs = remember(all, sort) {
        when (sort) {
            Sort.NEW -> all.sortedByDescending(date)
            Sort.OLD -> all.sortedBy(date)
            Sort.AZ -> all.sortedBy { it.title.lowercase() }
        }
    }
    val list = rememberLazyGridState()
    val collapsed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val insets = WindowInsets.systemBars.asPaddingValues()

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = list,
            flingBehavior = glideFling(),
            contentPadding = PaddingValues(bottom = insets.calculateBottomPadding() + 24.dp),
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
            if (docs.isNotEmpty()) item(key = "sort", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sort.entries.forEach { s ->
                        SoftChip(s.label, sort == s, { sort = s })
                    }
                }
            }
            itemsIndexed(docs, key = { _, d -> d.id }) { i, d ->
                // Outer gutters only; the gap between the two columns comes from horizontalArrangement.
                val pad = if (i % 2 == 0) Modifier.padding(start = 16.dp) else Modifier.padding(end = 16.dp)
                DocGridCard(d, onOpen, pad.animateItem())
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
    }
}
