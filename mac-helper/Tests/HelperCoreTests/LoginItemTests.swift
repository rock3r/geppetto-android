// SPDX-License-Identifier: Apache-2.0
import XCTest
@testable import HelperCore

final class LoginItemTests: XCTestCase {
    private struct Refused: LocalizedError { var errorDescription: String? { "Not permitted." } }

    func testStates() {
        XCTAssertEqual(LoginItem.state(of: .enabled), .on)
        XCTAssertEqual(LoginItem.state(of: .requiresApproval), .blocked)
        XCTAssertEqual(LoginItem.state(of: .notRegistered), .off)
        XCTAssertEqual(LoginItem.state(of: .notFound), .off)
    }

    func testAChangeThatHappenedIsNoProblem() {
        XCTAssertNil(LoginItem.problem(wanted: true, got: .on, error: Refused()))
        XCTAssertNil(LoginItem.problem(wanted: false, got: .off, error: nil))
    }

    func testAChangeThatDidNotHappenIsNeverSilent() {
        XCTAssertEqual(LoginItem.problem(wanted: true, got: .off, error: Refused()), "macOS did not add the login item. Not permitted.")
        XCTAssertEqual(LoginItem.problem(wanted: true, got: .off, error: nil), "macOS did not add the login item.")
        XCTAssertEqual(LoginItem.problem(wanted: false, got: .on, error: nil), "macOS did not remove the login item.")
    }
}
