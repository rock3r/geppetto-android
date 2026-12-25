// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class CodeRequestsTests: XCTestCase {
    private var directory: URL!
    private var folder: URL { directory.appendingPathComponent(CodeRequests.folderName) }
    private var asked = 0
    private var requests: CodeRequests!
    private let request = Data(#"{"type":"show-code","version":1}"#.utf8)

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        requests = CodeRequests(directory: directory) { [weak self] in self?.asked += 1 }
    }

    override func tearDown() {
        requests.stop()
        try? FileManager.default.removeItem(at: directory)
    }

    private func wait(_ seconds: TimeInterval = 0.6) { RunLoop.main.run(until: Date().addingTimeInterval(seconds)) }
    private func left() throws -> [String] { try FileManager.default.contentsOfDirectory(atPath: folder.path) }

    func testEachRequestCountsOnceAndIsRemoved() throws {
        try requests.start()
        try request.write(to: folder.appendingPathComponent("show-code"))
        wait()
        XCTAssertEqual(asked, 1)
        XCTAssertEqual(try left(), [])
        // The Mac may give a second copy another name.
        try request.write(to: folder.appendingPathComponent("show-code 2"))
        wait()
        XCTAssertEqual(asked, 2)
    }

    func testARequestThatArrivesInPiecesIsReadWhenItIsComplete() throws {
        try requests.start()
        let file = folder.appendingPathComponent("show-code")
        FileManager.default.createFile(atPath: file.path, contents: nil)
        wait(0.4)
        XCTAssertEqual(asked, 0)
        let handle = try FileHandle(forWritingTo: file)
        try handle.write(contentsOf: request)
        try handle.close()
        wait()
        XCTAssertEqual(asked, 1)
    }

    func testOldRequestsAndOtherThingsDoNotCount() throws {
        try request.write(to: folder.appendingPathComponent("old"))
        try requests.start()
        wait()
        XCTAssertEqual(asked, 0)
        XCTAssertEqual(try left(), [])

        let outside = directory.appendingPathComponent("outside")
        try request.write(to: outside)
        try FileManager.default.createSymbolicLink(at: folder.appendingPathComponent("link"), withDestinationURL: outside)
        try FileManager.default.createDirectory(at: folder.appendingPathComponent("folder"), withIntermediateDirectories: false)
        try Data(#"{"type":"other"}"#.utf8).write(to: folder.appendingPathComponent("other"))
        try Data(repeating: 32, count: 4096).write(to: folder.appendingPathComponent("large"))
        wait()
        XCTAssertEqual(asked, 0)
        XCTAssertTrue(FileManager.default.fileExists(atPath: outside.path))
    }
}
