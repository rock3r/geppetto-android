// SPDX-License-Identifier: Apache-2.0
@testable import HelperCore
import XCTest

final class FramingTests: XCTestCase {
    func testEncodePutsBigEndianLengthFirst() {
        XCTAssertEqual(Array(Framing.encode(Data([0xAA, 0xBB, 0xCC]))), [0, 0, 0, 3, 0xAA, 0xBB, 0xCC])
        XCTAssertEqual(Array(Framing.encode(Data())), [0, 0, 0, 0])
    }

    func testDecoderWaitsForWholeFrames() throws {
        var decoder = FrameDecoder()
        let bytes = Framing.encode(Data("hello".utf8)) + Framing.encode(Data("world!".utf8))
        decoder.append(bytes.prefix(2))
        XCTAssertNil(try decoder.next())
        decoder.append(bytes[2..<7])
        XCTAssertNil(try decoder.next())
        decoder.append(bytes[7...])
        XCTAssertEqual(try decoder.next(), Data("hello".utf8))
        XCTAssertEqual(try decoder.next(), Data("world!".utf8))
        XCTAssertNil(try decoder.next())
    }

    func testDecoderAcceptsEmptyFrames() throws {
        var decoder = FrameDecoder()
        decoder.append(Framing.encode(Data()))
        XCTAssertEqual(try decoder.next(), Data())
    }

    func testDecoderRefusesOversizedLengthBeforeTheBytesArrive() {
        var decoder = FrameDecoder(maxPayload: 10)
        decoder.append(Data([0, 0, 0, 11]))
        XCTAssertThrowsError(try decoder.next()) { XCTAssertEqual($0 as? FrameError, .tooLarge(11)) }
    }

    func testManySmallFrames() throws {
        var decoder = FrameDecoder()
        var all = Data()
        for i in 0..<5000 { all += Framing.encode(Data([UInt8(i & 0xff)])) }
        decoder.append(all)
        for i in 0..<5000 { XCTAssertEqual(try decoder.next(), Data([UInt8(i & 0xff)])) }
        XCTAssertNil(try decoder.next())
    }
}
