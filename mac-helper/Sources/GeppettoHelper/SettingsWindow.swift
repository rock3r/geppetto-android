// SPDX-License-Identifier: Apache-2.0
import AppKit
import HelperCore
import SwiftUI

/// The settings and "about" window, which the menu opens.
final class SettingsWindow {
    private let server: HelperServer
    private let model = SettingsModel()
    private var window: NSWindow?
    private var watch: Timer?

    init(server: HelperServer, pair: @escaping () -> Void, allowAccessibility: @escaping () -> Void) {
        self.server = server
        model.version = HelperInfo.bundleVersion
        model.pair = pair
        model.allowAccessibility = allowAccessibility
        model.remove = { id in
            if server.removePhone(id: id) { return }
            let alert = NSAlert()
            alert.messageText = "The phone could not be removed for good"
            alert.informativeText = "It is refused for now, but the helper could not save that. Check that the disk is not full, then remove the phone again after the helper has restarted."
            alert.runModal()
        }
        model.openLoginItems = LoginItem.openSystemSettings
        model.setLogin = { [weak self] on in
            self?.model.loginProblem = LoginItem.set(on)
            self?.refresh()
        }
    }

    func show() {
        model.loginProblem = nil
        refresh()
        if window == nil {
            let window = NSWindow(contentViewController: NSHostingController(rootView: SettingsView(model: model)))
            window.title = "Geppetto Helper"
            window.styleMask = [.titled, .closable]
            window.isReleasedWhenClosed = false
            window.center()
            self.window = window
        }
        NSApp.activate(ignoringOtherApps: true)
        window?.makeKeyAndOrderFront(nil)
        // The user can change both permissions in System Settings, and macOS does not tell the app.
        watch?.invalidate()
        watch = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] timer in
            guard let self, window?.isVisible == true else { return timer.invalidate() }
            refresh()
        }
    }

    /// Sets only what changed, so that an open window does not draw itself again every second.
    func refresh() {
        let connected = server.connectedPhoneIDs
        let phones = server.state.phones.map {
            SettingsModel.Phone(id: $0.id, name: $0.name, pairedAt: $0.pairedAt, isConnected: connected.contains($0.id))
        }
        if model.phones != phones { model.phones = phones }
        let login = LoginItem.state
        if model.login != login { model.login = login }
        if login == .on, model.loginProblem != nil { model.loginProblem = nil }
        let allowed = Accessibility.isAllowed
        if model.isAccessibilityAllowed != allowed { model.isAccessibilityAllowed = allowed }
    }
}
