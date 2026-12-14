// SPDX-License-Identifier: Apache-2.0
// Arithmetic modulo a fixed odd number, with Montgomery multiplication (CIOS form, as described by
// Koç, Acar and Kaliski, "Analyzing and Comparing Montgomery Multiplication Algorithms", 1996).
// Only what SRP-6a needs. NOT constant-time: SRP's secret exponents are fresh for every pairing
// attempt and pairing allows three tries, which limits what a timing attack could learn.
import Foundation

/// A number below the modulus: little-endian 32-bit limbs, always exactly as many limbs as the modulus.
public typealias Limbs = [UInt32]

public struct ModularArithmetic {
    public let modulus: Limbs
    /// The modulus length in bytes.
    public let byteCount: Int
    private let count: Int
    /// -modulus⁻¹ mod 2³².
    private let inverse: UInt32
    /// R² mod modulus, with R = 2^(32 × count).
    private let rSquared: Limbs
    private let one: Limbs

    public init(modulusBigEndian bytes: [UInt8]) {
        precondition(bytes.count % 4 == 0 && bytes.last! & 1 == 1, "the modulus must be odd and a whole number of limbs")
        byteCount = bytes.count
        count = bytes.count / 4
        modulus = ModularArithmetic.limbs(bytes, count: bytes.count / 4)!
        var inv: UInt32 = 1
        for _ in 0..<5 { inv = inv &* (2 &- modulus[0] &* inv) }
        inverse = 0 &- inv
        var one = Limbs(repeating: 0, count: count)
        one[0] = 1
        self.one = one
        // R² mod N by doubling 1 a total of 2 × 32 × count times.
        var r = one
        for _ in 0..<(64 * count) {
            var carry: UInt32 = 0
            for i in 0..<count {
                let next = r[i] >> 31
                r[i] = r[i] << 1 | carry
                carry = next
            }
            if carry != 0 || ModularArithmetic.compare(r, modulus) >= 0 {
                ModularArithmetic.subtract(&r, modulus)
            }
        }
        rSquared = r
    }

    // MARK: Conversions

    /// Little-endian limbs from big-endian bytes, or `nil` if the value needs more than `count` limbs.
    public static func limbs(_ bytes: [UInt8], count: Int) -> Limbs? {
        var out = Limbs(repeating: 0, count: count)
        var index = 0
        for (offset, byte) in bytes.reversed().enumerated() {
            index = offset / 4
            if index >= count {
                if byte != 0 { return nil }
                continue
            }
            out[index] |= UInt32(byte) << (8 * UInt32(offset % 4))
        }
        return out
    }

    /// The value as big-endian bytes, padded to the modulus length.
    public func bytes(_ value: Limbs) -> [UInt8] {
        var out = [UInt8](repeating: 0, count: byteCount)
        for i in 0..<count {
            let limb = value[i]
            let base = byteCount - 4 * (i + 1)
            out[base] = UInt8(truncatingIfNeeded: limb >> 24)
            out[base + 1] = UInt8(truncatingIfNeeded: limb >> 16)
            out[base + 2] = UInt8(truncatingIfNeeded: limb >> 8)
            out[base + 3] = UInt8(truncatingIfNeeded: limb)
        }
        return out
    }

    /// Big-endian bytes as a value below the modulus, or `nil` if the value is not below it.
    public func reduced(_ bytes: [UInt8]) -> Limbs? {
        guard let value = ModularArithmetic.limbs(bytes, count: count) else { return nil }
        return ModularArithmetic.compare(value, modulus) < 0 ? value : nil
    }

    public func isZero(_ value: Limbs) -> Bool { value.allSatisfy { $0 == 0 } }

    // MARK: Operations (all inputs below the modulus)

    public func add(_ a: Limbs, _ b: Limbs) -> Limbs {
        var out = Limbs(repeating: 0, count: count)
        var carry: UInt64 = 0
        for i in 0..<count {
            let sum = UInt64(a[i]) + UInt64(b[i]) + carry
            out[i] = UInt32(truncatingIfNeeded: sum)
            carry = sum >> 32
        }
        if carry != 0 || ModularArithmetic.compare(out, modulus) >= 0 {
            ModularArithmetic.subtract(&out, modulus)
        }
        return out
    }

    public func subtract(_ a: Limbs, _ b: Limbs) -> Limbs {
        var out = a
        if ModularArithmetic.compare(a, b) >= 0 {
            ModularArithmetic.subtract(&out, b)
        } else {
            // a - b + N, computed as a + (N - b).
            var difference = modulus
            ModularArithmetic.subtract(&difference, b)
            out = add(a, difference)
        }
        return out
    }

    public func multiply(_ a: Limbs, _ b: Limbs) -> Limbs {
        montgomery(montgomery(a, b), rSquared)
    }

    /// base^exponent mod N, with the exponent as big-endian bytes.
    public func power(_ base: Limbs, _ exponent: [UInt8]) -> Limbs {
        let montgomeryBase = montgomery(base, rSquared)
        var accumulator = montgomery(one, rSquared)
        for byte in exponent {
            for bit in (0..<8).reversed() {
                accumulator = montgomery(accumulator, accumulator)
                if (byte >> UInt8(bit)) & 1 == 1 {
                    accumulator = montgomery(accumulator, montgomeryBase)
                }
            }
        }
        return montgomery(accumulator, one)
    }

    /// a × b × R⁻¹ mod N.
    private func montgomery(_ a: Limbs, _ b: Limbs) -> Limbs {
        let s = count
        var t = [UInt32](repeating: 0, count: s + 2)
        let inverse = UInt64(self.inverse)
        // Raw buffers: bounds checks would cost more than the arithmetic in debug builds.
        a.withUnsafeBufferPointer { a in
            b.withUnsafeBufferPointer { b in
                modulus.withUnsafeBufferPointer { n in
                    t.withUnsafeMutableBufferPointer { t in
                        for i in 0..<s {
                            var carry: UInt64 = 0
                            let bi = UInt64(b[i])
                            for j in 0..<s {
                                let product = UInt64(t[j]) &+ UInt64(a[j]) &* bi &+ carry
                                t[j] = UInt32(truncatingIfNeeded: product)
                                carry = product >> 32
                            }
                            var sum = UInt64(t[s]) &+ carry
                            t[s] = UInt32(truncatingIfNeeded: sum)
                            t[s + 1] = UInt32(truncatingIfNeeded: sum >> 32)

                            let m = (UInt64(t[0]) &* inverse) & 0xFFFF_FFFF
                            sum = UInt64(t[0]) &+ m &* UInt64(n[0])
                            carry = sum >> 32
                            for j in 1..<s {
                                let product = UInt64(t[j]) &+ m &* UInt64(n[j]) &+ carry
                                t[j - 1] = UInt32(truncatingIfNeeded: product)
                                carry = product >> 32
                            }
                            sum = UInt64(t[s]) &+ carry
                            t[s - 1] = UInt32(truncatingIfNeeded: sum)
                            t[s] = t[s + 1] &+ UInt32(truncatingIfNeeded: sum >> 32)
                            t[s + 1] = 0
                        }
                    }
                }
            }
        }
        var result = Array(t[0..<s])
        if t[s] != 0 || ModularArithmetic.compare(result, modulus) >= 0 {
            ModularArithmetic.subtract(&result, modulus)
        }
        return result
    }

    // MARK: Helpers

    static func compare(_ a: Limbs, _ b: Limbs) -> Int {
        for i in stride(from: a.count - 1, through: 0, by: -1) where a[i] != b[i] {
            return a[i] < b[i] ? -1 : 1
        }
        return 0
    }

    /// a -= b, ignoring a borrow out of the top limb.
    static func subtract(_ a: inout Limbs, _ b: Limbs) {
        var borrow: Int64 = 0
        for i in 0..<a.count {
            var difference = Int64(a[i]) - Int64(b[i]) - borrow
            if difference < 0 {
                difference += 1 << 32
                borrow = 1
            } else {
                borrow = 0
            }
            a[i] = UInt32(truncatingIfNeeded: difference)
        }
    }
}
