// SPDX-License-Identifier: Apache-2.0
// Where the app runs from, and what to do about it on start. See docs/HELPER.md, "Install and first run".
import Foundation

public enum AppPlace {
    public static let fileName = "Geppetto Helper.app"

    public enum Step: Equatable {
        /// Run from here.
        case stay
        /// macOS runs a copy from a hidden read-only folder, because the app was downloaded. Start this original instead.
        case openOriginal(URL)
        /// A phone copied the app to Applications, but the name was taken. Take the place of the one there.
        case takePlace
        /// The app is somewhere else, such as in Downloads. Ask to move.
        case askToMove
    }

    /// `isSameBuild` says whether the app at a URL is an intact copy of the running one.
    public static func step(running: URL, applications: URL, isSameBuild: (URL) -> Bool) -> Step {
        guard running.pathExtension == "app" else { return .stay }
        let name = running.lastPathComponent
        if running.path.contains("/AppTranslocation/") {
            // The hidden copy keeps the name of the original.
            let original = applications.appendingPathComponent(name, isDirectory: true)
            return isSameBuild(original) ? .openOriginal(original) : .askToMove
        }
        guard running.deletingLastPathComponent().standardizedFileURL.path == applications.standardizedFileURL.path else { return .askToMove }
        return isNumbered(name) ? .takePlace : .stay
    }

    /// "Geppetto Helper 2.app", the name that Screen Sharing gives when "Geppetto Helper.app" is taken.
    /// Any other name is the user's choice.
    static func isNumbered(_ name: String) -> Bool {
        name.range(of: #"^Geppetto Helper [0-9]+\.app$"#, options: .regularExpression) != nil
    }
}
