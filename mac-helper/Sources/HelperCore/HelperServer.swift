// SPDX-License-Identifier: Apache-2.0
// The TCP listener, its Bonjour advertisement, and the open connections. Runs on the main queue.
import Foundation
import Network

public final class HelperServer {
    public static let serviceType = "_geppetto-helper._tcp"

    /// Where a phone looks when Bonjour does not reach it, for example over a VPN (docs/HELPER.md,
    /// "Other networks"). There are several because each signed-in user runs a helper of their own.
    /// They are below the ports that macOS hands out by itself (49152 and up).
    public static let ports: [UInt16] = [43788, 43789, 43790, 43791]

    public struct Options {
        /// The ports to try, in order; 0 picks a free one.
        public var ports: [UInt16]
        /// Accept connections only from this Mac (headless development mode).
        public var loopbackOnly = false
        /// Advertise with Bonjour.
        public var advertise = true

        public init(ports: [UInt16] = HelperServer.ports + [0], loopbackOnly: Bool = false, advertise: Bool = true) {
            self.ports = ports
            self.loopbackOnly = loopbackOnly
            self.advertise = advertise
        }
    }

    public let state: HelperState
    public let pairing = PairingWindow()
    public let info: HelperInfo
    private let services: MacServices
    private let options: Options
    private let updater: HelperUpdater?
    private var listener: NWListener?
    /// The entry of `options.ports` in use, or tried next.
    private var portIndex = 0
    private var connections = [ObjectIdentifier: Connection]()
    private var expiryTimer: Timer?

    /// Called when anything the menu shows has changed.
    public var onChange: (() -> Void)?
    /// Called with the listening port once it is known.
    public var onListening: ((UInt16) -> Void)?
    public private(set) var port: UInt16?

    public init(state: HelperState, services: MacServices, info: HelperInfo, options: Options, updater: HelperUpdater? = nil) {
        self.state = state
        self.services = services
        self.info = info
        self.options = options
        self.updater = updater
        services.onEvent = { [weak self] name, data in self?.broadcast(name, data) }
        pairing.onChange = { [weak self] in
            self?.update()
            self?.onChange?()
        }
    }

    public var connectedPhones: [String] {
        connections.values.compactMap { $0.protocolState.isSession ? $0.protocolState.phone?.name : nil }
    }

    /// By ID, because two phones of the same model have the same name.
    public var connectedPhoneIDs: Set<String> {
        Set(connections.values.compactMap { $0.protocolState.isSession ? $0.protocolState.phone?.id : nil })
    }

    /// Listens only while a phone is paired or the pairing window is open.
    public func update() {
        let shouldListen = !state.phones.isEmpty || pairing.isOpen
        if shouldListen && listener == nil {
            startListening()
        } else if !shouldListen, let listener {
            listener.cancel()
            self.listener = nil
            port = nil
            portIndex = 0
        }
        expiryTimer?.invalidate()
        if let expiry = pairing.expiry {
            expiryTimer = Timer.scheduledTimer(withTimeInterval: max(0.1, expiry.timeIntervalSinceNow), repeats: false) { [weak self] _ in
                self?.pairing.close()
            }
        }
    }

    public func removePhone(id: String) {
        try? state.remove(id: id)
        for connection in connections.values where connection.protocolState.phone?.id == id {
            connection.close()
        }
        update()
        onChange?()
    }

    public func stop() {
        listener?.cancel()
        listener = nil
        for connection in connections.values { connection.close() }
    }

    private func startListening() {
        let wanted = options.ports.indices.contains(portIndex) ? options.ports[portIndex] : 0
        let wantedPort = NWEndpoint.Port(rawValue: wanted) ?? .any
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        if options.loopbackOnly {
            parameters.requiredLocalEndpoint = NWEndpoint.hostPort(host: .ipv4(.loopback), port: wantedPort)
        }
        do {
            let listener: NWListener
            if options.loopbackOnly {
                listener = try NWListener(using: parameters)
            } else {
                listener = try NWListener(using: parameters, on: wantedPort)
            }
            if options.advertise {
                let txt = NWTXTRecord([
                    "v": String(Message.protocolVersion),
                    "computer": info.computerName,
                    "user": info.userName,
                    "id": state.helperID,
                ])
                listener.service = NWListener.Service(
                    name: "\(info.computerName) (\(info.userName))", type: HelperServer.serviceType, domain: nil, txtRecord: txt.data
                )
            }
            listener.stateUpdateHandler = { [weak self, weak listener] state in
                guard let self, let listener else { return }
                switch state {
                case .ready:
                    port = listener.port?.rawValue
                    if let port { onListening?(port) }
                    onChange?()
                case let .failed(error):
                    NSLog("Geppetto Helper: listener failed: \(error)")
                    listener.cancel()
                    guard self.listener === listener else { return }
                    self.listener = nil
                    if case .posix(.EADDRINUSE) = error, portIndex + 1 < options.ports.count {
                        portIndex += 1
                        update()
                        return
                    }
                    portIndex = 0
                    // Try again a little later, for example after a network change.
                    DispatchQueue.main.asyncAfter(deadline: .now() + 5) { [weak self] in self?.update() }
                default:
                    break
                }
            }
            listener.newConnectionHandler = { [weak self] connection in self?.accept(connection) }
            listener.start(queue: .main)
            self.listener = listener
        } catch {
            NSLog("Geppetto Helper: cannot listen: \(error)")
        }
    }

    private func accept(_ nwConnection: NWConnection) {
        let protocolState = ServerProtocol(state: state, pairing: pairing, services: services, info: info, updater: updater)
        protocolState.onPaired = { [weak self] _ in
            self?.update()
            self?.onChange?()
        }
        let connection = Connection(connection: nwConnection, protocolState: protocolState)
        let id = ObjectIdentifier(connection)
        connection.onClose = { [weak self] in
            guard let self else { return }
            connections[id] = nil
            if connections.values.allSatisfy({ !$0.protocolState.isSession }) { services.stopWatchingChanges() }
            onChange?()
        }
        connection.onSession = { [weak self] in
            self?.services.startWatchingChanges()
            self?.onChange?()
        }
        connections[id] = connection
        connection.start()
    }

    private func broadcast(_ name: String, _ data: JSON) {
        for connection in connections.values { connection.send(event: name, data: data) }
    }
}

/// One phone's TCP connection.
private final class Connection {
    let connection: NWConnection
    let protocolState: ServerProtocol
    var onClose: (() -> Void)?
    var onSession: (() -> Void)?
    private var decoder = FrameDecoder()
    private var closed = false
    private var wasSession = false

    init(connection: NWConnection, protocolState: ServerProtocol) {
        self.connection = connection
        self.protocolState = protocolState
    }

    func start() {
        connection.stateUpdateHandler = { [weak self] state in
            switch state {
            case .failed, .cancelled: self?.close()
            default: break
            }
        }
        connection.start(queue: .main)
        // A connection must finish its handshake quickly; this also stops a stalled pairing
        // attempt from blocking the pairing window.
        DispatchQueue.main.asyncAfter(deadline: .now() + 30) { [weak self] in
            guard let self, !protocolState.isSession else { return }
            close()
        }
        receive()
    }

    func send(event name: String, data: JSON) {
        guard !closed, let frame = protocolState.event(name, data: data) else { return }
        connection.send(content: Framing.encode(frame), completion: .contentProcessed { _ in })
    }

    func close() {
        guard !closed else { return }
        closed = true
        protocolState.closed()
        connection.cancel()
        onClose?()
    }

    private func receive() {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 1 << 16) { [weak self] data, _, isComplete, error in
            guard let self, !closed else { return }
            if let data, !data.isEmpty {
                decoder.append(data)
                do {
                    while let frame = try decoder.next() {
                        let output = protocolState.receive(frame)
                        for out in output.frames {
                            connection.send(content: Framing.encode(out), completion: .contentProcessed { _ in })
                        }
                        if protocolState.isSession && !wasSession {
                            wasSession = true
                            onSession?()
                        }
                        if output.close {
                            // Let the last frames go out before closing.
                            connection.send(content: nil, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { [weak self] _ in
                                self?.close()
                            })
                            return
                        }
                    }
                } catch {
                    close()
                    return
                }
            }
            if isComplete || error != nil {
                close()
                return
            }
            receive()
        }
    }
}
