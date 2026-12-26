// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.ui.session.DisplaySize
import dev.sebastiano.geppetto.app.ui.session.MIN_LONG
import dev.sebastiano.geppetto.app.ui.session.MIN_SHORT
import dev.sebastiano.geppetto.app.video.HevcRenderer

/** The setting for the size of the display Geppetto asks the Mac for. */
@Composable
fun DisplaySizeSection(size: DisplaySize, onChange: (DisplaySize) -> Unit) {
    val fits: (Int, Int) -> Boolean = HevcRenderer::supportsSize
    // The last fixed size, kept while "Match this phone" is chosen so that switching back restores it.
    var fixed by rememberSaveable(stateSaver = FixedSaver) { mutableStateOf(size as? DisplaySize.Fixed ?: DisplaySize.Fixed(1920, 1080, retina = true)) }
    Column {
        Column(Modifier.selectableGroup().padding(vertical = 8.dp)) {
            Choice(
                selected = size == DisplaySize.MatchPhone,
                title = stringResource(R.string.size_match),
                detail = stringResource(R.string.size_match_detail, MIN_LONG, MIN_SHORT),
                onClick = { onChange(DisplaySize.MatchPhone) },
            )
            Choice(
                selected = size is DisplaySize.Fixed,
                title = stringResource(R.string.size_fixed),
                detail = stringResource(R.string.size_fixed_detail),
                onClick = { onChange(fixed) },
            )
        }
        if (size is DisplaySize.Fixed) FixedSize(size, fits) { new ->
            fixed = new
            if (DisplaySize.problemWith(new, fits) == null) onChange(new)
        }
    }
}

/** What there is to choose about a fixed size: the size itself, and Retina. */
@Composable
private fun FixedSize(size: DisplaySize.Fixed, fits: (Int, Int) -> Boolean, choose: (DisplaySize.Fixed) -> Unit) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((long, short) in DisplaySize.presets) {
                val preset = DisplaySize.Fixed(long, short, size.retina)
                if (DisplaySize.problemWith(preset, fits) != null) continue
                FilterChip(
                    selected = size.longPoints == long && size.shortPoints == short,
                    onClick = { choose(preset) },
                    label = { Text("$long × $short") },
                )
            }
        }
        CustomSize(size, onApply = choose, fits = fits)
        val withRetina = size.copy(retina = !size.retina)
        Row(
            Modifier.fillMaxWidth().toggleable(
                value = size.retina,
                // A size this phone can show only without Retina cannot turn it on.
                enabled = size.retina || DisplaySize.problemWith(withRetina, fits) == null,
                role = Role.Switch,
                onValueChange = { choose(withRetina) },
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.size_retina), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.size_retina_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = size.retina, onCheckedChange = null, enabled = size.retina || DisplaySize.problemWith(withRetina, fits) == null)
        }
        Text(
            stringResource(R.string.size_result, size.longPoints, size.shortPoints, size.longPoints * size.scale, size.shortPoints * size.scale),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton, interactionSource = null, indication = rowIndication()).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Two fields for a size that is not in the list. */
@Composable
private fun CustomSize(size: DisplaySize.Fixed, onApply: (DisplaySize.Fixed) -> Unit, fits: (Int, Int) -> Boolean) {
    var long by rememberSaveable(size.longPoints) { mutableStateOf(size.longPoints.toString()) }
    var short by rememberSaveable(size.shortPoints) { mutableStateOf(size.shortPoints.toString()) }
    val typed = DisplaySize.Fixed(long.toIntOrNull() ?: 0, short.toIntOrNull() ?: 0, size.retina)
    val problem = DisplaySize.problemWith(typed, fits)
    val unchanged = typed == size
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val numbers = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
        OutlinedTextField(
            value = long,
            onValueChange = { long = it.filter(Char::isDigit).take(4) },
            label = { Text(stringResource(R.string.size_width)) },
            singleLine = true,
            keyboardOptions = numbers,
            modifier = Modifier.width(104.dp),
        )
        // The fields keep 8 dp over their outlines for the labels. The rest lines up with the outlines.
        Text("×", Modifier.padding(top = 8.dp))
        OutlinedTextField(
            value = short,
            onValueChange = { short = it.filter(Char::isDigit).take(4) },
            label = { Text(stringResource(R.string.size_height)) },
            singleLine = true,
            keyboardOptions = numbers,
            modifier = Modifier.width(104.dp),
        )
        FilledTonalButton(onClick = { onApply(typed) }, enabled = problem == null && !unchanged, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.size_use)) }
    }
    if (problem != null && !unchanged) {
        Text(problem.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

private val FixedSaver = androidx.compose.runtime.saveable.Saver<DisplaySize.Fixed, String>(
    save = { DisplaySize.format(it) },
    restore = { DisplaySize.parse(it) as? DisplaySize.Fixed },
)
