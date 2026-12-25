// SPDX-License-Identifier: Apache-2.0
import XCTest
@testable import HelperCore

final class MacReportTests: XCTestCase {
    func testNamesOnlyKnownRemoteDesktopApps() {
        let processes = """
        /Applications/Secret Diary.app/Contents/MacOS/Diary
        /Applications/Jump Desktop Connect.app/Contents/MacOS/JumpConnect
        /usr/libexec/duetexpertd
        /System/Library/PrivateFrameworks/CoreParsec.framework/parsecd
        /System/Applications/Utilities/Screen Sharing.app/Contents/MacOS/Screen Sharing
        """
        XCTAssertEqual(MacReport.remoteDesktopApps(in: processes), ["Jump Desktop", "Screen Sharing.app"])
    }

    func testHidesWhoSignedIn() {
        XCTAssertEqual(
            MacReport.withoutAccounts("Authentication: SUCCEEDED :: User Name: ada :: Viewer Address: 10.0.0.2 :: Type: RSA-SRP"),
            "Authentication: SUCCEEDED :: User Name: [user] :: Viewer Address: 10.0.0.2 :: Type: RSA-SRP"
        )
    }

    func testKeepsTheNewestLines() {
        XCTAssertEqual(MacReport.newest("a\nb\n", limit: 10), "a\nb\n")
        XCTAssertEqual(MacReport.newest("first\nsecond\nthird\n", limit: 9), "(older lines are left out)\nthird\n")
    }

    func testAToolThatFailsOrHangsHasNoOutput() {
        XCTAssertEqual(MacReport.run("/bin/echo", ["hi"]).output, "hi\n")
        XCTAssertNil(MacReport.run("/usr/bin/false", []).output)
        XCTAssertNil(MacReport.run("/bin/sleep", ["5"], limit: 0.2).output)
        XCTAssertNil(MacReport.run("/no/such/tool", []).output)
    }

    func testAboutHoldsNoDisplayName() {
        let about = MacReport.about(displays: ["displays": [["name": "Seb's screen", "pixelWidth": 100, "pixelHeight": 50, "scale": 2, "main": true]]], version: "1.2.3")
        XCTAssertTrue(about.contains("100 × 50 at 2x main"), about)
        XCTAssertFalse(about.contains("Seb's"))
    }
}
