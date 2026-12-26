// SPDX-License-Identifier: Apache-2.0
#if DEBUG
import AppKit
import HelperCore

/// Development mode, only in debug builds: the installed app has the Accessibility permission, and no
/// other program may start it with a pairing code of its choice. No menu bar, no Bonjour, no login item and no Accessibility prompt. Listens on
/// 127.0.0.1 only, with a pairing window open from the start.
///
///     GeppettoHelper --headless --state-dir DIR [--port N] [--pair-code 123456] [--on-request] [--exit-after SECONDS]
///
/// With `--on-request` the pairing window opens when a request arrives in DIR/Requests, and not before.
///
/// Prints `LISTENING <port>` on standard output when ready, and `SCAN <text>` with what the QR code would hold. Exits when standard input closes, so a
/// test that starts it keeps it alive only as long as the test runs.
enum Headless {
    static func run(_ arguments: [String]) {
        func value(_ flag: String) -> String? {
            guard let index = arguments.firstIndex(of: flag), index + 1 < arguments.count else { return nil }
            return arguments[index + 1]
        }
        guard let directory = value("--state-dir") else {
            FileHandle.standardError.write("--headless needs --state-dir DIR\n".data(using: .utf8)!)
            exit(2)
        }
        let code = value("--pair-code")
        if let code, code.count != 6 || !code.allSatisfy(\.isASCIIDigit) {
            FileHandle.standardError.write("--pair-code must be six digits\n".data(using: .utf8)!)
            exit(2)
        }
        let state: HelperState
        do {
            state = try HelperState(directory: URL(fileURLWithPath: directory, isDirectory: true))
        } catch {
            FileHandle.standardError.write("cannot open state: \(error)\n".data(using: .utf8)!)
            exit(1)
        }
        _ = NSApplication.shared // NSScreen needs the shared application.
        let services = MacServices(mayPrompt: false)
        let info = HelperInfo(computerName: Host.current().localizedName ?? "Mac", userName: NSUserName(), version: HelperInfo.bundleVersion, takesCodeRequests: true)
        let server = HelperServer(
            state: state,
            services: services,
            info: info,
            options: .init(ports: [UInt16(value("--port") ?? "0") ?? 0], loopbackOnly: true, advertise: false)
        )
        server.onListening = { [weak server] port in
            print("LISTENING \(port)")
            if let code = server?.pairing.code, let text = MacCode.text(info: info, helperID: state.helperID, pairingCode: code) { print("SCAN \(text)") }
            fflush(stdout)
        }
        let requests = CodeRequests(directory: URL(fileURLWithPath: directory, isDirectory: true)) { [weak server] in
            print("REQUEST")
            fflush(stdout)
            if server?.pairing.isOpen == false { server?.pairing.open(fixedCode: code) }
        }
        do { try requests.start() } catch { print("NO REQUESTS \(error)") }
        if !arguments.contains("--on-request") {
            server.pairing.open(fixedCode: code, lifetime: 24 * 3600)
            if code == nil { print("CODE \(server.pairing.code ?? "")") }
        }
        server.update()

        // Quit when standard input closes.
        DispatchQueue.global().async {
            while let _ = readLine() {}
            DispatchQueue.main.async { exit(0) }
        }
        if let seconds = value("--exit-after").flatMap(Double.init) {
            DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { exit(0) }
        }
        withExtendedLifetime((server, requests)) { RunLoop.main.run() }
    }
}

private extension Character {
    var isASCIIDigit: Bool { isASCII && isNumber }
}
#endif
