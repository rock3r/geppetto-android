// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class MessageTests: XCTestCase {
    func testEncodingIsCompactWithSortedKeys() throws {
        let data = try Message.encode(Message.request(id: 7, method: "displays.list"))
        XCTAssertEqual(String(decoding: data, as: UTF8.self), #"{"id":7,"method":"displays.list","params":{},"type":"request"}"#)
    }

    func testRoundTrip() throws {
        let event = Message.event("focus", data: ["focused": true, "frame": ["x": 10.5, "y": 20, "width": 300, "height": 22]])
        let decoded = try Message.decode(Message.encode(event))
        XCTAssertEqual(decoded["type"] as? String, "event")
        XCTAssertEqual(decoded["event"] as? String, "focus")
        let data = decoded["data"] as? JSON
        XCTAssertEqual(data?["focused"] as? Bool, true)
        XCTAssertEqual((data?["frame"] as? JSON)?["x"] as? Double, 10.5)
    }

    func testErrorsCarryCodeAndMessage() throws {
        let response = try Message.decode(Message.encode(Message.response(id: 3, error: .unsupported("no"))))
        let error = response["error"] as? JSON
        XCTAssertEqual(error?["code"] as? String, "unsupported")
        XCTAssertEqual(error?["message"] as? String, "no")
    }

    func testNonObjectsAreRefused() {
        XCTAssertThrowsError(try Message.decode(Data("[1,2]".utf8)))
        XCTAssertThrowsError(try Message.decode(Data("{".utf8)))
    }

    func testPropertyListValuesBecomeJSON() throws {
        let value = Message.jsonSafe(["a": Data([1, 2, 3]), "b": [true, 3, "x"], "c": Date(timeIntervalSince1970: 0)] as [String: Any])
        let decoded = try Message.decode(Message.encode(["v": value]))["v"] as? JSON
        XCTAssertEqual(decoded?["a"] as? String, "AQID")
        XCTAssertEqual(decoded?["c"] as? String, "1970-01-01T00:00:00Z")
    }

    func testBinaryFieldsAreBase64() throws {
        XCTAssertEqual(try Message.bytes(["k": "AQID"], "k"), [1, 2, 3])
        XCTAssertThrowsError(try Message.bytes(["k": "not base64!"], "k"))
        XCTAssertThrowsError(try Message.bytes([:], "k"))
    }
}
