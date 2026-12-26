package com.harish.vault.ui

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.harish.vault.DOC_TYPES
import com.harish.vault.Library
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.harish.vault.Doc
import com.harish.vault.Hit
import com.harish.vault.Kind
import com.harish.vault.Search
import com.harish.vault.VaultViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private val FILTERS = listOf(null, Kind.PDF, Kind.WORD, Kind.SHEET, Kind.SLIDES, Kind.IMAGE)

@Composable
fun SearchScreen(vm: VaultViewModel, onOpen: (Doc) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var kind by remember { mutableStateOf<Kind?>(null) }
    var folder by remember { mutableStateOf<String?>(null) }
    var type by remember { mutableStateOf<String?>(null) }
    var days by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val prefs = remember { Library.prefs(ctx) }
    var past by remember { mutableStateOf(prefs.getString("searches", "").orEmpty().split('\n').filter { it.isNotBlank() }) }
    fun keep(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        past = (listOf(t) + past.filter { !it.equals(t, true) }).take(8)
        prefs.edit().putString("searches", past.joinToString("\n")).apply()
    }
    var hits by remember { mutableStateOf<List<Hit>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    val port = rememberScrollPort(list)
    val accent = MaterialTheme.colorScheme.primary

    LaunchedEffect(Unit) { delay(480); focus.requestFocus() } // after the slide-in, so the keyboard never fights the animation
    LaunchedEffect(query, kind, folder, type, days, vm.docs) {
        if (query.isNotEmpty()) delay(45)
        hits = withContext(Dispatchers.Default) { Search.run(vm.docs, query, kind, folder, type, if (days == 0) 0 else System.currentTimeMillis() - days * 86_400_000L) }
        list.scrollToItem(0)
    }
    val words = remember(query) { Search.words(query) }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { keyboard?.hide(); onBack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            Row(
                Modifier
                    .weight(1f)
                    .sharedBox("search")
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text("Exam dates, fees, syllabus…", color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); keep(query) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close, "Clear",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp).pressable { query = "" },
                    )
                }
            }
        }
        LazyRow(
            flingBehavior = glideFling(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Pick(folder ?: "Any folder", folder != null, listOf(null to "Any folder") + vm.categories.map { it.name to it.name }) { folder = it }
            }
            item { Pick(type ?: "Any kind", type != null, listOf(null to "Any kind") + DOC_TYPES.map { it to it }) { type = it } }
            item {
                val names = listOf(0 to "Any time", 1 to "Today", 7 to "Last 7 days", 30 to "Last month", 180 to "Last 6 months")
                Pick(names.first { it.first == days }.second, days != 0, names) { days = it }
            }
            items(FILTERS) { k ->
                SoftChip(
                    k?.label ?: "All", kind == k, { kind = k },
                    icon = k?.let(::kindIcon), iconTint = k?.let { kindColor(it) } ?: Color.Unspecified,
                )
            }
        }
        AnimatedContent(
            targetState = query.isNotEmpty() && hits.isEmpty(),
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "results",
        ) { empty ->
            if (empty) {
                Column(Modifier.fillMaxSize().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nothing found", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(6.dp))
                    Text("Try a subject name, a date or fewer words.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Box { LazyColumn(
                    flingBehavior = glideFling(),
                    state = list,
                    contentPadding = PaddingValues(
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (query.isEmpty() && past.isNotEmpty()) {
                        item(key = "past") {
                            Column(Modifier.padding(bottom = 8.dp)) {
                                Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Searched before", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { past = emptyList(); prefs.edit().remove("searches").apply() }) { Text("Clear") }
                                }
                                past.forEach { q ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable { query = q; keyboard?.hide() }.padding(horizontal = 20.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(q, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(start = 14.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (query.isNotEmpty()) {
                        item(key = "count") {
                            Text(
                                "${hits.size} ${if (hits.size == 1) "result" else "results"}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            )
                        }
                    }
                    items(hits, key = { it.doc.id }) { h ->
                        val snip = remember(h, words) {
                            if (h.snippet.isBlank()) null else AnnotatedOrPlain(highlight(h.snippet, words, accent))
                        }
                        DocRow(h.doc, { keyboard?.hide(); keep(query); onOpen(it) },
                            Modifier.padding(horizontal = 16.dp, vertical = 5.dp).then(if (port.held) Modifier else Modifier.animateItem()), snippet = snip)
                    }
                }
                FastScrollbar(port, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 8.dp) }
            }
        }
    }
}

/** A filter chip with a list to choose from. */
@Composable
private fun <T> Pick(label: String, on: Boolean, choices: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SoftChip(label, on, { open = true }, icon = Icons.Rounded.ArrowDropDown, iconTint = MaterialTheme.colorScheme.onSurfaceVariant)
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(16.dp)) {
            choices.forEach { (v, t) -> DropdownMenuItem(text = { Text(t) }, onClick = { open = false; onPick(v) }) }
        }
    }
}

private fun highlight(text: String, words: List<String>, color: androidx.compose.ui.graphics.Color): AnnotatedString {
    if (words.isEmpty()) return AnnotatedString(text)
    val lower = text.lowercase(Locale.ROOT)
    val marks = BooleanArray(text.length)
    for (w in words) {
        var i = lower.indexOf(w)
        while (i >= 0) {
            for (j in i until (i + w.length).coerceAtMost(text.length)) marks[j] = true
            i = lower.indexOf(w, i + w.length)
        }
    }
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val m = marks[i]
            var j = i
            while (j < text.length && marks[j] == m) j++
            if (m) pushStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold))
            append(text, i, j)
            if (m) pop()
            i = j
        }
    }
}
