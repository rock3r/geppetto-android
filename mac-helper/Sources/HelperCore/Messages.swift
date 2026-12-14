// SPDX-License-Identifier: Apache-2.0
// The helper's JSON messages. One JSON object per frame. Binary values are standard Base64.
import Foundation

public typealias JSON = [String: Any]

/// An error the helper reports to the phone: a stable code and a sentence for logs.
public struct HelperError: Error, Equatable {
    public let code: String
    public let message: String

    public init(_ code: String, _ message: String) {
        self.code = code
        self.message = message
    }

    public static func unsupported(_ message: String) -> HelperError { HelperError("unsupported", message) }
}

public enum Message {
    public static let protocolVersion = 1

    public static func encode(_ object: JSON) throws -> Data {
        try JSONSerialization.data(withJSONObject: object, options: [.sortedKeys])
    }

    public static func decode(_ data: Data) throws -> JSON {
        guard let object = try JSONSerialization.jsonObject(with: data) as? JSON else {
            throw HelperError("malformed", "a message must be a JSON object")
        }
        return object
    }

    public static func hello(features: [String], extra: JSON = [:]) -> JSON {
        var out: JSON = ["type": "hello", "version": protocolVersion, "features": features]
        out.merge(extra) { a, _ in a }
        return out
    }

    public static func request(id: Int, method: String, params: JSON = [:]) -> JSON {
        ["type": "request", "id": id, "method": method, "params": params]
    }

    public static func response(id: Int, result: JSON) -> JSON {
        ["type": "response", "id": id, "result": result]
    }

    public static func response(id: Int, error: HelperError) -> JSON {
        ["type": "response", "id": id, "error": ["code": error.code, "message": error.message]]
    }

    public static func event(_ name: String, data: JSON = [:]) -> JSON {
        ["type": "event", "event": name, "data": data]
    }

    /// A plain-text error before the connection is encrypted. The helper closes the connection after it.
    public static func error(_ error: HelperError, extra: JSON = [:]) -> JSON {
        var out: JSON = ["type": "error", "code": error.code, "message": error.message]
        out.merge(extra) { a, _ in a }
        return out
    }

    public static func base64(_ bytes: [UInt8]) -> String { Data(bytes).base64EncodedString() }

    public static func bytes(_ object: JSON, _ key: String) throws -> [UInt8] {
        guard let text = object[key] as? String, let data = Data(base64Encoded: text) else {
            throw HelperError("malformed", "missing or invalid \(key)")
        }
        return Array(data)
    }

    /// Makes a property-list value safe for JSON: data becomes Base64, dates become ISO 8601 text.
    public static func jsonSafe(_ value: Any) -> Any {
        switch value {
        case let dictionary as [String: Any]:
            return dictionary.mapValues(jsonSafe)
        case let array as [Any]:
            return array.map(jsonSafe)
        case let data as Data:
            return data.base64EncodedString()
        case let date as Date:
            return ISO8601DateFormatter().string(from: date)
        case is NSNumber, is String:
            return value
        default:
            return String(describing: value)
        }
    }
}
