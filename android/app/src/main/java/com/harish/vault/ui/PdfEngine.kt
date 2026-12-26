package com.harish.vault.ui

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.RectF
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.graphics.pdf.content.PdfPageGotoLinkContent
import android.graphics.pdf.content.PdfPageLinkContent
import android.graphics.pdf.models.selection.PageSelection
import android.graphics.pdf.models.selection.SelectionBoundary
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.util.LruCache
import androidx.annotation.RequiresExtension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Text picked on a page. Everything is in page points, from the top left. */
class Picked(val page: Int, val text: String, val rects: List<RectF>)

/** Something to tap on a page: a web address, or another page of the document. */
class PageLink(val rects: List<RectF>, val uri: Uri?, val page: Int)

/** The PDF engine: Android's normal one, or its back-ported twin that knows passwords on Android 12-14. */
private interface Engine {
    val pages: Int
    /** Can search, select and follow links (Android 15 and newer, or a locked PDF opened by the twin). */
    val reads: Boolean
    fun size(i: Int): Pair<Int, Int>
    fun draw(i: Int, b: Bitmap, m: Matrix?)
    fun find(i: Int, q: String): List<List<RectF>>
    fun pick(i: Int, a: Point, b: Point): Picked?
    fun text(i: Int): String
    fun links(i: Int): List<PageLink>
    fun close()
}

private class NormalEngine(private val r: PdfRenderer) : Engine {
    override val pages get() = r.pageCount
    override val reads = Build.VERSION.SDK_INT >= 35
    override fun size(i: Int) = r.openPage(i).use { it.width to it.height }
    override fun draw(i: Int, b: Bitmap, m: Matrix?) = r.openPage(i).use { it.render(b, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
    override fun find(i: Int, q: String) = if (Build.VERSION.SDK_INT >= 35) r.openPage(i).use { p -> p.searchText(q).map { it.bounds } } else emptyList()
    override fun pick(i: Int, a: Point, b: Point) =
        if (Build.VERSION.SDK_INT >= 35) r.openPage(i).use { it.selectContent(SelectionBoundary(a), SelectionBoundary(b)) }.picked(i) else null
    override fun text(i: Int) = if (Build.VERSION.SDK_INT >= 35) r.openPage(i).use { p -> p.textContents.joinToString("\n") { it.text } } else ""
    override fun links(i: Int) = if (Build.VERSION.SDK_INT >= 35) r.openPage(i).use { pageLinks(it.linkContents, it.gotoLinks) } else emptyList()
    override fun close() = r.close()
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private class PreVEngine(private val r: PdfRendererPreV) : Engine {
    private val params = RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).build()
    override val pages get() = r.pageCount
    override val reads = true
    override fun size(i: Int) = r.openPage(i).use { it.width to it.height }
    override fun draw(i: Int, b: Bitmap, m: Matrix?) = r.openPage(i).use { it.render(b, null, m, params) }
    override fun find(i: Int, q: String) = r.openPage(i).use { p -> p.searchText(q).map { it.bounds } }
    override fun pick(i: Int, a: Point, b: Point) = r.openPage(i).use { it.selectContent(SelectionBoundary(a), SelectionBoundary(b)) }.picked(i)
    override fun text(i: Int) = r.openPage(i).use { p -> p.textContents.joinToString("\n") { it.text } }
    override fun links(i: Int) = r.openPage(i).use { pageLinks(it.linkContents, it.gotoLinks) }
    override fun close() = r.close()
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private fun PageSelection?.picked(page: Int): Picked? {
    val parts = this?.selectedTextContents ?: return null
    val text = parts.joinToString("") { it.text }.replace("\r\n", "\n").trim()
    val rects = parts.flatMap { it.bounds }.filter { it.width() > 0f && it.height() > 0f }
    return if (text.isEmpty() || rects.isEmpty()) null else Picked(page, text, rects)
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private fun pageLinks(web: List<PdfPageLinkContent>, inside: List<PdfPageGotoLinkContent>) =
    web.map { PageLink(it.bounds, it.uri, -1) } + inside.map { PageLink(it.bounds, null, it.destination.pageNumber) }

/** Passwords that worked, kept only in memory until the app closes (never written to storage). */
private object PdfPasswords {
    private val worked = LinkedHashSet<String>()
    @Synchronized fun all(): List<String> = worked.toList().asReversed()
    @Synchronized fun add(p: String) { worked.remove(p); worked.add(p) }
}

class UnlockUnsupported : Exception()

class PdfDoc private constructor(private val pfd: ParcelFileDescriptor, private val r: Engine, val locked: Boolean) {
    /** What the list shows: a page, or a strip of a very tall one (a long Excel sheet is a single page). */
    class Part(val page: Int, val top: Int, val w: Int, val h: Int, val pageH: Int)

    val parts: List<Part> = (0 until r.pages).flatMap { i ->
        val (w, h) = r.size(i)
        val strip = (w * 1.4f).toInt().coerceAtLeast(1)
        if (h <= w * 2.2f) listOf(Part(i, 0, w, h, h))
        else (0 until h step strip).map { Part(i, it, w, minOf(strip, h - it), h) }
    }
    val pageCount = r.pages
    val reads get() = r.reads

    /** Strips of one page join up without a gap. */
    fun first(i: Int) = parts[i].top == 0
    fun last(i: Int) = parts[i].let { it.top + it.h >= it.pageH }
    fun partOf(page: Int, y: Float = 0f): Int =
        parts.indexOfFirst { it.page == page && y < it.top + it.h }.let { if (it >= 0) it else parts.indexOfLast { p -> p.page == page }.coerceAtLeast(0) }

    private val mutex = Mutex()
    private var closed = false
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(i: Int, w: Int): Bitmap? = cache.get("${i}_$w")

    suspend fun render(i: Int, w: Int): Bitmap? = cache.get("${i}_$w") ?: withContext(Dispatchers.IO) {
        mutex.withLock {
            if (closed) return@withLock null
            cache.get("${i}_$w") ?: run {
                // Straight into graphics memory from this background thread: no upload hitch while scrolling.
                val b = paint(i, w)
                val hw = b.copy(Bitmap.Config.HARDWARE, false)?.also { b.recycle() } ?: b
                cache.put("${i}_$w", hw)
                hw
            }
        }
    }

    private fun paint(i: Int, w: Int): Bitmap {
        val part = parts[i]
        val b = Bitmap.createBitmap(w, (w.toLong() * part.h / part.w).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        b.eraseColor(AColor.WHITE)
        r.draw(part.page, b, if (part.h == part.pageH) null else Matrix().apply {
            val s = w.toFloat() / part.w
            setScale(s, s); postTranslate(0f, -part.top * s)
        })
        return b
    }

    /** A plain picture of one part, to share. */
    suspend fun picture(i: Int, w: Int): Bitmap? = ask(null) { paint(i, w) }

    private suspend fun <T> ask(none: T, what: (Engine) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { if (closed) none else runCatching { what(r) }.getOrDefault(none) }
    }

    private val linksOf = HashMap<Int, List<PageLink>>()
    suspend fun find(page: Int, q: String): List<List<RectF>> = ask(emptyList()) { it.find(page, q) }
    suspend fun pick(page: Int, a: Point, b: Point): Picked? = ask(null) { it.pick(page, a, b) }
    suspend fun text(page: Int): String = ask("") { it.text(page) }
    suspend fun links(page: Int): List<PageLink> = ask(emptyList()) { e -> linksOf.getOrPut(page) { e.links(page) } }

    suspend fun close() = mutex.withLock {
        if (!closed) { closed = true; r.close(); pfd.close(); cache.evictAll() }
    }

    companion object {
        /** Throws SecurityException when the PDF is locked and [password] is missing or wrong. */
        fun open(f: File, password: String?): PdfDoc {
            if (password != null) return openWith(f, password).also { PdfPasswords.add(password) }
            try {
                return openWith(f, null)
            } catch (e: SecurityException) {
                // Colleges often reuse one password: try the ones that already worked.
                for (p in PdfPasswords.all()) {
                    try { return openWith(f, p) } catch (_: SecurityException) { }
                }
                throw e
            }
        }

        private fun openWith(f: File, password: String?): PdfDoc {
            val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            var engine: Engine? = null
            try {
                engine = engine(pfd, password)
                return PdfDoc(pfd, engine, password != null)
            } catch (e: Throwable) {
                runCatching { engine?.close() }
                runCatching { pfd.close() }
                throw e
            }
        }

        private fun engine(pfd: ParcelFileDescriptor, password: String?): Engine {
            if (password == null) return NormalEngine(PdfRenderer(pfd))
            if (Build.VERSION.SDK_INT >= 35) {
                return NormalEngine(PdfRenderer(pfd, LoadParams.Builder().setPassword(password).build()))
            }
            if (Build.VERSION.SDK_INT >= 31 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13) {
                return PreVEngine(PdfRendererPreV(pfd, LoadParams.Builder().setPassword(password).build()))
            }
            throw UnlockUnsupported()
        }
    }
}
