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

    func testALongLogKeepsWhatMatters() {
        let error = "2026-12-25 13:16:53.243 E  ScreensharingAgent[12269:30ef96] Bind error. Error Address already in use"
        let own = "2026-12-25 13:16:53.244 Df screensharingd[12268:30ef81] errorType 2 errorSubCode 0\n  a second line"
        let noise = (0..<500).map { "2026-12-25 13:17:0\($0 % 10).000 Df avconferenced[786:1] [com.apple.AVConference:ViceroyTrace] chatter \($0)" }
        let log = ([error, own] + noise).joined(separator: "\n")
        XCTAssertEqual(MacReport.shortened(log, limit: log.utf8.count), log)
        let short = MacReport.shortened(log, limit: 2000)
        XCTAssertTrue(short.contains(error + "\n" + own + "\n"), short)
        XCTAssertTrue(short.hasSuffix(noise[499] + "\n"))
        XCTAssertFalse(short.contains(noise[0]))
        XCTAssertLessThan(short.utf8.count, 2100)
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
