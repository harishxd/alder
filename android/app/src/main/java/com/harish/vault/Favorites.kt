package com.harish.vault

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Starred documents. Each is remembered by its original name and size, so it stays a favorite when Claude on
 * the laptop renames it or moves it to another folder.
 */
object Favorites {
    private val since = mutableStateMapOf<String, Long>()

    /** Starred files that came from another app (e.g. a mail attachment): the app keeps its own copy of those. */
    private var kept by mutableStateOf<List<Doc>>(emptyList())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val files = Mutex()
    private var ready = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("favorites", Context.MODE_PRIVATE)
    private fun keptDir(ctx: Context) = File(ctx.filesDir, "favorites")
    private fun folderOf(ctx: Context, key: String) = File(keptDir(ctx), Integer.toHexString(key.hashCode()))

    fun init(context: Context) {
        if (ready) return
        ready = true
        val ctx = context.applicationContext
        prefs(ctx).all.forEach { (k, v) -> if (v is Long) since[k] = v }
        scope.launch { reloadKept(ctx) }
    }

    fun has(d: Doc) = since.containsKey(d.favKey)
    fun since(d: Doc) = since[d.favKey] ?: 0L

    /** The starred ones among [docs], plus the kept copies that are not in there; newest star first. */
    fun of(docs: List<Doc>): List<Doc> {
        if (since.isEmpty()) return emptyList()
        return (docs + kept).filter { has(it) }.distinctBy { it.favKey }.sortedByDescending { since(it) }
    }

    fun toggle(context: Context, d: Doc) {
        val ctx = context.applicationContext
        val key = d.favKey
        if (since.containsKey(key)) {
            since.remove(key)
            prefs(ctx).edit().remove(key).apply()
        } else {
            val now = System.currentTimeMillis()
            since[key] = now
            prefs(ctx).edit().putLong(key, now).apply()
        }
        val temporary = d.file.path.startsWith(ctx.cacheDir.path)
        scope.launch {
            withContext(Dispatchers.IO) {
                files.withLock {
                    val dir = folderOf(ctx, key)
                    runCatching {
                        // Decided by the star as it is now, so quick double taps end up right.
                        if (!since.containsKey(key)) dir.deleteRecursively()
                        else if (temporary) { dir.mkdirs(); d.file.copyTo(File(dir, d.file.name), overwrite = true) }
                    }
                }
            }
            reloadKept(ctx)
        }
    }

    private suspend fun reloadKept(ctx: Context) {
        kept = withContext(Dispatchers.IO) {
            files.withLock {
                keptDir(ctx).listFiles().orEmpty().mapNotNull { dir ->
                    val f = dir.listFiles()?.firstOrNull { it.isFile } ?: return@mapNotNull null
                    Doc(
                        id = "kept:${dir.name}", file = f, relPath = "kept:${dir.name}/${f.name}", title = f.nameWithoutExtension,
                        category = "Opened from another app", summary = "", source = "Another app", added = f.lastModified(),
                        size = f.length(), ext = f.extension.lowercase(Locale.ROOT), preview = null, text = "",
                    )
                }
            }
        }
    }
}
