package com.harish.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File

/** First-page thumbnails for PDFs and images: memory cache -> disk cache -> render. */
object Thumbs {
    // Sharp enough for the big two-column previews (about half the screen width).
    private const val WIDTH = 540

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(3)

    private val mem = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 5).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun src(d: Doc): File = d.exactPdf?.takeIf { it.isFile } ?: d.file

    // Built only from what is already in memory: no storage access while scrolling.
    // The exact-copy PDF's name is a content hash, so it changes whenever the document does.
    private fun key(d: Doc) = "w${WIDTH}_${d.relPath.hashCode()}_${d.size}_${d.added}_${d.exactPdf?.name ?: ""}"

    fun cached(d: Doc): Bitmap? = mem.get(key(d))

    fun supports(d: Doc) = d.exactPdf != null || d.kind == Kind.IMAGE

    suspend fun load(ctx: Context, d: Doc): Bitmap? {
        if (!supports(d)) return null
        val k = key(d)
        mem.get(k)?.let { return it }
        return withContext(io) {
            val disk = File(ctx.cacheDir, "thumbs/$k.webp")
            val bmp = if (disk.isFile) BitmapFactory.decodeFile(disk.path) else render(d)?.also { b ->
                runCatching {
                    disk.parentFile?.mkdirs()
                    disk.outputStream().use { b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 82, it) }
                }
            }
            bmp?.also { b -> b.prepareToDraw(); mem.put(k, b) }
        }
    }

    private fun render(d: Doc): Bitmap? = runCatching {
        when {
            d.exactPdf != null -> ParcelFileDescriptor.open(src(d), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    r.openPage(0).use { p ->
                        val h = (WIDTH * p.height.toFloat() / p.width).toInt().coerceIn(1, WIDTH * 2)
                        val b = Bitmap.createBitmap(WIDTH, h, Bitmap.Config.ARGB_8888)
                        b.eraseColor(Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        b
                    }
                }
            }
            d.kind == Kind.IMAGE -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(d.file.path, o)
                var s = 1
                while (o.outWidth / (s * 2) >= WIDTH) s *= 2
                BitmapFactory.decodeFile(d.file.path, BitmapFactory.Options().apply { inSampleSize = s })
            }
            else -> null
        }
    }.getOrNull()
}
