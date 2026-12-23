package com.harish.vault.ui

import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.Surface
import android.os.Handler
import android.os.HandlerThread
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.harish.vault.SlideClip
import com.harish.vault.SlideMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Puts a clip where the slide has it, on top of the still page. */
private fun Modifier.onSlide(c: SlideClip) = layout { m, cons ->
    val pw = cons.maxWidth
    val ph = cons.maxHeight
    val p = m.measure(Constraints.fixed((c.w * pw).roundToInt().coerceAtLeast(1), (c.h * ph).roundToInt().coerceAtLeast(1)))
    layout(pw, ph) { p.place((c.x * pw).roundToInt(), (c.y * ph).roundToInt()) }
}.graphicsLayer { rotationZ = c.rotation }

/**
 * Which slide may move right now. Several slides fit on the screen, and animating all of them at once
 * (10+ GIFs) makes everything stutter: only the slide being looked at moves, and nothing moves during a
 * scroll or pinch, or while a video plays.
 */
class SlideFocus {
    var page by mutableIntStateOf(-1)
    var video by mutableStateOf(false)
}

@Composable
fun SlideClipView(pptx: File, clip: SlideClip, focus: SlideFocus) {
    Box(Modifier.onSlide(clip)) {
        if (clip.type == SlideClip.Type.GIF) GifClip(pptx, clip, focus) else PlayerClip(pptx, clip, focus)
    }
}

@Composable
private fun GifClip(pptx: File, clip: SlideClip, focus: SlideFocus) {
    val moving by remember(clip, focus) { derivedStateOf { focus.page == clip.page && !focus.video } }
    // Not even loaded until its slide is looked at, so flicking past costs nothing.
    var wanted by remember { mutableStateOf(false) }
    LaunchedEffect(moving) { if (moving) wanted = true }
    val ctx = LocalContext.current.applicationContext
    val screenW = ctx.resources.displayMetrics.let { minOf(it.widthPixels, it.heightPixels) }
    val gif by produceState<Drawable?>(null, pptx, clip, wanted) {
        if (wanted) value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(SlideMedia.extract(ctx, pptx, clip.entry))) { d, info, _ ->
                    // No bigger than it can appear, so large GIFs stay smooth.
                    val s = (screenW * clip.w.coerceAtMost(1f) / info.size.width).coerceAtMost(1f)
                    val w = (info.size.width * s).toInt().coerceAtLeast(1)
                    val h = (info.size.height * s).toInt().coerceAtLeast(1)
                    d.setTargetSize(w, h)
                    val (l, t, r, b) = clip.crop
                    if (l + t + r + b > 0f && l + r < 0.95f && t + b < 0.95f) {
                        d.crop = Rect((l * w).toInt(), (t * h).toInt(), ((1 - r) * w).toInt(), ((1 - b) * h).toInt())
                    }
                }
            }.getOrNull()
        }
    }
    val g = gif as? AnimatedImageDrawable ?: return
    DisposableEffect(g, moving) { if (moving) g.start(); onDispose { g.stop() } }
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_XY } },
        update = { it.setImageDrawable(g) },
        modifier = Modifier.fillMaxSize(),
    )
}

/** All player work happens here: starting, seeking and closing a video can take tens of milliseconds. */
private val clipThread by lazy { Handler(HandlerThread("slide-clips").apply { start() }.looper) }

/** Holds Android's media player. Everything private runs on [clipThread]; the states are safe to read anywhere. */
private class ClipPlayer(private val audio: AudioManager, private val isVideo: Boolean) {
    var playing by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    /** Prepared: the video's surface may be shown (before that the slide's own picture stays visible). */
    var ready by mutableStateOf(false); private set
    var position by mutableFloatStateOf(0f); private set
    private var mp: MediaPlayer? = null
    private var begun = false
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs)
        .setOnAudioFocusChangeListener({ if (it < 0 && it != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) doPause() }, clipThread).build()
    @Volatile private var released = false
    private val seekJob = Runnable { doSeek(MediaPlayer.SEEK_PREVIOUS_SYNC) }

    private fun run(block: () -> Unit) {
        clipThread.post { if (!released) try { block() } catch (e: Exception) { doFail() } }
    }

    fun open(f: File) = run {
        val m = MediaPlayer().also { mp = it }
        m.setAudioAttributes(attrs)
        m.setOnPreparedListener { ready = true; if (!isVideo) doPlay() }
        m.setOnCompletionListener { playing = false; position = 0f; audio.abandonAudioFocusRequest(focus) }
        m.setOnErrorListener { _, _, _ -> doFail(); true }
        m.setDataSource(f.path)
        m.prepareAsync()
    }

    fun surfaceReady(s: Surface) = run {
        mp?.setSurface(s)
        if (!begun) doPlay()
        else if (!playing) doSeek(MediaPlayer.SEEK_CLOSEST) // back from another app: redraw the paused frame
    }

    /** Android destroys the surface right after this returns, so wait (briefly) until the player let go. */
    fun surfaceGone() {
        if (released) return
        val done = CountDownLatch(1)
        clipThread.post { runCatching { if (!released) mp?.setSurface(null) }; done.countDown() }
        done.await(100, TimeUnit.MILLISECONDS)
    }

    fun fail() = run { doFail() }
    fun pause() = run { doPause() }
    fun toggle() = run { if (playing) doPause() else doPlay() }

    /** While dragging: only the newest position counts, and quick jumps are enough. */
    fun drag(f: Float) { position = f; clipThread.removeCallbacks(seekJob); clipThread.post(seekJob) }
    fun dragEnd() { clipThread.removeCallbacks(seekJob); run { doSeek(MediaPlayer.SEEK_CLOSEST) } }

    fun release() {
        if (released) return
        released = true
        clipThread.post {
            clipThread.removeCallbacks(seekJob)
            audio.abandonAudioFocusRequest(focus)
            runCatching { mp?.release() }
            mp = null
        }
    }

    private fun doFail() { failed = true; playing = false; ready = false }
    private fun doPlay() {
        val m = mp ?: return
        if (!ready) return
        audio.requestAudioFocus(focus); m.start(); begun = true; playing = true
    }
    private fun doPause() {
        val m = mp ?: return
        if (!playing || released) return
        m.pause()
        if (m.duration > 0) position = m.currentPosition.toFloat() / m.duration
        playing = false
        audio.abandonAudioFocusRequest(focus)
    }
    private fun doSeek(mode: Int) {
        val m = mp ?: return
        if (ready && !released) runCatching { m.seekTo((position * m.duration).toLong(), mode) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerClip(pptx: File, clip: SlideClip, focus: SlideFocus) {
    val ctx = LocalContext.current.applicationContext
    var started by remember { mutableStateOf(false) }
    val video = clip.type == SlideClip.Type.VIDEO
    val player = remember(started) { if (started) ClipPlayer(ctx.getSystemService(AudioManager::class.java), video) else null }
    if (player != null) {
        DisposableEffect(player) { onDispose { player.release() } }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player.pause() }
        LaunchedEffect(player) {
            val f = withContext(Dispatchers.IO) { runCatching { SlideMedia.extract(ctx, pptx, clip.entry) }.getOrNull() }
            if (f == null) player.fail() else player.open(f)
        }
        DisposableEffect(player.playing) {
            if (player.playing) focus.video = true
            onDispose { focus.video = false }
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) {
            if (player == null) started = true else player.toggle()
        },
        contentAlignment = Alignment.Center,
    ) {
        if (player != null && video && player.ready && !player.failed) {
            // A SurfaceView goes straight to the display: the app redraws nothing while the video plays.
            AndroidView(
                factory = { c ->
                    SurfaceView(c).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) { player.surfaceReady(h.surface) }
                            override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, ht: Int) {}
                            override fun surfaceDestroyed(h: SurfaceHolder) { player.surfaceGone() }
                        })
                    }
                },
                update = { it.keepScreenOn = player.playing },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (player?.failed == true) {
            Text(
                "Can't play this ${if (video) "video" else "sound"} (${clip.entry.substringAfterLast('.').uppercase()})",
                color = Color.White, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.7f)).padding(8.dp),
            )
        } else if (player != null && !player.ready) {
            CircularProgressIndicator(Modifier.size(minOf(32.dp, maxWidth, maxHeight)), color = Color.White, strokeWidth = 3.dp)
        } else if (player?.playing != true) {
            val size = minOf(56.dp, maxWidth, maxHeight)
            Box(Modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(size * 0.65f))
            }
        }
        // Drag to move through the video; shown while paused, so it never covers a playing one.
        if (player != null && video && player.ready && !player.failed && !player.playing && maxWidth > 160.dp) {
            Slider(
                value = player.position, onValueChange = { player.drag(it) }, onValueChangeFinished = { player.dragEnd() },
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).height(36.dp),
            )
        }
    }
}
