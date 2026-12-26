package com.harish.vault

import android.content.Context
import android.graphics.RectF
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** How the pages of a document are coloured. */
enum class PageColor(val label: String) { NORMAL("Original"), WARM("Warm paper"), NIGHT("Night") }

/** Where the user stopped reading: list position, page count and when. */
@Immutable
data class Place(val page: Int, val offset: Int, val total: Int, val at: Long) {
    val part: Float get() = if (total <= 1) 1f else (page + 1f) / total
}

/** A marked passage. Rectangles are in page points. */
@Immutable
data class Mark(val page: Int, val color: Int, val text: String, val rects: List<RectF>)

/** Reading progress, bookmarks, highlights and reader settings, remembered per document (by [Doc.favKey]). */
object Reading {
    val places = mutableStateMapOf<String, Place>()
    private val bookmarks = mutableStateMapOf<String, Set<Int>>()
    private val marks = mutableStateMapOf<String, List<Mark>>()
    var color by mutableStateOf(PageColor.NORMAL); private set
    var keepOn by mutableStateOf(false); private set
    private var ready = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("reading", Context.MODE_PRIVATE)

    fun init(ctx: Context) {
        if (ready) return
        ready = true
        for ((k, v) in prefs(ctx).all) runCatching {
            when {
                k == "color" -> color = PageColor.valueOf(v as String)
                k == "keepOn" -> keepOn = v as Boolean
                k.startsWith("p:") -> (v as String).split('|').let { places[k.drop(2)] = Place(it[0].toInt(), it[1].toInt(), it[2].toInt(), it[3].toLong()) }
                k.startsWith("b:") -> bookmarks[k.drop(2)] = (v as String).split(',').map { it.toInt() }.toSortedSet()
                k.startsWith("h:") -> marks[k.drop(2)] = parse(v as String)
            }
        }
    }

    fun choose(ctx: Context, c: PageColor) { color = c; prefs(ctx).edit().putString("color", c.name).apply() }
    fun keepOn(ctx: Context, on: Boolean) { keepOn = on; prefs(ctx).edit().putBoolean("keepOn", on).apply() }

    fun place(d: Doc): Place? = places[d.favKey]
    fun save(ctx: Context, d: Doc, page: Int, offset: Int, total: Int) {
        val p = Place(page, offset, total, System.currentTimeMillis())
        places[d.favKey] = p
        prefs(ctx).edit().putString("p:${d.favKey}", "${p.page}|${p.offset}|${p.total}|${p.at}").apply()
    }

    /** Last opened first. */
    fun opened(docs: List<Doc>, max: Int): List<Doc> =
        docs.filter { places.containsKey(it.favKey) }.distinctBy { it.favKey }.sortedByDescending { places[it.favKey]!!.at }.take(max)

    fun bookmarks(d: Doc): Set<Int> = bookmarks[d.favKey] ?: emptySet()
    fun toggleBookmark(ctx: Context, d: Doc, page: Int) {
        val now = bookmarks(d).let { if (page in it) it - page else it + page }.toSortedSet()
        val e = prefs(ctx).edit()
        if (now.isEmpty()) { bookmarks.remove(d.favKey); e.remove("b:${d.favKey}") }
        else { bookmarks[d.favKey] = now; e.putString("b:${d.favKey}", now.joinToString(",")) }
        e.apply()
    }

    fun marks(d: Doc): List<Mark> = marks[d.favKey] ?: emptyList()
    fun mark(ctx: Context, d: Doc, m: Mark) = store(ctx, d, (marks(d) + m).sortedWith(compareBy({ it.page }, { it.rects.firstOrNull()?.top ?: 0f })))
    fun unmark(ctx: Context, d: Doc, m: Mark) = store(ctx, d, marks(d) - m)

    private fun store(ctx: Context, d: Doc, list: List<Mark>) {
        val e = prefs(ctx).edit()
        if (list.isEmpty()) { marks.remove(d.favKey); e.remove("h:${d.favKey}") }
        else {
            marks[d.favKey] = list
            val a = JSONArray()
            list.forEach { m ->
                val r = JSONArray()
                m.rects.forEach { r.put(it.left.toDouble()).put(it.top.toDouble()).put(it.right.toDouble()).put(it.bottom.toDouble()) }
                a.put(JSONObject().put("p", m.page).put("c", m.color).put("t", m.text).put("r", r))
            }
            e.putString("h:${d.favKey}", a.toString())
        }
        e.apply()
    }

    private fun parse(s: String): List<Mark> {
        val a = JSONArray(s)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val r = o.getJSONArray("r")
            Mark(o.getInt("p"), o.getInt("c"), o.getString("t"), (0 until r.length() step 4).map { k ->
                RectF(r.getDouble(k).toFloat(), r.getDouble(k + 1).toFloat(), r.getDouble(k + 2).toFloat(), r.getDouble(k + 3).toFloat())
            })
        }
    }
}
