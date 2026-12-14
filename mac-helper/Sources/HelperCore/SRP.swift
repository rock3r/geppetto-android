// SPDX-License-Identifier: Apache-2.0
// SRP-6a (RFC 2945, with the padding and the 2048-bit group of RFC 5054) over SHA-256, used to pair
// a phone with the helper from a six-digit code. See docs/HELPER.md, "Pairing".
import Foundation

public enum SRPError: Error, Equatable {
    /// The other side's public value is zero or not below N.
    case invalidPublicKey
    /// The scrambling parameter u came out as zero.
    case invalidScrambler
    /// The proof does not match: the code was wrong.
    case wrongProof
}

public enum SRP {
    /// RFC 5054 appendix A, the 2048-bit group. Its generator is 2.
    public static let modulusHex =
        "AC6BDB41324A9A9BF166DE5E1389582FAF72B6651987EE07FC3192943DB56050" +
        "A37329CBB4A099ED8193E0757767A13DD52312AB4B03310DCD7F48A9DA04FD50" +
        "E8083969EDB767B0CF6095179A163AB3661A05FBD5FAAAE82918A9962F0B93B8" +
        "55F97993EC975EEAA80D740ADBF4FF747359D041D5C33EA71D281E446B14773B" +
        "CA97B43A23FB801676BD207A436C6481F1D2B9078717461A5B9D32E688F87748" +
        "544523B524B0D57D5EA77A2775D2ECFA032CFBDBF52FB3786160279004E57AE6" +
        "AF874E7303CE53299CCC041C7BC308D82A5698F3A8D0C38271AE35F8E9DBFBB6" +
        "94B5C803D89F7AE435DE236D525F54759B65E372FCD68EF20FA7111F9E4AFF73"

    /// The fixed SRP user name. The code is the password.
    public static let identity = "geppetto"
    public static let saltLength = 16
    public static let exponentLength = 32

    static let math = ModularArithmetic(modulusBigEndian: [UInt8](hex: modulusHex)!)
    static var length: Int { math.byteCount }
    static let modulusBytes: [UInt8] = [UInt8](hex: modulusHex)!
    static let generator: Limbs = math.reduced([2])!
    static func pad(_ value: Limbs) -> [UInt8] { math.bytes(value) }

    /// k = H(N | PAD(g)).
    static let multiplier: Limbs = math.reduced(Bytes.sha256(modulusBytes, pad(generator)))!

    /// x = H(salt | H(I | ":" | code)), used as an exponent.
    static func privateKey(salt: [UInt8], code: String) -> [UInt8] {
        Bytes.sha256(salt, Bytes.sha256(Bytes.ascii(identity + ":" + code)))
    }

    /// v = g^x.
    static func verifier(salt: [UInt8], code: String) -> Limbs {
        math.power(generator, privateKey(salt: salt, code: code))
    }

    /// u = H(PAD(A) | PAD(B)).
    static func scrambler(_ a: Limbs, _ b: Limbs) -> [UInt8] {
        Bytes.sha256(pad(a), pad(b))
    }

    /// M1 = H(H(N) xor H(PAD(g)) | H(I) | salt | PAD(A) | PAD(B) | K).
    static func clientProof(salt: [UInt8], a: Limbs, b: Limbs, key: [UInt8]) -> [UInt8] {
        let hn = Bytes.sha256(modulusBytes)
        let hg = Bytes.sha256(pad(generator))
        let mixed = zip(hn, hg).map { $0 ^ $1 }
        return Bytes.sha256(mixed, Bytes.sha256(Bytes.ascii(identity)), salt, pad(a), pad(b), key)
    }

    /// M2 = H(PAD(A) | M1 | K).
    static func serverProof(a: Limbs, clientProof: [UInt8], key: [UInt8]) -> [UInt8] {
        Bytes.sha256(pad(a), clientProof, key)
    }

    /// True if the exponent's bytes are not all zero (u = 0 must be refused).
    static func isZero(_ bytes: [UInt8]) -> Bool { bytes.allSatisfy { $0 == 0 } }
}

/// What the helper computes: it knows the code because it shows it.
public struct SRPServer {
    public let salt: [UInt8]
    /// B = k·v + g^b, padded to 256 bytes.
    public let publicKey: [UInt8]
    private let verifier: Limbs
    private let secret: [UInt8]
    private let publicValue: Limbs

    public init(code: String, salt: [UInt8], secret: [UInt8]) {
        self.salt = salt
        self.secret = secret
        verifier = SRP.verifier(salt: salt, code: code)
        let math = SRP.math
        publicValue = math.add(math.multiply(SRP.multiplier, verifier), math.power(SRP.generator, secret))
        publicKey = SRP.pad(publicValue)
    }

    public struct Result: Equatable {
        /// K = H(PAD(S)).
        public let sessionKey: [UInt8]
        /// M2, which proves to the phone that the helper knew the code.
        public let serverProof: [UInt8]
        /// PAD(A), for the key schedule's transcript.
        public let clientPublicKey: [UInt8]
    }

    /// Checks the phone's proof. Throws `wrongProof` if the phone did not use the right code.
    public func verify(clientPublicKey: [UInt8], clientProof: [UInt8]) throws -> Result {
        let math = SRP.math
        guard clientPublicKey.count <= SRP.length, let a = math.reduced(clientPublicKey), !math.isZero(a) else {
            throw SRPError.invalidPublicKey
        }
        let u = SRP.scrambler(a, publicValue)
        if SRP.isZero(u) { throw SRPError.invalidScrambler }
        // S = (A · v^u)^b
        let s = math.power(math.multiply(a, math.power(verifier, u)), secret)
        let key = Bytes.sha256(SRP.pad(s))
        let expected = SRP.clientProof(salt: salt, a: a, b: publicValue, key: key)
        guard Bytes.constantTimeEqual(expected, clientProof) else { throw SRPError.wrongProof }
        return Result(sessionKey: key, serverProof: SRP.serverProof(a: a, clientProof: expected, key: key), clientPublicKey: SRP.pad(a))
    }
}

/// The phone's side. The helper does not need it; the tests and the test vectors do.
public struct SRPClient {
    /// A = g^a, padded to 256 bytes.
    public let publicKey: [UInt8]
    private let code: String
    private let secret: [UInt8]
    private let publicValue: Limbs

    public init(code: String, secret: [UInt8]) {
        self.code = code
        self.secret = secret
        publicValue = SRP.math.power(SRP.generator, secret)
        publicKey = SRP.pad(publicValue)
    }

    public struct Result: Equatable {
        public let clientProof: [UInt8]
        public let sessionKey: [UInt8]
        public let expectedServerProof: [UInt8]
    }

    public func respond(salt: [UInt8], serverPublicKey: [UInt8]) throws -> Result {
        let math = SRP.math
        guard serverPublicKey.count <= SRP.length, let b = math.reduced(serverPublicKey), !math.isZero(b) else {
            throw SRPError.invalidPublicKey
        }
        let u = SRP.scrambler(publicValue, b)
        if SRP.isZero(u) { throw SRPError.invalidScrambler }
        let x = SRP.privateKey(salt: salt, code: code)
        // S = (B - k·g^x)^(a + u·x) = base^a · (base^u)^x
        let base = math.subtract(b, math.multiply(SRP.multiplier, math.power(SRP.generator, x)))
        let s = math.multiply(math.power(base, secret), math.power(math.power(base, u), x))
        let key = Bytes.sha256(SRP.pad(s))
        let proof = SRP.clientProof(salt: salt, a: publicValue, b: b, key: key)
        return Result(clientProof: proof, sessionKey: key, expectedServerProof: SRP.serverProof(a: publicValue, clientProof: proof, key: key))
    }
}
