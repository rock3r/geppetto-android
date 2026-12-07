# Provenance

One row per file ported from Marionette (upstream commit 854290c). All upstream files listed are Apache-2.0.

| Kotlin file | Upstream file | Notes |
|---|---|---|
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/wire/Wire.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Wire.swift | |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/wire/WireTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/WireTests.swift | keyboard-source test moves to the parser tests |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/srtp/SRTPSession.kt, AesCm.kt, ReplayWindow.kt | none (new code) | Written from RFC 3711 and RFC 6188. Keeps the API and behaviour of Packages/SwiftSRTP/Sources/SwiftSRTP/SRTPSession.swift, which wraps libsrtp; no libsrtp code was read. |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/srtp/SRTPSessionTest.kt | Packages/SwiftSRTP/Tests/SwiftSRTPTests/SRTPSessionTests.swift | all 12 tests ported; reference implementation uses javax.crypto |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/srtp/SRTPVectorsTest.kt | none (new code) | RFC 3711 B.2, B.3 and RFC 6188 7.1, 7.2 vectors, plus extra behaviour tests |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/crypto/Primitives.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/Primitives.swift | javax.crypto and java.security; adds fixed-width BigInteger helpers |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/crypto/DiffieHellmanLogin.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/DiffieHellmanLogin.swift | BigInteger.modPow, not constant-time |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/crypto/SRPLogin.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/SRPLogin.swift | PBKDF2 written over javax.crypto.Mac; BigInteger.modPow, not constant-time; security type 36 as a literal |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/crypto/RecordLayer.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/RecordLayer.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/crypto/InputCipher.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/InputCipher.swift | |
| ard/src/main/kotlin/dev/sebastiano/marionette/ard/protocol/EncryptedInput.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/EncryptedInput.swift | message type 0x10 as a literal |
| (not ported) | Packages/AppleScreenSharing/Sources/ARDCrypto/ModularPower.swift | replaced by java.math.BigInteger.modPow |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/crypto/CryptoTest.kt | Packages/AppleScreenSharing/Tests/ARDCryptoTests/CryptoTests.swift | Data-slice checks dropped; one extra DiffieHellmanServer round-trip test |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/crypto/SRPLoginTest.kt | Packages/AppleScreenSharing/Tests/ARDCryptoTests/SRPLoginTests.swift | ModularPower tests dropped except the Fermat check; fuzz uses kotlin.random.Random |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/crypto/InputCipherTest.kt | Packages/AppleScreenSharing/Tests/ARDCryptoTests/InputCipherTests.swift | Data-slice check dropped |
| ard/src/test/kotlin/dev/sebastiano/marionette/ard/protocol/EncryptedInputTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/EncryptedInputTests.swift | ClientMessageType check dropped; fuzz uses kotlin.random.Random |
