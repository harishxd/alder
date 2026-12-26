package com.harish.vault.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.harish.vault.Doc
import com.harish.vault.MainActivity
import com.harish.vault.OpenActivity
import com.harish.vault.R
import com.harish.vault.Thumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()

fun uriFor(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "com.harish.vault.files", f)

fun mime(doc: Doc): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(doc.ext.lowercase()) ?: "application/octet-stream"

fun openWith(ctx: Context, doc: Doc) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(ctx, doc.file), mime(doc)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        // Alder itself can open these types too: leave it out of its own list.
        ctx.startActivity(
            Intent.createChooser(i, "Open with").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(ctx, OpenActivity::class.java))),
        )
    } catch (e: ActivityNotFoundException) {
        toast(ctx, "No app can open this file")
    }
}

fun share(ctx: Context, docs: List<Doc>) {
    if (docs.isEmpty()) return
    send(ctx, docs.map { uriFor(ctx, it.file) }, docs.map(::mime).distinct().singleOrNull() ?: "*/*", if (docs.size == 1) docs[0].title else "${docs.size} documents")
}

private fun send(ctx: Context, uris: List<Uri>, type: String, title: String) {
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    i.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    i.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    ctx.startActivity(Intent.createChooser(i, title))
}

/** One page as a picture, e.g. to send a single question to a friend. */
suspend fun sharePage(ctx: Context, doc: Doc, pdf: PdfDoc, part: Int) {
    val b = pdf.picture(part, 1600) ?: return toast(ctx, "Couldn't make the picture")
    val f = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "shared").apply { deleteRecursively(); mkdirs() }
        val name = doc.title.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").trim().take(60)
        File(dir, "$name - page ${pdf.parts[part].page + 1}.png").also { o -> o.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    send(ctx, listOf(uriFor(ctx, f)), "image/png", doc.title)
}

fun printPdf(ctx: Context, title: String, file: File) {
    ctx.getSystemService(PrintManager::class.java).print(title, object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, stop: CancellationSignal?, back: LayoutResultCallback, extras: Bundle?) =
            back.onLayoutFinished(PrintDocumentInfo.Builder("$title.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)

        override fun onWrite(pages: Array<out PageRange>?, to: ParcelFileDescriptor, stop: CancellationSignal?, back: WriteResultCallback) {
            CoroutineScope(Dispatchers.IO).launch {
                val r = runCatching { file.inputStream().use { i -> FileOutputStream(to.fileDescriptor).use { i.copyTo(it) } } }
                withContext(Dispatchers.Main) { if (r.isSuccess) back.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) else back.onWriteFailed(null) }
            }
        }
    }, null)
}

/** An icon on the phone's home screen that opens this document. */
fun pinToHome(ctx: Context, doc: Doc) {
    val sm = ctx.getSystemService(ShortcutManager::class.java)
    if (!sm.isRequestPinShortcutSupported) return toast(ctx, "This home screen doesn't allow it")
    val icon = Thumbs.cached(doc)?.let { t ->
        // The first page on a white square.
        val s = 432
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val soft = t.copy(Bitmap.Config.ARGB_8888, false)
        Canvas(out).apply {
            drawColor(Color.WHITE)
            val w = s * 0.66f
            val k = w / soft.width
            translate((s - w) / 2, s * 0.19f); scale(k, k); drawBitmap(soft, 0f, 0f, null)
        }
        Icon.createWithAdaptiveBitmap(out)
    } ?: Icon.createWithResource(ctx, R.mipmap.ic_launcher)
    sm.requestPinShortcut(
        ShortcutInfo.Builder(ctx, "doc:${doc.favKey.hashCode()}").setShortLabel(doc.title.take(40)).setIcon(icon)
            .setIntent(Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("doc", doc.favKey).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            .build(),
        null,
    )
}
