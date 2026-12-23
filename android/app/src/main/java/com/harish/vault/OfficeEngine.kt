package com.harish.vault

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Makes exact PDF copies of Office files on the phone (see OfficeService), and remembers them. */
object OfficeEngine {
    private val EXTS = setOf("doc", "docx", "odt", "rtf", "xls", "xlsx", "xlsm", "ods", "ppt", "pptx", "odp")
    private const val CACHE_LIMIT = 300L shl 20

    private val one = Mutex()
    private val main = Handler(Looper.getMainLooper())

    // The connection lives on the main thread.
    private var link: ServiceConnection? = null
    private var service: CompletableDeferred<Messenger?>? = null
    @Volatile private var answer: CompletableDeferred<Boolean?>? = null

    fun supports(d: Doc) = d.ext.lowercase() in EXTS

    /** The PDF copy, made now if needed. Null if the engine can't read this file. */
    suspend fun pdf(ctx: Context, d: Doc): File? = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val dir = File(app.cacheDir, "office").apply { mkdirs() }
        // Keeps the document's own name: some documents print it in their header.
        val work = File(dir, "in-${UUID.randomUUID()}").apply { mkdirs() }
        val input = File(work, d.file.nameWithoutExtension.ifBlank { "Document" } + "." + d.ext.lowercase())
        try {
            // Named after its contents: the same file, opened from anywhere, is only converted once.
            val sha = MessageDigest.getInstance("SHA-256")
            // An updated app may convert better: don't reuse copies made by an older one.
            sha.update(app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime.toString().toByteArray())
            d.file.inputStream().use { i ->
                input.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) { val n = i.read(buf); if (n < 0) break; sha.update(buf, 0, n); o.write(buf, 0, n) }
                }
            }
            val out = File(dir, sha.digest().joinToString("") { "%02x".format(it) }.take(32) + ".pdf")
            one.withLock {
                if (!out.isFile) {
                    if (d.kind == Kind.SHEET) SheetView.reset(input)
                    val options = when (d.kind) {
                        // Each sheet as one page, as wide as the sheet: no columns cut off onto other pages.
                        Kind.SHEET -> """{"SinglePageSheets":{"type":"boolean","value":"true"}}"""
                        Kind.SLIDES -> """{"ExportHiddenSlides":{"type":"boolean","value":"true"}}"""
                        else -> ""
                    }
                    // null = the engine's process died (Android may take back its memory): one more try.
                    ask(app, input, out, options) ?: ask(app, input, out, options)
                    trim(dir)
                }
            }
            out.setLastModified(System.currentTimeMillis())
            out.takeIf { it.length() > 0 }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        } finally { work.deleteRecursively() }
    }

    private suspend fun ask(ctx: Context, input: File, out: File, options: String): Boolean? = withContext(Dispatchers.Main) {
        main.removeCallbacksAndMessages(null)
        val done = CompletableDeferred<Boolean?>()
        answer = done
        val r = try {
            val s = connect(ctx) ?: return@withContext false
            withTimeoutOrNull(120_000) {
                s.send(Message.obtain().apply {
                    data = Bundle().apply { putString("in", input.path); putString("out", out.path); putString("options", options) }
                    replyTo = Messenger(object : Handler(Looper.getMainLooper()) {
                        override fun handleMessage(m: Message) { done.complete(m.data.getBoolean("ok")) }
                    })
                })
                Reply(done.await())
            }
        } catch (e: android.os.RemoteException) { Reply(null) }
        finally {
            answer = null
            // Keep it warm a little for the next file, also when this one was closed before it was ready.
            main.postDelayed({ disconnect(ctx) }, 90_000)
        }
        // Stuck or gone: drop the process now.
        if (r == null || r.ok == null) disconnect(ctx)
        if (r == null) false else r.ok
    }

    private class Reply(val ok: Boolean?)

    private suspend fun connect(ctx: Context): Messenger? {
        service?.let { return it.await() }
        val d = CompletableDeferred<Messenger?>()
        service = d
        val c = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) { d.complete(Messenger(b)) }
            override fun onServiceDisconnected(n: ComponentName) { answer?.complete(null) }
            override fun onBindingDied(n: ComponentName) { answer?.complete(null) }
        }
        link = c
        if (!ctx.bindService(Intent(ctx, OfficeService::class.java), c, Context.BIND_AUTO_CREATE)) d.complete(null)
        return withTimeoutOrNull(20_000) { d.await() }.also { if (it == null) disconnect(ctx) }
    }

    private fun disconnect(ctx: Context) {
        link?.let { runCatching { ctx.unbindService(it) } }
        link = null
        service = null
    }

    /** Oldest copies go first; they can always be made again. */
    private fun trim(dir: File) {
        val files = dir.listFiles { f -> f.name.endsWith(".pdf") }?.sortedByDescending { it.lastModified() } ?: return
        var total = 0L
        files.forEach { total += it.length(); if (total > CACHE_LIMIT) it.delete() }
        val old = System.currentTimeMillis() - 3600_000L
        dir.listFiles()?.forEach { if (!it.name.endsWith(".pdf") && it.lastModified() < old) it.deleteRecursively() }
    }
}
