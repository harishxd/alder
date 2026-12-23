package com.harish.vault.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harish.vault.Library
import com.harish.vault.VaultViewModel
import java.io.File

@Composable
fun SetupScreen(vm: VaultViewModel, onDone: () -> Unit, onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    // Samsung Dual Messenger / Secure Folder run apps as another Android user with its own permissions.
    val otherProfile = remember { android.os.Process.myUid() / 100000 != 0 }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.systemBars).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Box(
            Modifier.size(88.dp).clip(RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (vm.hasPermission) Icons.Rounded.FolderOpen else Icons.Rounded.Lock, null,
                tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(24.dp))
        if (!vm.hasPermission) {
            Text("Let Alder read your files", style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground)
            if (otherProfile) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "This is a second copy of Alder (Dual Messenger or Secure Folder). Close it and open the " +
                        "Alder icon without the small badge.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Alder lists the documents on your phone: WhatsApp, Downloads and your synced folder if you have one. " +
                    "Android needs you to allow \"All files access\" for that. Alder only reads; it never uploads anything.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")),
                    )
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) { Text("Allow access") }
            return@Column
        }

        Text("Where is your synced folder?", style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(10.dp))
        Text(
            "Only needed if Syncthing syncs a \"College stuff\" folder with your laptop. Otherwise just go back.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        val candidates = remember { candidates() }
        candidates.forEach { f ->
            OutlinedCard(
                onClick = { vm.chooseRoot(f); onDone() },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium)
                    Text(f.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        var path by remember { mutableStateOf(vm.root?.path ?: "${Environment.getExternalStorageDirectory()}/College stuff") }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = path, onValueChange = { path = it }, label = { Text("Folder path") },
            singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
        )
        val ok = File(path).isDirectory
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { vm.chooseRoot(File(path)); onDone() }, enabled = ok,
            shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(54.dp),
        ) { Text(if (ok) "Use this folder" else "Folder not found") }
    }
    if (onBack != null) {
        IconButton(onClick = onBack, modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(4.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onBackground)
        }
    }
    }
}

/** Folders on the phone that look like the synced library. */
private fun candidates(): List<File> {
    val sd = Environment.getExternalStorageDirectory()
    val out = mutableListOf<File>()
    fun look(d: File, depth: Int) {
        d.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }?.forEach { c ->
            if (File(c, Library.INDEX).exists() || c.name.equals("College stuff", true)) out += c
            if (depth < 2) look(c, depth + 1)
        }
    }
    look(sd, 0)
    return out.distinctBy { it.absolutePath }.take(6)
}
