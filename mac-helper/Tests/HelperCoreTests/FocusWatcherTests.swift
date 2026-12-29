// SPDX-License-Identifier: Apache-2.0
import XCTest
@testable import HelperCore

final class FocusWatcherTests: XCTestCase {
    func testAnElectronAppIsKnownByItsPackedCode() throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let resources = folder.appendingPathComponent("Contents/Resources")
        try FileManager.default.createDirectory(at: resources, withIntermediateDirectories: true)
        XCTAssertFalse(FocusWatcher.isElectron(folder))
        try Data().write(to: resources.appendingPathComponent("app.asar"))
        XCTAssertTrue(FocusWatcher.isElectron(folder))
        XCTAssertFalse(FocusWatcher.isElectron(nil))
    }
}
