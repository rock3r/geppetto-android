// SPDX-License-Identifier: Apache-2.0
import CryptoKit
@testable import HelperCore
import XCTest

final class ChannelTests: XCTestCase {
    func testSealedFramesOpenInOrder() throws {
        let key = SystemRandom().bytes(32)
        var sender = FrameCipher(key: key)
        var receiver = FrameCipher(key: key)
        let first = try sender.seal(Data("one".utf8))
        let second = try sender.seal(Data("one".utf8))
        XCTAssertNotEqual(first, second, "a new nonce for every frame")
        XCTAssertEqual(first.count, 3 + 16)
        XCTAssertEqual(try receiver.open(first), Data("one".utf8))
        XCTAssertEqual(try receiver.open(second), Data("one".utf8))
    }

    func testReplayedReorderedOrTamperedFramesFail() throws {
        let key = SystemRandom().bytes(32)
        var sender = FrameCipher(key: key)
        let first = try sender.seal(Data("one".utf8))
        let second = try sender.seal(Data("two".utf8))

        var receiver = FrameCipher(key: key)
        XCTAssertThrowsError(try receiver.open(second))
        XCTAssertEqual(try receiver.open(first), Data("one".utf8))
        XCTAssertThrowsError(try receiver.open(first))

        var tampered = second
        tampered[0] ^= 1
        XCTAssertThrowsError(try receiver.open(tampered))
    }

    func testBothSidesDeriveTheSameSessionKeys() throws {
        let phone = P256.KeyAgreement.PrivateKey()
        let helper = P256.KeyAgreement.PrivateKey()
        let phoneEphemeral = P256.KeyAgreement.PrivateKey()
        let helperEphemeral = P256.KeyAgreement.PrivateKey()
        let helperKeys = try KeySchedule.helperSession(
            helperStatic: helper, helperEphemeral: helperEphemeral, phoneStatic: phone.publicKey, phoneEphemeral: phoneEphemeral.publicKey
        )
        let phoneKeys = try KeySchedule.phoneSession(
            phoneStatic: phone, phoneEphemeral: phoneEphemeral, helperStatic: helper.publicKey, helperEphemeral: helperEphemeral.publicKey
        )
        XCTAssertEqual(helperKeys.phoneToHelper, phoneKeys.phoneToHelper)
        XCTAssertEqual(helperKeys.helperToPhone, phoneKeys.helperToPhone)
        XCTAssertNotEqual(helperKeys.phoneToHelper, helperKeys.helperToPhone)

        // A phone with another static key gets other keys.
        let stranger = try KeySchedule.phoneSession(
            phoneStatic: P256.KeyAgreement.PrivateKey(), phoneEphemeral: phoneEphemeral, helperStatic: helper.publicKey, helperEphemeral: helperEphemeral.publicKey
        )
        XCTAssertNotEqual(stranger.phoneToHelper, helperKeys.phoneToHelper)
    }

    func testHKDFMatchesRFC5869Case1() {
        let okm = KeySchedule.hkdf(
            ikm: [UInt8](repeating: 0x0b, count: 22),
            salt: [UInt8](hex: "000102030405060708090a0b0c")!,
            info: [UInt8](hex: "f0f1f2f3f4f5f6f7f8f9")!,
            count: 42
        )
        XCTAssertEqual(okm.hex, "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865")
    }
}
