// SPDX-License-Identifier: Apache-2.0
import XCTest
@testable import HelperCore

final class AccessibilityTests: XCTestCase {
    /// The names are looked up at run time, so the compiler cannot notice a wrong one.
    func testFindsTheConstantsForAllApps() throws {
        try XCTSkipUnless(Accessibility.isPerApp, "needs macOS 27.3")
        XCTAssertNotNil(Accessibility.constant("kAXTrustedCheckOptionTargetBundleIdentifier"))
        XCTAssertNotNil(Accessibility.constant("kAXTrustedCheckTargetAllApplications"))
    }

    func testAMissingConstantIsNotAnError() {
        XCTAssertNil(Accessibility.constant("kGeppettoNoSuchConstant"))
    }
}
