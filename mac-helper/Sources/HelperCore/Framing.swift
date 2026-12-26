// SPDX-License-Identifier: Apache-2.0
// Frames on the helper's TCP connection: a 32-bit big-endian length, then that many bytes.
import Foundation

public enum FrameError: Error, Equatable {
    /// A frame announced more bytes than a frame may hold.
    case tooLarge(Int)
}

public enum Framing {
    /// The largest payload a frame may carry, including the 16-byte tag of an encrypted frame.
    public static let maxPayload = 1 << 20
    /// The same for a connection that has not proved who it is. Its messages are short.
    public static let maxHandshakePayload = 1 << 14

    /// The payload with its length in front.
    public static func encode(_ payload: Data) -> Data {
        precondition(payload.count <= maxPayload, "frame too large")
        let length = UInt32(payload.count)
        var out = Data(capacity: payload.count + 4)
        out.append(contentsOf: [
            UInt8(truncatingIfNeeded: length >> 24),
            UInt8(truncatingIfNeeded: length >> 16),
            UInt8(truncatingIfNeeded: length >> 8),
            UInt8(truncatingIfNeeded: length),
        ])
        out.append(payload)
        return out
    }
}

/// Collects bytes as they arrive and cuts them into frames.
public struct FrameDecoder {
    private var buffer = [UInt8]()
    private var start = 0
    public var maxPayload: Int

    public init(maxPayload: Int = Framing.maxPayload) {
        self.maxPayload = maxPayload
    }

    public mutating func append(_ data: Data) {
        buffer.append(contentsOf: data)
    }

    /// The next whole frame's payload, or `nil` until enough bytes have arrived.
    /// Throws as soon as a length larger than `maxPayload` is seen.
    public mutating func next() throws -> Data? {
        let available = buffer.count - start
        guard available >= 4 else { return nil }
        let length = Int(buffer[start]) << 24 | Int(buffer[start + 1]) << 16 | Int(buffer[start + 2]) << 8 | Int(buffer[start + 3])
        if length > maxPayload { throw FrameError.tooLarge(length) }
        guard available >= 4 + length else { return nil }
        let payload = Data(buffer[(start + 4)..<(start + 4 + length)])
        start += 4 + length
        if start == buffer.count {
            buffer.removeAll(keepingCapacity: true)
            start = 0
        } else if start > 1 << 16 {
            buffer.removeFirst(start)
            start = 0
        }
        return payload
    }
}
