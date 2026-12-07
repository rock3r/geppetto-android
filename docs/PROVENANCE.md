# Provenance

One row per file ported from Marionette (upstream commit 854290c). All upstream files listed are Apache-2.0.

| Kotlin file | Upstream file | Notes |
|---|---|---|
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/wire/Wire.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Wire.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/wire/WireTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/WireTests.swift | keyboard-source test moves to the parser tests |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/media/MediaNegotiation.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/MediaNegotiation.swift | `MediaOffer.Video.pixelFormats` is a constructor parameter (default 63); zlib through `java.util.zip.Deflater`; follows remotex (MIT) |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/media/RTP.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/RTP.swift | times are `kotlin.time` marks; follows remotex and rootshell-vnc (MIT) |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/media/ReorderBuffer.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ReorderBuffer.swift | times are `kotlin.time` marks; follows rootshell-vnc (MIT) |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/media/VideoDepacketizer.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/VideoDepacketizer.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/media/ReceiveBandwidthEstimator.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ReceiveBandwidthEstimator.swift | port of rootshell-vnc (MIT) |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/media/MediaTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/MediaTests.swift | own binary property-list reader replaces Foundation's; one added pixel-format test; random tests draw from `kotlin.random.Random` |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/media/CapturedOfferTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/CapturedOfferTests.swift | captured blobs from remotex (MIT) |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/media/ReceiveBandwidthEstimatorTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/ReceiveBandwidthEstimatorTests.swift | follows rootshell-vnc (MIT) |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/media/BandwidthEstimatorVectors.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/BandwidthEstimatorVectors.swift | vectors unchanged; from rootshell-vnc (MIT) |
