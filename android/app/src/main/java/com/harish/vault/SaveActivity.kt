package com.harish.vault

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Keeps a file in the library (the laptop names and sorts it), or in Documents on a phone without one. Blocking. */
private fun keep(ctx: Context, uri: Uri, type: String?, name: String? = null): Boolean {
    if (!Environment.isExternalStorageManager()) return false
    val d = Incoming.load(ctx, uri, type, lookup = false)
    val root = Library.savedRoot(ctx)?.takeIf { it.isDirectory }
    val as_ = name ?: d.file.name
    val ok = if (root != null) Shelf.toLaptop(root, d.file, as_) != null
    else runCatching {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).apply { mkdirs() }
        d.file.copyTo(File(dir, as_)); true
    }.getOrDefault(false)
    d.file.parentFile?.deleteRecursively()
    return ok
}

/** "Share → Alder" in other apps: saves the files without opening anything. */
class SaveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shelf.init(filesDir)
        val uris = if (intent.action == Intent.ACTION_SEND_MULTIPLE) IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { uris.count { u -> runCatching { keep(applicationContext, u, intent.type) }.getOrDefault(false) } }
            val text = when {
                n > 0 -> "Saved to Alder" + if (n > 1) " ($n files)" else ""
                !Environment.isExternalStorageManager() -> "Open Alder once and allow access first"
                else -> "Couldn't save this to Alder"
            }
            Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}

/** Opens Google's document scanner (camera, straightening, clean-up) and saves the pages as one PDF. */
@Composable
fun rememberScanner(onSaved: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val pdf = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf ?: return@rememberLauncherForActivityResult
        scope.launch {
            val name = SimpleDateFormat("'Scan' yyyy-MM-dd HH.mm.ss'.pdf'", Locale.US).format(Date())
            val ok = withContext(Dispatchers.IO) { runCatching { keep(ctx.applicationContext, pdf.uri, "application/pdf", name) }.getOrDefault(false) }
            Toast.makeText(ctx, if (ok) "Scan saved" else "Couldn't save the scan", Toast.LENGTH_SHORT).show()
            if (ok) onSaved()
        }
    }
    return {
        val options = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        var a: Context? = ctx
        while (a is android.content.ContextWrapper && a !is android.app.Activity) a = a.baseContext
        (a as? android.app.Activity)?.let { act ->
            GmsDocumentScanning.getClient(options).getStartScanIntent(act)
                .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { Toast.makeText(ctx, "The scanner needs Google Play services", Toast.LENGTH_LONG).show() }
        }
    }
}
