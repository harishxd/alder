package com.harish.vault

import android.widget.Toast
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import com.harish.vault.ui.BinScreen
import com.harish.vault.ui.CleanScreen
import com.harish.vault.ui.LocalVault
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import android.os.SystemClock
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlin.math.abs
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.harish.vault.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Category(val name: String) : Screen
    data object Search : Screen
    data class Viewer(val doc: Doc) : Screen
    data object Favorites : Screen
    data object Themes : Screen
    data object Setup : Screen
    data object Clean : Screen
    data object Bin : Screen
}

@Immutable
data class Entry(val id: Int, val screen: Screen)

class MainActivity : ComponentActivity() {
    private val vm: VaultViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        prepare()
        if (savedInstanceState == null) take(intent)
        setContent { VaultTheme { CompositionLocalProvider(LocalVault provides vm) { VaultApp(vm) } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** Opened from a shortcut: a document on the home screen, or the app icon's own menu. */
    private fun take(i: Intent) {
        vm.wanted = i.getStringExtra("doc")?.let { "doc:$it" } ?: i.getStringExtra("go")
    }
}

/**
 * A file opened from another app: only the document, and Back returns to that app. It has one window of its
 * own (singleTask), and each new file replaces the one shown there. Without that, Android can bring back an
 * old window with a different document in it.
 */
class OpenActivity : ComponentActivity() {
    private var shown by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        prepare()
        shown = intent
        setContent {
            VaultTheme {
                val i = shown
                val uri = i?.data
                if (uri == null) LaunchedEffect(Unit) { finish() }
                else key(i) { OpenedFile(uri, i.type, onBack = ::finish) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        shown = intent
    }
}

private fun ComponentActivity.prepare() {
    Look.init(this)
    Reading.init(this)
    Shelf.init(filesDir)
    Favorites.init(this)
    requestMaxRefreshRate()
}

/** Ask for the panel's highest refresh rate (120 Hz on Samsung) at the current resolution. */
private fun Activity.requestMaxRefreshRate() {
    val d = display ?: return
    val cur = d.mode
    val best = d.supportedModes
        .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: return
    window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId }
}

/** Where and when the last finger went down, to tell taps from Android's edge back-swipe. */
private object LastTouch {
    var x = -1f
    var at = 0L
    var width = 1f
}

/** How a screen in the stack is drawn. */
private enum class Layer { TOP, BELOW, HIDDEN }

/**
 * iPhone-style navigation.
 * - Opening: the new screen slides in from the right on a soft spring; the old one moves a little left and dims.
 * - Back swipe: the top screen follows the finger 1:1 and finishes with the finger's speed (or springs back).
 * - Screens below stay alive, so going back never rebuilds them.
 * The slide amount is read only while drawing, so animating it never recomposes any screen.
 */
@Composable
fun VaultApp(vm: VaultViewModel) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    val ctx = LocalContext.current
    val stack = remember { mutableStateListOf(Entry(0, Screen.Home)) }
    var nextId by remember { mutableIntStateOf(1) }
    // How far the top screen has slid away: 0 = fully shown, 1 = gone to the right.
    var off by remember { mutableFloatStateOf(0f) }
    var busy by remember { mutableStateOf(false) }
    var width by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    var anim by remember { mutableStateOf<Job?>(null) }
    // Critically damped (no bounce), ~0.4 s like iOS navigation.
    val navSpring = remember { spring(dampingRatio = 1f, stiffness = 300f, visibilityThreshold = 0.0005f) }

    suspend fun slide(to: Float, velocity: Float = 0f) {
        animate(off, to, velocity, navSpring) { v, _ -> off = v }
    }

    // Android's back-swipe starts from the screen edges: a "tap" that began there is the start
    // of a swipe, not a tap, so it must not open anything.
    val density = LocalDensity.current
    val gestureInsets = WindowInsets.systemGestures
    val edgePx = with(density) {
        maxOf(gestureInsets.getLeft(this, LayoutDirection.Ltr), gestureInsets.getRight(this, LayoutDirection.Ltr), 20.dp.roundToPx())
    }.toFloat()

    val push: (Screen) -> Unit = push@{ s ->
        if (busy) return@push
        val fromEdge = LastTouch.x >= 0f && SystemClock.uptimeMillis() - LastTouch.at < 1500 &&
            (LastTouch.x < edgePx || LastTouch.x > LastTouch.width - edgePx)
        if (fromEdge) return@push
        busy = true
        anim = scope.launch {
            try {
                // Add the screen already off to the right, in one step, so nothing flashes.
                Snapshot.withMutableSnapshot { off = 1f; stack.add(Entry(nextId++, s)) }
                // Let it build and draw once while still off-screen: the slide itself then has no hitch.
                withFrameNanos { }; withFrameNanos { }
                slide(0f)
            } finally { busy = false }
        }
    }
    suspend fun finishPop(velocity: Float) {
        slide(1f, velocity)
        Snapshot.withMutableSnapshot { if (stack.size > 1) stack.removeAt(stack.lastIndex); off = 0f }
    }
    val pop: () -> Unit = pop@{
        if (busy || stack.size < 2) return@pop
        busy = true
        anim = scope.launch { try { finishPop(0f) } finally { busy = false } }
    }

    PredictiveBackHandler(enabled = stack.size > 1) { events ->
        anim?.cancelAndJoin()
        busy = true
        val tracker = VelocityTracker1D(isDataDifferential = false)
        var startX = Float.NaN
        try {
            events.collect { e ->
                if (startX.isNaN()) startX = e.touchX
                val f = (abs(e.touchX - startX) / width).coerceIn(0f, 1f)
                tracker.addDataPoint(SystemClock.uptimeMillis(), f)
                off = f
            }
            // Released past the system's threshold (or the back button): finish with the finger's speed.
            val v = runCatching { tracker.calculateVelocity() * 1000f }.getOrDefault(0f).coerceIn(0f, 12f)
            finishPop(v)
            busy = false
        } catch (e: CancellationException) {
            val v = runCatching { tracker.calculateVelocity() * 1000f }.getOrDefault(0f).coerceIn(-12f, 0f)
            anim = scope.launch { try { slide(0f, v) } finally { busy = false } }
            throw e
        }
    }

    val needsSetup = !vm.hasPermission
    if (needsSetup) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { SetupScreen(vm, onDone = {}) }
        return
    }

    val scan = rememberScanner { vm.refresh() }
    // A shortcut: straight to its screen, on top of whatever is open.
    val wanted = vm.wanted
    LaunchedEffect(wanted, vm.loaded) {
        if (wanted == null || !vm.loaded) return@LaunchedEffect
        vm.wanted = null
        LastTouch.x = -1f
        while (busy) withFrameNanos { }
        when {
            wanted == "scan" -> scan()
            wanted == "search" -> push(Screen.Search)
            wanted == "favorites" -> push(Screen.Favorites)
            wanted.startsWith("doc:") -> vm.allDocs.firstOrNull { it.favKey == wanted.drop(4) }?.let { push(Screen.Viewer(it)) }
                ?: Toast.makeText(ctx, "This document is no longer here", Toast.LENGTH_SHORT).show()
        }
    }

    val bg = MaterialTheme.colorScheme.background
    val shadow = remember { Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f))) }
    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                // Only watches where fingers go down; never consumes anything.
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        e.changes.firstOrNull { it.changedToDown() }?.let {
                            LastTouch.x = it.position.x; LastTouch.at = it.uptimeMillis; LastTouch.width = size.width.toFloat()
                        }
                    }
                }
            },
    ) {
        val top = stack.lastIndex
        stack.forEachIndexed { i, entry ->
            key(entry.id) {
                val layer = when (i) { top -> Layer.TOP; top - 1 -> Layer.BELOW; else -> Layer.HIDDEN }
                val m = when (layer) {
                    Layer.TOP -> Modifier
                        .graphicsLayer { translationX = off * width }
                        .drawBehind {
                            // Soft edge shadow on the left, like iOS.
                            if (off > 0f) {
                                val w = 18.dp.toPx()
                                drawRect(shadow, topLeft = Offset(-w, 0f), size = Size(w, size.height), alpha = 1f - off)
                            }
                        }
                    Layer.BELOW -> Modifier
                        .graphicsLayer {
                            // Hidden (not drawn) unless the top screen is moving.
                            alpha = if (off > 0f) 1f else 0f
                            translationX = -0.28f * width * (1f - off)
                        }
                        .drawWithContent {
                            drawContent()
                            drawRect(Color.Black, alpha = 0.16f * (1f - off))
                        }
                    Layer.HIDDEN -> Modifier.layout { measurable, c ->
                        val p = measurable.measure(c)
                        layout(p.width, p.height) { } // kept alive but not placed, so never drawn
                    }
                }
                Box(m.fillMaxSize().background(bg)) {
                    when (val s = entry.screen) {
                        Screen.Home -> HomeScreen(
                            vm,
                            onOpen = { push(Screen.Viewer(it)) },
                            onCategory = { push(Screen.Category(it)) },
                            onSearch = { push(Screen.Search) },
                            // Chosen from a menu, never by an edge swipe (the menu button sits near the edge).
                            onFavorites = { LastTouch.x = -1f; push(Screen.Favorites) },
                            onThemes = { LastTouch.x = -1f; push(Screen.Themes) },
                            onSettings = { LastTouch.x = -1f; push(Screen.Setup) },
                            onClean = { LastTouch.x = -1f; push(Screen.Clean) },
                            onBin = { LastTouch.x = -1f; push(Screen.Bin) },
                            onScan = scan,
                        )
                        is Screen.Category -> CategoryScreen(vm, s.name, onOpen = { push(Screen.Viewer(it)) }, onBack = pop)
                        Screen.Favorites -> FavoritesScreen(vm, onOpen = { push(Screen.Viewer(it)) }, onBack = pop)
                        Screen.Clean -> CleanScreen(vm, onOpen = { push(Screen.Viewer(it)) }, onBack = pop)
                        Screen.Bin -> BinScreen(vm, onBack = pop)
                        Screen.Themes -> ThemesScreen(onBack = pop)
                        Screen.Search -> SearchScreen(vm, onOpen = { push(Screen.Viewer(it)) }, onBack = pop)
                        is Screen.Viewer -> ViewerScreen(s.doc, onBack = pop)
                        Screen.Setup -> SetupScreen(vm, onDone = pop, onBack = pop)
                    }
                }
            }
        }
    }
}
