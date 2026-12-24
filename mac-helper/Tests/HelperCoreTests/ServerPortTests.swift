// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class ServerPortTests: XCTestCase {
    /// Two signed-in users each run a helper: the second one takes the next port, and a restarted
    /// one gets its port back.
    func testASecondHelperTakesTheNextPort() throws {
        // Not the real ports: a helper may be running on this Mac.
        let ports: [UInt16] = [43881, 43882, 0]
        let first = try helper(ports)
        XCTAssertEqual(listen(first), 43881)
        let second = try helper(ports)
        XCTAssertEqual(listen(second), 43882)
        first.stop()
        RunLoop.main.run(until: Date().addingTimeInterval(0.5))
        let third = try helper(ports)
        XCTAssertEqual(listen(third), 43881)
        second.stop()
        third.stop()
    }

    private func helper(_ ports: [UInt16]) throws -> HelperServer {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: directory) }
        return HelperServer(
            state: try HelperState(directory: directory), services: MacServices(mayPrompt: false),
            info: HelperInfo(computerName: "Test", userName: "test", version: "0"),
            options: .init(ports: ports, loopbackOnly: true, advertise: false)
        )
    }

    private func listen(_ server: HelperServer) -> UInt16? {
        let ready = expectation(description: "listening")
        var port: UInt16?
        server.onListening = { port = $0; ready.fulfill() }
        server.pairing.open()
        wait(for: [ready], timeout: 5)
        return port
    }
}
