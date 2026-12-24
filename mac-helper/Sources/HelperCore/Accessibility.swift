// SPDX-License-Identifier: Apache-2.0
import ApplicationServices
import Foundation

/// The permission that focus reporting needs.
public enum Accessibility {
    /// Since macOS 27.3 this is also true when the user allows only some apps. Focus reporting then
    /// works in those apps.
    public static var isAllowed: Bool { AXIsProcessTrusted() }

    /// Whether the user can allow single apps, which changes the steps in System Settings.
    public static var isPerApp: Bool {
        if #available(macOS 27.3, *) { return true }
        return false
    }

    /// Asks macOS for the permission. Before macOS 27.3 this shows the system's message. Since then it
    /// can show nothing at all, and only puts the helper under "Recently Requested" in System Settings.
    /// So never rely on it alone: tell the user where to go.
    public static func request() {
        var options: [String: Any] = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true]
        // Loaded at run time: SDKs before 27.3 do not have these constants.
        if isPerApp, let target = constant("kAXTrustedCheckOptionTargetBundleIdentifier"),
           let all = constant("kAXTrustedCheckTargetAllApplications") {
            options[target] = all
        }
        _ = AXIsProcessTrustedWithOptions(options as CFDictionary)
    }

    static func constant(_ name: String) -> String? {
        let anyLibrary = UnsafeMutableRawPointer(bitPattern: -2) // RTLD_DEFAULT
        guard let symbol = dlsym(anyLibrary, name) else { return nil }
        return symbol.assumingMemoryBound(to: CFString?.self).pointee as String?
    }
}
