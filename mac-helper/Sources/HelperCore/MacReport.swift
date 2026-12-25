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
            "Geppetto Helper: version \(version)",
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
        return shortened(withoutAccounts(output), limit: maxLog)
    }

    /// Screen Sharing logs who signed in, which can be anyone with an account on this Mac.
    static func withoutAccounts(_ log: String) -> String {
        log.replacingOccurrences(of: "User Name: .*? ::", with: "User Name: [user] ::", options: .regularExpression)
    }

    /// At most `limit` bytes of a log. The media engine writes most of it, up to 400 KiB in a minute. So the
    /// errors and what Screen Sharing itself says come first, and the newest of the rest fills what is left.
    static func shortened(_ log: String, limit: Int) -> String {
        guard log.utf8.count > limit else { return log }
        // An entry can have several lines. Only its first one starts with the time.
        var entries: [(text: String, weight: Weight)] = []
        for line in log.split(separator: "\n", omittingEmptySubsequences: false) {
            if line.range(of: #"^\d{4}-\d\d-\d\d "#, options: .regularExpression) != nil || entries.isEmpty {
                entries.append((String(line), weight(of: line)))
            } else {
                entries[entries.count - 1].text += "\n" + line
            }
        }
        var kept = Set<Int>()
        var room = limit
        for (weight, share) in [(Weight.error, limit / 2), (.own, limit / 2), (.rest, limit)] {
            var left = min(room, share)
            for index in entries.indices.reversed() where entries[index].weight == weight {
                let size = entries[index].text.utf8.count + 1
                guard size <= left else { break }
                left -= size
                room -= size
                kept.insert(index)
            }
        }
        return "(too long: less important lines are left out)\n" + entries.indices.filter(kept.contains).map { entries[$0].text }.joined(separator: "\n") + "\n"
    }

    private enum Weight { case error, own, rest }

    /// `own` is a line of Screen Sharing or the helper itself: those name no subsystem in brackets.
    private static func weight(of line: Substring) -> Weight {
        // Such as "2026-12-25 13:16:53.243 E  ScreensharingAgent[12269:30ef96] [com.apple.x:y] text".
        let parts = line.split(separator: " ", maxSplits: 4, omittingEmptySubsequences: true)
        guard parts.count == 5 else { return .rest }
        if parts[2] == "E" || parts[2] == "F" { return .error }
        return parts[3].hasPrefix("avconferenced") || ["[", "("].contains { parts[4].hasPrefix($0) } ? .rest : .own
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
