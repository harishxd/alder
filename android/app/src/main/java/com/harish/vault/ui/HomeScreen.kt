package com.harish.vault.ui

import com.harish.vault.Reading
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.harish.vault.CategoryInfo
import com.harish.vault.Look
import com.harish.vault.Mode
import com.harish.vault.Show
import com.harish.vault.Style
import com.harish.vault.Doc
import com.harish.vault.VaultViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: VaultViewModel,
    onOpen: (Doc) -> Unit,
    onCategory: (String) -> Unit,
    onSearch: () -> Unit,
    onFavorites: () -> Unit,
    onThemes: () -> Unit,
    onSettings: () -> Unit,
    onClean: () -> Unit,
    onBin: () -> Unit,
    onScan: () -> Unit,
) {
    val list = rememberLazyListState()
    val port = rememberScrollPort(list)
    val collapsed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120 } }
    var opened by rememberSaveable { mutableStateOf(false) }
    // Newest first, or what was opened last; the order holds still while the row is on screen.
    val recent = remember(vm.docs, opened, if (opened) Reading.places.size else 0) { if (opened) Reading.opened(vm.docs, 24) else vm.docs.take(24) }
    val row = rememberLazyListState()

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(isRefreshing = vm.loading && vm.loaded, onRefresh = { vm.refresh() }) {
            LazyColumn(
            flingBehavior = glideFling(),
                state = list,
                contentPadding = WindowInsets.systemBars.asPaddingValues().let {
                    PaddingValues(top = it.calculateTopPadding() + 8.dp, bottom = it.calculateBottomPadding() + 32.dp)
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "title") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Alder", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                if (vm.loaded) "${vm.docs.size} documents" else "Loading…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DarkButton()
                        HomeMenu(vm.readerMode, onScan, onFavorites, onClean, onBin, onThemes, onSettings)
                    }
                }
                item(key = "search") {
                    SearchPill(onSearch, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp))
                }
                if (!vm.readerMode) item(key = "show") {
                    LazyRow(
            flingBehavior = glideFling(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 14.dp),
                    ) {
                        items(Show.entries, key = { it.name }) { s ->
                            SoftChip(
                                "${s.label}  ${vm.counts[s] ?: 0}", vm.show == s, { vm.choose(s) },
                                icon = if (s == Show.CLAUDE) Icons.Rounded.AutoAwesome else null, iconTint = ClaudeColor,
                            )
                        }
                    }
                }
                if (recent.isNotEmpty() || opened) {
                    item(key = "recent-title") {
                        SectionTitle("Recent", Modifier.padding(top = 4.dp, bottom = 12.dp)) {
                            Switch2("New", "Opened", opened) { opened = it }
                        }
                    }
                    item(key = "recent") {
                        LaunchedEffect(opened) { row.scrollToItem(0) }
                        if (recent.isEmpty()) Text(
                            "Documents you open will show here.", style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                        ) else LazyRow(
                            state = row,
            flingBehavior = glideFling(),
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(recent, key = { it.id }) { d -> DocCard(d, onOpen, Modifier.animateItem()) }
                        }
                    }
                }
                if (vm.categories.isNotEmpty()) {
                    item(key = "cat-title") { SectionTitle("Folders", Modifier.padding(top = 28.dp, bottom = 12.dp)) }
                    if (Look.style == Style.STACK) {
                        val folders = vm.categories
                        itemsIndexed(folders, key = { _, c -> "stack-${c.name}" }) { i, c ->
                            StackFolder(c, "stack-${c.name}", list, last = i == folders.lastIndex) { onCategory(c.name) }
                        }
                    } else items(vm.categories.chunked(2), key = { r -> r.joinToString { it.name } }) { row ->
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 6.dp).then(if (port.held) Modifier else Modifier.animateItem()),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            row.forEach { c -> CategoryTile(c, Modifier.weight(1f)) { onCategory(c.name) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                if (vm.loaded && vm.docs.isEmpty()) {
                    item(key = "empty") { EmptyState(vm.show, vm.readerMode) }
                }
                item(key = "footer") {
                    Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.Center) { BuiltBy() }
                }
            }
        }
        CompactBar("Alder", collapsed)
        val insets = WindowInsets.systemBars.asPaddingValues()
        FastScrollbar(port, top = insets.calculateTopPadding() + 56.dp, bottom = insets.calculateBottomPadding() + 12.dp)
    }
}

/** Switches between light and dark with one tap. */
@Composable
private fun DarkButton() {
    val ctx = LocalContext.current
    val dark = LocalDark.current
    IconButton(onClick = { Look.choose(ctx, if (dark) Mode.LIGHT else Mode.DARK) }) {
        Crossfade(dark, label = "mode") { d ->
            Icon(
                if (d) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, if (d) "Switch to light" else "Switch to dark",
                Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

/** Two words to choose between, small enough to sit beside a title. */
@Composable
private fun Switch2(a: String, b: String, second: Boolean, onChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.background(c.surfaceContainer, RoundedCornerShape(50)).padding(3.dp)) {
        listOf(a to false, b to true).forEach { (t, v) ->
            val on = second == v
            Text(
                t, style = MaterialTheme.typography.labelLarge, color = if (on) c.onSecondaryContainer else c.onSurfaceVariant,
                modifier = Modifier.pressable { onChange(v) }.background(if (on) c.secondaryContainer else Color.Transparent, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** The three lines at the top right. */
@Composable
private fun HomeMenu(
    reader: Boolean, onScan: () -> Unit, onFavorites: () -> Unit, onClean: () -> Unit, onBin: () -> Unit, onThemes: () -> Unit, onSettings: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Rounded.Menu, "Menu", Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onBackground)
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp)) {
            MenuLine("Scan a document", Icons.Rounded.DocumentScanner, MaterialTheme.colorScheme.primary) { open = false; onScan() }
            MenuLine("Favorites", Icons.Rounded.Star, StarColor) { open = false; onFavorites() }
            if (!reader) MenuLine("Clean up", Icons.Rounded.CleaningServices, MaterialTheme.colorScheme.secondary) { open = false; onClean() }
            if (!reader) MenuLine("Bin", Icons.Rounded.DeleteOutline, MaterialTheme.colorScheme.onSurfaceVariant) { open = false; onBin() }
            MenuLine("Themes", Icons.Rounded.Palette, MaterialTheme.colorScheme.primary) { open = false; onThemes() }
            MenuLine("Settings", Icons.Rounded.Settings, MaterialTheme.colorScheme.onSurfaceVariant) { open = false; onSettings() }
        }
    }
}

@Composable
private fun MenuLine(text: String, icon: ImageVector, tint: Color, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 28.dp)) },
    leadingIcon = { Icon(icon, null, Modifier.size(24.dp), tint = tint) },
    onClick = onClick, modifier = Modifier.height(54.dp),
)

/** iOS-style small title bar that fades in once the big title scrolls away. */
@Composable
fun CompactBar(title: String, visible: Boolean, leading: (@Composable () -> Unit)? = null) {
    val a by animateFloatAsState(if (visible) 1f else 0f, tween(180), label = "bar")
    if (a == 0f && leading == null) return
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (leading == null) a else 1f }
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.94f * a))
            .windowInsetsPadding(WindowInsets.statusBars)
            .height(52.dp),
    ) {
        leading?.let { Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) { it() } }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 64.dp).graphicsLayer { alpha = a },
        )
    }
}

@Composable
fun SearchPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .sharedBox("search")
            .pressable(scaleTo = 0.98f, onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text("Search inside every document", color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun CategoryTile(c: CategoryInfo, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val look = catLook(c.name)
    Box(
        modifier
            .height(118.dp)
            .pressable(onClick = onClick)
            .sharedBox("cat-${c.name}")
            .clip(RoundedCornerShape(24.dp))
            .background(look.bg)
            .padding(14.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(look.fg.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(look.icon, null, tint = look.fg, modifier = Modifier.size(22.dp)) }
        Text(
            "${c.count}",
            style = MaterialTheme.typography.headlineSmall,
            color = look.fg,
            modifier = Modifier.align(Alignment.TopEnd),
        )
        Text(
            c.name,
            style = MaterialTheme.typography.titleSmall,
            color = look.fg,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart),
        )
    }
}

@Composable
private fun EmptyState(show: Show, reader: Boolean) {
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (show == Show.RAW && !reader) "Everything is renamed" else "No documents yet",
            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (reader) "Documents from WhatsApp and your Downloads show up here." else when (show) {
                Show.CLAUDE -> "Claude on your laptop hasn't renamed any files yet. Tap \"All\" to see every file."
                Show.RAW -> "Claude on your laptop has named and sorted every file."
                Show.ALL -> "Files from WhatsApp and your laptop will appear here once Syncthing brings them in."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun FadeVisible(visible: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) { content() }
