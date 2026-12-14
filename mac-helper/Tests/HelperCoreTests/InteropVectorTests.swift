// SPDX-License-Identifier: Apache-2.0
// Test vectors shared with the Android client's tests
// (app/src/test/kotlin/dev/sebastiano/geppetto/app/helper/InteropVectorsTest.kt). Both suites read
// mac-helper/TestVectors/interop.json: the same inputs must give the same bytes on both sides.
//
// To write the file again: GENERATE_HELPER_VECTORS=1 swift test --filter InteropVectorTests
import CryptoKit
@testable import HelperCore
import XCTest

enum InteropVectors {
    static let file = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("TestVectors/interop.json")

    static func seed(_ label: String) -> [UInt8] { Bytes.sha256(Bytes.ascii("geppetto-helper test vector " + label)) }

    static func generate() throws -> [String: String] {
        var out = [String: String]()

        // SRP pairing.
        let code = "314159"
        let salt = (1...16).map { UInt8($0) }
        let a = seed("srp a")
        let b = seed("srp b")
        let server = SRPServer(code: code, salt: salt, secret: b)
        let client = SRPClient(code: code, secret: a)
        let response = try client.respond(salt: salt, serverPublicKey: server.publicKey)
        let result = try server.verify(clientPublicKey: client.publicKey, clientProof: response.clientProof)
        precondition(result.serverProof == response.expectedServerProof)
        let pairing = KeySchedule.pairing(sessionKey: result.sessionKey, clientPublicKey: client.publicKey, serverPublicKey: server.publicKey, salt: salt)
        out["srp.code"] = code
        out["srp.salt"] = salt.hex
        out["srp.a"] = a.hex
        out["srp.b"] = b.hex
        out["srp.v"] = SRP.pad(SRP.verifier(salt: salt, code: code)).hex
        out["srp.A"] = client.publicKey.hex
        out["srp.B"] = server.publicKey.hex
        out["srp.K"] = result.sessionKey.hex
        out["srp.M1"] = response.clientProof.hex
        out["srp.M2"] = result.serverProof.hex
        out["pairing.phoneToHelper"] = pairing.phoneToHelper.hex
        out["pairing.helperToPhone"] = pairing.helperToPhone.hex

        // Session key exchange.
        func key(_ label: String) throws -> P256.KeyAgreement.PrivateKey {
            try P256.KeyAgreement.PrivateKey(rawRepresentation: seed(label))
        }
        let phoneStatic = try key("phone static")
        let helperStatic = try key("helper static")
        let phoneEphemeral = try key("phone ephemeral")
        let helperEphemeral = try key("helper ephemeral")
        for (name, privateKey) in [("phoneStatic", phoneStatic), ("helperStatic", helperStatic), ("phoneEphemeral", phoneEphemeral), ("helperEphemeral", helperEphemeral)] {
            out["session.\(name).private"] = Array(privateKey.rawRepresentation).hex
            out["session.\(name).public"] = Array(privateKey.publicKey.x963Representation).hex
        }
        let session = try KeySchedule.helperSession(
            helperStatic: helperStatic, helperEphemeral: helperEphemeral, phoneStatic: phoneStatic.publicKey, phoneEphemeral: phoneEphemeral.publicKey
        )
        out["session.phoneToHelper"] = session.phoneToHelper.hex
        out["session.helperToPhone"] = session.helperToPhone.hex
        out["session.phoneId"] = KeySchedule.keyID(Array(phoneStatic.publicKey.x963Representation))
        out["session.helperId"] = KeySchedule.keyID(Array(helperStatic.publicKey.x963Representation))

        // Frames: the phone's first two encrypted frames of that session, framed for the wire.
        var cipher = FrameCipher(key: session.phoneToHelper)
        let hello = try Message.encode(Message.hello(features: ["shortcuts"]))
        let request = try Message.encode(Message.request(id: 1, method: "displays.list"))
        out["frame.0.plaintext"] = String(decoding: hello, as: UTF8.self)
        out["frame.0.wire"] = Array(Framing.encode(try cipher.seal(hello))).hex
        out["frame.1.plaintext"] = String(decoding: request, as: UTF8.self)
        out["frame.1.wire"] = Array(Framing.encode(try cipher.seal(request))).hex
        return out
    }
}

final class InteropVectorTests: XCTestCase {
    func testSharedVectorsMatch() throws {
        let generated = try InteropVectors.generate()
        if ProcessInfo.processInfo.environment["GENERATE_HELPER_VECTORS"] == "1" {
            let data = try JSONSerialization.data(withJSONObject: generated, options: [.sortedKeys, .prettyPrinted])
            try data.write(to: InteropVectors.file)
        }
        let stored = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: InteropVectors.file)) as? [String: String])
        XCTAssertEqual(Set(stored.keys), Set(generated.keys))
        for (key, value) in generated {
            XCTAssertEqual(stored[key], value, key)
        }
    }
}
