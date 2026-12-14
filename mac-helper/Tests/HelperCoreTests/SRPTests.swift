// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class SRPTests: XCTestCase {
    let random = SystemRandom()

    func testRightCodeAgrees() throws {
        let server = SRPServer(code: "042917", salt: random.bytes(16), secret: random.bytes(32))
        let client = SRPClient(code: "042917", secret: random.bytes(32))
        let response = try client.respond(salt: server.salt, serverPublicKey: server.publicKey)
        let result = try server.verify(clientPublicKey: client.publicKey, clientProof: response.clientProof)
        XCTAssertEqual(result.sessionKey, response.sessionKey)
        XCTAssertEqual(result.serverProof, response.expectedServerProof)
    }

    func testWrongCodeIsRefused() throws {
        let server = SRPServer(code: "042917", salt: random.bytes(16), secret: random.bytes(32))
        let client = SRPClient(code: "042918", secret: random.bytes(32))
        let response = try client.respond(salt: server.salt, serverPublicKey: server.publicKey)
        XCTAssertThrowsError(try server.verify(clientPublicKey: client.publicKey, clientProof: response.clientProof)) {
            XCTAssertEqual($0 as? SRPError, .wrongProof)
        }
    }

    func testDegeneratePublicKeysAreRefused() {
        let server = SRPServer(code: "000000", salt: random.bytes(16), secret: random.bytes(32))
        for bad in [[UInt8](repeating: 0, count: 256), SRP.modulusBytes, [UInt8](repeating: 0xff, count: 256), [UInt8](repeating: 1, count: 257)] {
            XCTAssertThrowsError(try server.verify(clientPublicKey: bad, clientProof: [UInt8](repeating: 0, count: 32))) {
                XCTAssertEqual($0 as? SRPError, .invalidPublicKey)
            }
        }
        let client = SRPClient(code: "000000", secret: random.bytes(32))
        XCTAssertThrowsError(try client.respond(salt: random.bytes(16), serverPublicKey: SRP.modulusBytes))
    }

    func testCodesAreSixUniformDigits() {
        for _ in 0..<200 {
            let code = PairingWindow.randomCode(random)
            XCTAssertEqual(code.count, 6)
            XCTAssertTrue(code.allSatisfy(\.isNumber))
        }
    }
}
