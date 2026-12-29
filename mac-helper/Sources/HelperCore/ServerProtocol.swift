// SPDX-License-Identifier: Apache-2.0
// One connection's protocol, without the socket: frames in, frames out. See docs/HELPER.md.
import CryptoKit
import Foundation

/// What the helper can tell and do. `MacServices` is the real one; tests pass a fake.
public protocol HelperServices: AnyObject {
    func shortcuts() throws -> JSON
    func displays() throws -> JSON
    func spaces() throws -> JSON
    /// The addresses that reach this Mac.
    func addresses() throws -> JSON
    /// Collects the Mac's side of a problem report, and calls `done` on the main thread.
    func report(done: @escaping (JSON) -> Void)
    /// Starts focus events for `watcher`. Returns `["active": Bool]`; when the Accessibility
    /// permission is missing, `active` is false and events start once it is granted.
    func addFocusWatcher(_ watcher: ObjectIdentifier) -> JSON
    func removeFocusWatcher(_ watcher: ObjectIdentifier)
}

/// Whether a name belongs to the account that the helper runs for.
public enum AccountMatch: String {
    case same, other
    /// This Mac has no account by that name.
    case unknown

    /// macOS knows an account by its short name, its full name and its other names, in any case.
    public static func onThisMac(_ name: String) -> AccountMatch {
        guard !name.isEmpty, let account = getpwnam(name) else { return .unknown }
        return account.pointee.pw_uid == getuid() ? .same : .other
    }
}

/// The names the helper reports about itself.
public struct HelperInfo {
    public let computerName: String
    public let userName: String
    /// The user's full name, which also works to sign in to Screen Sharing.
    public let fullUserName: String
    /// Whose account a name that someone signed in with belongs to.
    public let accountOf: (String) -> AccountMatch
    /// The helper's own version, such as "0.1.0". The phone offers an update when its copy is newer.
    public let version: String
    /// Whether a phone can have the code shown; see `CodeRequests`.
    public let takesCodeRequests: Bool
    /// The Mac's model, such as "Mac13,1", for its icon on the phone.
    public let model: String

    public init(
        computerName: String, userName: String, fullUserName: String = "", version: String, takesCodeRequests: Bool = false,
        model: String = HelperInfo.macModel, accountOf: @escaping (String) -> AccountMatch = AccountMatch.onThisMac
    ) {
        self.accountOf = accountOf
        self.computerName = computerName
        self.userName = userName
        self.fullUserName = fullUserName
        self.version = version
        self.takesCodeRequests = takesCodeRequests
        self.model = model
    }

    public static var macModel: String {
        var size = 0
        guard sysctlbyname("hw.model", nil, &size, nil, 0) == 0, size > 0 else { return "" }
        var bytes = [UInt8](repeating: 0, count: size)
        guard sysctlbyname("hw.model", &bytes, &size, nil, 0) == 0 else { return "" }
        return String(decoding: bytes.prefix { $0 != 0 }, as: UTF8.self)
    }

    /// The running app's version, or "0" for a bare binary.
    public static var bundleVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    }
}

public final class ServerProtocol {
    public static let features = ["shortcuts", "displays", "spaces", "focus", "events", "addresses", "report", "account"]

    public struct Output {
        public var frames: [Data] = []
        public var close = false
    }

    private enum Phase {
        case start
        case pairingProof(SRPServer)
        case pairingIdentity
        case sessionHello
        case session
        case closed
    }

    private let state: HelperState
    private let pairing: PairingWindow
    private let services: HelperServices
    private let info: HelperInfo
    private let random: RandomSource
    private let updater: HelperUpdater?
    private var update: UpdateReceiver?

    private enum Report {
        case collecting
        case ready(JSON)
    }

    private var report: Report?
    private var phase = Phase.start
    // The ciphers live outside `phase` so that an event sealed while a request is handled (the focus
    // watcher reports at once) moves the same counter as the response. A copy would reuse a nonce.
    private var sendCipher: FrameCipher?
    private var receiveCipher: FrameCipher?
    /// The pairing window that this connection pairs in.
    private var window: Int?
    private var holdsPairing: Bool { window == pairing.generation }
    public private(set) var watchingFocus = false
    public private(set) var phone: PairedPhone?
    /// Called after a phone was added, so the app can update its menu.
    public var onPaired: ((PairedPhone) -> Void)?

    public init(state: HelperState, pairing: PairingWindow, services: HelperServices, info: HelperInfo, updater: HelperUpdater? = nil, random: RandomSource = SystemRandom()) {
        self.state = state
        self.pairing = pairing
        self.services = services
        self.info = info
        self.updater = updater
        self.random = random
    }

    public var isSession: Bool {
        if case .session = phase { return true }
        return false
    }

    /// Handles one frame's payload.
    public func receive(_ payload: Data) -> Output {
        do {
            switch phase {
            case .start:
                return try start(Message.decode(payload))
            case let .pairingProof(server):
                return try pairingProof(Message.decode(payload), server)
            case .pairingIdentity:
                return try pairingIdentity(Message.decode(open(payload)))
            case .sessionHello:
                let message = try Message.decode(open(payload))
                guard message["type"] as? String == "hello", let version = message["version"] as? Int, version >= 1 else {
                    return fail(HelperError("malformed", "expected hello"))
                }
                let hello = Message.hello(features: ServerProtocol.features + (updater == nil ? [] : ["update"]), extra: [
                    "computer": info.computerName, "user": info.userName, "helperId": state.helperID,
                    "helperVersion": info.version, "model": info.model,
                ])
                let frame = try seal(hello)
                phase = .session
                return Output(frames: [frame])
            case .session:
                let message = try Message.decode(open(payload))
                guard let reply = handle(message) else { return Output() }
                return Output(frames: [try seal(reply)])
            case .closed:
                return Output(close: true)
            }
        } catch {
            // A frame that does not decrypt or parse ends the connection, without an answer once encrypted.
            switch phase {
            case .start, .pairingProof: return fail(HelperError("malformed", "unreadable message"))
            default:
                closed()
                return Output(close: true)
            }
        }
    }

    /// An encrypted event frame, or `nil` if this connection does not get the event.
    public func event(_ name: String, data: JSON) -> Data? {
        guard case .session = phase else { return nil }
        if name == "focus" && !watchingFocus { return nil }
        return try? seal(Message.event(name, data: data))
    }

    /// Call when the connection is gone, for whatever reason.
    public func closed() {
        if watchingFocus {
            services.removeFocusWatcher(ObjectIdentifier(self))
            watchingFocus = false
        }
        if holdsPairing { pairing.busy = false }
        window = nil
        update = nil
        report = nil
        phase = .closed
        sendCipher = nil
        receiveCipher = nil
    }

    // MARK: Phases

    private func start(_ message: JSON) throws -> Output {
        switch message["type"] as? String {
        case "who":
            // What a phone needs to choose a helper when it cannot see the Bonjour record. This may be
            // asked from any network, so it says no names: only whether the phone's guess is right.
            let user = (message["user"] as? String ?? "").lowercased()
            // It does not say when the name is another account's: that would tell anyone who has one here.
            let isSessionUser = !user.isEmpty
                && ([info.userName, info.fullUserName].contains { $0.lowercased() == user } || info.accountOf(user) == .same)
            phase = .closed
            return try Output(frames: [Message.encode([
                "type": "helper", "version": Message.protocolVersion, "id": state.helperID,
                "pairing": pairing.isOpen, "sameUser": isSessionUser, "codeRequests": info.takesCodeRequests,
            ])], close: true)
        case "pair.start":
            guard let version = message["version"] as? Int, version >= 1 else {
                return fail(HelperError("version", "unsupported protocol version"))
            }
            guard pairing.isOpen, let code = pairing.code else {
                return fail(HelperError("pairing-closed", "choose Pair a Phone in the Geppetto Helper menu on the Mac first"))
            }
            guard !pairing.busy else { return fail(HelperError("busy", "another phone is pairing")) }
            pairing.busy = true
            window = pairing.generation
            let server = SRPServer(code: code, salt: random.bytes(SRP.saltLength), secret: random.bytes(SRP.exponentLength))
            phase = .pairingProof(server)
            return try Output(frames: [Message.encode([
                "type": "pair.challenge", "salt": Message.base64(server.salt), "B": Message.base64(server.publicKey),
            ])])
        case "session.start":
            guard let version = message["version"] as? Int, version >= 1 else {
                return fail(HelperError("version", "unsupported protocol version"))
            }
            guard let phoneID = message["phoneId"] as? String, let phone = state.phone(id: phoneID) else {
                return fail(HelperError("unknown-phone", "this phone is not paired with this helper"))
            }
            let phoneStatic = try P256.KeyAgreement.PublicKey(x963Representation: phone.publicKey)
            let phoneEphemeral = try P256.KeyAgreement.PublicKey(x963Representation: Message.bytes(message, "ephemeral"))
            let ephemeral = newPrivateKey()
            let keys = try KeySchedule.helperSession(
                helperStatic: state.identity, helperEphemeral: ephemeral, phoneStatic: phoneStatic, phoneEphemeral: phoneEphemeral
            )
            self.phone = phone
            sendCipher = FrameCipher(key: keys.helperToPhone)
            receiveCipher = FrameCipher(key: keys.phoneToHelper)
            phase = .sessionHello
            return try Output(frames: [Message.encode([
                "type": "session.accept", "ephemeral": Message.base64(Array(ephemeral.publicKey.x963Representation)),
            ])])
        default:
            return fail(HelperError("malformed", "expected who, pair.start or session.start"))
        }
    }

    private func pairingProof(_ message: JSON, _ server: SRPServer) throws -> Output {
        guard message["type"] as? String == "pair.proof" else { return fail(HelperError("malformed", "expected pair.proof")) }
        guard holdsPairing, pairing.isOpen else { return fail(HelperError("pairing-closed", "pairing was closed on the Mac")) }
        let a = try Message.bytes(message, "A")
        let m1 = try Message.bytes(message, "M1")
        do {
            let result = try server.verify(clientPublicKey: a, clientProof: m1)
            let keys = KeySchedule.pairing(sessionKey: result.sessionKey, clientPublicKey: result.clientPublicKey, serverPublicKey: server.publicKey, salt: server.salt)
            sendCipher = FrameCipher(key: keys.helperToPhone)
            receiveCipher = FrameCipher(key: keys.phoneToHelper)
            phase = .pairingIdentity
            return try Output(frames: [Message.encode(["type": "pair.confirm", "M2": Message.base64(result.serverProof)])])
        } catch SRPError.wrongProof {
            window = nil
            let left = pairing.recordFailure()
            phase = .closed
            return Output(frames: [try Message.encode(Message.error(HelperError("wrong-code", "the code is not right"), extra: ["triesLeft": left]))], close: true)
        } catch {
            return fail(HelperError("malformed", "invalid SRP values"))
        }
    }

    private func pairingIdentity(_ message: JSON) throws -> Output {
        guard message["type"] as? String == "pair.identity", holdsPairing, pairing.isOpen else {
            closed()
            return Output(close: true)
        }
        let key = try Message.bytes(message, "publicKey")
        _ = try P256.KeyAgreement.PublicKey(x963Representation: key) // refuses a point not on the curve
        let name = (message["name"] as? String).map { String($0.prefix(100)) } ?? "Phone"
        let phone = PairedPhone(id: KeySchedule.keyID(key), name: name, publicKey: key, pairedAt: Date())
        try state.add(phone)
        let reply: JSON = [
            "type": "pair.identity", "publicKey": Message.base64(state.publicKey), "helperId": state.helperID,
            "computer": info.computerName, "user": info.userName,
        ]
        let frame = try seal(reply)
        window = nil
        pairing.close()
        phase = .closed
        onPaired?(phone)
        return Output(frames: [frame], close: true)
    }

    // MARK: Requests

    private func handle(_ message: JSON) -> JSON? {
        guard message["type"] as? String == "request", let id = message["id"] as? Int else { return nil }
        let method = message["method"] as? String ?? ""
        do {
            switch method {
            case "shortcuts.get": return Message.response(id: id, result: try services.shortcuts())
            case "displays.list": return Message.response(id: id, result: try services.displays())
            case "spaces.list": return Message.response(id: id, result: try services.spaces())
            case "addresses.list": return Message.response(id: id, result: try services.addresses())
            case "account.check":
                // Each user who is logged in can run a helper. The phone uses only the one of its session's user.
                let user = (message["params"] as? JSON)?["user"] as? String ?? ""
                return Message.response(id: id, result: ["account": info.accountOf(user).rawValue])
            case "report.get": return Message.response(id: id, result: nextReport())
            case "focus.watch":
                watchingFocus = true
                return Message.response(id: id, result: services.addFocusWatcher(ObjectIdentifier(self)))
            case "focus.unwatch":
                if watchingFocus { services.removeFocusWatcher(ObjectIdentifier(self)) }
                watchingFocus = false
                return Message.response(id: id, result: [:])
            case "spaces.switch", "spaces.add", "spaces.remove":
                throw HelperError.unsupported(
                    "macOS has no public way to change desktops, and the private ones need System Integrity Protection turned off. Use the Mac's desktop shortcuts instead."
                )
            case "update.begin", "update.data", "update.install":
                return Message.response(id: id, result: try handleUpdate(method, message["params"] as? JSON ?? [:]))
            default:
                throw HelperError("unknown-method", "unknown method \(method)")
            }
        } catch let error as HelperError {
            return Message.response(id: id, error: error)
        } catch {
            return Message.response(id: id, error: HelperError("failed", String(describing: error)))
        }
    }

    /// Collecting takes a while, and an answer must come at once: the first request starts it, and the
    /// phone asks again until it is ready.
    private func nextReport() -> JSON {
        switch report {
        case let .ready(result):
            report = nil
            return result.merging(["ready": true]) { $1 }
        case .collecting:
            break
        case nil:
            report = .collecting
            services.report { [weak self] result in self?.report = .ready(result) }
        }
        return ["ready": false]
    }

    /// An update arrives in pieces, because a frame holds at most 1 MiB. Any error drops what has arrived.
    private func handleUpdate(_ method: String, _ params: JSON) throws -> JSON {
        guard let updater else { throw HelperError.unsupported("this copy of the helper cannot update itself") }
        do {
            switch method {
            case "update.begin":
                update = nil
                update = try UpdateReceiver(size: params["size"] as? Int ?? 0, sha256: params["sha256"] as? String ?? "")
            case "update.data":
                guard let update else { throw HelperError("update-refused", "no update has begun") }
                try update.append(Message.bytes(params, "data"), at: params["offset"] as? Int ?? -1)
            default:
                guard let update else { throw HelperError("update-refused", "no update has begun") }
                try update.finish()
                try updater.install(zip: update.zip)
                self.update = nil
            }
            return [:]
        } catch {
            update = nil
            throw error
        }
    }

    // MARK: Helpers

    private func seal(_ message: JSON) throws -> Data {
        guard var cipher = sendCipher else { throw ChannelError.authenticationFailed }
        let frame = try cipher.seal(Message.encode(message))
        sendCipher = cipher
        return frame
    }

    private func open(_ payload: Data) throws -> Data {
        guard var cipher = receiveCipher else { throw ChannelError.authenticationFailed }
        let plaintext = try cipher.open(payload)
        receiveCipher = cipher
        return plaintext
    }

    private func fail(_ error: HelperError) -> Output {
        let frame = try? Message.encode(Message.error(error))
        closed()
        return Output(frames: frame.map { [$0] } ?? [], close: true)
    }

    private func newPrivateKey() -> P256.KeyAgreement.PrivateKey {
        while true {
            if let key = try? P256.KeyAgreement.PrivateKey(rawRepresentation: random.bytes(32)) { return key }
        }
    }
}
