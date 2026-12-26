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
    /** Inside a subject: Question Banks, Notes, Lab & Assignments or Syllabus. */
    val type: String = "",
    /** Search words Claude wrote after reading the document. Never shown in lists or results, only under Information. */
    val keywords: String = "",
) {
    // Lower-cased copies, computed once, so search is instant while typing.
    val titleL: String = title.lowercase(Locale.ROOT)
    val summaryL: String = summary.lowercase(Locale.ROOT)
    val metaL: String = "$category $type ${file.name} $source $ext".lowercase(Locale.ROOT)
    val textL: String = text.lowercase(Locale.ROOT)
    val kind: Kind = Kind.of(ext)

    /** Lies in the synced library, so Alder may rename, move or bin it (WhatsApp's own files stay as they are). */
    val inLibrary: Boolean get() = !relPath.contains(':')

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
        val copies = HashSet<String>()
        if (index.isFile) runCatching { readIndex(root, index, out, known, copies) }

        root.walkTopDown()
            .onEnter { it == root || !it.name.startsWith(".") }
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase(Locale.ROOT) in SUPPORTED }
            .forEach { f ->
                val rel = f.relativeTo(root).invariantSeparatorsPath
                // Leaves out exact copies of a listed file, unless that one is gone.
                if (rel !in out && rel !in copies) {
                    out[rel] = Doc(
                        id = rel, file = f, relPath = rel, title = f.nameWithoutExtension,
                        category = categoryFromPath(rel), summary = "", source = "Phone",
                        added = f.lastModified(), size = f.length(),
                        ext = f.extension.lowercase(Locale.ROOT), preview = null, text = "", original = f.name,
                        type = guessType(categoryFromPath(rel), f.name),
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

    private fun readIndex(root: File, index: File, out: MutableMap<String, Doc>, known: MutableSet<String>, copies: MutableSet<String>) {
        val moves = Shelf.moves(root)
        JsonReader(index.bufferedReader(bufferSize = 1 shl 16)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                val top = r.nextName()
                if (top == "known") {
                    r.beginArray(); while (r.hasNext()) known += r.nextString(); r.endArray(); continue
                }
                if (top == "copies") {
                    r.beginArray(); while (r.hasNext()) copies += r.nextString(); r.endArray(); continue
                }
                if (top != "docs") { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) {
                    var id = ""; var path = ""; var title = ""; var category = ""; var summary = ""
                    var source = ""; var added = 0L; var size = 0L; var ext = ""; var preview: String? = null
                    var text = ""; var claude = false; var original = ""; var type = ""; var keywords = ""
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
                            "type" -> type = r.nextString()
                            "keywords" -> keywords = r.nextString()
                            "original" -> original = r.nextString()
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (path.isNotEmpty()) {
                        // Renamed or moved here a moment ago, and the laptop has not listed it again yet.
                        moves[path]?.let { now ->
                            if (now.substringAfterLast('/') != path.substringAfterLast('/')) title = Shelf.titleOf(now)
                            if (now.substringBeforeLast('/') != path.substringBeforeLast('/')) {
                                category = categoryFromPath(now); type = guessType(category, title)
                            }
                            path = now
                        }
                        out[path] = Doc(
                            id = "i$id", file = File(root, path), relPath = path, title = title,
                            category = category, summary = summary, source = source, added = added,
                            size = size, ext = ext, preview = preview?.let { File(root, it) }, text = text,
                            claude = claude, original = original, type = type, keywords = keywords,
                        )
                    }
                }
                r.endArray()
            }
            r.endObject()
        }
    }

    /** Folders made by hand show under the subject's name (same list as laptop/vault/config.py). */
    private val ALIASES = mapOf(
        "maths" to "Mathematics", "math" to "Mathematics", "mathematics" to "Mathematics", "chemistry" to "Chemistry",
        "ec" to "EC", "electronics" to "EC", "ai" to "AI", "c programming" to "C Programming", "kannada" to "Kannada",
    )

    fun categoryFromPath(rel: String): String {
        val parts = rel.split('/')
        return when {
            parts.size >= 3 && parts[0] == "Sorted" && !parts[1].startsWith("_") -> parts[1]
            parts[0] == "Sorted" -> "New"
            parts.size >= 2 -> ALIASES[parts[0].lowercase(Locale.ROOT)] ?: parts[0]
            else -> "Other"
        }
    }

    fun guessType(category: String, name: String): String {
        if (category !in SUBJECTS) return ""
        val n = name.lowercase(Locale.ROOT).replace('_', ' ')
        return when {
            Regex("question|\\bqb\\d*\\b|\\bpyq").containsMatchIn(n) -> "Question Banks"
            "syllabus" in n -> "Syllabus"
            Regex("\\blab\\b|manual|assignment|experiment|worksheet|report").containsMatchIn(n) -> "Lab & Assignments"
            else -> "Notes"
        }
    }
}

// ------------------------------------------------------------------ search

@Immutable
data class Hit(val doc: Doc, val score: Int, val snippet: String)

object Search {
    fun words(q: String) = q.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    fun run(docs: List<Doc>, query: String, kind: Kind?, folder: String? = null, type: String? = null, since: Long = 0): List<Hit> {
        val ws = words(query)
        val pool = docs.filter {
            (kind == null || it.kind == kind) && (folder == null || it.category == folder) &&
                (type == null || it.type == type) && it.added >= since
        }
        if (ws.isEmpty()) return pool.map { Hit(it, 0, it.summary) }
        val phrases = ws.zipWithNext { a, b -> "$a $b" }
        val full = ArrayList<Hit>()
        for (d in pool) {
            var score = 0
            var all = true
            for (w in ws) {
                val s = points(d, w)
                if (s == 0) { all = false; break }
                score += s
            }
            if (!all) continue
            // "module 5" together counts far more than a "module" here and a "5" there.
            for (p in phrases) score += when {
                has(d.titleL, p) -> 14
                has(d.keywords, p) -> 10
                has(d.textL, p) -> 4
                else -> 0
            }
            full += Hit(d, score, snippet(d, ws))
        }
        val hits = full.ifEmpty { close(pool, ws) }
        return hits.sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.doc.added })
    }

    private fun points(d: Doc, w: String): Int {
        var s = 0
        if (has(d.titleL, w)) s += 12
        if (has(d.keywords, w)) s += 6
        if (has(d.summaryL, w)) s += 5
        if (has(d.metaL, w)) s += 3
        if (has(d.textL, w)) s += 1
        return s
    }

    /** Contains it; a number at either end must stand alone, so "5" does not find "15" or "2025". */
    private fun has(text: String, w: String): Boolean {
        val a = w[0].isDigit(); val b = w[w.length - 1].isDigit()
        var i = text.indexOf(w)
        while (i >= 0) {
            val e = i + w.length
            if (!(a && i > 0 && text[i - 1].isDigit()) && !(b && e < text.length && text[e].isDigit())) return true
            i = text.indexOf(w, i + 1)
        }
        return false
    }

    /** Nothing has every word: forgive typing mistakes, and let one word in three be missing. */
    private fun close(pool: List<Doc>, ws: List<String>): List<Hit> {
        val out = ArrayList<Hit>()
        for (d in pool) {
            val own by lazy(LazyThreadSafetyMode.NONE) { words("${d.title} ${d.keywords}").toSet() }
            var score = 0
            var n = 0
            for (w in ws) {
                val s = points(d, w).let { p -> if (p > 0) p else if (w.length >= 4 && own.any { near(it, w) }) 4 else 0 }
                if (s > 0) { n++; score += s }
            }
            if (n > 0 && n * 3 >= ws.size * 2) out += Hit(d, score + n * 20, snippet(d, ws))
        }
        return out
    }

    /** One letter wrong, missing, extra or swapped; two in a long word. */
    private fun near(a: String, b: String): Boolean {
        val max = if (b.length >= 8) 2 else 1
        if (kotlin.math.abs(a.length - b.length) > max || a[0] != b[0]) return false
        var before = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) row[j] = minOf(row[j], before[j - 2] + 1)
            }
            before = last; last = row
        }
        return last[b.length] <= max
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
