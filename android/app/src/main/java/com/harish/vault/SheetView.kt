package com.harish.vault

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A spreadsheet remembers how far it was scrolled when saved, and the LibreOffice engine then leaves out
 * every row above that point from the PDF. This resets it, in the temporary copy only.
 */
object SheetView {
    fun reset(f: File) {
        runCatching {
            when (f.extension.lowercase()) {
                "xlsx", "xlsm" -> rewrite(f, { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }) {
                    it.replace(Regex(""" topLeftCell="[A-Z]+[0-9]+""""), "")
                }
                "ods" -> rewrite(f, { it == "settings.xml" }) { s ->
                    // Frozen rows need their position: leave those sheets alone.
                    if (Regex("""SplitMode"[^>]*>2<""").containsMatchIn(s)) s
                    else s.replace(Regex("""(config:name="Position(?:Left|Right|Top|Bottom)"[^>]*>)\d+<"""), "$10<")
                }
                "xls" -> resetXls(f)
            }
        }
    }

    private fun rewrite(f: File, wanted: (String) -> Boolean, change: (String) -> String) {
        val out = File(f.parentFile, "unscrolled.tmp")
        try {
            var changed = false
            ZipFile(f).use { z ->
                ZipOutputStream(out.outputStream().buffered(1 shl 16)).use { o ->
                    o.setLevel(1)
                    for (e in z.entries()) {
                        o.putNextEntry(ZipEntry(e.name))
                        z.getInputStream(e).use { i ->
                            if (wanted(e.name)) {
                                val old = i.readBytes().toString(Charsets.UTF_8)
                                val new = change(old)
                                if (new != old) changed = true
                                o.write(new.toByteArray())
                            } else i.copyTo(o, 1 shl 16)
                        }
                        o.closeEntry()
                    }
                }
            }
            if (changed) out.renameTo(f)
        } finally { out.delete() }
    }

    /** Old .xls: each sheet has a WINDOW2 record (type 0x023E, 18 bytes: flags, first row, first column…). */
    private fun resetXls(f: File) {
        val b = f.readBytes()
        val at = (0..b.size - 22).filter { i ->
            b[i] == 0x3E.toByte() && b[i + 1] == 2.toByte() && b[i + 2] == 18.toByte() && b[i + 3] == 0.toByte()
        }
        RandomAccessFile(f, "rw").use { r -> at.forEach { r.seek(it + 6L); r.write(ByteArray(4)) } }
    }
}
