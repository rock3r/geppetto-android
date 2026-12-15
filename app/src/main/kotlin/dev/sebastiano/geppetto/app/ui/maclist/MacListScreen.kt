// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.data.SavedMac

/** What the Mac list shows. Found Macs that are already saved are left out by the caller. */
data class MacListState(
    val saved: List<SavedMac>,
    val found: List<FoundMac>,
    /** The name of a found Mac whose address is being looked up, if any. */
    val resolving: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacListScreen(
    state: MacListState,
    onConnect: (SavedMac) -> Unit,
    onAdd: () -> Unit,
    onEdit: (SavedMac) -> Unit,
    onRemove: (SavedMac) -> Unit,
    onPickFound: (FoundMac) -> Unit,
    onSettings: () -> Unit,
    shared: SharedFilesHint? = null,
    onDiscardShared: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Macs") },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") } },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                // This Material version leaves the button's text out of what a screen reader hears.
                modifier = Modifier.semantics { contentDescription = "Add a Mac" },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add a Mac") },
            )
        },
    ) { padding ->
        if (state.saved.isEmpty() && state.found.isEmpty()) {
            Column(Modifier.padding(padding)) {
                if (shared != null) SharedFilesCard(shared, onDiscardShared, Modifier.padding(horizontal = 16.dp))
                EmptyMacList()
            }
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 300.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 88.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (shared != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "shared-files") { SharedFilesCard(shared, onDiscardShared) }
            }
            if (state.saved.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "saved-header") { SectionHeader("Saved") }
                items(state.saved, key = { "saved-" + it.id }) { mac ->
                    SavedMacCard(mac, onConnect = { onConnect(mac) }, onEdit = { onEdit(mac) }, onRemove = { onRemove(mac) })
                }
            }
            if (state.found.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "found-header") { SectionHeader("On this network") }
                items(state.found, key = { "found-" + it.name }) { mac ->
                    FoundMacCard(mac, resolving = state.resolving == mac.name, onClick = { onPickFound(mac) })
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SavedMacCard(mac: SavedMac, onConnect: () -> Unit, onEdit: () -> Unit, onRemove: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    if (confirmRemove) {
        // A saved password can't be brought back, so ask first.
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${mac.name}?") },
            text = { Text("Geppetto forgets this Mac's address and user name, and its saved password if there is one.") },
            confirmButton = { TextButton(onClick = { confirmRemove = false; onRemove() }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
    Card(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(mac.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // A Mac saved without a name is shown by its address: don't repeat it.
                val address = mac.address.takeIf { it != mac.name }
                val detail = listOfNotNull(mac.username.ifBlank { null }, address).joinToString(" · ")
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = "More options for ${mac.name}" }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = null)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                    DropdownMenuItem(text = { Text("Remove") }, onClick = { menuOpen = false; confirmRemove = true })
                }
            }
        }
    }
}

@Composable
private fun FoundMacCard(mac: FoundMac, resolving: Boolean, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, enabled = !resolving, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(mac.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (resolving) "Looking up its address…" else "Found with Bonjour. Tap to add.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Files another app shared with Geppetto, waiting for the user to pick a Mac. */
data class SharedFilesHint(val count: Int, val name: String?)

/** Says that shared files are waiting, so the list is not mistaken for a plain start. */
@Composable
private fun SharedFilesCard(shared: SharedFilesHint, onDiscard: () -> Unit, modifier: Modifier = Modifier) {
    val what = when {
        shared.count > 1 -> "${shared.count} files"
        shared.name != null -> "\u201C${shared.name}\u201D"
        else -> "1 file"
    }
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Send $what to a Mac", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Choose a Mac below. Once it is on screen, Geppetto offers to send ${if (shared.count > 1) "them" else "it"}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(onClick = onDiscard) { Text("Don't send") }
        }
    }
}

@Composable
private fun EmptyMacList(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("No Macs yet", style = MaterialTheme.typography.titleLarge)
            Text(
                "Turn on Screen Sharing on your Mac (System Settings › General › Sharing), then add it here. " +
                    "Macs on this network show up by themselves.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A Mac being added or edited, as the editor sheet holds it. */
data class MacDraft(
    val id: String? = null,
    val name: String = "",
    val host: String = "",
    val port: String = SavedMac.DEFAULT_PORT.toString(),
    val username: String = "",
) {
    val portNumber: Int? get() = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val isValid: Boolean get() = host.isNotBlank() && portNumber != null

    fun toSavedMac(): SavedMac {
        val trimmedHost = host.trim()
        val base = SavedMac(name = name.trim().ifBlank { trimmedHost }, host = trimmedHost, port = portNumber ?: SavedMac.DEFAULT_PORT, username = username.trim())
        return if (id != null) base.copy(id = id) else base
    }

    companion object {
        fun of(mac: SavedMac) = MacDraft(mac.id, mac.name, mac.host, mac.port.toString(), mac.username)
    }
}

/** Keeps a [MacDraft] across configuration changes. */
@Composable
fun rememberDraftHolder(): androidx.compose.runtime.MutableState<MacDraft?> =
    rememberSaveable(saver = DraftSaver) { mutableStateOf<MacDraft?>(null) }

private val DraftSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<MacDraft?>, List<String?>>(
    save = { state -> state.value?.let { listOf(it.id, it.name, it.host, it.port, it.username) } ?: emptyList() },
    restore = { list -> mutableStateOf(if (list.isEmpty()) null else MacDraft(list[0], list[1]!!, list[2]!!, list[3]!!, list[4]!!)) },
)
