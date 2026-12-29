// SPDX-License-Identifier: Apache-2.0
import CryptoKit
@testable import HelperCore
import XCTest

final class FakeServices: HelperServices {
    var watchers = Set<ObjectIdentifier>()
    /// Runs inside `addFocusWatcher`, as the real focus watcher reports the current focus at once.
    var onAddWatcher: (() -> Void)?
    func shortcuts() throws -> JSON { ["AppleSymbolicHotKeys": ["32": ["enabled": true, "value": ["type": "standard", "parameters": [65535, 126, 262144]]]]] }
    func displays() throws -> JSON { ["displays": [["id": 1, "name": "Built-in", "main": true]]] }
    func spaces() throws -> JSON { throw HelperError.unsupported("no SkyLight in tests") }
    func addresses() throws -> JSON { ["addresses": [["address": "100.64.0.7", "vpn": true]]] }
    var reportDone: ((JSON) -> Void)?
    func report(done: @escaping (JSON) -> Void) { reportDone = done }
    func addFocusWatcher(_ watcher: ObjectIdentifier) -> JSON {
        watchers.insert(watcher)
        onAddWatcher?()
        return ["active": true]
    }
    func removeFocusWatcher(_ watcher: ObjectIdentifier) { watchers.remove(watcher) }
}

/// The phone's side of the protocol, written from docs/HELPER.md, to drive `ServerProtocol` in memory.
final class TestPhone {
    let identity = P256.KeyAgreement.PrivateKey()
    var helperKey: P256.KeyAgreement.PublicKey?
    var send: FrameCipher?
    var receive: FrameCipher?
    var nextID = 1
    var id: String { KeySchedule.keyID(Array(identity.publicKey.x963Representation)) }

    static func single(_ output: ServerProtocol.Output) throws -> JSON {
        XCTAssertEqual(output.frames.count, 1)
        return try Message.decode(output.frames[0])
    }

    /// Runs pairing. Returns the helper's last plain-text message if pairing failed.
    @discardableResult
    func pair(_ server: ServerProtocol, code: String) throws -> JSON? {
        let challenge = try TestPhone.single(server.receive(Message.encode(["type": "pair.start", "version": 1])))
        guard challenge["type"] as? String == "pair.challenge" else { return challenge }
        let salt = try Message.bytes(challenge, "salt")
        let b = try Message.bytes(challenge, "B")
        let client = SRPClient(code: code, secret: SystemRandom().bytes(32))
        let response = try client.respond(salt: salt, serverPublicKey: b)
        let confirm = try TestPhone.single(server.receive(Message.encode([
            "type": "pair.proof", "A": Message.base64(client.publicKey), "M1": Message.base64(response.clientProof),
        ])))
        guard confirm["type"] as? String == "pair.confirm" else { return confirm }
        XCTAssertEqual(try Message.bytes(confirm, "M2"), response.expectedServerProof)
        let keys = KeySchedule.pairing(sessionKey: response.sessionKey, clientPublicKey: client.publicKey, serverPublicKey: b, salt: salt)
        var send = FrameCipher(key: keys.phoneToHelper)
        var receive = FrameCipher(key: keys.helperToPhone)
        let output = server.receive(try send.seal(Message.encode([
            "type": "pair.identity", "publicKey": Message.base64(Array(identity.publicKey.x963Representation)), "name": "Test phone",
        ])))
        XCTAssertTrue(output.close)
        let reply = try Message.decode(receive.open(output.frames[0]))
        XCTAssertEqual(reply["type"] as? String, "pair.identity")
        helperKey = try P256.KeyAgreement.PublicKey(x963Representation: Message.bytes(reply, "publicKey"))
        XCTAssertEqual(reply["helperId"] as? String, KeySchedule.keyID(Array(helperKey!.x963Representation)))
        return nil
    }

    /// Opens a paired session and returns the helper's hello.
    func open(_ server: ServerProtocol) throws -> JSON {
        let ephemeral = P256.KeyAgreement.PrivateKey()
        let accept = try TestPhone.single(server.receive(Message.encode([
            "type": "session.start", "version": 1, "phoneId": id,
            "ephemeral": Message.base64(Array(ephemeral.publicKey.x963Representation)),
        ])))
        guard accept["type"] as? String == "session.accept" else { return accept }
        let keys = try KeySchedule.phoneSession(
            phoneStatic: identity, phoneEphemeral: ephemeral, helperStatic: helperKey!,
            helperEphemeral: P256.KeyAgreement.PublicKey(x963Representation: Message.bytes(accept, "ephemeral"))
        )
        send = FrameCipher(key: keys.phoneToHelper)
        receive = FrameCipher(key: keys.helperToPhone)
        let output = server.receive(try send!.seal(Message.encode(Message.hello(features: ["shortcuts"]))))
        return try Message.decode(receive!.open(output.frames[0]))
    }

    func request(_ server: ServerProtocol, _ method: String, _ params: JSON = [:]) throws -> JSON {
        let id = nextID
        nextID += 1
        let output = server.receive(try send!.seal(Message.encode(Message.request(id: id, method: method, params: params))))
        let reply = try Message.decode(receive!.open(output.frames[0]))
        XCTAssertEqual(reply["id"] as? Int, id)
        return reply
    }

    func openEvent(_ frame: Data) throws -> JSON { try Message.decode(receive!.open(frame)) }
}

final class ProtocolTests: XCTestCase {
    var directory: URL!
    var state: HelperState!
    var pairing: PairingWindow!
    let services = FakeServices()
    let info = HelperInfo(computerName: "Coso", userName: "seb", version: "1.2.3", model: "Mac13,1")

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        state = try HelperState(directory: directory)
        pairing = PairingWindow()
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: directory)
    }

    func server() -> ServerProtocol { ServerProtocol(state: state, pairing: pairing, services: services, info: info) }

    func testPairThenOpenASessionAndAsk() throws {
        let code = pairing.open()
        let phone = TestPhone()
        XCTAssertNil(try phone.pair(server(), code: code))
        XCTAssertFalse(pairing.isOpen, "pairing closes after success")
        XCTAssertEqual(state.phones.map(\.name), ["Test phone"])

        // The state survives a restart.
        let reloaded = try HelperState(directory: directory)
        XCTAssertEqual(reloaded.phones.map(\.id), [phone.id])
        XCTAssertEqual(reloaded.helperID, state.helperID)

        let connection = server()
        let hello = try phone.open(connection)
        XCTAssertEqual(hello["type"] as? String, "hello")
        XCTAssertEqual(hello["version"] as? Int, 1)
        XCTAssertEqual(hello["computer"] as? String, "Coso")
        XCTAssertEqual(hello["helperVersion"] as? String, "1.2.3")
        XCTAssertEqual(hello["model"] as? String, "Mac13,1")
        XCTAssertTrue(HelperInfo.macModel.contains(","), HelperInfo.macModel)
        XCTAssertEqual(hello["features"] as? [String], ServerProtocol.features)
        XCTAssertTrue(connection.isSession)

        let shortcuts = try phone.request(connection, "shortcuts.get")
        XCTAssertNotNil((shortcuts["result"] as? JSON)?["AppleSymbolicHotKeys"])
        let spaces = try phone.request(connection, "spaces.list")
        XCTAssertEqual((spaces["error"] as? JSON)?["code"] as? String, "unsupported")
        let addresses = try phone.request(connection, "addresses.list")
        XCTAssertEqual(((addresses["result"] as? JSON)?["addresses"] as? [JSON])?.first?["address"] as? String, "100.64.0.7")
        // A report is collected in the background, and the phone asks until it is there.
        XCTAssertEqual((try phone.request(connection, "report.get")["result"] as? JSON)?["ready"] as? Bool, false)
        XCTAssertEqual((try phone.request(connection, "report.get")["result"] as? JSON)?["ready"] as? Bool, false)
        services.reportDone?(["about": "macOS", "log": "lines"])
        let report = try phone.request(connection, "report.get")["result"] as? JSON
        XCTAssertEqual(report?["ready"] as? Bool, true)
        XCTAssertEqual(report?["about"] as? String, "macOS")
        XCTAssertEqual((try phone.request(connection, "report.get")["result"] as? JSON)?["ready"] as? Bool, false, "the next one is new")
        let switchSpace = try phone.request(connection, "spaces.switch")
        XCTAssertEqual((switchSpace["error"] as? JSON)?["code"] as? String, "unsupported")
        let unknown = try phone.request(connection, "files.read")
        XCTAssertEqual((unknown["error"] as? JSON)?["code"] as? String, "unknown-method")

        // Focus events only after focus.watch; change events always.
        XCTAssertNil(connection.event("focus", data: ["focused": true]))
        XCTAssertEqual((try phone.request(connection, "focus.watch")["result"] as? JSON)?["active"] as? Bool, true)
        let focus = try phone.openEvent(XCTUnwrap(connection.event("focus", data: ["focused": true])))
        XCTAssertEqual(focus["event"] as? String, "focus")
        let changed = try phone.openEvent(XCTUnwrap(connection.event("displays.changed", data: [:])))
        XCTAssertEqual(changed["event"] as? String, "displays.changed")
        XCTAssertEqual(services.watchers.count, 1)
        connection.closed()
        XCTAssertEqual(services.watchers.count, 0, "closing stops the connection's focus watch")
    }

    func testAnEventSentWhileARequestIsHandledKeepsTheCounterInStep() throws {
        let code = pairing.open()
        let phone = TestPhone()
        try phone.pair(server(), code: code)
        let connection = server()
        _ = try phone.open(connection)
        var eventFrame: Data?
        services.onAddWatcher = { eventFrame = connection.event("focus", data: ["focused": true]) }
        let output = connection.receive(try phone.send!.seal(Message.encode(Message.request(id: 9, method: "focus.watch"))))
        // The event went out first, then the response, each with its own nonce.
        XCTAssertEqual(try phone.openEvent(XCTUnwrap(eventFrame))["event"] as? String, "focus")
        XCTAssertEqual(try Message.decode(phone.receive!.open(output.frames[0]))["id"] as? Int, 9)
    }

    func testThreeWrongCodesClosePairing() throws {
        let code = pairing.open()
        let wrong = code == "000000" ? "000001" : "000000"
        for expected in [2, 1, 0] {
            let reply = try XCTUnwrap(try TestPhone().pair(server(), code: wrong))
            XCTAssertEqual(reply["code"] as? String, "wrong-code")
            XCTAssertEqual(reply["triesLeft"] as? Int, expected)
        }
        XCTAssertFalse(pairing.isOpen)
        let reply = try XCTUnwrap(try TestPhone().pair(server(), code: code))
        XCTAssertEqual(reply["code"] as? String, "pairing-closed", "even the right code fails once the window closed")
        XCTAssertTrue(state.phones.isEmpty)
    }

    /// Stop Pairing also stops a phone that has already begun, and that phone cannot use up the next window.
    func testClosingTheWindowEndsAPairingUnderWay() throws {
        for reopens in [false, true] {
            let code = pairing.open()
            let connection = server()
            let challenge = try TestPhone.single(connection.receive(Message.encode(["type": "pair.start", "version": 1])))
            let client = SRPClient(code: code, secret: SystemRandom().bytes(32))
            let response = try client.respond(salt: Message.bytes(challenge, "salt"), serverPublicKey: Message.bytes(challenge, "B"))
            pairing.close()
            if reopens { pairing.open() }
            let reply = try TestPhone.single(connection.receive(Message.encode([
                "type": "pair.proof", "A": Message.base64(client.publicKey), "M1": Message.base64(response.clientProof),
            ])))
            XCTAssertEqual(reply["code"] as? String, "pairing-closed")
            XCTAssertEqual(pairing.triesLeft, reopens ? PairingWindow.maxTries : 0)
        }
        XCTAssertTrue(state.phones.isEmpty)
    }

    /// The same after the code was right, just before the phone is stored.
    func testClosingTheWindowEndsAPairingBeforeThePhoneIsStored() throws {
        let code = pairing.open()
        let connection = server()
        let challenge = try TestPhone.single(connection.receive(Message.encode(["type": "pair.start", "version": 1])))
        let salt = try Message.bytes(challenge, "salt"), b = try Message.bytes(challenge, "B")
        let client = SRPClient(code: code, secret: SystemRandom().bytes(32))
        let response = try client.respond(salt: salt, serverPublicKey: b)
        let confirm = try TestPhone.single(connection.receive(Message.encode([
            "type": "pair.proof", "A": Message.base64(client.publicKey), "M1": Message.base64(response.clientProof),
        ])))
        XCTAssertEqual(confirm["type"] as? String, "pair.confirm")
        pairing.close()
        let keys = KeySchedule.pairing(sessionKey: response.sessionKey, clientPublicKey: client.publicKey, serverPublicKey: b, salt: salt)
        var send = FrameCipher(key: keys.phoneToHelper)
        let output = connection.receive(try send.seal(Message.encode([
            "type": "pair.identity", "publicKey": Message.base64(Array(TestPhone().identity.publicKey.x963Representation)), "name": "Late",
        ])))
        XCTAssertTrue(output.close)
        XCTAssertTrue(output.frames.isEmpty)
        XCTAssertTrue(state.phones.isEmpty)
    }

    func testPairingNeedsAnOpenWindow() throws {
        let reply = try XCTUnwrap(try TestPhone().pair(server(), code: "123456"))
        XCTAssertEqual(reply["code"] as? String, "pairing-closed")
    }

    func testAPairedPhoneLearnsWhoseHelperItIs() throws {
        let code = pairing.open()
        let phone = TestPhone()
        XCTAssertNil(try phone.pair(server(), code: code))
        let info = HelperInfo(computerName: "Coso", userName: "seb", version: "1.2.3") {
            ["Seb P": AccountMatch.same, "anna": .other][$0] ?? .unknown
        }
        let connection = ServerProtocol(state: state, pairing: pairing, services: services, info: info)
        _ = try phone.open(connection)
        func account(_ params: JSON) throws -> String? {
            (try phone.request(connection, "account.check", params)["result"] as? JSON)?["account"] as? String
        }
        XCTAssertEqual(try account(["user": "Seb P"]), "same")
        XCTAssertEqual(try account(["user": "anna"]), "other")
        XCTAssertEqual(try account(["user": "nobody"]), "unknown")
        XCTAssertEqual(try account([:]), "unknown")
    }

    func testMacOSKnowsAnAccountByAllItsNames() {
        XCTAssertEqual(AccountMatch.onThisMac(NSUserName()), .same)
        XCTAssertEqual(AccountMatch.onThisMac(NSUserName().uppercased()), .same)
        XCTAssertEqual(AccountMatch.onThisMac("root"), .other)
        XCTAssertEqual(AccountMatch.onThisMac("geppetto-no-such-user"), .unknown)
        XCTAssertEqual(AccountMatch.onThisMac(""), .unknown)
    }

    func testWhoTellsAPhoneWithoutBonjourWhatItNeedsAndNoNames() throws {
        func who(_ user: String?) throws -> JSON {
            var question: JSON = ["type": "who", "version": 1]
            question["user"] = user
            let output = server().receive(try Message.encode(question))
            XCTAssertTrue(output.close)
            return try TestPhone.single(output)
        }
        let closed = try who(info.userName.uppercased())
        XCTAssertEqual(closed["type"] as? String, "helper")
        XCTAssertEqual(closed["id"] as? String, state.helperID)
        XCTAssertEqual(closed["sameUser"] as? Bool, true)
        XCTAssertEqual(closed["pairing"] as? Bool, false)
        XCTAssertEqual(Set(closed.keys), ["type", "version", "id", "pairing", "sameUser", "codeRequests"])
        pairing.open()
        let other = try who("someone-else")
        XCTAssertEqual(other["sameUser"] as? Bool, false)
        XCTAssertEqual(other["pairing"] as? Bool, true)
        XCTAssertEqual(try who(nil)["sameUser"] as? Bool, false)
        // Asking does not get in the way of a pairing.
        XCTAssertNil(try TestPhone().pair(server(), code: pairing.code!))
    }

    func testOnlyOnePairingAtATime() throws {
        pairing.open()
        let first = server()
        _ = first.receive(try Message.encode(["type": "pair.start", "version": 1]))
        let reply = try TestPhone.single(server().receive(Message.encode(["type": "pair.start", "version": 1])))
        XCTAssertEqual(reply["code"] as? String, "busy")
        first.closed()
        let again = try TestPhone.single(server().receive(Message.encode(["type": "pair.start", "version": 1])))
        XCTAssertEqual(again["type"] as? String, "pair.challenge")
    }

    func testUnknownPhoneIsRefused() throws {
        let phone = TestPhone()
        phone.helperKey = state.identity.publicKey
        let reply = try phone.open(server())
        XCTAssertEqual(reply["code"] as? String, "unknown-phone")
    }

    func testAPhoneWithTheWrongKeyCannotTalk() throws {
        let code = pairing.open()
        let phone = TestPhone()
        try phone.pair(server(), code: code)
        // An impostor claims the paired phone's ID without its private key.
        let impostor = TestPhone()
        impostor.helperKey = phone.helperKey
        let ephemeral = P256.KeyAgreement.PrivateKey()
        let connection = server()
        let accept = try TestPhone.single(connection.receive(Message.encode([
            "type": "session.start", "version": 1, "phoneId": phone.id,
            "ephemeral": Message.base64(Array(ephemeral.publicKey.x963Representation)),
        ])))
        let keys = try KeySchedule.phoneSession(
            phoneStatic: impostor.identity, phoneEphemeral: ephemeral, helperStatic: phone.helperKey!,
            helperEphemeral: P256.KeyAgreement.PublicKey(x963Representation: Message.bytes(accept, "ephemeral"))
        )
        var send = FrameCipher(key: keys.phoneToHelper)
        let output = connection.receive(try send.seal(Message.encode(Message.hello(features: []))))
        XCTAssertTrue(output.close)
        XCTAssertTrue(output.frames.isEmpty)
        XCTAssertFalse(connection.isSession)
    }

    /// A full or read-only disk: a phone that could not be saved is not paired, and a removal says so.
    func testAPhoneThatCannotBeSavedOrRemovedForGood() throws {
        let phone = TestPhone()
        try phone.pair(server(), code: pairing.open())
        try FileManager.default.setAttributes([.posixPermissions: 0o500], ofItemAtPath: directory.path)
        defer { try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: directory.path) }
        XCTAssertThrowsError(try state.add(PairedPhone(id: "x", name: "x", publicKey: [], pairedAt: Date())))
        XCTAssertEqual(state.phones.map(\.id), [phone.id])
        let helper = HelperServer(state: state, services: MacServices(mayPrompt: false), info: info, options: .init(ports: [0], loopbackOnly: true, advertise: false))
        XCTAssertFalse(helper.removePhone(id: phone.id))
        helper.stop()
        XCTAssertEqual(try phone.open(server())["code"] as? String, "unknown-phone", "refused all the same")
    }

    func testRemovedPhoneIsRefused() throws {
        let code = pairing.open()
        let phone = TestPhone()
        try phone.pair(server(), code: code)
        try state.remove(id: phone.id)
        XCTAssertEqual(try phone.open(server())["code"] as? String, "unknown-phone")
    }
}
