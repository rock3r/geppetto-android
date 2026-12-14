// SPDX-License-Identifier: Apache-2.0
// Key derivation (HKDF-SHA256, RFC 5869) and frame encryption (AES-256-GCM) for the helper's
// connection. See docs/HELPER.md, "Encryption".
import CryptoKit
import Foundation

/// One key per direction. A key is never used in both directions, so a nonce is never reused.
public struct ChannelKeys {
    public let phoneToHelper: [UInt8]
    public let helperToPhone: [UInt8]
}

public enum KeySchedule {
    static let pairingLabel = "geppetto-helper/1 pairing"
    static let pairingKeysLabel = "geppetto-helper/1 pairing keys"
    static let sessionLabel = "geppetto-helper/1 session"
    static let sessionKeysLabel = "geppetto-helper/1 session keys"

    public static func hkdf(ikm: [UInt8], salt: [UInt8], info: [UInt8], count: Int) -> [UInt8] {
        let key = HKDF<SHA256>.deriveKey(
            inputKeyMaterial: SymmetricKey(data: ikm),
            salt: salt,
            info: info,
            outputByteCount: count
        )
        return key.withUnsafeBytes { Array($0) }
    }

    /// Keys for the end of pairing, from SRP's K, bound to the exchange that produced it.
    public static func pairing(sessionKey: [UInt8], clientPublicKey: [UInt8], serverPublicKey: [UInt8], salt: [UInt8]) -> ChannelKeys {
        let transcript = Bytes.sha256(Bytes.ascii(pairingLabel), clientPublicKey, serverPublicKey, salt)
        return split(hkdf(ikm: sessionKey, salt: transcript, info: Bytes.ascii(pairingKeysLabel), count: 64))
    }

    /// Keys for a paired connection: four P-256 Diffie-Hellman results (ephemeral-ephemeral,
    /// phone ephemeral with helper static, phone static with helper ephemeral, static-static),
    /// bound to the four public keys (each in X9.63 form, 65 bytes).
    public static func session(
        ee: [UInt8], es: [UInt8], se: [UInt8], ss: [UInt8],
        phoneStatic: [UInt8], helperStatic: [UInt8], phoneEphemeral: [UInt8], helperEphemeral: [UInt8]
    ) -> ChannelKeys {
        let transcript = Bytes.sha256(Bytes.ascii(sessionLabel), phoneStatic, helperStatic, phoneEphemeral, helperEphemeral)
        return split(hkdf(ikm: ee + es + se + ss, salt: transcript, info: Bytes.ascii(sessionKeysLabel), count: 64))
    }

    /// The helper's side of the session key exchange.
    public static func helperSession(
        helperStatic: P256.KeyAgreement.PrivateKey,
        helperEphemeral: P256.KeyAgreement.PrivateKey,
        phoneStatic: P256.KeyAgreement.PublicKey,
        phoneEphemeral: P256.KeyAgreement.PublicKey
    ) throws -> ChannelKeys {
        session(
            ee: try dh(helperEphemeral, phoneEphemeral),
            es: try dh(helperStatic, phoneEphemeral),
            se: try dh(helperEphemeral, phoneStatic),
            ss: try dh(helperStatic, phoneStatic),
            phoneStatic: Array(phoneStatic.x963Representation),
            helperStatic: Array(helperStatic.publicKey.x963Representation),
            phoneEphemeral: Array(phoneEphemeral.x963Representation),
            helperEphemeral: Array(helperEphemeral.publicKey.x963Representation)
        )
    }

    /// The phone's side, for tests.
    public static func phoneSession(
        phoneStatic: P256.KeyAgreement.PrivateKey,
        phoneEphemeral: P256.KeyAgreement.PrivateKey,
        helperStatic: P256.KeyAgreement.PublicKey,
        helperEphemeral: P256.KeyAgreement.PublicKey
    ) throws -> ChannelKeys {
        session(
            ee: try dh(phoneEphemeral, helperEphemeral),
            es: try dh(phoneEphemeral, helperStatic),
            se: try dh(phoneStatic, helperEphemeral),
            ss: try dh(phoneStatic, helperStatic),
            phoneStatic: Array(phoneStatic.publicKey.x963Representation),
            helperStatic: Array(helperStatic.x963Representation),
            phoneEphemeral: Array(phoneEphemeral.publicKey.x963Representation),
            helperEphemeral: Array(helperEphemeral.x963Representation)
        )
    }

    /// The x coordinate of the shared point, 32 bytes.
    static func dh(_ privateKey: P256.KeyAgreement.PrivateKey, _ publicKey: P256.KeyAgreement.PublicKey) throws -> [UInt8] {
        let secret = try privateKey.sharedSecretFromKeyAgreement(with: publicKey)
        return secret.withUnsafeBytes { Array($0) }
    }

    private static func split(_ okm: [UInt8]) -> ChannelKeys {
        ChannelKeys(phoneToHelper: Array(okm[0..<32]), helperToPhone: Array(okm[32..<64]))
    }

    /// The ID of a public key: the first 16 bytes of its SHA-256, in hex.
    public static func keyID(_ publicKeyX963: [UInt8]) -> String {
        Array(Bytes.sha256(publicKeyX963).prefix(16)).hex
    }
}

public enum ChannelError: Error, Equatable {
    case authenticationFailed
    case exhausted
}

/// Seals or opens the frames of one direction. The nonce is 4 zero bytes and a 64-bit big-endian
/// counter that starts at 0 and goes up by one per frame.
public struct FrameCipher {
    private let key: SymmetricKey
    public private(set) var counter: UInt64 = 0

    public init(key: [UInt8]) {
        precondition(key.count == 32)
        self.key = SymmetricKey(data: key)
    }

    static func nonce(_ counter: UInt64) -> [UInt8] {
        [0, 0, 0, 0] + (0..<8).map { UInt8(truncatingIfNeeded: counter >> (56 - 8 * UInt64($0))) }
    }

    /// Ciphertext followed by the 16-byte tag.
    public mutating func seal(_ plaintext: Data) throws -> Data {
        guard counter < UInt64.max else { throw ChannelError.exhausted }
        let box = try AES.GCM.seal(plaintext, using: key, nonce: AES.GCM.Nonce(data: FrameCipher.nonce(counter)))
        counter += 1
        var out = Data(box.ciphertext) // a fresh Data, so its indices start at 0
        out.append(box.tag)
        return out
    }

    public mutating func open(_ payload: Data) throws -> Data {
        guard counter < UInt64.max else { throw ChannelError.exhausted }
        guard payload.count >= 16 else { throw ChannelError.authenticationFailed }
        do {
            let box = try AES.GCM.SealedBox(
                nonce: AES.GCM.Nonce(data: FrameCipher.nonce(counter)),
                ciphertext: Data(payload.prefix(payload.count - 16)),
                tag: Data(payload.suffix(16))
            )
            let plaintext = try AES.GCM.open(box, using: key)
            counter += 1
            return plaintext
        } catch {
            throw ChannelError.authenticationFailed
        }
    }
}
