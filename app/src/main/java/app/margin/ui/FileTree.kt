package app.margin.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.margin.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import margin.core.vault.Vault
import java.io.File

private data class Node(val entry: Vault.Entry, val depth: Int)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileTree(vm: MainViewModel, onOpened: () -> Unit) {
    val vault by vm.vault.collectAsState()
    val v = vault ?: return
    val expanded by vm.expanded.collectAsState()
    val version by vm.treeVersion.collectAsState()
    val open by vm.note.collectAsState()

    val nodes by produceState(emptyList<Node>(), v, expanded, version) {
        value = withContext(Dispatchers.IO) {
            val out = ArrayList<Node>()
            fun add(dir: File, depth: Int) {
                for (e in v.list(dir)) {
                    out.add(Node(e, depth))
                    if (e.isDir && e.file.absolutePath in expanded) add(e.file, depth + 1)
                }
            }
            add(v.root, 0)
            out
        }
    }

    var menuFor by remember { mutableStateOf<File?>(null) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var moving by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }

    Column {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(v.root.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { vm.newNote(v.root); onOpened() }) { Icon(Icons.AutoMirrored.Filled.NoteAdd, "New note") }
            IconButton(onClick = { vm.newFolder(v.root) }) { Icon(Icons.Filled.CreateNewFolder, "New folder") }
            IconButton(onClick = { vm.refreshTree() }) { Icon(Icons.Filled.Refresh, "Refresh") }
        }
        LazyColumn {
            items(nodes, key = { it.entry.file.absolutePath }) { n ->
                val f = n.entry.file
                val selected = open?.file == f
                Box {
                    Row(
                        Modifier.fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
                            .combinedClickable(
                                onClick = { if (n.entry.isDir) vm.toggle(f) else if (vm.open(f)) onOpened() },
                                onLongClick = { menuFor = f },
                            )
                            .padding(start = (16 + n.depth * 18).dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = when {
                            !n.entry.isDir -> Icons.Filled.Description
                            f.absolutePath in expanded -> Icons.Filled.FolderOpen
                            else -> Icons.Filled.Folder
                        }
                        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(n.entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = menuFor == f, onDismissRequest = { menuFor = null }) {
                        if (n.entry.isDir) {
                            DropdownMenuItem(text = { Text("New note") }, onClick = { menuFor = null; vm.newNote(f); onOpened() })
                            DropdownMenuItem(text = { Text("New folder") }, onClick = { menuFor = null; vm.newFolder(f) })
                        }
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; renaming = f })
                        DropdownMenuItem(text = { Text("Move to…") }, onClick = { menuFor = null; moving = f })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menuFor = null; deleting = f })
                    }
                }
            }
        }
    }

    renaming?.let { f ->
        var name by remember(f) { mutableStateOf(if (f.isDirectory) f.name else f.name.removeSuffix(".md")) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { renaming = null; vm.rename(f, name) }, enabled = name.isNotBlank() && !name.contains('/')) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    moving?.let { f ->
        val folders by produceState(emptyList<File>(), f) {
            value = withContext(Dispatchers.IO) {
                val out = mutableListOf(v.root)
                fun walk(d: File) { d.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() }?.forEach {
                    if (it != f) { out.add(it); walk(it) } } }
                walk(v.root)
                out.filter { it != f.parentFile }
            }
        }
        AlertDialog(
            onDismissRequest = { moving = null },
            title = { Text("Move ${f.name} to") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(folders) { d ->
                        Text(
                            if (d == v.root) "/ (vault root)" else v.relPath(d),
                            Modifier.fillMaxWidth().combinedClickable(onClick = { moving = null; vm.move(f, d) }).padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { moving = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${f.name}?") },
            text = { Text("It moves to the vault's .trash folder, like Obsidian's \"Move to Obsidian trash\".") },
            confirmButton = { TextButton(onClick = { deleting = null; vm.trash(f) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
