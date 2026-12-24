// SPDX-License-Identifier: Apache-2.0
import Foundation
import ServiceManagement

/// Whether the helper opens at login. macOS has the last word: the user can switch the item off in
/// System Settings, and then an app cannot switch it on again.
public enum LoginItem {
    public enum State: Equatable {
        case on
        case off
        /// Added, but switched off in System Settings.
        case blocked
    }

    public static func state(of status: SMAppService.Status) -> State {
        switch status {
        case .enabled: return .on
        case .requiresApproval: return .blocked
        // An app that was never added is "not found" on some versions of macOS.
        case .notRegistered, .notFound: return .off
        @unknown default: return .off
        }
    }

    public static var state: State { state(of: SMAppService.mainApp.status) }

    /// Returns what went wrong, for the user, or nil.
    public static func set(_ on: Bool) -> String? {
        var failure: Error?
        do {
            if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
        } catch {
            NSLog("Geppetto Helper: login item change failed: \(error)")
            failure = error
        }
        return problem(wanted: on, got: state, error: failure)
    }

    /// The state decides, not the error: macOS also reports an error for a change that was already made.
    static func problem(wanted: Bool, got: State, error: Error?) -> String? {
        if wanted ? got == .on : got != .on { return nil }
        if got == .blocked { return nil } // the window explains this state by itself
        let reason = error.map { " " + $0.localizedDescription } ?? ""
        return "macOS did not \(wanted ? "add" : "remove") the login item.\(reason)"
    }

    public static func openSystemSettings() { SMAppService.openSystemSettingsLoginItems() }
}
