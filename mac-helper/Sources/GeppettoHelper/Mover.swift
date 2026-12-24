// SPDX-License-Identifier: Apache-2.0
import AppKit
import HelperCore

/// Moves the app to /Applications on its first run, as docs/HELPER.md describes. The folder matters:
/// updates and the login item need a fixed place, and Vanilla 3 on macOS 27 hides the menu bar icons
/// of apps that run from anywhere else.
enum Mover {
    /// Given to the copy in /Applications, so that it starts pairing.
    static let movedArgument = "--moved"
    private static let declinedKey = "moveDeclined"

    /// Returns true when another copy takes over; this one then quits.
    static func moveToApplicationsIfWanted() -> Bool {
        let source = Bundle.main.bundleURL
        let folder = URL(fileURLWithPath: "/Applications", isDirectory: true)
        guard source.pathExtension == "app", source.deletingLastPathComponent().standardizedFileURL.path != folder.path else { return false }
        // One "Not Now" is enough for one version: the helper may start at each login.
        let version = HelperInfo.bundleVersion
        guard UserDefaults.standard.string(forKey: declinedKey) != version else { return false }

        let destination = folder.appendingPathComponent("Geppetto Helper.app", isDirectory: true)
        let exists = FileManager.default.fileExists(atPath: destination.path)
        if exists, Bundle(url: destination)?.bundleIdentifier != AppUpdater.identifier {
            say("Geppetto Helper cannot move to Applications", "Another app there has the same name.")
            return false
        }
        if exists, let installed = AppSignature.version(of: destination), let mine = AppVersion(version), installed > mine {
            say("A newer Geppetto Helper is already installed", "Version \(installed) opens now. You can delete this copy.")
            stopOthers()
            start(destination, arguments: [movedArgument])
            return true
        }

        NSApp.activate(ignoringOtherApps: true)
        let alert = NSAlert()
        alert.messageText = exists ? "Replace the Geppetto Helper in Applications?" : "Move Geppetto Helper to Applications?"
        alert.informativeText = exists
            ? "Version \(version) takes the place of the installed one. Paired phones stay paired."
            : "It runs from there each time you log in, and answers Geppetto on your phone."
        alert.addButton(withTitle: exists ? "Replace" : "Move to Applications")
        alert.addButton(withTitle: "Not Now")
        guard alert.runModal() == .alertFirstButtonReturn else {
            UserDefaults.standard.set(version, forKey: declinedKey)
            return false
        }
        do {
            try copy(source, to: destination, replacing: exists)
        } catch {
            say("Geppetto Helper could not move", "\(error.localizedDescription) You can drag it to the Applications folder in Finder instead.")
            return false
        }
        start(destination, arguments: [movedArgument])
        return true
    }

    /// Starts the app at `url` as a new process, then quits this one.
    static func start(_ url: URL, arguments: [String]) {
        let configuration = NSWorkspace.OpenConfiguration()
        configuration.createsNewApplicationInstance = true
        configuration.activates = false
        configuration.arguments = arguments
        NSWorkspace.shared.openApplication(at: url, configuration: configuration) { _, error in
            DispatchQueue.main.async {
                if let error { say("Geppetto Helper could not start again", "Open it from the Applications folder. \(error.localizedDescription)") }
                NSApp.terminate(nil)
            }
        }
    }

    private static func copy(_ source: URL, to destination: URL, replacing: Bool) throws {
        let files = FileManager.default
        // A whole copy next to the old app first, so that a failed copy leaves the old one in place.
        let work = try files.url(for: .itemReplacementDirectory, in: .userDomainMask, appropriateFor: destination.deletingLastPathComponent(), create: true)
        defer { try? files.removeItem(at: work) }
        let new = work.appendingPathComponent(destination.lastPathComponent)
        try files.copyItem(at: source, to: new)
        // The user has just agreed to open this app. With the "downloaded" mark still on it, macOS would
        // run the copy from a hidden read-only folder instead of from Applications.
        removeQuarantine(new)
        stopOthers()
        if replacing {
            _ = try files.replaceItemAt(destination, withItemAt: new)
        } else {
            try files.moveItem(at: new, to: destination)
        }
    }

    private static func removeQuarantine(_ app: URL) {
        let inside = FileManager.default.enumerator(at: app, includingPropertiesForKeys: nil)?.compactMap { $0 as? URL } ?? []
        for url in [app] + inside { removexattr(url.path, "com.apple.quarantine", XATTR_NOFOLLOW) }
    }

    /// Quits the other running copies of the helper, and waits a few seconds for them.
    private static func stopOthers() {
        let others = NSRunningApplication.runningApplications(withBundleIdentifier: AppUpdater.identifier)
            .filter { $0.processIdentifier != ProcessInfo.processInfo.processIdentifier }
        others.forEach { $0.terminate() }
        let deadline = Date().addingTimeInterval(5)
        while others.contains(where: { !$0.isTerminated }), Date() < deadline {
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
    }

    private static func say(_ title: String, _ text: String) {
        NSApp.activate(ignoringOtherApps: true)
        let alert = NSAlert()
        alert.messageText = title
        alert.informativeText = text
        alert.runModal()
    }
}
