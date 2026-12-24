// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.report

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.sebastiano.geppetto.app.report.ProblemReport
import dev.sebastiano.geppetto.app.report.ReportPart
import dev.sebastiano.geppetto.app.ui.settings.SettingsGroup
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows what a problem report holds, and sends it where the user says. [report] is `null` while it is made. */
@Composable
fun ReportScreen(report: ProblemReport?, onBack: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val part = report?.parts?.firstOrNull { it.fileName == opened }
    BackHandler(enabled = part != null) { opened = null }
    if (part != null) PartScreen(part, onBack = { opened = null }) else Overview(report, onOpen = { opened = it.fileName }, onBack)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Overview(report: ProblemReport?, onOpen: (ReportPart) -> Unit, onBack: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun send(report: ProblemReport, byEmail: Boolean) {
        scope.launch {
            val problem = send(context, report, byEmail)
            if (problem != null) snackbar.showSnackbar(problem)
        }
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(title = { Text("Report a problem") }, navigationIcon = { BackButton(onBack) }, scrollBehavior = scroll)
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Geppetto puts what it knows about the last sessions in one zip file. Nothing leaves this phone until you send it.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        "Geppetto replaces the names and addresses it knows with labels such as “Mac 1”. It never logs passwords, " +
                            "what you type or what you copy. Open any part below to check it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (report == null) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
                    return@Column
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val tall = Modifier.heightIn(min = 56.dp)
                    Button(onClick = { send(report, byEmail = true) }, shapes = ButtonDefaults.shapes(), modifier = tall) { Text("Send by email") }
                    OutlinedButton(onClick = { send(report, byEmail = false) }, shapes = ButtonDefaults.shapes(), modifier = tall) { Text("Share") }
                }
                SettingsGroup("What is in it", *report.parts.map { part -> @Composable { PartRow(part) { onOpen(part) } } }.toTypedArray())
            }
        }
    }
}

@Composable
private fun PartRow(part: ReportPart, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(part.title, style = MaterialTheme.typography.titleMedium)
            Text(part.summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

/** One part, as it is in the zip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PartScreen(part: ReportPart, onBack: () -> Unit) {
    val lines = remember(part) { part.text.lines() }
    Scaffold(
        topBar = { TopAppBar(title = { Text(part.title) }, navigationIcon = { BackButton(onBack) }) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        SelectionContainer(Modifier.padding(padding)) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(lines) { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
}

/** Hands the zip to an app the user picks. Returns a message for the user when that did not work. */
private suspend fun send(context: Context, report: ProblemReport, byEmail: Boolean): String? {
    val uri = try {
        val zip = withContext(Dispatchers.IO) { report.writeZip(File(context.cacheDir, "reports")) }
        FileProvider.getUriForFile(context, "${context.packageName}.clipboard", zip)
    } catch (error: java.io.IOException) {
        return "The report could not be saved: ${error.message}"
    }
    val intent = Intent(Intent.ACTION_SEND)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, ProblemReport.EMAIL_SUBJECT)
        .putExtra(Intent.EXTRA_TEXT, report.emailText)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri(null, uri)
    if (byEmail) {
        // No type here: Android would look for it in the email apps' filter for mailto: links, which has none.
        intent.putExtra(Intent.EXTRA_EMAIL, arrayOf(ProblemReport.EMAIL))
        // Only email apps, but with an attachment, which a mailto: link alone cannot carry.
        intent.selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
    } else {
        intent.type = "application/zip"
    }
    return try {
        context.startActivity(if (byEmail) intent else Intent.createChooser(intent, "Share the report"))
        null
    } catch (_: ActivityNotFoundException) {
        "No email app found. Share the report instead, and send it to ${ProblemReport.EMAIL}."
    }
}
