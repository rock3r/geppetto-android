// SPDX-License-Identifier: Apache-2.0
import AppKit
import HelperCore

/// Tells the user why the helper wants the Accessibility permission and where to give it. macOS may
/// not ask by itself, so without this window nobody would know that something is missing.
final class AccessibilityWindow: NSObject {
    private static let declinedKey = "accessibilityDeclined"
    private var panel: NSPanel?
    private var watch: Timer?

    /// For the first phone that needs it. Says nothing more once the user has said "Not Now".
    func offer() {
        guard !Accessibility.isAllowed, !UserDefaults.standard.bool(forKey: Self.declinedKey) else { return }
        show()
    }

    func show() {
        if panel == nil { panel = makePanel() }
        panel?.orderFrontRegardless()
        // macOS does not say when the user gives the permission, so look for it while the window is open.
        watch?.invalidate()
        watch = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] timer in
            guard let self, panel?.isVisible == true else { return timer.invalidate() }
            if Accessibility.isAllowed { panel?.orderOut(nil) }
        }
    }

    static func openSettings() {
        Accessibility.request()
        // Since macOS 27.3 this page is called System & App Protection Override.
        let page = "x-apple.systempreferences:com.apple.settings.PrivacySecurity.extension?Privacy_Accessibility"
        if let url = URL(string: page) { NSWorkspace.shared.open(url) }
    }

    static var steps: [String] {
        guard Accessibility.isPerApp else { return ["Turn on the switch next to Geppetto Helper."] }
        return [
            "Click + below the list.",
            "Choose Geppetto Helper. If it is not there, click Choose App… and find it in Applications.",
            "Click Override System Protections to use this in every app. Or click Choose Apps, and add only the apps you type in.",
        ]
    }

    private func makePanel() -> NSPanel {
        let width: CGFloat = 360
        let title = NSTextField(wrappingLabelWithString: "Show the phone's keyboard automatically")
        title.font = .boldSystemFont(ofSize: 15)
        let reason = NSTextField(wrappingLabelWithString: "To open the keyboard when you select a text field on this Mac, Geppetto Helper needs Accessibility access. It checks which field is selected and where it is on screen, but doesn't read your text.")
        let list = NSTextField(wrappingLabelWithString: Self.steps.enumerated().map { "\($0.offset + 1). \($0.element)" }.joined(separator: "\n\n"))
        let later = NSButton(title: "Not Now", target: self, action: #selector(notNow))
        let open = NSButton(title: "Open System Settings", target: self, action: #selector(openSettings))
        open.keyEquivalent = "\r"
        let buttons = NSStackView(views: [later, open])
        let stack = NSStackView(views: [title, reason, list, buttons])
        stack.orientation = .vertical
        stack.alignment = .leading
        stack.spacing = 14
        stack.edgeInsets = NSEdgeInsets(top: 16, left: 20, bottom: 20, right: 20)
        for label in [title, reason, list] {
            label.preferredMaxLayoutWidth = width
            label.widthAnchor.constraint(equalToConstant: width).isActive = true
        }
        buttons.trailingAnchor.constraint(equalTo: list.trailingAnchor).isActive = true

        let panel = NSPanel(
            contentRect: NSRect(origin: .zero, size: stack.fittingSize),
            styleMask: [.titled, .closable, .utilityWindow],
            backing: .buffered,
            defer: false
        )
        panel.title = "Geppetto Helper"
        // Stays in front of System Settings, because the steps are for there.
        panel.isFloatingPanel = true
        panel.hidesOnDeactivate = false
        panel.isReleasedWhenClosed = false
        panel.contentView = stack
        panel.center()
        return panel
    }

    @objc private func notNow() {
        UserDefaults.standard.set(true, forKey: Self.declinedKey)
        panel?.orderOut(nil)
    }

    @objc private func openSettings() { Self.openSettings() }
}
