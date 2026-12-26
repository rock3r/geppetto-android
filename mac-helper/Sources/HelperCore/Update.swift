// SPDX-License-Identifier: Apache-2.0
// Updates that a paired phone sends. See docs/HELPER.md, "Updates".
import CryptoKit
import Foundation
import Security

/// Installs a new version of the helper. `AppUpdater` is the real one; tests pass a fake.
public protocol HelperUpdater: AnyObject {
    /// Checks the zipped app and puts it in place of the running one. Throws, and changes nothing,
    /// if any check fails. The new version starts shortly after this returns.
    func install(zip: URL) throws
}

/// "1.2.10" as numbers, so that it is newer than "1.2.9".
public struct AppVersion: Comparable, CustomStringConvertible {
    public let parts: [Int]

    public init?(_ text: String) {
        let pieces = text.split(separator: ".", omittingEmptySubsequences: false)
        let numbers = pieces.compactMap { piece in piece.allSatisfy { $0.isASCII && $0.isNumber } ? Int(piece) : nil }
        guard !pieces.isEmpty, numbers.count == pieces.count, pieces.count <= 4 else { return nil }
        parts = numbers
    }

    public var description: String { parts.map(String.init).joined(separator: ".") }

    private func part(_ index: Int) -> Int { index < parts.count ? parts[index] : 0 }

    public static func == (a: AppVersion, b: AppVersion) -> Bool { !(a < b) && !(b < a) }

    public static func < (a: AppVersion, b: AppVersion) -> Bool {
        for index in 0..<max(a.parts.count, b.parts.count) where a.part(index) != b.part(index) {
            return a.part(index) < b.part(index)
        }
        return false
    }
}

/// Collects the zipped app from one connection, piece by piece, in a private folder.
final class UpdateReceiver {
    static let maxSize = 64 << 20

    private let size: Int
    private let digest: String
    private let folder: URL
    private let file: FileHandle
    private var hash = SHA256()
    private var received = 0
    var zip: URL { folder.appendingPathComponent("helper.zip") }

    init(size: Int, sha256: String) throws {
        guard size > 0, size <= UpdateReceiver.maxSize else { throw HelperError("update-refused", "an update of \(size) bytes is not allowed") }
        self.size = size
        digest = sha256.lowercased()
        folder = FileManager.default.temporaryDirectory.appendingPathComponent("geppetto-update-" + UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: false, attributes: [.posixPermissions: 0o700])
        let path = folder.appendingPathComponent("helper.zip")
        FileManager.default.createFile(atPath: path.path, contents: nil, attributes: [.posixPermissions: 0o600])
        file = try FileHandle(forWritingTo: path)
    }

    deinit {
        try? file.close()
        try? FileManager.default.removeItem(at: folder)
    }

    func append(_ bytes: [UInt8], at offset: Int) throws {
        guard offset == received, received + bytes.count <= size else { throw HelperError("update-refused", "the update arrived out of order") }
        try file.write(contentsOf: Data(bytes))
        hash.update(data: bytes)
        received += bytes.count
    }

    /// Call when everything has arrived.
    func finish() throws {
        guard received == size else { throw HelperError("update-refused", "the update is incomplete") }
        guard hash.finalize().map({ String(format: "%02x", $0) }).joined() == digest else {
            throw HelperError("update-refused", "the update was damaged on the way")
        }
        try file.synchronize()
    }
}

/// What the code signature of an app on disk says.
public enum AppSignature {
    /// The team that signed the app at `url`, or `nil` for an ad hoc or missing signature.
    public static func team(of url: URL) -> String? {
        var code: SecStaticCode?
        guard SecStaticCodeCreateWithPath(url as CFURL, [], &code) == errSecSuccess, let code else { return nil }
        var info: CFDictionary?
        guard SecCodeCopySigningInformation(code, SecCSFlags(rawValue: kSecCSSigningInformation), &info) == errSecSuccess else { return nil }
        return (info as? [String: Any])?[kSecCodeInfoTeamIdentifier as String] as? String
    }

    /// Throws unless the app at `url` is intact, is `identifier`, and has a Developer ID signature of `team`.
    public static func check(_ url: URL, identifier: String, team: String) throws {
        guard !team.isEmpty, team.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber) }) else {
            throw HelperError("update-refused", "this helper has no Developer ID signature to compare with")
        }
        // Apple's own test for Developer ID (TN3127), plus our app and our team.
        let text = """
            identifier "\(identifier)" and anchor apple generic \
            and certificate 1[field.1.2.840.113635.100.6.2.6] exists \
            and certificate leaf[field.1.2.840.113635.100.6.1.13] exists \
            and certificate leaf[subject.OU] = "\(team)"
            """
        var requirement: SecRequirement?
        var code: SecStaticCode?
        let flags = SecCSFlags(rawValue: kSecCSStrictValidate | kSecCSCheckAllArchitectures | kSecCSCheckNestedCode)
        guard SecRequirementCreateWithString(text as CFString, [], &requirement) == errSecSuccess, let requirement,
              SecStaticCodeCreateWithPath(url as CFURL, [], &code) == errSecSuccess, let code,
              SecStaticCodeCheckValidity(code, flags, requirement) == errSecSuccess
        else { throw HelperError("update-refused", "the new helper is not signed by the same developer") }
    }

    /// What identifies one signed build of an app, or `nil` without a signature.
    public static func buildID(of url: URL) -> Data? {
        var code: SecStaticCode?
        guard SecStaticCodeCreateWithPath(url as CFURL, [], &code) == errSecSuccess, let code else { return nil }
        var info: CFDictionary?
        guard SecCodeCopySigningInformation(code, [], &info) == errSecSuccess else { return nil }
        return (info as? [String: Any])?[kSecCodeInfoUnique as String] as? Data
    }

    /// Whether the app at `url` is complete and unchanged since it was signed.
    public static func isIntact(_ url: URL) -> Bool {
        var code: SecStaticCode?
        let flags = SecCSFlags(rawValue: kSecCSStrictValidate | kSecCSCheckAllArchitectures | kSecCSCheckNestedCode)
        guard SecStaticCodeCreateWithPath(url as CFURL, [], &code) == errSecSuccess, let code else { return false }
        return SecStaticCodeCheckValidity(code, flags, nil) == errSecSuccess
    }

    /// The version in an app's Info.plist.
    public static func version(of url: URL) -> AppVersion? {
        let plist = url.appendingPathComponent("Contents/Info.plist")
        guard let data = try? Data(contentsOf: plist),
              let values = try? PropertyListSerialization.propertyList(from: data, format: nil) as? [String: Any],
              let text = values["CFBundleShortVersionString"] as? String
        else { return nil }
        return AppVersion(text)
    }
}

/// Replaces the installed app with a newer one from the same developer.
public final class AppUpdater: HelperUpdater {
    public static let identifier = "dev.sebastiano.geppetto.helper"

    /// What an update may unpack to. The signature can only be checked afterwards, and a small zip can
    /// hold very much. The helper itself has a few megabytes.
    struct Limits {
        var bytes = 256 << 20
        var items = 2000
        var seconds: TimeInterval = 30
    }

    private let app: URL
    private let team: String
    private let current: AppVersion
    private let relaunch: (URL) -> Void

    /// `nil` when this copy cannot update itself: it is not an installed app, it has no Developer ID
    /// signature, or this user may not change its folder.
    public init?(app: URL, relaunch: @escaping (URL) -> Void) {
        guard app.pathExtension == "app", !app.path.contains("/AppTranslocation/"),
              FileManager.default.isWritableFile(atPath: app.deletingLastPathComponent().path),
              let team = AppSignature.team(of: app), let current = AppSignature.version(of: app)
        else { return nil }
        self.app = app
        self.team = team
        self.current = current
        self.relaunch = relaunch
    }

    public func install(zip: URL) throws {
        // On the same disk as the app, so that the swap is one step.
        let work = try FileManager.default.url(for: .itemReplacementDirectory, in: .userDomainMask, appropriateFor: app, create: true)
        defer { try? FileManager.default.removeItem(at: work) }
        let new = try AppUpdater.unpack(zip, into: work)
        try AppUpdater.check(new, team: team, newerThan: current)
        _ = try FileManager.default.replaceItemAt(app, withItemAt: new)
        relaunch(app)
    }

    static func unpack(_ zip: URL, into folder: URL, limits: Limits = Limits()) throws -> URL {
        let ditto = Process()
        ditto.executableURL = URL(fileURLWithPath: "/usr/bin/ditto")
        ditto.arguments = ["-x", "-k", zip.path, folder.path]
        ditto.standardError = FileHandle.nullDevice
        // Not `waitUntilExit`: that runs the run loop, which could handle another message meanwhile.
        let done = DispatchSemaphore(value: 0)
        ditto.terminationHandler = { _ in done.signal() }
        try ditto.run()
        let deadline = Date().addingTimeInterval(limits.seconds)
        while done.wait(timeout: .now() + 0.05) == .timedOut {
            guard Date() > deadline || isOver(limits, folder) else { continue }
            ditto.terminate()
            done.wait()
            throw HelperError("update-refused", "the update is too large")
        }
        guard !isOver(limits, folder) else { throw HelperError("update-refused", "the update is too large") }
        let items = try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.isSymbolicLinkKey])
        guard ditto.terminationStatus == 0, items.count == 1, let item = items.first, item.pathExtension == "app",
              try item.resourceValues(forKeys: [.isSymbolicLinkKey]).isSymbolicLink == false
        else { throw HelperError("update-refused", "the update is not a zipped app") }
        return item
    }

    private static func isOver(_ limits: Limits, _ folder: URL) -> Bool {
        var bytes = 0
        var items = 0
        for case let url as URL in FileManager.default.enumerator(at: folder, includingPropertiesForKeys: [.fileSizeKey]) ?? .init() {
            items += 1
            bytes += (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            if items > limits.items || bytes > limits.bytes { return true }
        }
        return false
    }

    static func check(_ new: URL, team: String, newerThan current: AppVersion) throws {
        // The signature first: only then is the version in the Info.plist worth reading.
        try AppSignature.check(new, identifier: identifier, team: team)
        guard let version = AppSignature.version(of: new), version > current else {
            throw HelperError("update-refused", "the update is not newer than \(current)")
        }
    }
}
