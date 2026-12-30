// SPDX-License-Identifier: Apache-2.0
// The facts the helper reads from macOS, and the events it watches for.
import AppKit
import ApplicationServices
import CoreGraphics
import Foundation

/// The real `HelperServices`. Runs on the main thread.
public final class MacServices: HelperServices {
    /// Sends an event (name and data) to the connected phones.
    public var onEvent: ((String, JSON) -> Void)?
    /// Called when the Accessibility permission state may have changed, for the menu.
    public var onAccessibilityChange: (() -> Void)?
    /// A phone wants focus events, and the user has not given the permission yet.
    public var onAccessibilityNeeded: (() -> Void)?

    /// Whether `focus.watch` may show the system's Accessibility prompt. Off in headless mode.
    private let mayPrompt: Bool
    /// The Accessibility prompt shows at most once per run, not on every phone connection.
    private var prompted = false
    private let focus: FocusWatcher
    private var focusWatchers = Set<ObjectIdentifier>()
    private var pollTimer: Timer?
    private var lastShortcuts: Data?
    private var lastSpaces: Data?
    private var displayChangePending = false
    private var watching = false

    public init(mayPrompt: Bool) {
        self.mayPrompt = mayPrompt
        focus = FocusWatcher(changesOtherApps: mayPrompt)
        focus.onFocus = { [weak self] data in self?.onEvent?("focus", data) }
    }

    // MARK: Change events

    /// Starts watching for changes to shortcuts, displays and desktops. Call while a phone is connected.
    public func startWatchingChanges() {
        guard !watching else { return }
        watching = true
        lastShortcuts = try? Message.encode(shortcuts())
        lastSpaces = try? Message.encode(spaces())
        // macOS posts no notification for shortcut changes, and none for desktops added or removed,
        // so both are polled. Switching desktops has a public notification.
        pollTimer = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in self?.poll() }
        NSWorkspace.shared.notificationCenter.addObserver(
            self, selector: #selector(spaceChanged), name: NSWorkspace.activeSpaceDidChangeNotification, object: nil
        )
        CGDisplayRegisterReconfigurationCallback(displayCallback, Unmanaged.passUnretained(self).toOpaque())
    }

    public func stopWatchingChanges() {
        guard watching else { return }
        watching = false
        pollTimer?.invalidate()
        pollTimer = nil
        NSWorkspace.shared.notificationCenter.removeObserver(self, name: NSWorkspace.activeSpaceDidChangeNotification, object: nil)
        CGDisplayRemoveReconfigurationCallback(displayCallback, Unmanaged.passUnretained(self).toOpaque())
    }

    private func poll() {
        if let current = try? Message.encode(shortcuts()), current != lastShortcuts {
            lastShortcuts = current
            onEvent?("shortcuts.changed", [:])
        }
        checkSpaces()
        focus.retryIfNeeded()
    }

    @objc private func spaceChanged() { checkSpaces() }

    private func checkSpaces() {
        if let current = try? Message.encode(spaces()), current != lastSpaces {
            lastSpaces = current
            onEvent?("spaces.changed", [:])
        }
    }

    fileprivate func displaysReconfigured() {
        // One change arrives as several callbacks; report it once.
        guard !displayChangePending else { return }
        displayChangePending = true
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
            guard let self else { return }
            displayChangePending = false
            onEvent?("displays.changed", [:])
            checkSpaces()
        }
    }

    // MARK: Shortcuts

    /// The `AppleSymbolicHotKeys` dictionary, in the same JSON shape as
    /// `defaults export com.apple.symbolichotkeys - | plutil -convert json -o - -`.
    public func shortcuts() throws -> JSON {
        let domain = "com.apple.symbolichotkeys" as CFString
        CFPreferencesAppSynchronize(domain)
        let value = CFPreferencesCopyAppValue("AppleSymbolicHotKeys" as CFString, domain) as? [String: Any] ?? [:]
        return ["AppleSymbolicHotKeys": Message.jsonSafe(value)]
    }

    // MARK: Problem report

    public func report(done: @escaping (JSON) -> Void) {
        let displays = (try? displays()) ?? [:]
        DispatchQueue.global(qos: .userInitiated).async {
            let result = MacReport.collect(displays: displays, version: HelperInfo.bundleVersion)
            DispatchQueue.main.async { done(result) }
        }
    }

    // MARK: Displays

    public func displays() throws -> JSON {
        var count: UInt32 = 0
        guard CGGetActiveDisplayList(0, nil, &count) == .success else { throw HelperError("failed", "cannot list displays") }
        var ids = [CGDirectDisplayID](repeating: 0, count: Int(count))
        guard CGGetActiveDisplayList(count, &ids, &count) == .success else { throw HelperError("failed", "cannot list displays") }
        let screens = Dictionary(uniqueKeysWithValues: NSScreen.screens.compactMap { screen -> (CGDirectDisplayID, NSScreen)? in
            guard let number = screen.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber else { return nil }
            return (number.uint32Value, screen)
        })
        let list = ids.prefix(Int(count)).map { id -> JSON in
            let bounds = CGDisplayBounds(id)
            let mode = CGDisplayCopyDisplayMode(id)
            let screen = screens[id]
            let name = screen?.localizedName ?? ""
            let builtIn = CGDisplayIsBuiltin(id) != 0
            var display: JSON = [
                "id": Int(id),
                "name": name,
                // Global coordinates in points, origin at the top left of the main display, as the
                // focus frames use.
                "frame": ["x": bounds.origin.x, "y": bounds.origin.y, "width": bounds.width, "height": bounds.height],
                "pixelWidth": mode?.pixelWidth ?? Int(CGDisplayPixelsWide(id)),
                "pixelHeight": mode?.pixelHeight ?? Int(CGDisplayPixelsHigh(id)),
                "scale": screen?.backingScaleFactor ?? 1,
                "builtIn": builtIn,
                "main": CGDisplayIsMain(id) != 0,
                "virtual": MacServices.looksVirtual(name: name, builtIn: builtIn, vendor: CGDisplayVendorNumber(id)),
                "vendor": Int(CGDisplayVendorNumber(id)),
                "model": Int(CGDisplayModelNumber(id)),
            ]
            if let uuid = CGDisplayCreateUUIDFromDisplayID(id)?.takeRetainedValue(),
               let text = CFUUIDCreateString(nil, uuid) as String? {
                display["uuid"] = text
            }
            return display
        }
        return ["displays": list]
    }

    /// A guess, not checked on a real High Performance session yet: macOS gives virtual displays
    /// no vendor, or a name that says so. The raw vendor and model numbers are sent too, so
    /// Geppetto can refine the guess later.
    static func looksVirtual(name: String, builtIn: Bool, vendor: UInt32) -> Bool {
        if builtIn { return false }
        let lower = name.lowercased()
        return vendor == 0 || lower.contains("virtual") || lower.contains("screen sharing")
    }

    public func addresses() throws -> JSON { NetworkAddresses.json() }

    // MARK: Desktops (Spaces)

    public func spaces() throws -> JSON {
        guard let raw = SkyLight.shared.managedDisplaySpaces() else {
            throw HelperError.unsupported("this macOS does not offer the private functions that list desktops")
        }
        let displays = raw.map { entry -> JSON in
            let current = (entry["Current Space"] as? [String: Any])?["ManagedSpaceID"] as? Int
            let spaces = (entry["Spaces"] as? [[String: Any]] ?? []).enumerated().map { index, space -> JSON in
                let type: String
                switch space["type"] as? Int {
                case 0: type = "desktop"
                case 4: type = "fullscreen"
                default: type = "other"
                }
                return [
                    "id": space["ManagedSpaceID"] as? Int ?? 0,
                    "uuid": space["uuid"] as? String ?? "",
                    "type": type,
                    "index": index + 1,
                ]
            }
            var display: JSON = ["display": entry["Display Identifier"] as? String ?? "", "spaces": spaces]
            if let current { display["current"] = current }
            return display
        }
        return ["displays": displays]
    }

    // MARK: Focus

    public func addFocusWatcher(_ watcher: ObjectIdentifier) -> JSON {
        focusWatchers.insert(watcher)
        if !AXIsProcessTrusted() && mayPrompt && !prompted {
            // Only when a phone first asks for focus events, and once each time the helper runs.
            prompted = true
            onAccessibilityNeeded?()
        }
        focus.start()
        onAccessibilityChange?()
        return ["active": focus.isActive]
    }

    public func removeFocusWatcher(_ watcher: ObjectIdentifier) {
        focusWatchers.remove(watcher)
        if focusWatchers.isEmpty { focus.stop() }
    }
}

private func displayCallback(_ display: CGDirectDisplayID, _ flags: CGDisplayChangeSummaryFlags, _ context: UnsafeMutableRawPointer?) {
    guard let context, !flags.contains(.beginConfigurationFlag) else { return }
    let services = Unmanaged<MacServices>.fromOpaque(context).takeUnretainedValue()
    DispatchQueue.main.async { services.displaysReconfigured() }
}

/// Private SkyLight functions, loaded at run time so that a macOS without them fails softly.
final class SkyLight {
    static let shared = SkyLight()

    private typealias MainConnection = @convention(c) () -> Int32
    private typealias CopyManagedDisplaySpaces = @convention(c) (Int32) -> Unmanaged<CFArray>?

    private let mainConnection: MainConnection?
    private let copySpaces: CopyManagedDisplaySpaces?

    private init() {
        let handle = dlopen("/System/Library/PrivateFrameworks/SkyLight.framework/SkyLight", RTLD_LAZY)
        let fallback = UnsafeMutableRawPointer(bitPattern: -2) // RTLD_DEFAULT
        func symbol(_ names: String...) -> UnsafeMutableRawPointer? {
            for name in names {
                if let handle, let found = dlsym(handle, name) { return found }
                if let found = dlsym(fallback, name) { return found }
            }
            return nil
        }
        mainConnection = symbol("SLSMainConnectionID", "CGSMainConnectionID").map { unsafeBitCast($0, to: MainConnection.self) }
        copySpaces = symbol("SLSCopyManagedDisplaySpaces", "CGSCopyManagedDisplaySpaces").map { unsafeBitCast($0, to: CopyManagedDisplaySpaces.self) }
    }

    func managedDisplaySpaces() -> [[String: Any]]? {
        guard let mainConnection, let copySpaces else { return nil }
        guard let array = copySpaces(mainConnection())?.takeRetainedValue() else { return nil }
        return array as? [[String: Any]]
    }
}

/// Watches which element has keyboard focus, through the Accessibility API. Reports the element's
/// role, frame and whether it is a secure (password) field. Never reads the element's value.
final class FocusWatcher {
    var onFocus: ((JSON) -> Void)?
    private(set) var isActive = false
    private var wanted = false
    private var observer: AXObserver?
    private var observedApp: AXUIElement?
    private var activationObserver: NSObjectProtocol?
    private var lastReport: Data?
    /// The apps that had `AXEnhancedUserInterface` turned on here, to turn it off again at the end.
    private var enhancedApps: [pid_t: AXUIElement] = [:]

    /// Whether the watcher may ask Electron apps to build their accessibility tree. Off in headless
    /// mode, so tests leave the apps on the Mac as they were.
    private let changesOtherApps: Bool

    init(changesOtherApps: Bool) {
        self.changesOtherApps = changesOtherApps
    }

    static let textRoles: Set<String> = ["AXTextField", "AXTextArea", "AXComboBox", "AXSearchField"]
    static let textSubroles: Set<String> = ["AXSecureTextField", "AXSearchField"]

    func start() {
        wanted = true
        retryIfNeeded()
    }

    /// Starts once the Accessibility permission is granted. Called from the poll timer.
    func retryIfNeeded() {
        guard wanted, !isActive, AXIsProcessTrusted() else { return }
        isActive = true
        activationObserver = NSWorkspace.shared.notificationCenter.addObserver(
            forName: NSWorkspace.didActivateApplicationNotification, object: nil, queue: .main
        ) { [weak self] _ in self?.attachToFrontmost() }
        attachToFrontmost()
    }

    func stop() {
        wanted = false
        isActive = false
        detach()
        if let activationObserver { NSWorkspace.shared.notificationCenter.removeObserver(activationObserver) }
        activationObserver = nil
        lastReport = nil
        // VoiceOver sets the same switch, and still needs it.
        if !NSWorkspace.shared.isVoiceOverEnabled {
            for element in enhancedApps.values {
                AXUIElementSetAttributeValue(element, FocusWatcher.enhancedInterface, kCFBooleanFalse)
            }
        }
        enhancedApps = [:]
    }

    private func attachToFrontmost(triesLeft: Int = 5) {
        detach()
        guard let app = NSWorkspace.shared.frontmostApplication else { return }
        let element = AXUIElementCreateApplication(app.processIdentifier)
        // An app that hangs must not hold up the helper for long.
        AXUIElementSetMessagingTimeout(element, 1)
        var isBuildingTree = false
        // Electron apps, and browsers other than Safari, build their accessibility tree only when asked.
        if changesOtherApps {
            let answer = AXUIElementSetAttributeValue(element, "AXManualAccessibility" as CFString, kCFBooleanTrue)
            if answer == .attributeUnsupported, FocusWatcher.isElectron(app.bundleURL) || FocusWatcher.hidesPages(app.bundleIdentifier) {
                isBuildingTree = enhance(element, of: app.processIdentifier)
            }
        }
        var created: AXObserver?
        let context = Unmanaged.passUnretained(self).toOpaque()
        guard AXObserverCreate(app.processIdentifier, focusCallback, &created) == .success, let created,
              AXObserverAddNotification(created, element, kAXFocusedUIElementChangedNotification as CFString, context) == .success else {
            // What was reported for the app before must not stand for this one: a phone's keyboard
            // may learn from a field that is not for a password.
            send(["focused": false, "secure": false, "app": app.bundleIdentifier ?? ""])
            // An app that is still starting does not answer yet.
            if triesLeft > 0 {
                DispatchQueue.main.asyncAfter(deadline: .now() + 1) { [weak self] in
                    guard let self, self.isActive, self.observer == nil,
                          NSWorkspace.shared.frontmostApplication?.processIdentifier == app.processIdentifier else { return }
                    self.attachToFrontmost(triesLeft: triesLeft - 1)
                }
            }
            return
        }
        CFRunLoopAddSource(CFRunLoopGetMain(), AXObserverGetRunLoopSource(created), .defaultMode)
        observer = created
        observedApp = element
        report(bundleID: app.bundleIdentifier)
        // Codex took 2.6 seconds to build its tree. The field that has the focus by then may never be announced.
        if isBuildingTree {
            for delay in [1.0, 2, 3, 4, 6] {
                DispatchQueue.main.asyncAfter(deadline: .now() + delay) { [weak self] in
                    guard let self, self.observer === created else { return }
                    self.focusChanged()
                }
            }
        }
    }

    private static let enhancedInterface = "AXEnhancedUserInterface" as CFString

    /// Some apps, such as Codex, have an Electron of their own that does not know `AXManualAccessibility`.
    /// They still know the switch that VoiceOver uses, and so do Chrome and Firefox: without it, a browser
    /// shows only its own controls and nothing of a page. It is not for every app: it can change how an app
    /// moves its windows. False if something else had turned it on already.
    private func enhance(_ element: AXUIElement, of pid: pid_t) -> Bool {
        var value: CFTypeRef?
        // Without an answer it is not known whose switch it is, so leave it.
        guard AXUIElementCopyAttributeValue(element, FocusWatcher.enhancedInterface, &value) == .success else { return false }
        if value as? Bool == true { return enhancedApps[pid] != nil }
        // The answer is an error (kAXErrorNotImplemented) also when it worked.
        AXUIElementSetAttributeValue(element, FocusWatcher.enhancedInterface, kCFBooleanTrue)
        enhancedApps[pid] = element
        return true
    }

    /// Whether the app is packed as Electron apps are.
    static func isElectron(_ bundle: URL?) -> Bool {
        guard let bundle else { return false }
        return FileManager.default.fileExists(atPath: bundle.appendingPathComponent("Contents/Resources/app.asar").path)
    }

    /// Whether the app is a browser that shows its pages only after the switch. Only Chrome and Firefox were
    /// tried. The others are made from Chromium, as Chrome is, or are other versions of these two.
    static func hidesPages(_ bundleID: String?) -> Bool {
        guard let bundleID else { return false }
        return browsersThatHidePages.contains(bundleID)
    }

    private static let browsersThatHidePages: Set<String> = [
        "com.google.Chrome", "com.google.Chrome.beta", "com.google.Chrome.dev", "com.google.Chrome.canary",
        "org.chromium.Chromium", "com.microsoft.edgemac", "com.brave.Browser", "com.vivaldi.Vivaldi",
        "com.operasoftware.Opera", "company.thebrowser.Browser",
        "org.mozilla.firefox", "org.mozilla.firefoxdeveloperedition", "org.mozilla.nightly",
    ]

    private func detach() {
        if let observer {
            CFRunLoopRemoveSource(CFRunLoopGetMain(), AXObserverGetRunLoopSource(observer), .defaultMode)
        }
        observer = nil
        observedApp = nil
    }

    fileprivate func focusChanged() {
        report(bundleID: NSWorkspace.shared.frontmostApplication?.bundleIdentifier)
    }

    private func report(bundleID: String?) {
        guard let observedApp else { return }
        var data: JSON = ["focused": false, "secure": false]
        if let bundleID { data["app"] = bundleID }
        var value: CFTypeRef?
        if AXUIElementCopyAttributeValue(observedApp, kAXFocusedUIElementAttribute as CFString, &value) == .success,
           let value, CFGetTypeID(value) == AXUIElementGetTypeID() {
            let element = value as! AXUIElement
            let role = FocusWatcher.string(element, kAXRoleAttribute)
            var subroleValue: CFTypeRef?
            let subroleAnswer = AXUIElementCopyAttributeValue(element, kAXSubroleAttribute as CFString, &subroleValue)
            let subrole = subroleAnswer == .success ? subroleValue as? String : nil
            let secure = FocusWatcher.isSecure(subrole: subrole, answer: subroleAnswer)
            data["role"] = role ?? ""
            if let subrole { data["subrole"] = subrole }
            data["secure"] = secure
            data["focused"] = role.map(FocusWatcher.textRoles.contains) == true || subrole.map(FocusWatcher.textSubroles.contains) == true
            if let frame = FocusWatcher.frame(element) {
                data["frame"] = ["x": frame.origin.x, "y": frame.origin.y, "width": frame.width, "height": frame.height]
            }
        }
        send(data)
    }

    /// Whether the field is for a password. If the app did not say, it may be.
    static func isSecure(subrole: String?, answer: AXError) -> Bool {
        switch answer {
        case .success, .noValue, .attributeUnsupported: subrole == "AXSecureTextField"
        default: true
        }
    }

    private func send(_ data: JSON) {
        let encoded = try? Message.encode(data)
        guard encoded != lastReport else { return }
        lastReport = encoded
        onFocus?(data)
    }

    private static func string(_ element: AXUIElement, _ attribute: String) -> String? {
        var value: CFTypeRef?
        guard AXUIElementCopyAttributeValue(element, attribute as CFString, &value) == .success else { return nil }
        return value as? String
    }

    /// The frame in global points, origin at the top left of the main display.
    private static func frame(_ element: AXUIElement) -> CGRect? {
        var positionValue: CFTypeRef?
        var sizeValue: CFTypeRef?
        guard AXUIElementCopyAttributeValue(element, kAXPositionAttribute as CFString, &positionValue) == .success,
              AXUIElementCopyAttributeValue(element, kAXSizeAttribute as CFString, &sizeValue) == .success,
              let positionValue, let sizeValue,
              CFGetTypeID(positionValue) == AXValueGetTypeID(), CFGetTypeID(sizeValue) == AXValueGetTypeID() else { return nil }
        var point = CGPoint.zero
        var size = CGSize.zero
        guard AXValueGetValue(positionValue as! AXValue, .cgPoint, &point),
              AXValueGetValue(sizeValue as! AXValue, .cgSize, &size) else { return nil }
        return CGRect(origin: point, size: size)
    }
}

private func focusCallback(_ observer: AXObserver, _ element: AXUIElement, _ notification: CFString, _ context: UnsafeMutableRawPointer?) {
    guard let context else { return }
    Unmanaged<FocusWatcher>.fromOpaque(context).takeUnretainedValue().focusChanged()
}
