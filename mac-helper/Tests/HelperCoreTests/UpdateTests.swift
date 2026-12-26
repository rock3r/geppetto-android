// SPDX-License-Identifier: Apache-2.0
import CryptoKit
@testable import HelperCore
import XCTest

private final class FakeUpdater: HelperUpdater {
    var installed: [Data] = []
    var folder: URL?
    func install(zip: URL) throws {
        folder = zip.deletingLastPathComponent()
        installed.append(try Data(contentsOf: zip))
    }
}

final class UpdateTests: XCTestCase {
    private var directory: URL!

    override func setUpWithError() throws {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDownWithError() throws { try FileManager.default.removeItem(at: directory) }

    private func session(_ updater: HelperUpdater?) throws -> (TestPhone, ServerProtocol, JSON) {
        let state = try HelperState(directory: directory.appendingPathComponent("state"))
        let pairing = PairingWindow()
        let info = HelperInfo(computerName: "Coso", userName: "seb", version: "0.1.0")
        func server() -> ServerProtocol { ServerProtocol(state: state, pairing: pairing, services: FakeServices(), info: info, updater: updater) }
        let phone = TestPhone()
        try phone.pair(server(), code: pairing.open())
        let connection = server()
        return (phone, connection, try phone.open(connection))
    }

    private func sha(_ data: Data) -> String { SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined() }

    private func code(_ reply: JSON) -> String? { (reply["error"] as? JSON)?["code"] as? String }

    func testAnUpdateArrivesInPieces() throws {
        let updater = FakeUpdater()
        let (phone, connection, hello) = try session(updater)
        XCTAssertTrue((hello["features"] as? [String] ?? []).contains("update"))
        let zip = Data((0..<100_000).map { UInt8(truncatingIfNeeded: $0 &* 31) })
        XCTAssertNil(code(try phone.request(connection, "update.begin", ["size": zip.count, "sha256": sha(zip)])))
        for offset in stride(from: 0, to: zip.count, by: 40_000) {
            let piece = Array(zip[offset..<min(offset + 40_000, zip.count)])
            XCTAssertNil(code(try phone.request(connection, "update.data", ["offset": offset, "data": Message.base64(piece)])))
        }
        XCTAssertNil(code(try phone.request(connection, "update.install")))
        XCTAssertEqual(updater.installed, [zip])
        XCTAssertFalse(FileManager.default.fileExists(atPath: try XCTUnwrap(updater.folder).path), "the zip is gone afterwards")
    }

    func testABadUpdateIsNotInstalled() throws {
        let updater = FakeUpdater()
        let (phone, connection, _) = try session(updater)
        let zip = Data([1, 2, 3, 4])
        XCTAssertEqual(code(try phone.request(connection, "update.install")), "update-refused", "nothing began")
        XCTAssertEqual(code(try phone.request(connection, "update.begin", ["size": UpdateReceiver.maxSize + 1, "sha256": ""])), "update-refused")
        // Incomplete.
        _ = try phone.request(connection, "update.begin", ["size": 4, "sha256": sha(zip)])
        _ = try phone.request(connection, "update.data", ["offset": 0, "data": Message.base64([1, 2])])
        XCTAssertEqual(code(try phone.request(connection, "update.install")), "update-refused")
        // Damaged.
        _ = try phone.request(connection, "update.begin", ["size": 4, "sha256": sha(zip)])
        _ = try phone.request(connection, "update.data", ["offset": 0, "data": Message.base64([1, 2, 3, 5])])
        XCTAssertEqual(code(try phone.request(connection, "update.install")), "update-refused")
        // Out of order, and more than announced.
        _ = try phone.request(connection, "update.begin", ["size": 4, "sha256": sha(zip)])
        XCTAssertEqual(code(try phone.request(connection, "update.data", ["offset": 1, "data": Message.base64([1])])), "update-refused")
        _ = try phone.request(connection, "update.begin", ["size": 4, "sha256": sha(zip)])
        XCTAssertEqual(code(try phone.request(connection, "update.data", ["offset": 0, "data": Message.base64([1, 2, 3, 4, 5])])), "update-refused")
        XCTAssertTrue(updater.installed.isEmpty)
    }

    func testAHelperThatCannotUpdateSaysSo() throws {
        let (phone, connection, hello) = try session(nil)
        XCTAssertFalse((hello["features"] as? [String] ?? []).contains("update"))
        XCTAssertEqual(code(try phone.request(connection, "update.begin", ["size": 4, "sha256": ""])), "unsupported")
    }

    func testVersionsCompareAsNumbers() throws {
        func v(_ text: String) throws -> AppVersion { try XCTUnwrap(AppVersion(text)) }
        XCTAssertLessThan(try v("0.1.9"), try v("0.1.10"))
        XCTAssertLessThan(try v("0.9.9"), try v("1.0.0"))
        XCTAssertEqual(try v("1.0"), try v("1.0.0"))
        for bad in ["", "1.", "1.a", "-1", "1.2.3.4.5", "1.2-beta"] { XCTAssertNil(AppVersion(bad), bad) }
    }

    /// Another developer's genuine app, and an app without a Developer ID, are both refused.
    func testOnlyAnAppFromTheSameDeveloperPasses() throws {
        let system = URL(fileURLWithPath: "/System/Applications/Calculator.app")
        XCTAssertThrowsError(try AppSignature.check(system, identifier: "com.apple.calculator", team: "PVDFPZ5D64"))
        let app = try fakeApp(version: "9.0.0")
        XCTAssertNil(AppSignature.team(of: app))
        XCTAssertThrowsError(try AppUpdater.check(app, team: "PVDFPZ5D64", newerThan: XCTUnwrap(AppVersion("0.1.0"))))
        XCTAssertThrowsError(try AppSignature.check(app, identifier: AppUpdater.identifier, team: "X\" or anchor apple or \"")) // no injection
        XCTAssertNil(AppUpdater(app: app) { _ in }, "an ad hoc copy has nothing to compare with")
    }

    /// Checks a real signed copy when GEPPETTO_SIGNED_HELPER names one.
    func testASignedHelper() throws {
        guard let path = ProcessInfo.processInfo.environment["GEPPETTO_SIGNED_HELPER"] else { throw XCTSkip("no signed helper given") }
        let app = directory.appendingPathComponent("Geppetto Helper.app")
        try FileManager.default.copyItem(atPath: path, toPath: app.path)
        let team = try XCTUnwrap(AppSignature.team(of: app))
        let version = try XCTUnwrap(AppSignature.version(of: app))
        let older = try XCTUnwrap(AppVersion("0.0.1"))
        try AppUpdater.check(app, team: team, newerThan: older)
        XCTAssertThrowsError(try AppUpdater.check(app, team: team, newerThan: version), "the same version")
        XCTAssertThrowsError(try AppUpdater.check(app, team: "AAAAAAAAAA", newerThan: older), "another team")
        XCTAssertNotNil(AppUpdater(app: app) { _ in })
        // One changed byte breaks the signature.
        let icon = app.appendingPathComponent("Contents/Resources/MenuBarIcon.svg")
        try Data("changed".utf8).write(to: icon)
        XCTAssertThrowsError(try AppUpdater.check(app, team: team, newerThan: older), "changed after signing")
    }

    /// Replaces a real signed copy with a newer one, when GEPPETTO_SIGNED_HELPER names the old app and
    /// GEPPETTO_NEWER_HELPER_ZIP the new one's zip.
    func testASignedHelperReplacesItself() throws {
        let environment = ProcessInfo.processInfo.environment
        guard let old = environment["GEPPETTO_SIGNED_HELPER"], let zip = environment["GEPPETTO_NEWER_HELPER_ZIP"] else { throw XCTSkip("no signed helpers given") }
        let app = directory.appendingPathComponent("Geppetto Helper.app")
        try FileManager.default.copyItem(atPath: old, toPath: app.path)
        let before = try XCTUnwrap(AppSignature.version(of: app))
        var started: URL?
        try XCTUnwrap(AppUpdater(app: app) { started = $0 }).install(zip: URL(fileURLWithPath: zip))
        XCTAssertEqual(started, app)
        XCTAssertGreaterThan(try XCTUnwrap(AppSignature.version(of: app)), before)
        try AppSignature.check(app, identifier: AppUpdater.identifier, team: XCTUnwrap(AppSignature.team(of: app)))
        // The same zip a second time is not newer.
        started = nil
        XCTAssertThrowsError(try XCTUnwrap(AppUpdater(app: app) { started = $0 }).install(zip: URL(fileURLWithPath: zip)))
        XCTAssertNil(started)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: directory.path), ["Geppetto Helper.app"], "nothing is left behind")
    }

    func testUnpackWantsExactlyOneApp() throws {
        let work = directory.appendingPathComponent("work")
        try FileManager.default.createDirectory(at: work, withIntermediateDirectories: true)
        let zip = directory.appendingPathComponent("a.zip")
        try ditto(["-c", "-k", "--keepParent", try fakeApp(version: "1.0").path, zip.path])
        XCTAssertEqual(try AppUpdater.unpack(zip, into: work).lastPathComponent, "Geppetto Helper.app")
        XCTAssertThrowsError(try AppUpdater.unpack(zip.appendingPathExtension("missing"), into: directory.appendingPathComponent("other")))
    }

    func testAnUpdateThatUnpacksToTooMuchIsRefused() throws {
        let app = try fakeApp(version: "1.0")
        try Data(count: 3 << 20).write(to: app.appendingPathComponent("Contents/zeros"))
        let zip = directory.appendingPathComponent("a.zip")
        try ditto(["-c", "-k", "--keepParent", app.path, zip.path])
        XCTAssertLessThan(try Data(contentsOf: zip).count, 100_000, "small on the way")
        for (index, limits) in [AppUpdater.Limits(bytes: 1 << 20), .init(items: 2), .init()].enumerated() {
            let work = directory.appendingPathComponent("work\(index)")
            try FileManager.default.createDirectory(at: work, withIntermediateDirectories: true)
            if index == 2 {
                XCTAssertNoThrow(try AppUpdater.unpack(zip, into: work, limits: limits))
            } else {
                XCTAssertThrowsError(try AppUpdater.unpack(zip, into: work, limits: limits))
            }
        }
    }

    private func fakeApp(version: String) throws -> URL {
        let app = directory.appendingPathComponent("Geppetto Helper.app")
        try FileManager.default.createDirectory(at: app.appendingPathComponent("Contents/MacOS"), withIntermediateDirectories: true)
        let info = ["CFBundleIdentifier": AppUpdater.identifier, "CFBundleShortVersionString": version, "CFBundleExecutable": "x"]
        try PropertyListSerialization.data(fromPropertyList: info, format: .xml, options: 0).write(to: app.appendingPathComponent("Contents/Info.plist"))
        try Data("#!/bin/sh\n".utf8).write(to: app.appendingPathComponent("Contents/MacOS/x"))
        return app
    }

    private func ditto(_ arguments: [String]) throws {
        let process = try Process.run(URL(fileURLWithPath: "/usr/bin/ditto"), arguments: arguments)
        process.waitUntilExit()
        XCTAssertEqual(process.terminationStatus, 0)
    }
}
