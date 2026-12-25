// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class AppPlaceTests: XCTestCase {
    private let applications = URL(fileURLWithPath: "/Applications", isDirectory: true)

    private func step(_ path: String, sameBuild: [String] = []) -> AppPlace.Step {
        AppPlace.step(running: URL(fileURLWithPath: path), applications: applications) { sameBuild.contains($0.path) }
    }

    func testRunsFromApplications() {
        XCTAssertEqual(step("/Applications/Geppetto Helper.app"), .stay)
        XCTAssertEqual(step("/Applications/My Helper.app"), .stay, "the user's own name")
        XCTAssertEqual(step("/Users/ada/src/.build/debug/GeppettoHelper"), .stay, "the bare program")
    }

    func testANumberedCopyTakesThePlaceOfTheOther() {
        XCTAssertEqual(step("/Applications/Geppetto Helper 2.app"), .takePlace)
        XCTAssertEqual(step("/Applications/Geppetto Helper 13.app"), .takePlace)
        XCTAssertEqual(step("/Applications/Geppetto Helper old.app"), .stay)
    }

    func testAsksFromElsewhere() {
        XCTAssertEqual(step("/Users/ada/Downloads/Geppetto Helper.app"), .askToMove)
        XCTAssertEqual(step("/Users/ada/Downloads/Geppetto Helper 2.app"), .askToMove)
        XCTAssertEqual(step("/Users/ada/Applications/Geppetto Helper.app"), .askToMove)
    }

    func testAHiddenCopyOpensItsOriginalOnlyIfThatIsTheSameBuild() {
        let hidden = "/private/var/folders/xx/T/AppTranslocation/1234/d/Geppetto Helper 2.app"
        let original = "/Applications/Geppetto Helper 2.app"
        XCTAssertEqual(step(hidden, sameBuild: [original]), .openOriginal(URL(fileURLWithPath: original, isDirectory: true)))
        XCTAssertEqual(step(hidden, sameBuild: ["/Applications/Geppetto Helper.app"]), .askToMove)
        XCTAssertEqual(step(hidden), .askToMove)
    }

    func testTheSameBuildIsIntactAndHasTheSameSignature() throws {
        // Two system apps, which are signed and always there.
        let calculator = URL(fileURLWithPath: "/System/Applications/Calculator.app")
        let chess = URL(fileURLWithPath: "/System/Applications/Chess.app")
        XCTAssertTrue(AppSignature.isIntact(calculator))
        XCTAssertNotNil(AppSignature.buildID(of: calculator))
        XCTAssertNotEqual(AppSignature.buildID(of: calculator), AppSignature.buildID(of: chess))
        // Part of an app, as after a connection that dropped during the copy.
        let part = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".app")
        defer { try? FileManager.default.removeItem(at: part) }
        try FileManager.default.createDirectory(at: part.appendingPathComponent("Contents"), withIntermediateDirectories: true)
        try FileManager.default.copyItem(at: calculator.appendingPathComponent("Contents/Info.plist"), to: part.appendingPathComponent("Contents/Info.plist"))
        XCTAssertFalse(AppSignature.isIntact(part))
    }
}
