# Provenance

One row per file ported from Marionette (upstream commit 854290c). All upstream files listed are Apache-2.0.

| Kotlin file | Upstream file | Notes |
|---|---|---|
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/wire/Wire.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Wire.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/wire/WireTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/WireTests.swift | keyboard-source test moves to the parser tests |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/Handshake.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Handshake.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/SessionSelect.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/SessionSelect.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/ServerMessages.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ServerMessages.swift | drag, drop and file-transfer messages are stepped over as `ServerNotice.Skipped`; their decoders (FileTransfer.swift) are not ported |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/ClientMessages.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ClientMessages.swift | all messages ported |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/DisplayLayout.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/DisplayLayout.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/Compression.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Compression.swift | java.util.zip instead of zlib; `inflate(_:expecting:)` is `inflateExactly` |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/CursorCache.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/CursorCache.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/input/Keysyms.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Keysyms.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/core/X11Keysym.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/X11Keysym.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/core/Input.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Input.swift | KeyCode, KeyModifiers, KeyEvent and PointerButtons only |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/core/Cursor.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Cursor.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/core/Geometry.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Geometry.swift | PixelSize and PixelPoint only |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/testing/ServerBytes.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/TestSupport.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/protocol/HandshakeTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/HandshakeTests.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/protocol/GestureMessageTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/GestureMessageTests.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/protocol/SessionSelectTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/SessionSelectTests.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/protocol/ServerParserTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/ServerParserTests.swift, WireTests.swift | includes the keyboard-source stall test from WireTests; adds one test for skipped messages |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/protocol/HostileInputTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/HostileInputTests.swift | media and file-transfer tests left out |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/input/InputTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/InputAndPasteboardTests.swift | input parts only; pasteboard tests left out |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/core/X11KeysymTest.kt | Packages/RemoteDesktopCore/Tests/RemoteDesktopCoreTests/X11KeysymTests.swift | |
