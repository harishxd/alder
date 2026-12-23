package com.harish.vault.ui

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
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    var hits by remember { mutableStateOf<List<Hit>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    val accent = MaterialTheme.colorScheme.primary

    LaunchedEffect(Unit) { delay(480); focus.requestFocus() } // after the slide-in, so the keyboard never fights the animation
    LaunchedEffect(query, kind, vm.docs) {
        if (query.isNotEmpty()) delay(45)
        hits = withContext(Dispatchers.Default) { Search.run(vm.docs, query, kind) }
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
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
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
                LazyColumn(
            flingBehavior = glideFling(),
                    state = list,
                    contentPadding = PaddingValues(
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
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
                        DocRow(h.doc, { keyboard?.hide(); onOpen(it) },
                            Modifier.padding(horizontal = 16.dp, vertical = 5.dp).animateItem(), snippet = snip)
                    }
                }
            }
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
