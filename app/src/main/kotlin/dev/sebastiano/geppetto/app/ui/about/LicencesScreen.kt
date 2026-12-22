// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.ui.compose.LibraryDefaults
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import com.mikepenz.aboutlibraries.ui.compose.m3.style.m3VariantColors
import com.mikepenz.aboutlibraries.ui.compose.style.LicenseHueResolver
import com.mikepenz.aboutlibraries.ui.compose.variant.LibrariesVariant
import com.mikepenz.aboutlibraries.ui.compose.variant.LibraryDetailMode
import dev.sebastiano.geppetto.app.BuildConfig
import dev.sebastiano.geppetto.app.R

/** The code Geppetto was ported from. These come first, before the libraries the app uses. */
private val PORTED_FROM = listOf("github:TuringSoftware/Marionette", "github:andrewtheguy/remotex", "github:kitknox/rootshell-vnc")

/** Every open-source library and project in Geppetto, with its licence text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    val loaded by produceLibraries(R.raw.aboutlibraries)
    val libraries = loaded?.let(::portedFirst)
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Open-source licences") },
                subtitle = { Text("Geppetto ${BuildConfig.VERSION_NAME}") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                scrollBehavior = scroll,
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        // On a wide window the list keeps a readable width instead of stretching.
        Box(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            LibrariesContainer(
                libraries = libraries,
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight(),
                contentPadding = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues(),
                variant = LibrariesVariant.Refined,
                detailMode = LibraryDetailMode.Sheet,
                // The library gives each licence its own colour. Geppetto keeps colour for trouble only.
                variantColors = LibraryDefaults.m3VariantColors(
                    licenseHueResolver = LicenseHueResolver.None,
                    licenseBadgeContainer = MaterialTheme.colorScheme.secondaryContainer,
                    licenseBadgeContent = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                header = { item(key = "intro") { Intro() } },
            )
        }
    }
}

@Composable
private fun Intro() {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 16.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text("Built on open source", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Geppetto is free software under the Apache License 2.0. Its Screen Sharing code is a Kotlin " +
                        "port of Marionette, which builds on remotex and rootshell-vnc. These three come first. " +
                        "After them is every library the app includes. Tap one to read its licence.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private fun portedFirst(libs: Libs): Libs {
    val (ported, rest) = libs.libraries.partition { it.uniqueId in PORTED_FROM }
    return libs.copy(libraries = (ported.sortedBy { PORTED_FROM.indexOf(it.uniqueId) } + rest))
}
