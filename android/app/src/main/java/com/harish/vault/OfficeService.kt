package com.harish.vault

import android.app.Service
import android.content.Intent
import android.content.res.AssetManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import org.libreoffice.kit.LibreOfficeKit
import org.libreoffice.kit.Office
import java.io.File
import java.util.concurrent.LinkedBlockingQueue

/**
 * The LibreOffice engine: turns a Word/Excel/PowerPoint file into a PDF that looks like the original.
 * It runs in its own process, so a damaged document can never crash or freeze the app itself.
 */
class OfficeService : Service() {
    private class Job(val input: String, val output: String, val options: String, val reply: Messenger)

    private val jobs = LinkedBlockingQueue<Job>()
    private var office: Office? = null

    override fun onCreate() {
        super.onCreate()
        // Everything on one thread, with a deep stack: complicated documents nest a lot.
        Thread(null, { while (true) handle(jobs.take()) }, "office", 32L shl 20).start()
    }

    override fun onBind(intent: Intent?): IBinder = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            val d = m.data
            jobs.add(Job(d.getString("in")!!, d.getString("out")!!, d.getString("options") ?: "", m.replyTo))
        }
    }).binder

    override fun onDestroy() {
        super.onDestroy()
        // The engine can't be shut down and started again in one process: end it, which also frees its memory.
        Process.killProcess(Process.myPid())
    }

    private fun handle(j: Job) {
        var error = ""
        try {
            val t = System.currentTimeMillis()
            val o = office ?: start().also { office = it }
            val ready = System.currentTimeMillis()
            val doc = o.documentLoad(Uri.fromFile(File(j.input)).toString())
            if (doc == null) error = "load: ${o.error}"
            else {
                val part = File("${j.output}.part")
                doc.saveAs("file://${part.path}", "pdf", j.options)
                doc.destroy()
                if (part.length() > 0) part.renameTo(File(j.output)) else error = "save: ${o.error}"
            }
            Log.i("VaultOffice", "start ${ready - t} ms, convert ${System.currentTimeMillis() - ready} ms $error")
        } catch (e: Throwable) {
            error = e.toString()
        }
        runCatching {
            j.reply.send(Message.obtain().apply { data = Bundle().apply { putBoolean("ok", error.isEmpty()); putString("error", error) } })
        }
    }

    private fun start(): Office {
        val base = applicationInfo.dataDir
        val stamp = File(base, "office-engine.version")
        val version = packageManager.getPackageInfo(packageName, 0).lastUpdateTime.toString()
        if (!stamp.isFile || stamp.readText() != version) {
            unpack(assets, "unpack", File(base))
            File(base, "etc/fonts/fonts.conf").let {
                it.writeText(it.readText().replace("/data/data/org.documentfoundation.libreoffice", base))
            }
            stamp.writeText(version)
        }
        LibreOfficeKit.putenv("SAL_LOG=-WARN-INFO")
        LibreOfficeKit.putenv("SAL_LOK_OPTIONS=compact_fonts")
        LibreOfficeKit.init(this)
        return Office(LibreOfficeKit.getLibreOfficeKitHandle())
    }

    private fun unpack(a: AssetManager, from: String, to: File) {
        val names = a.list(from).orEmpty()
        if (names.isEmpty()) {
            to.parentFile?.mkdirs()
            a.open(from).use { i -> to.outputStream().use { i.copyTo(it) } }
        } else names.forEach { unpack(a, "$from/$it", File(to, it)) }
    }
}
