package com.netradio.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.netradio.app.store.SettingsStore
import com.netradio.app.store.UserDataBackup
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.ListItem
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable

@Composable
fun SettingsScreen(onOpenList: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val dark by SettingsStore.isDark(ctx).collectAsState(initial = true)
    val customLists by SettingsStore.customLists(ctx).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    
    var showAddList by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var backupMessage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }

    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupMessage = runCatching {
                val content = UserDataBackup.export(ctx)
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                    ?: error("Could not open file")
                "Backup exported"
            }.getOrElse { "Export failed: ${it.message}" }
        }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            backupMessage = runCatching {
                val content = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                    ?: error("Could not read file")
                val r = UserDataBackup.import(ctx, content)
                val parts = mutableListOf(
                    "${r.favourites} ${plural(r.favourites, "favourite")}",
                    "${r.recents} ${plural(r.recents, "recent")}"
                )
                if (r.lists > 0 || r.stationsInLists > 0) {
                    parts += "${r.lists} ${plural(r.lists, "list")} (${r.stationsInLists} ${plural(r.stationsInLists, "station")})"
                }
                "Imported ${parts.joinToString()}"
            }.getOrElse { "Import failed: not a valid NetRadio backup" }
        }
    }
    var newListName by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }

    if (showAddList) {
        AlertDialog(
            onDismissRequest = { showAddList = false },
            confirmButton = { 
                TextButton(onClick = { 
                    val nameToSave = newListName.trim()
                    if (nameToSave.isNotBlank()) {
                        scope.launch { SettingsStore.addCustomList(ctx, nameToSave) }
                        showAddList = false
                        newListName = ""
                    }
                }) { Text("Create") } 
            },
            dismissButton = { TextButton(onClick = { showAddList = false }) { Text("Cancel") } },
            title = { Text("New List") },
            text = {
                TextField(
                    value = newListName,
                    onValueChange = { newListName = it },
                    label = { Text("List Name") },
                    singleLine = true
                )
            }
        )
    }

    val pm = ctx.packageManager
    val pkg = ctx.packageName
    val pInfo = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
    }.getOrNull()
    val versionName = pInfo?.versionName ?: "1.0"
    val updated = pInfo?.lastUpdateTime ?: 0L
    val updatedStr = if (updated > 0) DateFormat.getDateTimeInstance().format(Date(updated)) else "n/a"
    
    Column(modifier = Modifier.padding(16.dp)) {
        Text("NetRadio", style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
        Text("Version: $versionName • Updated: $updatedStr", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        Text("CaldeFoc © 2026", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(8.dp))
        androidx.compose.material3.HorizontalDivider()
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(8.dp))
        
        Text("Appearance", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
             Text("Dark theme", modifier = Modifier.weight(1f))
             Switch(
                 checked = dark,
                 onCheckedChange = { toggled ->
                     scope.launch { SettingsStore.setDark(ctx, toggled) }
                 }
             )
        }
        
        androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

        Text("Backup", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        Text(
            "Favourites, recents and custom lists are saved as a JSON file you can keep or move to another device. Importing merges into what is already here.",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall
        )
        androidx.compose.foundation.layout.Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Button(onClick = { exportLauncher.launch("netradio-backup.json") }, modifier = Modifier.weight(1f)) {
                Text("Export")
            }
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.padding(4.dp))
            Button(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "text/*", "application/octet-stream")) }, modifier = Modifier.weight(1f)) {
                Text("Import")
            }
        }
        backupMessage?.let {
            Text(it, style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.primary)
        }

        androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

        Text("Custom Lists", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        Button(onClick = { showAddList = true }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text("Create New List")
        }
        
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(customLists) { list ->
                ListItem(
                    modifier = Modifier.clickable { onOpenList(list.id) },
                    headlineContent = { Text(list.name) },
                    supportingContent = { Text("${list.stations.size} stations") },
                    trailingContent = {
                        IconButton(onClick = { scope.launch { SettingsStore.deleteCustomList(ctx, list.id) } }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete")
                        }
                    }
                )
            }
        }
    }
}

private fun plural(count: Int, noun: String): String = if (count == 1) noun else noun + "s"
