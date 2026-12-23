package com.harish.vault

import android.content.Context
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** A video, sound or animated GIF on a slide. Position and size are fractions of the slide. */
data class SlideClip(
    val page: Int, val x: Float, val y: Float, val w: Float, val h: Float, val rotation: Float,
    val entry: String, val type: Type,
    /** Cropped-away part of a GIF: left, top, right, bottom as fractions. */
    val crop: List<Float> = listOf(0f, 0f, 0f, 0f),
) {
    enum class Type { VIDEO, AUDIO, GIF }
}

/**
 * Finds the moving parts of a .pptx. The laptop's exact copy is a PDF, which can only hold still
 * pictures, so the viewer puts these back on top of the page, exactly where the slide has them.
 */
object SlideMedia {
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    /** Page number -> clips. Empty when the PDF's pages don't match the slides one to one. */
    fun find(pptx: File, pdfPages: Int): Map<Int, List<SlideClip>> = ZipFile(pptx).use { z ->
        val pres = xml(z, "ppt/presentation.xml") ?: return emptyMap()
        val presRels = rels(z, "ppt/presentation.xml")
        val slides = pres.all("sldId").mapNotNull { presRels[it.getAttributeNS(R, "id")] }
        if (slides.size != pdfPages) return emptyMap()
        val size = pres.all("sldSz").firstOrNull() ?: return emptyMap()
        val sw = size.getAttribute("cx").toFloat()
        val sh = size.getAttribute("cy").toFloat()
        val out = ArrayList<SlideClip>()
        slides.forEachIndexed { page, path ->
            val rels = rels(z, path)
            // Most slides have nothing moving: skip them without reading their (big) XML.
            if (rels.values.none { kind(it) != null }) return@forEachIndexed
            val tree = xml(z, path)?.all("spTree")?.firstOrNull() ?: return@forEachIndexed
            walk(tree, page, sw, sh, 1f, 1f, 0f, 0f, rels, z, out)
        }
        out.groupBy { it.page }
    }

    /** Players need a real file: unpack the clip into the cache (once per document). */
    @Synchronized
    fun extract(ctx: Context, pptx: File, entry: String): File {
        val dir = File(ctx.cacheDir, "slide-media")
        val key = "${pptx.path}|${pptx.length()}|${pptx.lastModified()}|$entry".hashCode().toUInt().toString(16)
        val f = File(dir, "$key.${entry.substringAfterLast('.')}")
        if (f.isFile) { f.setLastModified(System.currentTimeMillis()); return f }
        dir.mkdirs()
        val old = System.currentTimeMillis() - 24 * 3600_000L
        dir.listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
        val part = File(dir, "$key.part")
        ZipFile(pptx).use { z -> z.getInputStream(z.getEntry(entry)).use { i -> part.outputStream().use { i.copyTo(it, 1 shl 16) } } }
        if (!part.renameTo(f)) error("cannot store clip")
        return f
    }

    /** Position on the slide = position in the group * scale + shift (sx, sy, dx, dy). */
    private fun walk(
        parent: Element, page: Int, sw: Float, sh: Float, sx: Float, sy: Float, dx: Float, dy: Float,
        rels: Map<String, String>, z: ZipFile, out: MutableList<SlideClip>,
    ) {
        for (e in parent.kids()) when (e.localName) {
            "grpSp" -> {
                val xf = e.kid("grpSpPr")?.kid("xfrm")
                val off = xf?.kid("off"); val ext = xf?.kid("ext")
                val cOff = xf?.kid("chOff"); val cExt = xf?.kid("chExt")
                if (off == null || ext == null || cOff == null || cExt == null) {
                    walk(e, page, sw, sh, sx, sy, dx, dy, rels, z, out)
                } else {
                    val gx = ext.num("cx") / cExt.num("cx").coerceAtLeast(1f)
                    val gy = ext.num("cy") / cExt.num("cy").coerceAtLeast(1f)
                    walk(
                        e, page, sw, sh, sx * gx, sy * gy,
                        dx + sx * (off.num("x") - cOff.num("x") * gx),
                        dy + sy * (off.num("y") - cOff.num("y") * gy), rels, z, out,
                    )
                }
            }
            "pic" -> {
                val xf = e.kid("spPr")?.kid("xfrm") ?: continue
                val off = xf.kid("off") ?: continue
                val ext = xf.kid("ext") ?: continue
                val ids = e.all("media").map { it.getAttributeNS(R, "embed") } +
                    e.all("videoFile").map { it.getAttributeNS(R, "link") } +
                    e.all("audioFile").map { it.getAttributeNS(R, "link") } +
                    e.all("blip").map { it.getAttributeNS(R, "embed") }
                val entry = ids.mapNotNull { rels[it] }.firstOrNull { kind(it) != null && z.getEntry(it) != null } ?: continue
                val src = e.all("srcRect").firstOrNull()
                out += SlideClip(
                    page, (dx + sx * off.num("x")) / sw, (dy + sy * off.num("y")) / sh,
                    sx * ext.num("cx") / sw, sy * ext.num("cy") / sh, xf.num("rot") / 60000f,
                    entry, kind(entry)!!,
                    listOf("l", "t", "r", "b").map { ((src?.num(it) ?: 0f) / 100000f).coerceIn(0f, 0.95f) },
                )
            }
        }
    }

    private fun kind(path: String) = when (path.substringAfterLast('.').lowercase(Locale.ROOT)) {
        "mp4", "m4v", "mov", "webm", "mkv", "3gp", "avi", "wmv", "mpg", "mpeg" -> SlideClip.Type.VIDEO
        "mp3", "m4a", "wav", "aac", "ogg", "wma" -> SlideClip.Type.AUDIO
        "gif" -> SlideClip.Type.GIF
        else -> null
    }

    /** Relationship id -> full path inside the zip (linked files outside the document are left out). */
    private fun rels(z: ZipFile, part: String): Map<String, String> {
        val dir = part.substringBeforeLast('/')
        val doc = xml(z, "$dir/_rels/${part.substringAfterLast('/')}.rels") ?: return emptyMap()
        return doc.all("Relationship").filter { it.getAttribute("TargetMode") != "External" }.associate {
            val t = it.getAttribute("Target")
            it.getAttribute("Id") to if (t.startsWith("/")) t.drop(1) else {
                val parts = ArrayDeque(dir.split('/'))
                t.split('/').forEach { p -> if (p == "..") parts.removeLastOrNull() else if (p != ".") parts.addLast(p) }
                parts.joinToString("/")
            }
        }
    }

    private fun xml(z: ZipFile, path: String): Element? {
        val e = z.getEntry(path) ?: return null
        val f = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return z.getInputStream(e).use { f.newDocumentBuilder().parse(it).documentElement }
    }

    private fun Element.all(name: String): List<Element> =
        getElementsByTagNameNS("*", name).let { l -> (0 until l.length).map { l.item(it) as Element } }

    private fun Element.kids(): List<Element> =
        childNodes.let { l -> (0 until l.length).map { l.item(it) }.filter { it.nodeType == Node.ELEMENT_NODE }.map { it as Element } }

    private fun Element.kid(name: String) = kids().firstOrNull { it.localName == name }
    private fun Element.num(a: String) = getAttribute(a).toFloatOrNull() ?: 0f
}
