// SPDX-License-Identifier: Apache-2.0
// The Mac's side of a problem report, which the user reads on the phone before sending it.
import Foundation

/// Two texts: what this Mac is and runs, and what macOS wrote about Screen Sharing lately.
public enum MacReport {
    /// Slow (a second or more), so call it away from the main thread. `displays` comes from `MacServices`.
    public static func collect(displays: JSON, version: String) -> JSON {
        ["about": about(displays: displays, version: version), "log": screenSharingLog()]
    }

    static func about(displays: JSON, version: String) -> String {
        let system = ProcessInfo.processInfo
        let clock = DateFormatter()
        clock.locale = Locale(identifier: "en_US_POSIX")
        clock.dateFormat = "yyyy-MM-dd HH:mm:ss xxx"
        var lines = [
            "Geppetto Helper: \(version)",
            "macOS: \(system.operatingSystemVersionString)",
            "Model: \(HelperInfo.macModel)",
            "The Mac's clock: \(clock.string(from: Date()))",
            "Running for: \(Int(system.systemUptime / 3600)) hours",
            "", "Displays:",
        ]
        // Not the names: people rename displays.
        for display in displays["displays"] as? [JSON] ?? [] {
            let kinds = ["main", "builtIn", "virtual"].filter { display[$0] as? Bool == true }
            lines.append("  \(display["pixelWidth"] ?? "?") × \(display["pixelHeight"] ?? "?") at \(display["scale"] ?? "?")x \(kinds.joined(separator: ", "))")
        }
        lines += ["", "Other remote desktop apps that run now:"]
        if let output = run("/bin/ps", ["-axo", "comm="]).output {
            let apps = remoteDesktopApps(in: output)
            lines += apps.isEmpty ? ["  none that Geppetto knows"] : apps.map { "  \($0)" }
        } else {
            lines.append("  could not be read")
        }
        return lines.joined(separator: "\n") + "\n"
    }

    /// Only the names on this list are reported. What else runs on the Mac is nobody's business.
    static let knownApps = [
        "Jump Desktop", "TeamViewer", "AnyDesk", "RustDesk", "Splashtop", "Parsec", "Chrome Remote Desktop", "remoting_me2me_host",
        "RealVNC", "VNC Server", "vncserver", "Screens Connect", "LogMeIn", "NoMachine", "nxserver", "Sunshine", "Luna Display", "Duet Display",
        "Screen Sharing.app",
    ]

    static func remoteDesktopApps(in processes: String) -> [String] {
        let paths = processes.split(separator: "\n").filter { path in
            // macOS has a "parsecd" of its own, which searches.
            !["/System/", "/usr/"].contains { path.hasPrefix($0) } || path.contains("Screen Sharing.app/")
        }
        return knownApps.filter { app in paths.contains { $0.localizedCaseInsensitiveContains(app) } }
    }

    static let maxLog = 400 * 1024

    private static func screenSharingLog() -> String {
        let processes = ["screensharingd", "ScreensharingAgent", "SSFileCopyReceiver", "SSFileCopySender", "avconferenced", "GeppettoHelper"]
        let names = processes.map { "\"\($0)\"" }.joined(separator: ", ")
        // The helper runs system frameworks that write a lot. Only its own lines are of use.
        let result = run("/usr/bin/log", [
            "show", "--last", "20m", "--style", "compact",
            "--predicate", "process IN {\(names)} AND (process != \"GeppettoHelper\" OR composedMessage BEGINSWITH \"Geppetto Helper:\") AND NOT subsystem IN {\"com.apple.CoreAnalytics\", \"com.apple.xpc\"} AND NOT composedMessage CONTAINS \"SCWindow initWithDict\"",
        ])
        guard let output = result.output else {
            return "The Mac's system log could not be read. macOS shows it only to administrators.\n\(result.problem)\n"
        }
        return newest(withoutAccounts(output), limit: maxLog)
    }

    /// Screen Sharing logs who signed in, which can be anyone with an account on this Mac.
    static func withoutAccounts(_ log: String) -> String {
        log.replacingOccurrences(of: "User Name: .*? ::", with: "User Name: [user] ::", options: .regularExpression)
    }

    /// The end of `text`, from the start of a line.
    static func newest(_ text: String, limit: Int) -> String {
        guard text.utf8.count > limit else { return text }
        let end = String(decoding: text.utf8.suffix(limit), as: UTF8.self)
        return "(older lines are left out)\n" + end.drop { $0 != "\n" }.dropFirst()
    }

    /// Runs a tool of macOS. `output` is `nil` if it failed or took too long.
    static func run(_ tool: String, _ arguments: [String], limit: TimeInterval = 20) -> (output: String?, problem: String) {
        let process = Process()
        process.executableURL = URL(fileURLWithPath: tool)
        process.arguments = arguments
        let output = Pipe(), errors = Pipe()
        process.standardOutput = output
        process.standardError = errors
        do { try process.run() } catch { return (nil, "\(error)") }
        let stop = DispatchWorkItem { process.terminate() }
        DispatchQueue.global().asyncAfter(deadline: .now() + limit, execute: stop)
        // Both at the same time: a full pipe would stop the tool.
        var problem = Data()
        let reading = DispatchGroup()
        DispatchQueue.global().async(group: reading) { problem = errors.fileHandleForReading.readDataToEndOfFile() }
        let text = output.fileHandleForReading.readDataToEndOfFile()
        reading.wait()
        process.waitUntilExit()
        stop.cancel()
        if process.terminationReason == .uncaughtSignal { return (nil, "It took too long.") }
        guard process.terminationStatus == 0 else { return (nil, String(decoding: problem.prefix(500), as: UTF8.self)) }
        return (String(decoding: text, as: UTF8.self), "")
    }
}
