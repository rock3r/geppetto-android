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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.sebastiano.geppetto.app.helper.HelperSetup
import dev.sebastiano.geppetto.app.helper.HelperSetup.Step
import kotlinx.coroutines.delay

/** What the buttons on [HelperSetupCard] do. */
class HelperSetupActions(
    val onInstall: () -> Unit,
    val onUpdate: () -> Unit,
    val onPair: suspend (String) -> String?,
    val codeRequest: HelperSetup.CodeRequest,
    val onShowCode: () -> Unit,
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
                    Title("Add Geppetto Helper to $macName?")
                    Body("This small Mac app opens the keyboard when you click a text field, and reads the Mac’s shortcuts and desktops. Already installed? Open it on the Mac to pair.")
                    Buttons {
                        TextButton(onClick = actions.onNeverOffer) { Text("Don’t ask again") }
                        TextButton(onClick = actions.onDismiss) { Text("Not now") }
                        Button(onClick = actions.onInstall) { Text("Add") }
                    }
                }
                is Step.Working -> {
                    Title(step.message)
                    if (step.progress != null) {
                        LinearProgressIndicator(progress = { step.progress }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    }
                }
                is Step.OpenOnMac -> {
                    Title("Now open it on the Mac")
                    Body(
                        if (step.inApplications) {
                            "Open “${step.fileName.removeSuffix(".app")}” in the Applications folder. It shows a code to type on this phone."
                        } else {
                            "This account can’t add apps to Applications. Open “${step.fileName}” in the Downloads folder, then open Geppetto Helper."
                        },
                    )
                    Buttons { TextButton(onClick = actions.onDismiss) { Text("Hide") } }
                }
                is Step.Pair -> {
                    Title("Pair with Geppetto Helper")
                    PairForm(step.helper, actions.onPair, actions.codeRequest, actions.onShowCode, fieldWithoutCode = false)
                    Buttons {
                        // Someone who opened the code on the Mac wants to pair.
                        if (!step.helper.showsCode) TextButton(onClick = actions.onNeverOffer) { Text("Don’t ask again") }
                        TextButton(onClick = actions.onDismiss) { Text("Not now") }
                    }
                }
                is Step.OfferUpdate -> {
                    Title("Update Geppetto Helper on $macName?")
                    val from = step.from?.let { "The Mac has version $it. " }.orEmpty()
                    Body("${from}This app has version ${step.to}.")
                    Buttons {
                        TextButton(onClick = actions.onDismiss) { Text("Not now") }
                        Button(onClick = actions.onUpdate) { Text("Update") }
                    }
                }
                is Step.Done -> {
                    Title(step.message)
                    Buttons { TextButton(onClick = actions.onDismiss) { Text("OK") } }
                }
                is Step.Failed -> {
                    Title("That did not work")
                    Body(step.message)
                    Buttons { TextButton(onClick = actions.onDismiss) { Text("OK") } }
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
