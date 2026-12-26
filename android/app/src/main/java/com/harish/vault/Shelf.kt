package com.harish.vault

import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private fun free(f: File): File {
    if (!f.exists()) return f
    for (i in 2..999) File(f.parentFile, "${f.nameWithoutExtension} ($i).${f.extension}").let { if (!it.exists()) return it }
    error("too many copies")
}

private fun relocate(from: File, to: File): Boolean {
    to.parentFile?.mkdirs()
    if (from.renameTo(to)) return true
    // Another storage volume: copy, check, then remove.
    from.copyTo(to)
    if (to.length() != from.length()) { to.delete(); return false }
    return from.delete()
}

/**
 * Renaming and moving files of the synced library. The laptop notices by itself and updates its index; until that
 * comes back, the change is remembered here so the app shows it at once.
 */
object Shelf {
    private const val WAITING = "Sorted/_Waiting for Claude"
    private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2} ")
    private lateinit var store: File

    fun init(filesDir: File) { store = File(filesDir, "moves.json") }

    fun titleOf(path: String) = path.substringAfterLast('/').substringBeforeLast('.').replace(DATE, "")

    private fun read(): MutableMap<String, String> = runCatching {
        val o = JSONObject(store.readText())
        o.keys().asSequence().associateWithTo(LinkedHashMap()) { o.getString(it) }
    }.getOrDefault(LinkedHashMap())

    /** Old path to new path, for files that are at the new place and no longer at the old one. */
    @Synchronized
    fun moves(root: File): Map<String, String> {
        val all = read()
        if (all.isEmpty()) return all
        val live = all.filter { (old, now) -> File(root, now).isFile && !File(root, old).exists() }
        if (live.size != all.size) store.writeText(JSONObject(live).toString())
        return live
    }

    @Synchronized
    private fun note(old: String, now: String) {
        val all = read()
        // The laptop may still list the very first name: point every earlier step at the newest place.
        all.entries.filter { it.value == old }.forEach { it.setValue(now) }
        all[old] = now
        all.remove(now)
        store.writeText(JSONObject(all as Map<*, *>).toString())
    }

    private fun put(root: File, d: Doc, to: File): Boolean {
        if (!d.inLibrary || !d.file.isFile) return false
        if (to == d.file) return true
        val target = free(to)
        if (!relocate(d.file, target)) return false
        note(d.relPath, target.relativeTo(root).invariantSeparatorsPath)
        return true
    }

    fun rename(root: File, d: Doc, title: String): Boolean {
        val clean = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(110)
        if (clean.isEmpty()) return false
        val date = DATE.find(d.file.name)?.value.orEmpty()
        return put(root, d, File(d.file.parentFile, "$date$clean.${d.file.extension}"))
    }

    fun move(root: File, d: Doc, folder: String) = put(root, d, File(root, "Sorted/$folder/${d.file.name}"))

    /** Puts a copy where the laptop picks up new files. */
    fun toLaptop(root: File, f: File, name: String): File? {
        val to = free(File(root, "$WAITING/$name"))
        to.parentFile?.mkdirs()
        // Under a hidden name until complete, so the laptop never sees half a file.
        val part = File(to.parentFile, ".${to.name}.part")
        f.copyTo(part, overwrite = true)
        part.setLastModified(f.lastModified())
        return to.takeIf { part.renameTo(it) }
    }
}

/** Deleted documents wait here for 30 days and can be put back. */
object Bin {
    const val DAYS = 30
    data class Item(val file: File, val title: String, val from: String, val at: Long)

    private val dir get() = File(Environment.getExternalStorageDirectory(), ".alder-bin")
    private val list get() = File(dir, "bin.json")

    @Synchronized
    fun items(): List<Item> = runCatching {
        val a = JSONArray(list.readText())
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Item(File(dir, it.getString("name")), it.getString("title"), it.getString("from"), it.getLong("at")) }
            .filter { it.file.isFile }
    }.getOrDefault(emptyList())

    private fun save(items: List<Item>) {
        dir.mkdirs()
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("name", it.file.name).put("title", it.title).put("from", it.from).put("at", it.at)) }
        val tmp = File(dir, "bin.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(list)
    }

    @Synchronized
    fun put(d: Doc): Boolean {
        if (!d.file.isFile) return false
        dir.mkdirs()
        val now = System.currentTimeMillis()
        val to = free(File(dir, "$now ${d.file.name.takeLast(150)}"))
        // Listed first: a file is never in the bin without a way back.
        val item = Item(to, d.title, d.file.absolutePath, now)
        val before = items()
        save(listOf(item) + before)
        if (relocate(d.file, to)) return true
        save(before)
        return false
    }

    @Synchronized
    fun restore(i: Item): Boolean {
        if (!relocate(i.file, free(File(i.from)))) return false
        save(items().filter { it.file != i.file })
        return true
    }

    @Synchronized
    fun erase(gone: List<Item>) {
        gone.forEach { it.file.delete() }
        save(items())
    }

    fun tidy() {
        val old = System.currentTimeMillis() - DAYS * 86_400_000L
        items().filter { it.at < old }.takeIf { it.isNotEmpty() }?.let(::erase)
    }
}
