# Provenance

One row per file ported from Marionette (upstream commit 854290c). All upstream files listed are Apache-2.0.

| Kotlin file | Upstream file | Notes |
|---|---|---|
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/wire/Wire.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Wire.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/wire/WireTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/WireTests.swift | keyboard-source test moves to the parser tests |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/srtp/SRTPSession.kt, AesCm.kt, ReplayWindow.kt | none (new code) | Written from RFC 3711 and RFC 6188. Keeps the API and behaviour of Packages/SwiftSRTP/Sources/SwiftSRTP/SRTPSession.swift, which wraps libsrtp; no libsrtp code was read. |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/srtp/SRTPSessionTest.kt | Packages/SwiftSRTP/Tests/SwiftSRTPTests/SRTPSessionTests.swift | all 12 tests ported; reference implementation uses javax.crypto |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/srtp/SRTPVectorsTest.kt | none (new code) | RFC 3711 B.2, B.3 and RFC 6188 7.1, 7.2 vectors, plus extra behaviour tests |
