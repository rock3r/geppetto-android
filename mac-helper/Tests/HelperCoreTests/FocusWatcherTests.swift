// SPDX-License-Identifier: Apache-2.0
import ApplicationServices
@testable import HelperCore
import XCTest

final class FocusWatcherTests: XCTestCase {
    func testAFieldThatDoesNotSayWhatItIsMayBeForAPassword() {
        XCTAssertTrue(FocusWatcher.isSecure(subrole: "AXSecureTextField", answer: .success))
        XCTAssertTrue(FocusWatcher.isSecure(subrole: nil, answer: .cannotComplete))
        XCTAssertFalse(FocusWatcher.isSecure(subrole: "AXSearchField", answer: .success))
        XCTAssertFalse(FocusWatcher.isSecure(subrole: nil, answer: .noValue))
        XCTAssertFalse(FocusWatcher.isSecure(subrole: nil, answer: .attributeUnsupported))
    }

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

    func testOnlyChromiumBrowsersCountAsThem() {
        XCTAssertTrue(FocusWatcher.isChromiumBrowser("com.google.Chrome"))
        XCTAssertFalse(FocusWatcher.isChromiumBrowser("com.apple.Safari"))
        XCTAssertFalse(FocusWatcher.isChromiumBrowser(nil))
    }
}
