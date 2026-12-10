package app.margin.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Start
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import app.margin.MainViewModel
import app.margin.MarginApp
import app.margin.editor.MarginEditText
import app.margin.tts.ReadAloud
import kotlinx.coroutines.launch
import margin.core.text.MarkdownStyle
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: MainViewModel, onSettings: () -> Unit) {
    val app = MarginApp.instance
    val ra = app.readAloud
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val note by vm.note.collectAsState()
    val dirty by vm.dirty.collectAsState()
    val words by vm.wordCount.collectAsState()
    val status by ra.status.collectAsState()
    val readingKey by ra.key.collectAsState()
    val font by app.settings.font.collectAsState()
    val fontSize by app.settings.fontSize.collectAsState()
    var editorView by remember { mutableStateOf<MarginEditText?>(null) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(true) }
    var switcher by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current

    val active = status != ReadAloud.Status.IDLE
    val readingThis = active && note != null && readingKey == note?.rel

    BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }

    // Messages from the view model and the reader.
    val msg by vm.message.collectAsState()
    LaunchedEffect(msg) { msg?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.message.value = null } }
    val raError by ra.error.collectAsState()
    LaunchedEffect(raError) { raError?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() } }

    // Highlight and follow-scroll.
    // The highlight changes many times a second. Push it straight into the editor instead of
    // reading it as Compose state, so the screen does not recompose on every word.
    val followNow by rememberUpdatedState(following)
    LaunchedEffect(editorView, note?.rel) {
        val ed = editorView ?: return@LaunchedEffect
        ra.highlight.collect { h ->
            if (h == null || h.key != note?.rel) { ed.setReadingHighlight(null, null); return@collect }
            ed.setReadingHighlight(h.sentence, h.word)
            if (followNow) ed.keepInView(h.word?.first ?: h.sentence.first)
        }
    }
    LaunchedEffect(status) { if (status == ReadAloud.Status.IDLE) following = true }

    fun play() {
        val ed = editorView ?: return
        val n = note ?: return
        when {
            readingThis -> ra.toggle()
            else -> {
                following = true
                ra.start(n.rel, n.title, ed.bufferText(), ed.selectionStart)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        // No swipe-to-open (user decision): it listens across the whole screen and steals
        // vertical scrolls that drift sideways. Only the menu button opens the drawer.
        // Gestures stay on while it is open because Material ties tap-outside-to-close to
        // the same flag; with the drawer open they cannot reach the editor.
        gesturesEnabled = drawer.isOpen,
        drawerContent = { ModalDrawerSheet { FileTree(vm, onOpened = { scope.launch { drawer.close() } }) } },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(note?.title ?: "Margin", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Files") } },
                    actions = {
                        IconButton(onClick = { editorView?.undo() }, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                        IconButton(onClick = { editorView?.redo() }, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                        IconButton(onClick = ::play, enabled = note != null) {
                            Icon(if (readingThis && status != ReadAloud.Status.PAUSED) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Read aloud")
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("Quick switcher") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, onClick = { menu = false; switcher = true })
                                DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; onSettings() })
                            }
                        }
                    },
                )
            },
            bottomBar = {
                Column(Modifier.navigationBarsPadding().imePadding()) {
                    if (active) PlayerBar(
                        ra, status,
                        onStop = { ra.stop() },
                        onPlayFromCursor = if (note == null) null else ({
                            val ed = editorView
                            val n = note
                            if (ed != null && n != null) {
                                following = true
                                if (readingThis) ra.playFromSource(ed.selectionStart)
                                else ra.start(n.rel, n.title, ed.bufferText(), ed.selectionStart)
                            }
                        }),
                        onCursorToPlayhead = if (!readingThis) null else ({
                            val ed = editorView
                            val h = ra.highlight.value
                            if (ed != null && h != null && h.key == note?.rel) {
                                val at = (h.word?.first ?: h.sentence.first).coerceIn(0, ed.length())
                                ed.setSelection(at)
                                following = true
                                ed.keepInView(at)
                            }
                        }),
                    )
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("$words words", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.weight(1f))
                        Text(if (dirty) "Unsaved" else if (note != null) "Saved" else "", style = MaterialTheme.typography.labelMedium)
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (note == null) {
                    Text(
                        "Open a note from the file list.",
                        Modifier.align(Alignment.Center).clickable { scope.launch { drawer.open() } },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    factory = { c ->
                        MarginEditText(c).also { ed ->
                            editorView = ed
                            ed.onHistoryChanged = { canUndo = ed.history.canUndo; canRedo = ed.history.canRedo }
                            vm.attachEditor(object : MainViewModel.EditorPort {
                                override fun buffer() = ed.bufferText()
                                override fun load(text: String, selection: Int) = ed.setDocument(text, selection)
                                override fun selection() = ed.selectionStart
                            })
                        }
                    },
                    update = { ed ->
                        ed.setFont(font, fontSize)
                        ed.visibility = if (note == null) android.view.View.INVISIBLE else android.view.View.VISIBLE
                        ed.onEdit = { start, removed, inserted ->
                            vm.onEdited()
                            note?.let { ra.onSourceEdit(it.rel, start, removed, inserted) }
                        }
                        ed.onUserScroll = { if (readingThis) following = false }
                        // Taps only edit. Playback position is moved with the player bar buttons.
                        ed.onTapOffset = { offset ->
                            val target = MarkdownStyle.wikilinkAt(ed.bufferText(), offset)
                            if (target != null) { vm.openLink(target); true } else false
                        }
                    },
                )
                if (readingThis && !following) {
                    AssistChip(
                        onClick = { following = true; ra.highlight.value?.let { editorView?.keepInView(it.sentence.first) } },
                        label = { Text("Follow") },
                        leadingIcon = { Icon(Icons.Filled.MyLocation, null) },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    )
                }
            }
        }
    }

    DisposableEffect(Unit) { onDispose { vm.saveNow() } }

    val conflict by vm.conflict.collectAsState()
    conflict?.let {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("This note changed on disk") },
            text = {
                Text(
                    "${note?.title ?: "The note"} was changed by another app (probably sync) while you had unsaved edits here. " +
                        "Which version do you want to keep?"
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { vm.resolve(MainViewModel.Resolution.KEEP_BOTH) }) { Text("Keep both (save mine as a copy)") }
                    TextButton(onClick = { vm.resolve(MainViewModel.Resolution.KEEP_MINE) }) { Text("Keep mine, overwrite disk") }
                    TextButton(onClick = { vm.resolve(MainViewModel.Resolution.USE_DISK) }, enabled = it.diskText != null) { Text("Use disk version, drop mine") }
                }
            },
        )
    }

    val create by vm.pendingCreate.collectAsState()
    create?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.pendingCreate.value = null },
            title = { Text("Create \"$target\"?") },
            text = { Text("No note with that name exists. Create it at the vault root, as Obsidian does?") },
            confirmButton = { TextButton(onClick = { vm.createLinked(target) }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { vm.pendingCreate.value = null }) { Text("Cancel") } },
        )
    }

    if (switcher) QuickSwitcher(vm, onDismiss = { switcher = false })
}

@Composable
private fun PlayerBar(
    ra: ReadAloud,
    status: ReadAloud.Status,
    onStop: () -> Unit,
    onPlayFromCursor: (() -> Unit)?,
    onCursorToPlayhead: (() -> Unit)?,
) {
    val settings = MarginApp.instance.settings
    val rate by settings.ttsRate.collectAsState()
    var speedMenu by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ra.previous() }) { Icon(Icons.Filled.SkipPrevious, "Previous sentence") }
            Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                if (status == ReadAloud.Status.PREPARING) CircularProgressIndicator(Modifier.padding(12.dp), strokeWidth = 2.dp)
                else IconButton(onClick = { ra.toggle() }) {
                    Icon(if (status == ReadAloud.Status.PLAYING) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause")
                }
            }
            IconButton(onClick = { ra.next() }) { Icon(Icons.Filled.SkipNext, "Next sentence") }
            Box {
                TextButton(onClick = { speedMenu = true }) { Text("%.2gx".format(rate)) }
                DropdownMenu(speedMenu, { speedMenu = false }) {
                    listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.35f, 1.5f, 1.75f, 2.0f).forEach { r ->
                        DropdownMenuItem(text = { Text("%.2gx".format(r)) }, onClick = {
                            speedMenu = false
                            settings.setTtsRate(r)
                            ra.onVoiceSettingsChanged()
                        })
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Hint("Play from cursor") {
                IconButton(onClick = { onPlayFromCursor?.invoke() }, enabled = onPlayFromCursor != null) {
                    Icon(Icons.Filled.Start, "Play from cursor")
                }
            }
            Hint("Move cursor to playhead") {
                IconButton(onClick = { onCursorToPlayhead?.invoke() }, enabled = onCursorToPlayhead != null) {
                    Icon(Icons.Filled.EditLocationAlt, "Move cursor to playhead")
                }
            }
            IconButton(onClick = onStop) { Icon(Icons.Filled.Close, "Stop reading") }
        }
    }
}

/** Long-press label for an icon button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Hint(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content,
    )
}

@Composable
private fun QuickSwitcher(vm: MainViewModel, onDismiss: () -> Unit) {
    val all by produceState(emptyList<String>()) { value = vm.allNotes() }
    var q by remember { mutableStateOf("") }
    val results = remember(q, all) { fuzzy(q, all).take(50) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Find a note") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(results) { rel ->
                        Column(Modifier.fillMaxWidth().clickable {
                            onDismiss()
                            vm.vault.value?.let { vm.open(File(it.root, rel)) }
                        }.padding(vertical = 10.dp)) {
                            Text(rel.substringAfterLast('/').removeSuffix(".md"))
                            if (rel.contains('/')) Text(rel.substringBeforeLast('/'), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** Subsequence match on the file name, scored by contiguity and position. */
internal fun fuzzy(query: String, paths: List<String>): List<String> {
    if (query.isBlank()) return paths.sortedBy { it.lowercase() }
    val q = query.lowercase()
    return paths.mapNotNull { p ->
        val name = p.substringAfterLast('/').removeSuffix(".md").lowercase()
        var score = 0; var qi = 0; var last = -2
        for ((i, c) in name.withIndex()) {
            if (qi < q.length && c == q[qi]) {
                score += if (i == last + 1) 5 else 1
                if (i == 0 || !name[i - 1].isLetterOrDigit()) score += 3
                last = i; qi++
            }
        }
        if (qi < q.length) null else p to (score * 100 - name.length)
    }.sortedByDescending { it.second }.map { it.first }
}
