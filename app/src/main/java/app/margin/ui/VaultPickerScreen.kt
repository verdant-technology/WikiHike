package app.margin.ui

import android.os.Environment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Pick the vault folder. Folders that contain ".obsidian" are offered first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultPickerScreen(onPick: (File) -> Unit) {
    val storage = remember { Environment.getExternalStorageDirectory() }
    var dir by remember { mutableStateOf(storage) }
    val found by produceState(emptyList<File>()) { value = withContext(Dispatchers.IO) { findVaults(storage) } }
    val children by produceState(emptyList<File>(), dir) {
        value = withContext(Dispatchers.IO) {
            dir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }.orEmpty()
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Choose vault folder") },
            navigationIcon = {
                if (dir != storage) IconButton(onClick = { dir = dir.parentFile ?: storage }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Up")
                }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(Modifier.weight(1f)) {
                if (found.isNotEmpty() && dir == storage) {
                    item { Text("Obsidian vaults found", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 12.dp)) }
                    items(found) { v ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(v) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.MenuBook, null)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(v.name, style = MaterialTheme.typography.bodyLarge)
                                Text(v.absolutePath.removePrefix(storage.absolutePath), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    item { HorizontalDivider() }
                    item { Text("Browse", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 12.dp)) }
                }
                items(children) { c ->
                    Row(Modifier.fillMaxWidth().clickable { dir = c }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (File(c, ".obsidian").isDirectory) Icons.Filled.MenuBook else Icons.Filled.Folder, null, Modifier.size(22.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(c.name)
                    }
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(dir.absolutePath.removePrefix(storage.absolutePath).ifEmpty { "/" }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { onPick(dir) }, enabled = dir != storage) { Text("Use this folder") }
            }
        }
    }
}

private fun findVaults(root: File, depth: Int = 4): List<File> {
    val out = ArrayList<File>()
    fun walk(d: File, level: Int) {
        if (level > depth) return
        val kids = d.listFiles() ?: return
        if (kids.any { it.name == ".obsidian" && it.isDirectory }) { out.add(d); return }
        for (k in kids) if (k.isDirectory && !k.name.startsWith(".") && k.name != "Android") walk(k, level + 1)
    }
    walk(root, 0)
    return out.sortedBy { it.name.lowercase() }
}
