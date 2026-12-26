package com.harish.vault

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile

/** A file another app (WhatsApp, My Files, Gmail, a browser…) asked Vault to open. */
object Incoming {
    private val MIME_EXT = mapOf(
        "application/pdf" to "pdf",
        "application/x-pdf" to "pdf",
        "application/msword" to "doc",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
        "application/vnd.oasis.opendocument.text" to "odt",
        "application/rtf" to "rtf",
        "text/rtf" to "rtf",
        "application/vnd.ms-excel" to "xls",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.ms-excel.sheet.macroenabled.12" to "xlsm",
        "application/vnd.oasis.opendocument.spreadsheet" to "ods",
        "text/csv" to "csv",
        "text/comma-separated-values" to "csv",
        "application/csv" to "csv",
        "application/vnd.ms-powerpoint" to "ppt",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
        "application/vnd.oasis.opendocument.presentation" to "odp",
    )

    /**
     * Copies the file into the app's cache (the other app's permission is temporary, and PDFs need a
     * real file), works out its type and returns it ready for the viewer. Blocking: call off the main thread.
     */
    fun load(ctx: Context, uri: Uri, intentType: String?, lookup: Boolean = true): Doc {
        val cr = ctx.contentResolver
        var name = ""
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0).orEmpty()
            }
        }
        if (name.isBlank()) name = uri.lastPathSegment.orEmpty()
        // The name comes from another app: keep only a plain file name, never a path.
        name = name.substringAfterLast('/').replace(Regex("[\\\\:\\p{Cntrl}]"), "_").trim().trimStart('.').takeLast(120)
        if (name.isBlank()) name = "Document"

        val base = File(ctx.cacheDir, "incoming")
        val old = System.currentTimeMillis() - 24 * 3600_000L
        base.listFiles()?.forEach { if (it.lastModified() < old) it.deleteRecursively() }
        val dir = File(base, UUID.randomUUID().toString()).apply { mkdirs() }
        val tmp = File(dir, "file.part")
        (cr.openInputStream(uri) ?: error("cannot open")).use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 16) } }

        val nameExt = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val ext = sniff(tmp)
            ?: nameExt.takeIf { Kind.of(it) != Kind.OTHER }
            ?: fromMime(intentType) ?: fromMime(runCatching { cr.getType(uri) }.getOrNull())
            ?: nameExt
        val stem = if (nameExt.isNotEmpty() && (nameExt == ext || Kind.of(nameExt) != Kind.OTHER)) name.substringBeforeLast('.') else name.trimEnd('.')
        val file = File(dir, if (ext.isEmpty()) stem else "$stem.$ext")
        if (!tmp.renameTo(file)) error("cannot store")

        val doc = Doc(
            id = "open:${dir.name}", file = file, relPath = file.name, title = stem,
            category = "Opened from another app", summary = "", source = "Another app",
            added = System.currentTimeMillis(), size = file.length(), ext = ext,
            preview = null, text = "", original = file.name,
        )
        // Word/Excel/PowerPoint: if the laptop already made an exact copy of this very file, show that one.
        return if (lookup && (doc.kind == Kind.WORD || doc.kind == Kind.SHEET || doc.kind == Kind.SLIDES)) inLibrary(ctx, doc) ?: doc else doc
    }

    private fun fromMime(type: String?): String? {
        val t = type?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return null
        return MIME_EXT[t]
            ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(t)?.takeIf { Kind.of(it) != Kind.OTHER }
            ?: if (t.startsWith("text/")) "txt" else null
    }

    /** Type from the content itself, for files whose name or declared type is wrong or missing. */
    private fun sniff(f: File): String? = runCatching {
        val head = ByteArray(1024)
        val n = f.inputStream().use { it.read(head) }.coerceAtLeast(0)
        val s = String(head, 0, n, Charsets.ISO_8859_1)
        when {
            s.contains("%PDF-") -> "pdf"
            s.startsWith("{\\rtf") -> "rtf"
            s.startsWith("PK") -> ZipFile(f).use { z ->
                when {
                    z.getEntry("word/document.xml") != null -> "docx"
                    z.getEntry("xl/vbaProject.bin") != null -> "xlsm"
                    z.getEntry("xl/workbook.xml") != null -> "xlsx"
                    z.getEntry("ppt/presentation.xml") != null -> "pptx"
                    else -> null
                }
            }
            else -> null
        }
    }.getOrNull()

    private fun inLibrary(ctx: Context, d: Doc): Doc? = runCatching {
        if (!Environment.isExternalStorageManager()) return null
        val root = Library.savedRoot(ctx)?.takeIf { it.isDirectory } ?: return null
        Library.load(root).firstOrNull {
            it.exactPdf?.isFile == true && it.size == d.size && it.ext.equals(d.ext, true) && sameBytes(it.file, d.file)
        }
    }.getOrNull()

    private fun sameBytes(a: File, b: File): Boolean {
        if (a.length() != b.length()) return false
        a.inputStream().buffered(1 shl 16).use { x ->
            b.inputStream().buffered(1 shl 16).use { y ->
                while (true) {
                    val c = x.read()
                    if (c != y.read()) return false
                    if (c < 0) return true
                }
            }
        }
    }
}
