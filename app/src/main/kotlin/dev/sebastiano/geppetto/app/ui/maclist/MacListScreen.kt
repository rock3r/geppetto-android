// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.maclist

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.data.FoundMac
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.data.MacKind
import dev.sebastiano.geppetto.app.data.isIntelMac
import dev.sebastiano.geppetto.app.data.SavedMac
import dev.sebastiano.geppetto.app.data.TailnetOffer
import dev.sebastiano.geppetto.app.data.TailnetProblem
import dev.sebastiano.geppetto.app.ui.stage.HangingMac
import dev.sebastiano.geppetto.app.ui.stage.Puppet
import dev.sebastiano.geppetto.app.ui.stage.StageIcons
import dev.sebastiano.geppetto.app.ui.stage.hangingOnStrings

/** What the Mac list shows. Found Macs that are already saved are left out by the caller. */
data class MacListState(
    val saved: List<SavedMac>,
    val found: List<FoundMac>,
    /** The name of a found Mac whose address is being looked up, if any. */
    val resolving: String? = null,
    /** How the phone can reach the saved Macs now, by ID. The others may be off or on another network. */
    val reach: Map<String, Reach> = emptyMap(),
    /** The models of found Macs, by name, as far as they are known. */
    val models: Map<String, String> = emptyMap(),
    val tailnet: TailnetSection = TailnetSection(),
)

/** What the list shows about the user's tailnet. */
data class TailnetSection(
    val offers: List<TailnetOffer> = emptyList(),
    val problem: TailnetProblem? = null,
    /** Whether Tailscale is on on this phone. Without it, the Macs are listed but cannot be reached. */
    val phoneIsOn: Boolean = true,
) {
    val isEmpty: Boolean get() = offers.isEmpty() && problem == null
}

/** How the phone can reach a Mac now. */
enum class Reach(@field:StringRes val words: Int, val icon: ImageVector) {
    ThisNetwork(R.string.reach_this_network, StageIcons.LocalNetwork),
    Tailscale(R.string.reach_tailscale, StageIcons.Mesh),
    Vpn(R.string.reach_vpn, StageIcons.Shield),
}

private val MacKind?.icon: ImageVector get() = when (this) {
    MacKind.Laptop -> StageIcons.Laptop
    MacKind.IMac -> StageIcons.IMac
    MacKind.Mini -> StageIcons.Mini
    MacKind.Studio -> StageIcons.Studio
    MacKind.Pro -> StageIcons.Pro
    null -> StageIcons.Screen
}

/** The space between cards, which the strings they hang on cross. */
private val STRING = 20.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MacListScreen(
    state: MacListState,
    onConnect: (SavedMac) -> Unit,
    onAdd: () -> Unit,
    onEdit: (SavedMac) -> Unit,
    onRemove: (SavedMac) -> Unit,
    onPickFound: (FoundMac) -> Unit,
    onPickTailnet: (TailnetOffer) -> Unit,
    onSettings: () -> Unit,
    shared: SharedFilesHint? = null,
    onDiscardShared: () -> Unit = {},
) {
    val addLabel = stringResource(R.string.add_mac)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.macs)) },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings)) } },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                // This Material version leaves the button's text out of what a screen reader hears.
                modifier = Modifier.semantics { contentDescription = addLabel },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(addLabel, style = MaterialTheme.typography.titleMedium) },
            )
        },
        // Cards also keep clear of the camera cutout when the phone lies on its side.
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        if (state.saved.isEmpty() && state.found.isEmpty() && state.tailnet.isEmpty) {
            Column(Modifier.padding(padding)) {
                if (shared != null) SharedFilesCard(shared, onDiscardShared, Modifier.padding(horizontal = 16.dp))
                EmptyMacList()
            }
            return@Scaffold
        }
        val direction = LocalLayoutDirection.current
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 300.dp),
            contentPadding = PaddingValues(start = 16.dp + padding.calculateStartPadding(direction), end = 16.dp + padding.calculateEndPadding(direction), top = padding.calculateTopPadding() + STRING, bottom = padding.calculateBottomPadding() + 88.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(STRING),
        ) {
            if (shared != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "shared-files") { SharedFilesCard(shared, onDiscardShared) }
            }
            items(state.saved, key = { "saved-" + it.id }) { mac ->
                SavedMacCard(
                    mac,
                    reach = state.reach[mac.id],
                    onConnect = { onConnect(mac) },
                    onEdit = { onEdit(mac) },
                    onRemove = { onRemove(mac) },
                    modifier = Modifier.animateItem(),
                )
            }
            if (state.found.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "found-header") {
                    Text(
                        if (state.saved.isEmpty()) stringResource(R.string.found_only) else stringResource(R.string.found_also),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() },
                    )
                }
                items(state.found, key = { "found-" + it.name }) { mac ->
                    FoundMacCard(mac.name, state.models[mac.name], resolving = state.resolving == mac.name, onClick = { onPickFound(mac) }, modifier = Modifier.animateItem())
                }
            }
            if (!state.tailnet.isEmpty) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "tailnet-header") { TailnetHeader(state.tailnet, onSettings) }
                items(state.tailnet.offers, key = { "tailnet-" + it.mac.id }) { offer ->
                    TailnetMacCard(offer, onClick = { onPickTailnet(offer) }, modifier = Modifier.animateItem())
                }
            }
        }
    }
}

/**
 * A saved Mac, hanging on its strings. When the Mac is on this network now, or answers over a VPN, the
 * light is on: the card is bright and says so. A dim card does not mean the Mac is off, as it can be on
 * another network.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SavedMacCard(
    mac: SavedMac,
    /** How the phone can reach it now; `null` when that is not known. */
    reach: Reach?,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    if (confirmRemove) {
        // A saved password can't be brought back, so ask first.
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.remove_title, mac.name)) },
            text = {
                val helper = if (mac.helperId != null) "\n\n" + stringResource(R.string.remove_text_helper) else ""
                Text(stringResource(R.string.remove_text) + helper)
            },
            confirmButton = { TextButton(onClick = { confirmRemove = false; onRemove() }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    val nearby = reach != null
    val colors = MaterialTheme.colorScheme
    val light = MaterialTheme.motionScheme.slowEffectsSpec<Color>()
    val container by animateColorAsState(if (nearby) colors.primaryContainer else colors.surfaceContainer, light, label = "card")
    val content by animateColorAsState(if (nearby) colors.onPrimaryContainer else colors.onSurface, light, label = "words")
    Surface(
        onClick = onConnect,
        shape = RoundedCornerShape(28.dp),
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth().hangingOnStrings(colors.outline, STRING),
    ) {
        Row(Modifier.padding(start = 24.dp, top = 8.dp, end = 8.dp, bottom = 16.dp).height(IntrinsicSize.Min)) {
            Column(Modifier.weight(1f).padding(top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (reach != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(reach.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(stringResource(reach.words), style = MaterialTheme.typography.labelLarge)
                    }
                }
                Text(mac.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // A Mac saved without a name is shown by its address: don't repeat it.
                val address = mac.address.takeIf { it != mac.name }
                val detail = listOfNotNull(mac.username.ifBlank { null }, address).joinToString(" · ")
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (isIntelMac(mac.model)) Text(stringResource(R.string.mac_is_intel), style = MaterialTheme.typography.bodyMedium)
            }
            Column(
                Modifier.fillMaxHeight().padding(start = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                MacMenu(mac, onEdit, onRemove = { confirmRemove = true })
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(48.dp)
                        .background(if (nearby) content else colors.surfaceContainerHighest, if (nearby) MaterialShapes.Sunny.toShape() else CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(mac.kind.icon, contentDescription = mac.kind?.let { stringResource(it.words) }, tint = if (nearby) container else content, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun MacMenu(mac: SavedMac, onEdit: () -> Unit, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options, mac.name))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.edit)) }, onClick = { open = false; onEdit() })
            DropdownMenuItem(text = { Text(stringResource(R.string.remove)) }, onClick = { open = false; onRemove() })
        }
    }
}

/** A Mac Geppetto found but does not know yet. It has no strings: nobody has picked it up. */
@Composable
internal fun FoundMacCard(name: String, model: String?, resolving: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val kind = MacKind.of(model)
    OutlinedCard(onClick = onClick, enabled = !resolving, shape = RoundedCornerShape(28.dp), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 24.dp, top = 16.dp, bottom = 16.dp, end = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(kind.icon, contentDescription = kind?.let { stringResource(it.words) })
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        resolving -> stringResource(R.string.found_resolving)
                        isIntelMac(model) -> stringResource(R.string.mac_is_intel)
                        else -> stringResource(R.string.found_add)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Filled.Add, contentDescription = null)
        }
    }
}

/** The title of the tailnet's Macs, and what stands in the way of using them. */
@Composable
private fun TailnetHeader(tailnet: TailnetSection, onSettings: () -> Unit) {
    Column(Modifier.padding(start = 4.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.tailnet_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        val problem = tailnet.problem
        val note = when {
            problem != null -> stringResource(problem.words)
            !tailnet.phoneIsOn -> stringResource(R.string.tailnet_phone_off)
            else -> null
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Only a new key helps.
        if (problem != null && problem != TailnetProblem.NoAnswer) TextButton(onClick = onSettings) { Text(stringResource(R.string.tailnet_open_settings)) }
    }
}

/** What to tell the user about a problem with a key that worked before. */
internal val TailnetProblem.words: Int
    @StringRes get() = when (this) {
        TailnetProblem.KeyRefused -> R.string.tailnet_key_ended
        TailnetProblem.NotAllowed -> R.string.tailnet_not_allowed
        TailnetProblem.NoAnswer -> R.string.tailnet_no_answer
        TailnetProblem.NotSaved, TailnetProblem.KeyLost -> R.string.tailnet_key_lost
    }

/** A Mac that Tailscale lists, to add, or to complete a saved Mac with. */
@Composable
private fun TailnetMacCard(offer: TailnetOffer, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedCard(onClick = onClick, shape = RoundedCornerShape(28.dp), modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(StageIcons.Mesh, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (offer.mac.online) R.string.tailnet_online else R.string.tailnet_offline), style = MaterialTheme.typography.labelLarge)
                Text(offer.mac.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (offer.saved == null) stringResource(R.string.found_add) else stringResource(R.string.tailnet_complete, offer.saved.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Filled.Add, contentDescription = null)
        }
    }
}

/** Files another app shared with Geppetto, waiting for the user to pick a Mac. */
data class SharedFilesHint(val count: Int, val name: String?)

/** Says that shared files are waiting, so the list is not mistaken for a plain start. */
@Composable
private fun SharedFilesCard(shared: SharedFilesHint, onDiscard: () -> Unit, modifier: Modifier = Modifier) {
    val name = shared.name.takeIf { shared.count == 1 }
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(start = 24.dp, top = 16.dp, bottom = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (name != null) stringResource(R.string.shared_title_named, name) else pluralStringResource(R.plurals.shared_title, shared.count, shared.count),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    pluralStringResource(R.plurals.shared_detail, shared.count),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(onClick = onDiscard) { Text(stringResource(R.string.do_not_send)) }
        }
    }
}

@Composable
private fun EmptyMacList(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HangingMac(Puppet.Still, Modifier.fillMaxWidth().height(260.dp))
        Column(Modifier.widthIn(max = 480.dp).padding(horizontal = 32.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.no_macs), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.no_macs_text),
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
    val vpnHost: String = "",
    /**
     * The address that Tailscale gave for a new Mac. Without Tailscale, it can belong to another computer. So the
     * first login there already has to prove that it is the Mac, as every Mac that Geppetto can use is able to.
     */
    val tailnetHost: String? = null,
) {
    val portNumber: Int? get() = port.toIntOrNull()?.takeIf { it in 1..65535 }
    val isValid: Boolean get() = host.isNotBlank() && portNumber != null

    fun toSavedMac(): SavedMac {
        val trimmedHost = host.trim()
        val base = SavedMac(
            name = name.trim().ifBlank { trimmedHost }, host = trimmedHost, port = portNumber ?: SavedMac.DEFAULT_PORT, username = username.trim(),
            // The same address twice would only be asked twice.
            vpnHost = vpnHost.trim().takeIf { it.isNotEmpty() && !it.equals(trimmedHost, ignoreCase = true) },
            provedItself = tailnetHost != null && trimmedHost == tailnetHost,
        )
        return if (id != null) base.copy(id = id) else base
    }

    companion object {
        /** A new Mac at its address in the tailnet, or the saved one with that address added. */
        fun of(offer: TailnetOffer) = offer.saved?.let { of(it).copy(vpnHost = offer.mac.host) } ?: MacDraft(name = offer.mac.name, host = offer.mac.host, tailnetHost = offer.mac.host)

        fun of(mac: SavedMac) = MacDraft(mac.id, mac.name, mac.host, mac.port.toString(), mac.username, mac.vpnHost.orEmpty())
    }
}

/** Keeps a [MacDraft] across configuration changes. */
@Composable
fun rememberDraftHolder(): androidx.compose.runtime.MutableState<MacDraft?> =
    rememberSaveable(saver = DraftSaver) { mutableStateOf<MacDraft?>(null) }

private val DraftSaver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableState<MacDraft?>, List<String?>>(
    save = { state -> state.value?.let { listOf(it.id, it.name, it.host, it.port, it.username, it.vpnHost, it.tailnetHost) } ?: emptyList() },
    restore = { list -> mutableStateOf(if (list.isEmpty()) null else MacDraft(list[0], list[1]!!, list[2]!!, list[3]!!, list[4]!!, list[5]!!, list[6])) },
)
