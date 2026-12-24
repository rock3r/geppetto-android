// SPDX-License-Identifier: Apache-2.0
import AppKit
import ApplicationServices
import HelperCore
import ServiceManagement

final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    private var statusItem: NSStatusItem!
    private var server: HelperServer!
    private var services: MacServices!
    private var codePanel: NSPanel?
    private var codeLabel: NSTextField?
    private let accessibilityWindow = AccessibilityWindow()

    func applicationDidFinishLaunching(_ notification: Notification) {
        // Before anything else: a copy that is about to be replaced must not listen or add a login item.
        if Mover.moveToApplicationsIfWanted() { return }
        let state: HelperState
        do {
            state = try HelperState(directory: HelperState.defaultDirectory)
        } catch {
            let alert = NSAlert()
            alert.messageText = "Geppetto Helper cannot start"
            alert.informativeText = "It cannot read or write its settings: \(error.localizedDescription)"
            alert.runModal()
            NSApp.terminate(nil)
            return
        }
        services = MacServices(mayPrompt: true)
        let updater = AppUpdater(app: Bundle.main.bundleURL) { [weak self] app in
            // Later, so that the answer still reaches the phone.
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
                self?.server.stop()
                Mover.start(app, arguments: [])
            }
        }
        let computer = Host.current().localizedName ?? "Mac"
        server = HelperServer(state: state, services: services, info: HelperInfo(computerName: computer, userName: NSUserName(), fullUserName: NSFullUserName(), version: HelperInfo.bundleVersion), options: .init(), updater: updater)
        server.onChange = { [weak self] in self?.refresh() }
        services.onAccessibilityChange = { [weak self] in self?.refresh() }
        services.onAccessibilityNeeded = { [weak self] in
            // Pairing has just finished, so let its own window go first.
            DispatchQueue.main.async { self?.accessibilityWindow.offer() }
        }

        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        statusItem.button?.image = menuBarIcon()
        statusItem.button?.imagePosition = .imageLeading
        let menu = NSMenu()
        menu.delegate = self
        statusItem.menu = menu

        let firstRun = registerLoginItemOnFirstRun()
        server.update()
        refresh()
        // A new helper is of no use until a phone is paired, so show the code at once.
        if state.phones.isEmpty, firstRun || CommandLine.arguments.contains(Mover.movedArgument) { startPairing() }
    }

    /// The pointer on its strings. macOS tints a template image to suit the menu bar. The symbol is
    /// for running the bare binary, which has no app bundle to load the drawing from.
    private func menuBarIcon() -> NSImage? {
        guard let url = Bundle.main.url(forResource: "MenuBarIcon", withExtension: "svg"),
              let image = NSImage(contentsOf: url)
        else {
            return NSImage(systemSymbolName: "iphone.radiowaves.left.and.right", accessibilityDescription: "Geppetto Helper")
        }
        image.isTemplate = true
        image.accessibilityDescription = "Geppetto Helper"
        return image
    }

    // MARK: Menu

    private func refresh() {
        // The code also shows next to the icon, so the user can read it without opening the menu.
        statusItem?.button?.title = server.pairing.isOpen ? " " + formatted(server.pairing.code ?? "") : ""
        if server.pairing.isOpen, let code = server.pairing.code {
            codeLabel?.stringValue = formatted(code)
        } else {
            closeCodePanel()
        }
    }

    /// Opening the app again while it runs (Finder, Spotlight, `open`) starts pairing. A menu bar
    /// manager can hide the icon, so pairing must not depend on reaching the menu.
    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        guard server != nil else { return false } // still asking about the Applications folder
        startPairing()
        return false
    }

    /// A small window with the code, so it can be read even where the menu bar has no room.
    private func showCodePanel() {
        guard server.pairing.isOpen, let code = server.pairing.code else { return }
        if codePanel == nil {
            let panel = NSPanel(
                contentRect: NSRect(x: 0, y: 0, width: 340, height: 150),
                styleMask: [.titled, .closable, .utilityWindow],
                backing: .buffered,
                defer: false,
            )
            panel.title = "Pair a Phone"
            panel.isFloatingPanel = true
            panel.hidesOnDeactivate = false
            panel.isReleasedWhenClosed = false
            let title = NSTextField(labelWithString: "Type this code in Geppetto on your phone:")
            let label = NSTextField(labelWithString: "")
            label.font = .monospacedDigitSystemFont(ofSize: 40, weight: .semibold)
            label.alignment = .center
            let stop = NSButton(title: "Stop Pairing", target: self, action: #selector(stopPairing))
            let stack = NSStackView(views: [title, label, stop])
            stack.orientation = .vertical
            stack.spacing = 10
            stack.edgeInsets = NSEdgeInsets(top: 16, left: 16, bottom: 16, right: 16)
            panel.contentView = stack
            panel.center()
            codePanel = panel
            codeLabel = label
        }
        codeLabel?.stringValue = formatted(code)
        codePanel?.orderFrontRegardless()
    }

    private func closeCodePanel() {
        codePanel?.orderOut(nil)
    }

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        let pairing = server.pairing
        if pairing.isOpen, let code = pairing.code {
            menu.addItem(disabled("Pairing code: \(formatted(code))"))
            menu.addItem(disabled("Type it in Geppetto on your phone. \(pairing.triesLeft) tries left."))
            menu.addItem(item("Stop Pairing", #selector(stopPairing)))
        } else {
            menu.addItem(item("Pair a Phone…", #selector(startPairing)))
        }
        menu.addItem(.separator())

        let phones = server.state.phones
        if phones.isEmpty {
            menu.addItem(disabled("No paired phones"))
        } else {
            menu.addItem(disabled("Paired phones"))
            let connected = Set(server.connectedPhones)
            for phone in phones {
                let entry = NSMenuItem(title: phone.name + (connected.contains(phone.name) ? " (connected)" : ""), action: nil, keyEquivalent: "")
                let submenu = NSMenu()
                let remove = item("Remove", #selector(removePhone(_:)))
                remove.representedObject = phone.id
                submenu.addItem(remove)
                entry.submenu = submenu
                menu.addItem(entry)
            }
        }
        menu.addItem(.separator())
        let trusted = AXIsProcessTrusted()
        menu.addItem(disabled(trusted ? "Text field focus: allowed" : "Text field focus: needs Accessibility permission"))
        if !trusted { menu.addItem(item("Allow Accessibility…", #selector(openAccessibility))) }
        let login = item("Open at Login", #selector(toggleLoginItem))
        login.state = SMAppService.mainApp.status == .enabled ? .on : .off
        menu.addItem(login)
        menu.addItem(.separator())
        menu.addItem(item("Quit Geppetto Helper", #selector(quit)))
    }

    private func item(_ title: String, _ action: Selector) -> NSMenuItem {
        let item = NSMenuItem(title: title, action: action, keyEquivalent: "")
        item.target = self
        return item
    }

    private func disabled(_ title: String) -> NSMenuItem {
        let item = NSMenuItem(title: title, action: nil, keyEquivalent: "")
        item.isEnabled = false
        return item
    }

    private func formatted(_ code: String) -> String {
        guard code.count == 6 else { return code }
        return String(code.prefix(3)) + " " + String(code.suffix(3))
    }

    @objc private func startPairing() {
        if !server.pairing.isOpen { _ = server.pairing.open() }
        refresh()
        showCodePanel()
    }
    @objc private func stopPairing() { server.pairing.close() }

    @objc private func removePhone(_ sender: NSMenuItem) {
        guard let id = sender.representedObject as? String else { return }
        server.removePhone(id: id)
    }

    @objc private func openAccessibility() { accessibilityWindow.show() }

    @objc private func toggleLoginItem() {
        do {
            if SMAppService.mainApp.status == .enabled {
                try SMAppService.mainApp.unregister()
            } else {
                try SMAppService.mainApp.register()
            }
        } catch {
            NSLog("Geppetto Helper: login item change failed: \(error)")
        }
    }

    @objc private func quit() {
        server.stop()
        NSApp.terminate(nil)
    }

    // MARK: Login item

    /// Adds the login item once, on the first run from an app bundle. The user can turn it off in
    /// the menu, and macOS shows it in System Settings › General › Login Items.
    /// Returns whether this was the first run.
    private func registerLoginItemOnFirstRun() -> Bool {
        let key = "loginItemOffered"
        guard Bundle.main.bundleURL.pathExtension == "app", !UserDefaults.standard.bool(forKey: key) else { return false }
        UserDefaults.standard.set(true, forKey: key)
        do {
            try SMAppService.mainApp.register()
        } catch {
            NSLog("Geppetto Helper: cannot add the login item: \(error)")
        }
        return true
    }
}
