// SPDX-License-Identifier: Apache-2.0
import CryptoKit
import Foundation
import Security

/// Where secret random bytes come from. Tests pass a fixed source.
public protocol RandomSource {
    func bytes(_ count: Int) -> [UInt8]
}

public struct SystemRandom: RandomSource {
    public init() {}

    public func bytes(_ count: Int) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: count)
        let status = SecRandomCopyBytes(kSecRandomDefault, count, &out)
        precondition(status == errSecSuccess, "no system randomness")
        return out
    }
}

enum Bytes {
    static func sha256(_ parts: [UInt8]...) -> [UInt8] {
        var hasher = SHA256()
        for part in parts { hasher.update(data: part) }
        return Array(hasher.finalize())
    }

    static func ascii(_ text: String) -> [UInt8] { Array(text.utf8) }

    /// Compares without stopping at the first difference.
    static func constantTimeEqual(_ a: [UInt8], _ b: [UInt8]) -> Bool {
        guard a.count == b.count else { return false }
        var difference: UInt8 = 0
        for i in 0..<a.count { difference |= a[i] ^ b[i] }
        return difference == 0
    }
}

public extension Array where Element == UInt8 {
    init?(hex: String) {
        var out = [UInt8]()
        var chars = Array(hex.utf8)
        guard chars.count % 2 == 0 else { return nil }
        out.reserveCapacity(chars.count / 2)
        func value(_ c: UInt8) -> UInt8? {
            switch c {
            case 0x30...0x39: return c - 0x30
            case 0x41...0x46: return c - 0x41 + 10
            case 0x61...0x66: return c - 0x61 + 10
            default: return nil
            }
        }
        while !chars.isEmpty {
            guard let high = value(chars.removeFirst()), let low = value(chars.removeFirst()) else { return nil }
            out.append(high << 4 | low)
        }
        self = out
    }

    var hex: String { map { String(format: "%02x", $0) }.joined() }
}
