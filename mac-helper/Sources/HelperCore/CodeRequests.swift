// SPDX-License-Identifier: Apache-2.0
// A phone's request to show a pairing code. See docs/HELPER.md, "Asking for a code".
import Foundation

/// Watches a folder of the helper for requests. Geppetto puts them there with the file copy of its
/// signed-in session, so a request proves what a message to the helper's port could not: that it comes
/// from someone who can use this account. A request holds no secret and only makes the code show.
public final class CodeRequests {
    public static let folderName = "Requests"
    private static let maxSize = 1024
    /// macOS makes the file first and fills it a moment later.
    private static let looks = 20
    private static let pause: TimeInterval = 0.25

    private let folder: URL
    private let onRequest: () -> Void
    private var source: DispatchSourceFileSystemObject?
    private var looksLeft = 0
    private var timer: Timer?

    /// `directory` is the folder of the helper's state, which only the user can open.
    public init(directory: URL, onRequest: @escaping () -> Void) {
        folder = directory.appendingPathComponent(CodeRequests.folderName, isDirectory: true)
        self.onRequest = onRequest
    }

    deinit { stop() }

    /// Starts on the main queue. Drops requests from before: their phone has stopped waiting.
    public func start() throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        for file in files() { try? FileManager.default.removeItem(at: file) }
        let descriptor = open(folder.path, O_EVTONLY | O_DIRECTORY | O_NOFOLLOW)
        guard descriptor >= 0 else { throw POSIXError(POSIXErrorCode(rawValue: errno) ?? .EIO) }
        let source = DispatchSource.makeFileSystemObjectSource(fileDescriptor: descriptor, eventMask: .write, queue: .main)
        source.setEventHandler { [weak self] in
            self?.looksLeft = CodeRequests.looks
            self?.look()
        }
        source.setCancelHandler { close(descriptor) }
        source.resume()
        self.source = source
    }

    public func stop() {
        source?.cancel()
        source = nil
        timer?.invalidate()
        timer = nil
    }

    private func look() {
        timer?.invalidate()
        timer = nil
        let waiting = files()
        let requests = waiting.filter(isRequest)
        for file in requests { try? FileManager.default.removeItem(at: file) }
        if !requests.isEmpty { onRequest() }
        guard waiting.count > requests.count else { return }
        looksLeft -= 1
        if looksLeft > 0 {
            timer = Timer.scheduledTimer(withTimeInterval: CodeRequests.pause, repeats: false) { [weak self] _ in self?.look() }
        }
    }

    /// The regular files in the folder. Links and folders are nobody's request.
    private func files() -> [URL] {
        let all = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.isRegularFileKey])) ?? []
        return all.filter { (try? $0.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) == true }
    }

    private func isRequest(_ file: URL) -> Bool {
        guard let size = try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 0, size <= CodeRequests.maxSize,
              let data = try? Data(contentsOf: file), let message = try? Message.decode(data) else { return false }
        return message["type"] as? String == "show-code"
    }
}
