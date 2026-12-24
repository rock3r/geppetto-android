// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class NetworkAddressesTests: XCTestCase {
    func testKeepsWhatAPhoneCanReach() {
        XCTAssertEqual(NetworkAddresses.usable(interface: "en0", address: "192.168.1.20"), .init(address: "192.168.1.20", vpn: false))
        XCTAssertEqual(NetworkAddresses.usable(interface: "utun4", address: "100.64.0.7"), .init(address: "100.64.0.7", vpn: true))
        XCTAssertEqual(NetworkAddresses.usable(interface: "utun4", address: "fd7a:115c:a1e0::7"), .init(address: "fd7a:115c:a1e0::7", vpn: true))
    }

    func testLeavesOutWhatOnlyWorksHere() {
        XCTAssertNil(NetworkAddresses.usable(interface: "lo0", address: "127.0.0.1"))
        XCTAssertNil(NetworkAddresses.usable(interface: "en0", address: "169.254.10.1"))
        XCTAssertNil(NetworkAddresses.usable(interface: "en0", address: "fe80::1%en0"))
        XCTAssertNil(NetworkAddresses.usable(interface: "utun0", address: "fe80::1%utun0"))
        XCTAssertNil(NetworkAddresses.usable(interface: "bridge100", address: "192.168.64.1"), "a virtual machine's network")
        XCTAssertNil(NetworkAddresses.usable(interface: "en0", address: "2001:db8::5"), "changes too often")
    }

    func testThisMacsListIsClean() {
        let list = NetworkAddresses.list()
        XCTAssertLessThanOrEqual(list.count, NetworkAddresses.limit)
        XCTAssertEqual(Set(list).count, list.count)
        XCTAssertFalse(list.contains { $0.address.contains("%") || $0.address.hasPrefix("127.") })
    }
}
