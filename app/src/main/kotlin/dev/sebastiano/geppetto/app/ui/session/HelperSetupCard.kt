// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.helper.HelperSetup.Step
import kotlinx.coroutines.delay

/** What the buttons on [HelperSetupCard] do. */
class HelperSetupActions(
    val onInstall: () -> Unit,
    val onUpdate: () -> Unit,
    val pairing: PairActions,
    /** Whether the card has a field to type the code in. */
    val onCodeField: (Boolean) -> Unit,
    val onDismiss: () -> Unit,
    val onNeverOffer: () -> Unit,
)

/**
 * Installing and updating Geppetto Helper. A card and not a dialog: the user needs the Mac's screen
 * behind it, to open the app there and to read the code.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HelperSetupCard(macName: String, step: Step, actions: HelperSetupActions, modifier: Modifier = Modifier) {
    if (step is Step.Done) LaunchedEffect(step) {
        delay(6_000)
        actions.onDismiss()
    }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        modifier = modifier.widthIn(max = 480.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (step) {
                Step.Offer -> {
                    Title(stringResource(R.string.setup_offer, macName))
                    Body(stringResource(R.string.setup_offer_text))
                    Buttons {
                        TextButton(onClick = actions.onNeverOffer) { Text(stringResource(R.string.setup_never)) }
                        TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.setup_not_now)) }
                        Button(onClick = actions.onInstall) { Text(stringResource(R.string.setup_add)) }
                    }
                }
                is Step.Working -> {
                    Title(step.message.text())
                    if (step.progress != null) {
                        LinearProgressIndicator(progress = { step.progress }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    }
                }
                is Step.OpenOnMac -> {
                    Title(stringResource(R.string.setup_open_title))
                    Body(
                        if (step.inApplications) {
                            stringResource(R.string.setup_open_app, step.fileName.removeSuffix(".app"))
                        } else {
                            stringResource(R.string.setup_open_zip, step.fileName)
                        },
                    )
                    Buttons { TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.setup_hide)) } }
                }
                is Step.Pair -> {
                    Title(stringResource(R.string.setup_pair))
                    PairForm(step.helper, actions.pairing, fieldWithoutCode = false, onField = actions.onCodeField)
                    Buttons {
                        // Someone who opened the code on the Mac wants to pair.
                        if (!step.helper.showsCode) TextButton(onClick = actions.onNeverOffer) { Text(stringResource(R.string.setup_never)) }
                        TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.setup_not_now)) }
                    }
                }
                is Step.OfferUpdate -> {
                    Title(stringResource(R.string.setup_update, macName))
                    Body(if (step.from != null) stringResource(R.string.setup_update_text, step.from, step.to) else stringResource(R.string.setup_update_text_unknown, step.to))
                    Buttons {
                        TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.setup_not_now)) }
                        Button(onClick = actions.onUpdate) { Text(stringResource(R.string.setup_update_button)) }
                    }
                }
                is Step.Done -> {
                    Title(step.message.text())
                    Buttons { TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.ok)) } }
                }
                is Step.Failed -> {
                    Title(stringResource(R.string.setup_failed))
                    Body(step.message.text())
                    Buttons { TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.ok)) } }
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })

@Composable
private fun Body(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Buttons(content: @Composable () -> Unit) = FlowRow(
    Modifier.align(Alignment.End),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
) { content() }
