package com.harish.vault

import android.content.Context
import android.os.Environment
import android.util.JsonReader
import android.util.JsonToken
import androidx.compose.runtime.Immutable
import java.io.File
import java.util.Locale

@Immutable
data class Doc(
    val id: String,
    val file: File,
    val relPath: String,
    val title: String,
    val category: String,
    val summary: String,
    val source: String,
    val added: Long,
    val size: Long,
    val ext: String,
    val preview: File?,
    val text: String,
    /** True when Claude on the laptop gave this file its name and folder. */
    val claude: Boolean = false,
    /** The file's name as it came from WhatsApp / Downloads. */
    val original: String = "",
) {
    // Lower-cased copies, computed once, so search is instant while typing.
    val titleL: String = title.lowercase(Locale.ROOT)
    val summaryL: String = summary.lowercase(Locale.ROOT)
    val metaL: String = "$category ${file.name} $source $ext".lowercase(Locale.ROOT)
    val textL: String = text.lowercase(Locale.ROOT)
    val kind: Kind = Kind.of(ext)

    /** Same before and after the laptop renames the file (see Favorites). */
    val favKey: String = "${original.ifBlank { file.name }.lowercase(Locale.ROOT)}|$size"

    /** The PDF to show: the file itself, or the laptop's exact copy of a Word/Excel/PowerPoint file. */
    val exactPdf: File? = when {
        kind == Kind.PDF -> file
        preview != null && preview.name.endsWith(".pdf") -> preview
        else -> null
    }
}

enum class Kind(val label: String) {
    PDF("PDF"), WORD("Word"), SHEET("Excel"), SLIDES("Slides"), IMAGE("Image"), TEXT("Text"), OTHER("File");

    companion object {
        fun of(ext: String) = when (ext.lowercase(Locale.ROOT)) {
            "pdf" -> PDF
            "doc", "docx", "odt", "rtf" -> WORD
            "xls", "xlsx", "xlsm", "csv", "ods" -> SHEET
            "ppt", "pptx", "odp" -> SLIDES
            "png", "jpg", "jpeg", "webp" -> IMAGE
            "txt" -> TEXT
            else -> OTHER
        }
    }
}

// Same as the laptop takes from WhatsApp / Downloads: documents only, no pictures or memes.
private val PHONE_DOC_EXTS = setOf(
    "pdf", "doc", "docx", "odt", "rtf", "xls", "xlsx", "xlsm", "csv", "ods", "ppt", "pptx", "odp", "txt",
)

private val SUPPORTED = setOf(
    "pdf", "doc", "docx", "odt", "rtf", "xls", "xlsx", "xlsm", "csv", "ods",
    "ppt", "pptx", "odp", "png", "jpg", "jpeg", "webp", "txt",
)

object Library {
    const val INDEX = ".vault-index.json"

    fun prefs(ctx: Context) = ctx.getSharedPreferences("vault", Context.MODE_PRIVATE)

    fun savedRoot(ctx: Context): File? = prefs(ctx).getString("root", null)?.let(::File)

    fun saveRoot(ctx: Context, f: File) = prefs(ctx).edit().putString("root", f.absolutePath).apply()

    /** Find the synced "College stuff" folder wherever Syncthing put it. */
    fun detectRoot(): File? {
        val sd = Environment.getExternalStorageDirectory()
        val names = listOf("College stuff", "College Stuff", "college stuff")
        names.map { File(sd, it) }.firstOrNull { it.isDirectory }?.let { return it }
        sd.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach { d ->
            d.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("College stuff", true) }
                ?.let { return it }
        }
        return null
    }

    /** Load the laptop's index, then add any file it does not know yet (new from the phone). */
    fun load(root: File): List<Doc> {
        val out = LinkedHashMap<String, Doc>()
        val index = File(root, INDEX)
        val known = HashSet<String>()
        if (index.isFile) runCatching { readIndex(root, index, out, known) }

        root.walkTopDown()
            .onEnter { it == root || !it.name.startsWith(".") }
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase(Locale.ROOT) in SUPPORTED }
            .forEach { f ->
                val rel = f.relativeTo(root).invariantSeparatorsPath
                if (rel !in out) {
                    out[rel] = Doc(
                        id = rel, file = f, relPath = rel, title = f.nameWithoutExtension,
                        category = categoryFromPath(rel), summary = "", source = "Phone",
                        added = f.lastModified(), size = f.length(),
                        ext = f.extension.lowercase(Locale.ROOT), preview = null, text = "",
                    )
                }
            }
        addPhoneSources(out, known)
        // Drop index entries whose file was deleted on the phone.
        return out.values.filter { it.file.exists() }.sortedByDescending { it.added }
    }

    /** Plain reader, for a phone without the synced library (friends): the phone's own documents, by where they came from. */
    fun loadPhone(): List<Doc> {
        val out = LinkedHashMap<String, Doc>()
        addPhoneSources(out, HashSet(), phoneSources(reader = true), bySource = true)
        return out.values.sortedByDescending { it.added }
    }

    fun phoneStamp(): Long = phoneSources(reader = true).sumOf { (d, _) -> d.lastModified() }

    /** Changes whenever the index or a phone source folder changes, so new files show up at once. */
    fun indexStamp(root: File): Long =
        File(root, INDEX).lastModified() + phoneSources().sumOf { (d, _) -> d.lastModified() }

    private val WA_DOCS = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"

    /** Folders on the phone where new documents land before the laptop has sorted them. */
    fun phoneSources(reader: Boolean = false): List<Pair<File, String>> {
        val sd = Environment.getExternalStorageDirectory()
        val wa = File(sd, WA_DOCS)
        val biz = File(sd, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Documents")
        val extra = if (!reader) emptyList() else listOf(
            biz to "WhatsApp Business", File(biz, "Sent") to "WhatsApp Business",
            File(sd, Environment.DIRECTORY_DOCUMENTS) to "Documents",
        ).filter { it.first.isDirectory }
        return extra + listOfNotNull(
            wa.takeIf { it.isDirectory }?.let { it to "WhatsApp" },
            File(wa, "Sent").takeIf { it.isDirectory }?.let { it to "WhatsApp" },
            File(wa, "Private").takeIf { it.isDirectory }?.let { it to "WhatsApp" },
            File(sd, Environment.DIRECTORY_DOWNLOADS).takeIf { it.isDirectory }?.let { it to "Downloads" },
        )
    }

    /** Documents (no pictures) waiting on the phone that the laptop has not sorted yet. */
    private fun addPhoneSources(
        out: MutableMap<String, Doc>, known: HashSet<String>,
        sources: List<Pair<File, String>> = phoneSources(), bySource: Boolean = false,
    ) {
        // Files the laptop already took in, by original name + size, so nothing shows twice.
        out.values.forEach { d ->
            known += "${d.original.lowercase(Locale.ROOT)}|${d.size}"
            known += "${d.file.name.lowercase(Locale.ROOT)}|${d.size}"
        }
        for ((dir, source) in sources) {
            dir.listFiles()?.forEach { f ->
                val ext = f.extension.lowercase(Locale.ROOT)
                if (!f.isFile || f.name.startsWith(".") || ext !in PHONE_DOC_EXTS) return@forEach
                val size = f.length()
                if (!known.add("${f.name.lowercase(Locale.ROOT)}|$size")) return@forEach
                val id = "p:${f.absolutePath}"
                out[id] = Doc(
                    id = id, file = f, relPath = id, title = f.nameWithoutExtension, category = if (bySource) source else "New",
                    summary = "", source = source, added = f.lastModified(), size = size, ext = ext,
                    preview = null, text = "", claude = false, original = f.name,
                )
            }
        }
    }

    private fun readIndex(root: File, index: File, out: MutableMap<String, Doc>, known: MutableSet<String>) {
        JsonReader(index.bufferedReader(bufferSize = 1 shl 16)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                val top = r.nextName()
                if (top == "known") {
                    r.beginArray(); while (r.hasNext()) known += r.nextString(); r.endArray(); continue
                }
                if (top != "docs") { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) {
                    var id = ""; var path = ""; var title = ""; var category = ""; var summary = ""
                    var source = ""; var added = 0L; var size = 0L; var ext = ""; var preview: String? = null
                    var text = ""; var claude = false; var original = ""
                    r.beginObject()
                    while (r.hasNext()) {
                        val name = r.nextName()
                        if (r.peek() == JsonToken.NULL) { r.nextNull(); continue }
                        when (name) {
                            "id" -> id = r.nextString()
                            "path" -> path = r.nextString()
                            "title" -> title = r.nextString()
                            "category" -> category = r.nextString()
                            "summary" -> summary = r.nextString()
                            "source" -> source = r.nextString()
                            "added" -> added = r.nextLong()
                            "size" -> size = r.nextLong()
                            "ext" -> ext = r.nextString()
                            "preview" -> preview = r.nextString()
                            "text" -> text = r.nextString()
                            "claude" -> claude = r.nextBoolean()
                            "original" -> original = r.nextString()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (path.isNotEmpty()) {
                        out[path] = Doc(
                            id = "i$id", file = File(root, path), relPath = path, title = title,
                            category = category, summary = summary, source = source, added = added,
                            size = size, ext = ext, preview = preview?.let { File(root, it) }, text = text,
                            claude = claude, original = original,
                        )
                    }
                }
                r.endArray()
            }
            r.endObject()
        }
    }

    fun categoryFromPath(rel: String): String {
        val parts = rel.split('/')
        return when {
            parts.size >= 3 && parts[0] == "Sorted" && !parts[1].startsWith("_") -> parts[1]
            parts.size >= 3 && parts[0] == "Sorted" -> "New"
            parts.size >= 2 && parts[0] != "Sorted" -> parts[0]
            else -> "College stuff"
        }
    }
}

// ------------------------------------------------------------------ search

@Immutable
data class Hit(val doc: Doc, val score: Int, val snippet: String)

object Search {
    fun words(q: String) = q.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    fun run(docs: List<Doc>, query: String, kind: Kind?): List<Hit> {
        val ws = words(query)
        val pool = if (kind == null) docs else docs.filter { it.kind == kind }
        if (ws.isEmpty()) return pool.map { Hit(it, 0, it.summary) }
        val hits = ArrayList<Hit>()
        for (d in pool) {
            var score = 0
            var all = true
            for (w in ws) {
                var s = 0
                if (d.titleL.contains(w)) s += 12
                if (d.summaryL.contains(w)) s += 5
                if (d.metaL.contains(w)) s += 3
                if (d.textL.contains(w)) s += 1
                if (s == 0) { all = false; break }
                score += s
            }
            if (all) hits += Hit(d, score, snippet(d, ws))
        }
        hits.sortWith(compareByDescending<Hit> { it.score }.thenByDescending { it.doc.added })
        return hits
    }

    private fun snippet(d: Doc, ws: List<String>): String {
        for (w in ws) {
            val i = d.textL.indexOf(w)
            if (i >= 0) {
                val start = (i - 50).coerceAtLeast(0)
                val end = (i + w.length + 90).coerceAtMost(d.text.length)
                val s = d.text.substring(start, end).replace(Regex("\\s+"), " ").trim()
                return (if (start > 0) "…" else "") + s + (if (end < d.text.length) "…" else "")
            }
        }
        return d.summary
    }
}
