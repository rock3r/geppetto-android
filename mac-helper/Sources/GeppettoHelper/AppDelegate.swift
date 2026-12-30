// SPDX-License-Identifier: Apache-2.0
import AppKit
import ApplicationServices
import HelperCore

final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    private var statusItem: NSStatusItem!
    private var server: HelperServer!
    private var services: MacServices!
    private var codeRequests: CodeRequests!
    private var codePanel: NSPanel?
    private var codeView: CodeView?
    private var shownCode: String?
    private var info: HelperInfo!
    private var helperID = ""
    private let accessibilityWindow = AccessibilityWindow()
    private var settingsWindow: SettingsWindow!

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
        codeRequests = CodeRequests(directory: state.file.deletingLastPathComponent()) { [weak self] in self?.startPairing() }
        // Without the folder, the user opens the helper to get a code, as before.
        let takesCodeRequests = (try? codeRequests.start()) != nil
        helperID = state.helperID
        info = HelperInfo(
            computerName: computer, userName: NSUserName(), fullUserName: NSFullUserName(),
            version: HelperInfo.bundleVersion, takesCodeRequests: takesCodeRequests
        )
        server = HelperServer(state: state, services: services, info: info, options: .init(), updater: updater)
        server.onChange = { [weak self] in self?.refresh() }
        settingsWindow = SettingsWindow(
            server: server,
            pair: { [weak self] in self?.startPairing() },
            allowAccessibility: { [weak self] in self?.accessibilityWindow.show() }
        )
        services.onAccessibilityChange = { [weak self] in self?.refresh() }
        services.onAccessibilityNeeded = { [weak self] in
            // Pairing has just finished, so let its own window go first.
            DispatchQueue.main.async { self?.accessibilityWindow.offer() }
        }

        NSApp.mainMenu = keyboardMenu()
        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        statusItem.button?.image = menuBarIcon()
        statusItem.button?.imagePosition = .imageLeading
        let menu = NSMenu()
        menu.delegate = self
        statusItem.menu = menu

        let startedAtLogin = Self.startedAtLogin
        registerLoginItemOnFirstRun()
        server.update()
        refresh()
        // The helper is of no use until a phone is paired, so show the code at once. Not at each login, though.
        if state.phones.isEmpty, !startedAtLogin { startPairing() }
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
        settingsWindow?.refresh()
        // The code also shows next to the icon, so the user can read it without opening the menu.
        statusItem?.button?.title = server.pairing.isOpen ? " " + formatted(server.pairing.code ?? "") : ""
        if server.pairing.isOpen, let code = server.pairing.code {
            show(code)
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
                contentRect: NSRect(x: 0, y: 0, width: 360, height: 420),
                styleMask: [.titled, .closable, .utilityWindow],
                backing: .buffered,
                defer: false,
            )
            panel.title = "Pair a Phone"
            panel.isFloatingPanel = true
            panel.hidesOnDeactivate = false
            panel.isReleasedWhenClosed = false
            let view = CodeView(target: self, stop: #selector(stopPairing))
            panel.contentView = view
            panel.setContentSize(view.fittingSize)
            panel.center()
            codePanel = panel
            codeView = view
        }
        show(code)
        codePanel?.orderFrontRegardless()
    }

    private func show(_ code: String) {
        guard let codeView, shownCode != code else { return }
        shownCode = code
        // Twice the size, for Retina displays.
        let picture = MacCode.text(info: info, helperID: helperID, pairingCode: code).flatMap { MacCode.image($0, size: CodeView.pictureSize * 2) }
        codeView.show(code: formatted(code), picture: picture)
    }

    private func closeCodePanel() {
        codePanel?.orderOut(nil)
        // The Mac may have other addresses the next time.
        shownCode = nil
    }

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        let pairing = server.pairing
        if pairing.isOpen, let code = pairing.code {
            menu.addItem(disabled("Pairing code: \(formatted(code))"))
            menu.addItem(disabled("Type it in Geppetto on your phone. \(pairing.triesLeft) \(pairing.triesLeft == 1 ? "try" : "tries") left."))
            menu.addItem(item("Stop Pairing", #selector(stopPairing)))
        } else {
            menu.addItem(item("Pair a Phone…", #selector(startPairing)))
        }
        menu.addItem(.separator())

        let connected = Set(server.connectedPhones).sorted()
        if !connected.isEmpty { menu.addItem(disabled("Connected: \(connected.joined(separator: ", "))")) }
        if !AXIsProcessTrusted() { menu.addItem(item("Allow Accessibility…", #selector(openAccessibility))) }
        let settings = item("Settings…", #selector(openSettings))
        settings.keyEquivalent = ","
        menu.addItem(settings)
        menu.addItem(.separator())
        menu.addItem(item("Quit Geppetto Helper", #selector(quit)))
    }

    /// Never seen, because the app has no menu bar of its own, but Command-W and Command-C in its windows need it.
    private func keyboardMenu() -> NSMenu {
        let menu = NSMenu()
        for (title, action, key) in [("Close", #selector(NSWindow.performClose(_:)), "w"), ("Copy", #selector(NSText.copy(_:)), "c")] {
            menu.addItem(withTitle: title, action: action, keyEquivalent: key)
        }
        let holder = NSMenuItem()
        holder.submenu = menu
        let main = NSMenu()
        main.addItem(holder)
        return main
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

    @objc private func openAccessibility() { accessibilityWindow.show() }

    @objc private func openSettings() { settingsWindow.show() }

    @objc private func quit() {
        server.stop()
        NSApp.terminate(nil)
    }

    // MARK: Login item

    /// Adds the login item once, on the first run from an app bundle. The user can turn it off in
    /// the settings window, and macOS shows it in System Settings › General › Login Items.
    private func registerLoginItemOnFirstRun() {
        let key = "loginItemOffered"
        guard Bundle.main.bundleURL.pathExtension == "app", !UserDefaults.standard.bool(forKey: key) else { return }
        UserDefaults.standard.set(true, forKey: key)
        _ = LoginItem.set(true)
    }

    /// Whether macOS opened the app as a login item, and not the user. Only known while the app starts.
    private static var startedAtLogin: Bool {
        guard let event = NSAppleEventManager.shared().currentAppleEvent, event.eventID == kAEOpenApplication else { return false }
        return event.paramDescriptor(forKeyword: keyAEPropData)?.enumCodeValue == keyAELaunchedAsLogInItem
    }
}
