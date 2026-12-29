// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.ui.session

import dev.sebastiano.geppetto.app.helper.HelperFocus

/** What the phone's keyboard may do with the text typed for the Mac. */
enum class TypingStyle {
    /**
     * Each key goes to the Mac as it is, with no autocorrect and no suggestions: for passwords, and
     * for terminals, where a corrected command is a wrong command.
     */
    PLAIN_KEYS,

    /**
     * The keyboard corrects words but must not learn them, because the text can be a password.
     * Gboard turns dictation off for this.
     */
    PRIVATE,

    /** As in any app: the keyboard corrects, learns and takes dictation. */
    NORMAL,
}

/**
 * How to type into the field that is active on the Mac. Only Geppetto Helper can tell which one
 * that is; without it the user's setting decides, and the text stays private. So it does when the
 * helper may be another user's ([isSessionUsers] is false): then it tells of another session.
 */
fun typingStyle(autocorrect: Boolean, focus: HelperFocus?, isSessionUsers: Boolean): TypingStyle = when {
    !autocorrect || focus?.secure == true || focus?.app in TERMINALS -> TypingStyle.PLAIN_KEYS
    focus?.textInput == true && isSessionUsers -> TypingStyle.NORMAL
    else -> TypingStyle.PRIVATE
}

private val TERMINALS = setOf(
    "com.apple.Terminal",
    "com.googlecode.iterm2",
    "com.mitchellh.ghostty",
    "dev.warp.Warp-Stable",
    "net.kovidgoyal.kitty",
    "org.alacritty",
    "com.github.wez.wezterm",
)
