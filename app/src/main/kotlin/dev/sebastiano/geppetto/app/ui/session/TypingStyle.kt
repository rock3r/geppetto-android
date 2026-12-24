// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.helper.HelperFocus

/**
 * Whether each key must go to the Mac as it is, with no autocorrect and no suggestions: for
 * passwords, and for terminals, where a corrected command is a wrong command. Only Geppetto Helper
 * can tell which field is active; without it the user's setting decides.
 */
fun needsPlainKeys(autocorrect: Boolean, focus: HelperFocus?): Boolean =
    !autocorrect || focus?.secure == true || focus?.app in TERMINALS

private val TERMINALS = setOf(
    "com.apple.Terminal",
    "com.googlecode.iterm2",
    "com.mitchellh.ghostty",
    "dev.warp.Warp-Stable",
    "net.kovidgoyal.kitty",
    "org.alacritty",
    "com.github.wez.wezterm",
)
