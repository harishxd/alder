package com.harish.vault

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/** Reads a document out with the phone's own voice, page after page. */
const val GOOGLE = "com.google.android.tts"

@Stable
class ReadAloud(context: Context, private val scope: CoroutineScope) {
    private val ctx = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var work: Job? = null
    private var pieces = emptyList<String>()
    private var piece = 0
    private var round = 0
    private var text: suspend (Int) -> String = { "" }
    private var turn: (Int) -> Unit = {}
    private var pages = 0

    var on by mutableStateOf(false); private set
    var paused by mutableStateOf(false); private set
    var page by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(1f); private set
    var problem by mutableStateOf<String?>(null)
    /** This phone has no voice that Alder may use. */
    var noVoice by mutableStateOf(false)

    /** Google's voice app: true when ready, false when switched off, null when not installed. */
    fun voiceOn(): Boolean? = runCatching { ctx.packageManager.getApplicationInfo(GOOGLE, 0).enabled }.getOrNull()

    /** [turned] is called when it goes on to another page. */
    fun start(from: Int, count: Int, pageText: suspend (Int) -> String, turned: (Int) -> Unit) {
        text = pageText; turn = turned; pages = count
        on = true; paused = false; problem = null
        engine { open(from) }
    }

    /** Just one passage, e.g. selected text. */
    fun say(what: String) {
        text = { "" }; turn = {}; pages = 0
        on = true; paused = false; problem = null
        engine { pieces = split(what); piece = 0; next() }
    }

    fun pause() { if (!on) return; paused = true; round++; tts?.stop() }
    fun resume() { if (!on) return; paused = false; next() }
    fun faster() {
        speed = when { speed < 0.9f -> 1f; speed < 1.1f -> 1.25f; speed < 1.4f -> 1.5f; speed < 1.9f -> 2f; else -> 0.75f }
        if (on && !paused) { round++; tts?.stop(); next() }
    }
    fun skip(by: Int) { if (on && pages > 0) { round++; tts?.stop(); paused = false; open((page + by).coerceIn(0, pages - 1), by) } }

    fun stop() { on = false; paused = false; round++; work?.cancel(); tts?.stop() }
    fun close() { stop(); tts?.shutdown(); tts = null; ready = false }

    private fun engine(then: () -> Unit) {
        if (ready) { round++; tts?.stop(); then(); return }
        tts?.shutdown()
        // Samsung's own voice only works for Samsung's apps, so Google's comes first and the phone's default second.
        val google = GOOGLE.takeIf { voiceOn() == true }
        speaker(google, then)
    }

    private fun speaker(engine: String?, then: () -> Unit) {
        tts = TextToSpeech(ctx, { status ->
            scope.launch {
                if (status != TextToSpeech.SUCCESS && engine != null) { speaker(null, then); return@launch }
                if (status != TextToSpeech.SUCCESS) { on = false; noVoice = true; return@launch }
                ready = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { scope.launch { if (id == "$round") { piece++; next() } } }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { onDone(id) }
                    override fun onError(id: String?, code: Int) { onDone(id) }
                })
                if (on) then()
            }
        }, engine)
    }

    /** Opens a page, going on over pages without any text. */
    private fun open(from: Int, by: Int = 1) {
        work?.cancel()
        work = scope.launch {
            var p = from
            while (p in 0 until pages) {
                val t = split(text(p))
                if (t.isNotEmpty()) {
                    page = p; pieces = t; piece = 0
                    turn(p); next()
                    return@launch
                }
                p += if (by < 0) -1 else 1
            }
            if (by > 0 && from == page) problem = "There is no readable text here."
            stop()
        }
    }

    private fun next() {
        if (!on || paused) return
        val say = pieces.getOrNull(piece)
        if (say == null) { if (pages > 0 && page + 1 < pages) open(page + 1) else stop(); return }
        val t = tts ?: return
        t.language = if (say.any { it in '\u0C80'..'\u0CFF' }) Locale("kn", "IN") else Locale("en", "IN")
        t.setSpeechRate(speed)
        round++
        t.speak(say, TextToSpeech.QUEUE_FLUSH, null, "$round")
    }

    /** Sentences, so pausing and changing the speed go on where the voice was. */
    private fun split(s: String): List<String> =
        s.replace(Regex("\\s+"), " ").split(Regex("(?<=[.!?;:])\\s+")).flatMap { it.chunked(300) }.map { it.trim() }
            .filter { x -> x.any { it.isLetterOrDigit() } }
}
