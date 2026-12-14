// SPDX-License-Identifier: Apache-2.0
// Geppetto Helper: a menu bar app that answers Geppetto's questions about this Mac.
// `--headless` runs it without the menu bar, for development and tests (see Headless.swift).
import AppKit
import HelperCore

let arguments = CommandLine.arguments
if arguments.contains("--headless") {
    Headless.run(arguments)
} else {
    let app = NSApplication.shared
    let delegate = AppDelegate()
    app.delegate = delegate
    app.setActivationPolicy(.accessory)
    app.run()
}
