package com.harish.vault.ui

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import com.harish.vault.OpenActivity
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.foundation.shape.CircleShape
import com.harish.vault.Reading
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.harish.vault.Doc
import com.harish.vault.Favorites
import com.harish.vault.Thumbs
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------- shared transitions

val LocalShared = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalAnim = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Id of the document being opened: only its thumbnail flies into the viewer. */
val LocalHero = compositionLocalOf<String?> { null }

@Composable
fun Modifier.heroThumb(doc: Doc): Modifier =
    if (LocalHero.current == doc.id) this.sharedEl("thumb-${doc.id}") else this

/** Hero transition: same element flies between screens (thumbnails). */
@Composable
fun Modifier.sharedEl(key: Any): Modifier {
    val s = LocalShared.current ?: return this
    val a = LocalAnim.current ?: return this
    return with(s) {
        this@sharedEl.sharedElement(
            rememberSharedContentState(key), a,
            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 380f) },
        )
    }
}

/** Container transform: a card grows into the next screen's header. */
@Composable
fun Modifier.sharedBox(key: Any): Modifier {
    val s = LocalShared.current ?: return this
    val a = LocalAnim.current ?: return this
    return with(s) {
        this@sharedBox.sharedBounds(
            rememberSharedContentState(key), a,
            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 380f) },
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        )
    }
}

// ------------------------------------------------------------- iPhone-style scrolling

/**
 * Momentum like iOS: after a flick the list keeps gliding and slows down smoothly
 * (iOS "normal" deceleration: speed x 0.998 per ms, about e^-2 per second).
 */
private class GlideFling(private val decay: DecayAnimationSpec<Float>) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (kotlin.math.abs(initialVelocity) <= 1f) return initialVelocity
        var left = initialVelocity
        var last = 0f
        AnimationState(0f, initialVelocity).animateDecay(decay) {
            val delta = value - last
            val used = scrollBy(delta)
            last = value
            left = velocity
            if (kotlin.math.abs(delta - used) > 0.5f) cancelAnimation()
        }
        return left
    }
}

@Composable
fun glideFling(): FlingBehavior = remember {
    // Stops once slower than ~1 px per frame at 60 Hz, so the end of a flick never crawls in visible 1-px steps.
    GlideFling(exponentialDecay(frictionMultiplier = 0.5f, absVelocityThreshold = 70f))
}

// ------------------------------------------------------------- springy press

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressable(
    scaleTo: Float = 0.955f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        if (pressed) scaleTo else 1f,
        spring(dampingRatio = 0.55f, stiffness = if (pressed) 1400f else 500f),
        label = "press",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(
            interactionSource = src, indication = null,
            onLongClick = onLongClick?.let { lc -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); lc() } },
            onClick = onClick,
        )
}

// ------------------------------------------------------------- thumbnails

@Composable
fun DocThumb(doc: Doc, modifier: Modifier = Modifier, corner: Dp = 12.dp, iconSize: Dp = 28.dp, fill: Boolean = false) {
    val ctx = LocalContext.current
    var bmp by remember(doc.relPath) { mutableStateOf(Thumbs.cached(doc)) }
    if (bmp == null && Thumbs.supports(doc)) {
        LaunchedEffect(doc.relPath) { bmp = Thumbs.load(ctx, doc) }
    }
    // Faded in by the drawing layer only, so a thumbnail appearing never rebuilds the item.
    val alreadyCached = remember(doc.relPath) { bmp != null }
    val shown = remember(doc.relPath) { Animatable(if (alreadyCached) 1f else 0f) }
    LaunchedEffect(bmp != null) { if (bmp != null && shown.value < 1f) shown.animateTo(1f, tween(220)) }
    val kc = kindColor(doc.kind)
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(if (bmp != null) MaterialTheme.colorScheme.background else kc.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        if (!alreadyCached) {
            Column(Modifier.graphicsLayer { alpha = 1f - shown.value }, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(kindIcon(doc.kind), null, tint = kc, modifier = Modifier.size(iconSize))
                if (iconSize >= 24.dp) {
                    Spacer(Modifier.height(4.dp))
                    Text(doc.ext.uppercase(), style = MaterialTheme.typography.labelSmall, color = kc)
                }
            }
        }
        bmp?.let {
            // Slides and other wide pages are shown whole; upright pages fill the card from the top.
            val wide = !fill && it.width > it.height * 1.1f
            Image(
                it.asImageBitmap(), null,
                contentScale = if (wide) ContentScale.FillWidth else ContentScale.Crop,
                alignment = if (wide) Alignment.Center else Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown.value },
            )
        }
    }
}

@Composable
fun KindBadge(doc: Doc) {
    val kc = kindColor(doc.kind)
    Text(
        doc.kind.label,
        style = MaterialTheme.typography.labelSmall,
        color = kc,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(kc.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Filled, borderless filter chip; green when chosen. */
@Composable
fun SoftChip(label: String, selected: Boolean, onClick: () -> Unit, icon: ImageVector? = null, iconTint: Color = Color.Unspecified) {
    val c = MaterialTheme.colorScheme
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) }, shape = RoundedCornerShape(14.dp), border = null,
        modifier = Modifier.height(40.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = c.surfaceContainer, labelColor = c.onSurface,
            selectedContainerColor = c.secondaryContainer, selectedLabelColor = c.onSecondaryContainer,
        ),
        leadingIcon = icon?.let { { Icon(it, null, Modifier.size(17.dp), tint = if (selected) c.onSecondaryContainer else iconTint) } },
    )
}

@Composable
private fun StarDot(modifier: Modifier = Modifier) {
    Box(
        modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Star, "Favorite", Modifier.size(16.dp), tint = StarColor) }
}

@Composable
fun ClaudeBadge() {
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(ClaudeColor.copy(alpha = 0.16f))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(11.dp), tint = ClaudeColor)
        Spacer(Modifier.width(3.dp))
        Text("Claude", style = MaterialTheme.typography.labelSmall, color = ClaudeColor)
    }
}

@Composable
fun ClaudeDot(modifier: Modifier = Modifier) {
    Box(
        modifier.size(24.dp).clip(RoundedCornerShape(12.dp)).background(ClaudeColor),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.AutoAwesome, "Renamed by Claude", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.background) }
}

// ------------------------------------------------------------- doc card / row

@Composable
fun DocCard(doc: Doc, onOpen: (Doc) -> Unit, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    Column(modifier.width(164.dp).pressable(onLongClick = { menu = true }) { onOpen(doc) }.card()) {
        Box {
            DocThumb(
                doc,
                Modifier.fillMaxWidth().aspectRatio(0.74f).heroThumb(doc),
                corner = 12.dp,
            )
            if (doc.claude) ClaudeDot(Modifier.align(Alignment.TopEnd).padding(6.dp))
            if (Favorites.has(doc)) StarDot(Modifier.align(Alignment.TopStart).padding(6.dp))
            ReadLine(doc)
            DocMenu(doc, menu) { menu = false }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            doc.title, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Text(
            friendlyDate(doc.added), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

/** The panel a document's page and name sit on. */
@Composable
private fun Modifier.card() = this
    .clip(RoundedCornerShape(18.dp))
    .background(MaterialTheme.colorScheme.surfaceContainer)
    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 12.dp)

@Composable
fun DocRow(
    doc: Doc, onOpen: (Doc) -> Unit, modifier: Modifier = Modifier, snippet: AnnotatedOrPlain? = null,
    ticked: Boolean? = null, onSelect: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .pressable(scaleTo = 0.975f, onLongClick = { if (ticked == null) menu = true else onSelect?.invoke() }) { if (ticked == null) onOpen(doc) else onSelect?.invoke() }
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            DocThumb(doc, Modifier.size(54.dp, 70.dp).heroThumb(doc), corner = 10.dp, iconSize = 22.dp)
            if (ticked != null) Tick(ticked)
            DocMenu(doc, menu, onSelect) { menu = false }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground,
            )
            val sub = snippet
            if (sub != null) {
                sub.Show(maxLines = 2)
            } else if (doc.summary.isNotBlank()) {
                Text(
                    doc.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                KindBadge(doc)
                if (Favorites.has(doc)) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Star, "Favorite", Modifier.size(16.dp), tint = StarColor) }
                if (doc.claude) { Spacer(Modifier.width(6.dp)); ClaudeBadge() }
                Spacer(Modifier.width(8.dp))
                Text(
                    "${friendlyDate(doc.added)} · ${humanSize(doc.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Samsung Notes-style card: a big first-page preview, then just the name and date. */
@Composable
fun DocGridCard(doc: Doc, onOpen: (Doc) -> Unit, modifier: Modifier = Modifier, ticked: Boolean? = null, onSelect: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    Column(modifier.pressable(scaleTo = 0.97f, onLongClick = { if (ticked == null) menu = true else onSelect?.invoke() }) { if (ticked == null) onOpen(doc) else onSelect?.invoke() }.card()) {
        Box {
            DocThumb(doc, Modifier.fillMaxWidth().aspectRatio(0.75f), corner = 12.dp, iconSize = 40.dp)
            if (doc.claude) ClaudeDot(Modifier.align(Alignment.TopEnd).padding(8.dp))
            if (Favorites.has(doc)) StarDot(Modifier.align(Alignment.TopStart).padding(8.dp))
            if (ticked == null) ReadLine(doc) else Tick(ticked)
            DocMenu(doc, menu, onSelect) { menu = false }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            doc.title, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Text(
            friendlyDate(doc.added), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

/** A snippet that is either plain text or highlighted search text. */
class AnnotatedOrPlain(val text: androidx.compose.ui.text.AnnotatedString) {
    @Composable
    fun Show(maxLines: Int) = Text(
        text, style = MaterialTheme.typography.bodySmall, maxLines = maxLines,
        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun DocMenu(doc: Doc, expanded: Boolean, onSelect: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val vm = LocalVault.current
    var renaming by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    if (info) InfoSheet(doc) { info = false }
    if (renaming) RenameDialog(doc) { renaming = false }
    if (moving) MoveSheet(listOf(doc)) { moving = false }
    if (!expanded) return
    DropdownMenu(true, onDismiss, shape = RoundedCornerShape(16.dp)) {
        @Composable fun line(text: String, icon: ImageVector, tint: Color? = null, go: () -> Unit) = DropdownMenuItem(
            text = { Text(text) }, leadingIcon = { Icon(icon, null, tint = tint ?: LocalContentColor.current) }, onClick = { onDismiss(); go() },
        )
        if (onSelect != null) line("Select", Icons.Rounded.CheckCircle, go = onSelect)
        val fav = Favorites.has(doc)
        line(if (fav) "Remove from favorites" else "Add to favorites", if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, StarColor) { Favorites.toggle(ctx, doc) }
        line("Share", Icons.Rounded.Share) { share(ctx, listOf(doc)) }
        line("Open with…", Icons.Rounded.OpenInNew) { openWith(ctx, doc) }
        if (doc.file.path.startsWith("/storage")) line("Add to home screen", Icons.Rounded.AddToHomeScreen) { pinToHome(ctx, doc) }
        if (vm != null && doc.inLibrary) {
            line("Rename", Icons.Rounded.DriveFileRenameOutline) { renaming = true }
            line("Move to folder", Icons.AutoMirrored.Rounded.DriveFileMove) { moving = true }
            line("Move to bin", Icons.Rounded.DeleteOutline, MaterialTheme.colorScheme.error) { toBin(vm, ctx, listOf(doc)) }
        }
        line("Information", Icons.Rounded.Info) { info = true }
    }
}

/** How far a document has been read, along the bottom of its picture. */
@Composable
private fun BoxScope.ReadLine(doc: Doc) {
    val p = Reading.place(doc) ?: return
    if (p.total < 2) return
    val c = MaterialTheme.colorScheme
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(8.dp).height(5.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.28f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p.part).background(c.primary, RoundedCornerShape(50)))
    }
}

/** Ticking documents in a folder. */
@Composable
private fun BoxScope.Tick(on: Boolean) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.matchParentSize().background(if (on) c.primary.copy(alpha = 0.22f) else Color.Transparent))
    Icon(
        if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (on) "Selected" else "Not selected",
        Modifier.align(Alignment.BottomEnd).padding(6.dp).size(28.dp).background(c.surfaceContainer, CircleShape), tint = if (on) c.primary else c.onSurfaceVariant,
    )
}

// ------------------------------------------------------------- actions & formatting

private val dayFmt = SimpleDateFormat("d MMM", Locale.getDefault())
private val yearFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

fun friendlyDate(ms: Long): String {
    if (ms <= 0) return ""
    val now = Calendar.getInstance()
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val days = ((startOfDay(now) - startOfDay(c)) / 86_400_000L).toInt()
    return when {
        days == 0 -> "Today"
        days == 1 -> "Yesterday"
        days in 2..6 -> "$days days ago"
        c.get(Calendar.YEAR) == now.get(Calendar.YEAR) -> dayFmt.format(Date(ms))
        else -> yearFmt.format(Date(ms))
    }
}

private fun startOfDay(c: Calendar): Long = (c.clone() as Calendar).apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

fun humanSize(b: Long): String = when {
    b >= 1_048_576 -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

val Transparent = Color.Transparent
