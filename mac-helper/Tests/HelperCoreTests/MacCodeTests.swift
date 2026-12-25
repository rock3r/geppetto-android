// SPDX-License-Identifier: Apache-2.0
import CoreImage
import XCTest
@testable import HelperCore

final class MacCodeTests: XCTestCase {
    private let info = HelperInfo(computerName: "Séb’s Mac", userName: "ada", version: "1.2.3", model: "Mac13,1")

    private func addresses(_ local: Int, _ vpn: Int) -> [NetworkAddresses.Address] {
        (0..<vpn).map { .init(address: "fd7a:115c:a1e0:ab12:4843:cd96:6265:\(1000 + $0)", vpn: true) }
            + (0..<local).map { .init(address: "192.168.100.\($0)", vpn: false) }
    }

    func testTheLongestCodeCanBeScanned() throws {
        let text = try XCTUnwrap(MacCode.text(info: info, helperID: String(repeating: "f", count: 64), pairingCode: "271828", addresses: addresses(9, 9)))
        let image = try XCTUnwrap(MacCode.image(text, size: 440))
        XCTAssertGreaterThanOrEqual(image.width, 440)
        let detector = try XCTUnwrap(CIDetector(ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]))
        let found = detector.features(in: CIImage(cgImage: image)).compactMap { ($0 as? CIQRCodeFeature)?.messageString }
        XCTAssertEqual(found, [text])
    }

    func testKeepsBothKindsOfAddresses() throws {
        func kinds(_ local: Int, _ vpn: Int) throws -> [Bool] {
            let text = try XCTUnwrap(MacCode.text(info: info, helperID: "id", pairingCode: "271828", addresses: addresses(local, vpn)))
            let code = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(text.utf8)) as? JSON)
            return try XCTUnwrap(code["addresses"] as? [JSON]).compactMap { $0["vpn"] as? Bool }
        }
        XCTAssertEqual(try kinds(9, 9), [false, false, false, true, true, true])
        XCTAssertEqual(try kinds(9, 1), [false, false, false, false, false, true])
        XCTAssertEqual(try kinds(0, 0), [])
    }
}
