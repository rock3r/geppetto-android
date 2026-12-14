// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class ModularArithmeticTests: XCTestCase {
    /// 2^64 - 59, the largest 64-bit prime: results can be checked with UInt64 arithmetic.
    let prime: UInt64 = 0xFFFF_FFFF_FFFF_FFC5
    lazy var math = ModularArithmetic(modulusBigEndian: bytes(prime))

    func bytes(_ value: UInt64) -> [UInt8] { (0..<8).map { UInt8(truncatingIfNeeded: value >> (56 - 8 * UInt64($0))) } }
    func limbs(_ value: UInt64) -> Limbs { math.reduced(bytes(value))! }
    func value(_ limbs: Limbs) -> UInt64 { UInt64(limbs[1]) << 32 | UInt64(limbs[0]) }

    func mulmod(_ a: UInt64, _ b: UInt64) -> UInt64 {
        let product = a.multipliedFullWidth(by: b)
        return prime.dividingFullWidth((product.high, product.low)).remainder
    }

    func powmod(_ base: UInt64, _ exponent: UInt64) -> UInt64 {
        var result: UInt64 = 1
        var b = base % prime
        var e = exponent
        while e > 0 {
            if e & 1 == 1 { result = mulmod(result, b) }
            b = mulmod(b, b)
            e >>= 1
        }
        return result
    }

    func testAgainstUInt64Arithmetic() {
        var generator = SystemRandomNumberGenerator()
        for _ in 0..<500 {
            let a = UInt64.random(in: 0..<prime, using: &generator)
            let b = UInt64.random(in: 0..<prime, using: &generator)
            let e = UInt64.random(in: 0...UInt64.max, using: &generator)
            XCTAssertEqual(value(math.multiply(limbs(a), limbs(b))), mulmod(a, b))
            let sum = a.addingReportingOverflow(b)
            let expectedSum = (sum.overflow || sum.partialValue >= prime) ? sum.partialValue &- prime : sum.partialValue
            XCTAssertEqual(value(math.add(limbs(a), limbs(b))), expectedSum)
            XCTAssertEqual(value(math.subtract(limbs(a), limbs(b))), a >= b ? a - b : a &- b &+ prime)
            XCTAssertEqual(value(math.power(limbs(a), bytes(e))), powmod(a, e))
        }
    }

    func testFermatOnTheSRPGroup() {
        // N is a safe prime, so g^(N-1) = 1.
        let math = SRP.math
        var exponent = SRP.modulusBytes
        exponent[exponent.count - 1] -= 1
        let result = math.power(SRP.generator, exponent)
        XCTAssertEqual(math.bytes(result), [UInt8](repeating: 0, count: 255) + [1])
    }

    func testReducedRefusesValuesNotBelowTheModulus() {
        XCTAssertNil(math.reduced(bytes(prime)))
        XCTAssertNil(math.reduced([1] + bytes(0)))
        XCTAssertNotNil(math.reduced([0] + bytes(prime - 1)))
    }
}
