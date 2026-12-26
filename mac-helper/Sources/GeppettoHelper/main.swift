// SPDX-License-Identifier: Apache-2.0
// Geppetto Helper: a menu bar app that answers Geppetto's questions about this Mac.
// `--headless` runs it without the menu bar, in debug builds only, for development and tests (see Headless.swift).
import AppKit
import HelperCore

#if DEBUG
if CommandLine.arguments.contains("--headless") {
    Headless.run(CommandLine.arguments)
    exit(0)
}
#endif
let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(.accessory)
app.run()
