// swift-tools-version: 6.0
// SPDX-License-Identifier: Apache-2.0
import PackageDescription

let package = Package(
    name: "GeppettoHelper",
    platforms: [.macOS(.v13)],
    products: [
        .executable(name: "GeppettoHelper", targets: ["GeppettoHelper"]),
    ],
    targets: [
        // Protocol, crypto and the Mac facts. No UI.
        // Optimized even in debug builds: SRP's 2048-bit arithmetic is about 100 times slower without it.
        .target(name: "HelperCore", swiftSettings: [.unsafeFlags(["-O"], .when(configuration: .debug))]),
        // The menu bar app, and a headless mode for development and tests.
        .executableTarget(name: "GeppettoHelper", dependencies: ["HelperCore"]),
        .testTarget(name: "HelperCoreTests", dependencies: ["HelperCore"]),
    ],
    swiftLanguageModes: [.v5]
)
