// SPDX-License-Identifier: Apache-2.0
// The helper's long-term state: its own P-256 identity key and the phones paired with it.
import CryptoKit
import Foundation

public struct PairedPhone: Equatable {
    public let id: String
    public let name: String
    /// The phone's static P-256 public key, X9.63 form (65 bytes).
    public let publicKey: [UInt8]
    public let pairedAt: Date
}

/// Kept in one JSON file, readable only by the user (mode 0600) in a folder only the user can open
/// (0700). The private key is stored as its 32 raw bytes. A later version can move it to the Keychain.
public final class HelperState {
    public let file: URL
    public private(set) var identity: P256.KeyAgreement.PrivateKey
    public private(set) var phones: [PairedPhone]

    public var publicKey: [UInt8] { Array(identity.publicKey.x963Representation) }
    public var helperID: String { KeySchedule.keyID(publicKey) }

    public static var defaultDirectory: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Geppetto Helper", isDirectory: true)
    }

    public init(directory: URL) throws {
        file = directory.appendingPathComponent("state.json")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        if let data = try? Data(contentsOf: file), let object = try? Message.decode(data),
           let keyText = object["identity"] as? String, let keyData = Data(base64Encoded: keyText),
           let key = try? P256.KeyAgreement.PrivateKey(rawRepresentation: keyData) {
            identity = key
            phones = (object["phones"] as? [JSON] ?? []).compactMap { entry in
                guard let id = entry["id"] as? String, let name = entry["name"] as? String,
                      let keyText = entry["publicKey"] as? String, let key = Data(base64Encoded: keyText) else { return nil }
                let pairedAt = (entry["pairedAt"] as? String).flatMap { ISO8601DateFormatter().date(from: $0) } ?? Date()
                return PairedPhone(id: id, name: name, publicKey: Array(key), pairedAt: pairedAt)
            }
        } else {
            identity = P256.KeyAgreement.PrivateKey()
            phones = []
            try save()
        }
    }

    public func phone(id: String) -> PairedPhone? { phones.first { $0.id == id } }

    /// Adds a phone, replacing an earlier pairing with the same key.
    public func add(_ phone: PairedPhone) throws {
        let before = phones
        phones.removeAll { $0.id == phone.id }
        phones.append(phone)
        do {
            try save()
        } catch {
            // The phone hears that pairing failed, so it must not count as paired here.
            phones = before
            throw error
        }
    }

    /// Throws if the removal could not be saved. The phone is refused anyway until the helper starts again.
    public func remove(id: String) throws {
        phones.removeAll { $0.id == id }
        try save()
    }

    private func save() throws {
        let formatter = ISO8601DateFormatter()
        let object: JSON = [
            "version": 1,
            "identity": identity.rawRepresentation.base64EncodedString(),
            "phones": phones.map { phone -> JSON in
                ["id": phone.id, "name": phone.name, "publicKey": Message.base64(phone.publicKey), "pairedAt": formatter.string(from: phone.pairedAt)]
            },
        ]
        let data = try Message.encode(object)
        let temporary = file.appendingPathExtension("tmp")
        guard FileManager.default.createFile(atPath: temporary.path, contents: data, attributes: [.posixPermissions: 0o600]) else {
            throw CocoaError(.fileWriteUnknown)
        }
        _ = try FileManager.default.replaceItemAt(file, withItemAt: temporary)
        try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file.path)
    }
}

/// The time during which a phone may pair. The user opens it from the menu bar menu. It closes
/// after a successful pairing, after three wrong codes, or after five minutes.
public final class PairingWindow {
    public static let maxTries = 3
    public static let lifetime: TimeInterval = 5 * 60

    public private(set) var code: String?
    public private(set) var triesLeft = 0
    public private(set) var expiry: Date?
    /// True while one connection is in the middle of pairing; a second one is refused.
    var busy = false
    /// A new number each time the window opens or closes, so that a pairing that began before is refused.
    private(set) var generation = 0
    public var onChange: (() -> Void)?
    private let now: () -> Date

    public init(now: @escaping () -> Date = Date.init) {
        self.now = now
    }

    public var isOpen: Bool {
        guard code != nil, let expiry else { return false }
        return now() < expiry && triesLeft > 0
    }

    /// Opens the window with a fresh random code (or `fixedCode`, for development), and returns the code.
    @discardableResult
    public func open(fixedCode: String? = nil, random: RandomSource = SystemRandom(), lifetime: TimeInterval = PairingWindow.lifetime) -> String {
        let newCode = fixedCode ?? PairingWindow.randomCode(random)
        code = newCode
        triesLeft = PairingWindow.maxTries
        expiry = now().addingTimeInterval(lifetime)
        busy = false
        generation += 1
        onChange?()
        return newCode
    }

    public func close() {
        code = nil
        triesLeft = 0
        expiry = nil
        busy = false
        generation += 1
        onChange?()
    }

    /// Counts a wrong code. Returns the tries left; at zero the window is closed.
    func recordFailure() -> Int {
        triesLeft = max(0, triesLeft - 1)
        busy = false
        if triesLeft == 0 { close() } else { onChange?() }
        return triesLeft
    }

    /// A uniform six-digit code, by rejection sampling over 32-bit values.
    static func randomCode(_ random: RandomSource) -> String {
        let limit = UInt32.max - UInt32.max % 1_000_000
        while true {
            let bytes = random.bytes(4)
            let value = UInt32(bytes[0]) << 24 | UInt32(bytes[1]) << 16 | UInt32(bytes[2]) << 8 | UInt32(bytes[3])
            if value < limit { return String(format: "%06u", value % 1_000_000) }
        }
    }
}
