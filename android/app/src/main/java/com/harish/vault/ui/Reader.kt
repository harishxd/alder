package com.harish.vault.ui

import android.content.Context
import android.graphics.Point
import android.graphics.RectF
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.harish.vault.Doc
import com.harish.vault.Mark
import com.harish.vault.PageColor
import com.harish.vault.Reading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One place where the searched words stand. Without rectangles: somewhere on a scanned page. */
class Found(val page: Int, val rects: List<RectF>)

/** Marker colours for highlights. */
val MARKERS = listOf(Color(0xFFFFD54A), Color(0xFF8BD66B), Color(0xFF6EC6FF), Color(0xFFFF8FB1))

/** Everything the reader remembers while a PDF is open; shared by the pages and the bars around them. */
@Stable
class Reader(val doc: Doc, private val scope: CoroutineScope) {
    val list = LazyListState()
    var pdf by mutableStateOf<PdfDoc?>(null)

    // ---- zoom
    var scale by mutableFloatStateOf(1f)
    var offX by mutableFloatStateOf(0f)
    var offY by mutableFloatStateOf(0f)
    var viewW = 1f
    var viewH = 1f
    /** Left margin and width of a page, and the space above the first one, in pixels. */
    var side = 0f
    var pageW = 1f

    fun clamp() {
        val mx = (scale - 1f) * viewW / 2f; val my = (scale - 1f) * viewH / 2f
        offX = offX.coerceIn(-mx, mx); offY = offY.coerceIn(-my, my)
    }

    /** Zooms in on the spot that was tapped, or back out. */
    fun zoomAt(at: Offset) {
        val from = scale; val fx = offX; val fy = offY
        val to = if (scale > 1.1f) 1f else 2.5f
        val tx = if (to == 1f) 0f else (viewW / 2f - at.x) * (to - 1f)
        val ty = if (to == 1f) 0f else (viewH / 2f - at.y) * (to - 1f)
        scope.launch {
            animate(0f, 1f, animationSpec = spring(dampingRatio = 1f, stiffness = 420f)) { t, _ ->
                scale = from + (to - from) * t; offX = fx + (tx - fx) * t; offY = fy + (ty - fy) * t; clamp()
            }
        }
    }

    // ---- where is what
    private fun itemTop(offset: Int) = (offset - list.layoutInfo.viewportStartOffset).toFloat()

    /** The page and the spot on it (in page points) under a point of the screen. */
    fun pageAt(at: Offset): Pair<Int, Offset>? {
        val p = pdf ?: return null
        val x = viewW / 2f + (at.x - viewW / 2f - offX) / scale - side
        val y = viewH / 2f + (at.y - viewH / 2f - offY) / scale
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= itemTop(it.offset) && y < itemTop(it.offset) + it.size } ?: return null
        val part = p.parts.getOrNull(item.index) ?: return null
        val s = part.w / pageW
        return part.page to Offset(x * s, part.top + (y - itemTop(item.offset)) * s)
    }

    /** The other way round; null while that part of the page is not on screen. */
    fun onScreen(page: Int, x: Float, y: Float): Offset? {
        val p = pdf ?: return null
        val i = p.partOf(page, y)
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i } ?: return null
        val part = p.parts[i]
        val s = pageW / part.w
        val cx = side + x * s; val cy = itemTop(item.offset) + (y - part.top) * s
        return Offset(viewW / 2f + (cx - viewW / 2f) * scale + offX, viewH / 2f + (cy - viewH / 2f) * scale + offY)
    }

    /** Index in the list of the page being read. */
    val at by derivedStateOf {
        val n = pdf?.parts?.size ?: 0
        if (!list.canScrollBackward) 0
        else if (n > 0 && !list.canScrollForward) n - 1
        else {
            val info = list.layoutInfo
            // The page that covers the middle of the screen.
            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
            (info.visibleItemsInfo.firstOrNull { it.offset + it.size > mid } ?: info.visibleItemsInfo.lastOrNull())?.index ?: 0
        }
    }
    val page: Int get() = pdf?.parts?.getOrNull(at)?.page ?: 0

    suspend fun go(page: Int, y: Float = 0f) {
        val p = pdf ?: return
        val i = p.partOf(page.coerceIn(0, p.pageCount - 1), y)
        val part = p.parts[i]
        // With a target on the page: a third down the screen, not hidden under the top bar.
        val shift = if (y <= 0f) 0f else (y - part.top) * pageW / part.w - viewH * 0.25f
        list.scrollToItem(i, 0)
        if (shift != 0f) list.scroll { scrollBy(shift) }
    }

    // ---- bars
    var bars by mutableStateOf(true)
    var pages by mutableStateOf(false)
    var asksPage by mutableStateOf(false)
    var resumed by mutableStateOf<Int?>(null)

    // ---- find in document
    var finding by mutableStateOf(false)
    var query by mutableStateOf("")
    var found by mutableStateOf<List<Found>>(emptyList()); private set
    var current by mutableIntStateOf(-1); private set
    var searching by mutableStateOf(false); private set
    private var search: Job? = null

    /** The laptop's text of scanned pages ("[Page 3] …"), so handwriting and scans can be searched too. */
    private val scanned: Map<Int, String> by lazy {
        Regex("\\[(?:Page|Slide) (\\d+)]").findAll(doc.text).toList().let { m ->
            m.mapIndexed { i, r -> (r.groupValues[1].toInt() - 1) to doc.text.substring(r.range.last + 1, m.getOrNull(i + 1)?.range?.first ?: doc.text.length) }
        }.toMap()
    }

    fun find(q: String) {
        query = q
        search?.cancel()
        found = emptyList(); current = -1; searching = false
        val p = pdf ?: return
        val words = q.trim()
        if (words.length < 2) return
        search = scope.launch {
            delay(220)
            searching = true
            val start = page
            val all = ArrayList<Found>()
            for (i in 0 until p.pageCount) {
                val hits = p.find(i, words)
                if (hits.isNotEmpty()) hits.forEach { all += Found(i, it) }
                else if (scanned[i]?.contains(words, ignoreCase = true) == true && p.text(i).isBlank()) all += Found(i, emptyList())
                if (all.size != found.size) {
                    found = all.toList()
                    if (current < 0 && i >= start) step(found.indexOfFirst { it.page >= start } - current)
                }
                if (all.size > 2000) break
            }
            if (current < 0 && found.isNotEmpty()) step(1)
            searching = false
        }
    }

    fun step(by: Int) {
        if (found.isEmpty()) return
        current = Math.floorMod((if (current < 0 && by < 0) 0 else current) + by, found.size)
        val f = found[current]
        scope.launch { go(f.page, f.rects.firstOrNull()?.top ?: 0f) }
    }

    fun stopFinding() { search?.cancel(); finding = false; query = ""; found = emptyList(); current = -1; searching = false }

    /** What the voice reads on a page: the page's own text, or the laptop's reading of a scan. */
    suspend fun spoken(page: Int): String = pdf?.text(page).orEmpty().ifBlank { scanned[page].orEmpty() }

    // ---- selected text
    var picked by mutableStateOf<Picked?>(null)
    /** Set when the selection is a highlight that already exists. */
    var pickedMark by mutableStateOf<Mark?>(null)
    private var picking: Job? = null

    fun pick(page: Int, a: Offset, b: Offset, then: (Boolean) -> Unit = {}) {
        val p = pdf ?: return
        if (picking?.isActive == true && a != b) { nextPick = Triple(page, a, b); return }
        picking = scope.launch {
            var job: Triple<Int, Offset, Offset>? = Triple(page, a, b)
            while (job != null) {
                val (pg, from, to) = job
                nextPick = null
                p.pick(pg, Point(from.x.toInt(), from.y.toInt()), Point(to.x.toInt(), to.y.toInt()))?.let { picked = it; pickedMark = null }
                job = nextPick
            }
            then(picked != null)
        }
    }
    private var nextPick: Triple<Int, Offset, Offset>? = null

    fun unpick() { picked = null; pickedMark = null }

    fun highlight(ctx: Context, color: Int) {
        val s = picked ?: return
        pickedMark?.let { Reading.unmark(ctx, doc, it) }
        Reading.mark(ctx, doc, Mark(s.page, color, s.text, s.rects))
        unpick()
    }

    fun markAt(page: Int, at: Offset): Mark? = Reading.marks(doc).lastOrNull { m -> m.page == page && m.rects.any { it.near(at) } }

    companion object {
        fun RectF.near(at: Offset, by: Float = 3f) = at.x >= left - by && at.x <= right + by && at.y >= top - by && at.y <= bottom + by
    }
}

private fun matrix(vararg v: Float) = ColorFilter.colorMatrix(ColorMatrix(v))

/** Colours turned around for reading in the dark, but red stays red: invert, then turn the hue back; softened at both ends. */
private val NIGHT = run {
    val h = floatArrayOf(-0.574f, 1.430f, 0.144f, 0.426f, 0.430f, 0.144f, 0.426f, 1.430f, -0.856f).map { it * -0.84f }
    val lift = 255f * 0.91f
    matrix(
        h[0], h[1], h[2], 0f, lift,
        h[3], h[4], h[5], 0f, lift,
        h[6], h[7], h[8], 0f, lift,
        0f, 0f, 0f, 1f, 0f,
    )
}
private val WARM = matrix(0.98f, 0f, 0f, 0f, 0f, 0f, 0.93f, 0f, 0f, 0f, 0f, 0f, 0.80f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

fun PageColor.filter(): ColorFilter? = when (this) { PageColor.NORMAL -> null; PageColor.WARM -> WARM; PageColor.NIGHT -> NIGHT }
fun PageColor.paper(): Color = when (this) { PageColor.NORMAL -> Color.White; PageColor.WARM -> Color(0xFFFAEDCC); PageColor.NIGHT -> Color(0xFF121212) }
