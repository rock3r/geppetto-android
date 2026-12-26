# Provenance

One row per file ported from Marionette (upstream commit 854290c). All upstream files listed are Apache-2.0.

| Kotlin file | Upstream file | Notes |
|---|---|---|
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/wire/Wire.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Wire.swift | |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/wire/WireTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/WireTests.swift | keyboard-source test moves to the parser tests |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/srtp/SRTPSession.kt, AesCm.kt, ReplayWindow.kt | none (new code) | Written from RFC 3711 and RFC 6188. Keeps the API and behaviour of Packages/SwiftSRTP/Sources/SwiftSRTP/SRTPSession.swift, which wraps libsrtp; no libsrtp code was read. |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/srtp/SRTPSessionTest.kt | Packages/SwiftSRTP/Tests/SwiftSRTPTests/SRTPSessionTests.swift | all 12 tests ported; reference implementation uses javax.crypto |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/srtp/SRTPVectorsTest.kt | none (new code) | RFC 3711 B.2, B.3 and RFC 6188 7.1, 7.2 vectors, plus extra behaviour tests |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/crypto/Primitives.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/Primitives.swift | javax.crypto and java.security; adds fixed-width BigInteger helpers |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/crypto/DiffieHellmanLogin.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/DiffieHellmanLogin.swift | BigInteger.modPow, not constant-time |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/crypto/SRPLogin.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/SRPLogin.swift | PBKDF2 written over javax.crypto.Mac; BigInteger.modPow, not constant-time; security type 36 as a literal |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/crypto/RecordLayer.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/RecordLayer.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/crypto/InputCipher.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/InputCipher.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/EncryptedInput.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/EncryptedInput.swift | message type 0x10 as a literal |
| (not ported) | Packages/AppleScreenSharing/Sources/ARDCrypto/ModularPower.swift | replaced by java.math.BigInteger.modPow |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/crypto/CryptoTest.kt | Packages/AppleScreenSharing/Tests/ARDCryptoTests/CryptoTests.swift | Data-slice checks dropped; one extra DiffieHellmanServer round-trip test |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/crypto/SRPLoginTest.kt | Packages/AppleScreenSharing/Tests/ARDCryptoTests/SRPLoginTests.swift | ModularPower tests dropped except the Fermat check; fuzz uses kotlin.random.Random |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/crypto/InputCipherTest.kt | Packages/AppleScreenSharing/Tests/ARDCryptoTests/InputCipherTests.swift | Data-slice check dropped |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/EncryptedInputTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/EncryptedInputTests.swift | ClientMessageType check dropped; fuzz uses kotlin.random.Random |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/media/MediaNegotiation.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/MediaNegotiation.swift | `MediaOffer.Video.pixelFormats` is a constructor parameter (default 63); zlib through `java.util.zip.Deflater`; follows remotex (MIT) |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/media/RTP.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/RTP.swift | times are `kotlin.time` marks; follows remotex and rootshell-vnc (MIT) |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/media/ReorderBuffer.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ReorderBuffer.swift | times are `kotlin.time` marks; follows rootshell-vnc (MIT) |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/media/VideoDepacketizer.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/VideoDepacketizer.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/media/ReceiveBandwidthEstimator.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ReceiveBandwidthEstimator.swift | port of rootshell-vnc (MIT) |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/media/MediaTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/MediaTests.swift | own binary property-list reader replaces Foundation's; one added pixel-format test; random tests draw from `kotlin.random.Random` |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/media/CapturedOfferTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/CapturedOfferTests.swift | captured blobs from remotex (MIT) |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/media/ReceiveBandwidthEstimatorTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/ReceiveBandwidthEstimatorTests.swift | follows rootshell-vnc (MIT) |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/media/BandwidthEstimatorVectors.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/BandwidthEstimatorVectors.swift | vectors unchanged; from rootshell-vnc (MIT) |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/Handshake.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Handshake.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/SessionSelect.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/SessionSelect.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/ServerMessages.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ServerMessages.swift | drag, drop and file-transfer messages are stepped over as `ServerNotice.Skipped`; their decoders (FileTransfer.swift) are not ported |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/ClientMessages.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/ClientMessages.swift | all messages ported |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/DisplayLayout.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/DisplayLayout.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/Compression.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Compression.swift | java.util.zip instead of zlib; `inflate(_:expecting:)` is `inflateExactly` |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/CursorCache.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/CursorCache.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/input/Keysyms.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/Keysyms.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/core/X11Keysym.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/X11Keysym.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/core/Input.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Input.swift | KeyCode, KeyModifiers, KeyEvent and PointerButtons only |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/core/Cursor.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Cursor.swift | |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/core/Geometry.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Geometry.swift | PixelSize and PixelPoint only |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/testing/ServerBytes.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/TestSupport.swift | |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/HandshakeTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/HandshakeTests.swift | |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/GestureMessageTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/GestureMessageTests.swift | |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/SessionSelectTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/SessionSelectTests.swift | |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/ServerParserTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/ServerParserTests.swift, WireTests.swift | includes the keyboard-source stall test from WireTests; adds one test for skipped messages |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/HostileInputTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/HostileInputTests.swift | media and file-transfer tests left out |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/input/InputTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/InputAndPasteboardTests.swift | input parts only; pasteboard tests left out |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/core/X11KeysymTest.kt | Packages/RemoteDesktopCore/Tests/RemoteDesktopCoreTests/X11KeysymTests.swift | |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/transport/Transport.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Transport.swift | datagram half only (TransportError, Datagram, DatagramChannel, DatagramOptions, TransportProvider without streams); arrival times are `kotlin.time` marks |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/transport/DirectTransportProvider.kt | Packages/RemoteDesktopTransport/Sources/RemoteDesktopTransport/DirectTransportProvider.swift | datagram half only; takes the InetAddress the TCP connection reached instead of recording it |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/transport/UDPDatagramChannel.kt | Packages/RemoteDesktopTransport/Sources/RemoteDesktopTransport/UDPDatagramChannel.swift | java.nio DatagramChannel in blocking mode with a dedicated receive thread; no service class (NET_SERVICE_TYPE_RV has no JVM equivalent) |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/transport/UDPDatagramChannelTest.kt | none (new code) | loopback tests |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/media/MediaStream.kt | Packages/AppleScreenSharing/Sources/AppleScreenSharing/MediaStream.swift | ReentrantLock for Mutex; a single-thread scheduled executor per leg for each dispatch queue; a dedicated executor thread for the 50 ms report timer; injectable `TimeSource` |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/media/MediaStreamReceiverTest.kt | Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/MediaStreamReceiverTests.swift, TestSupport.swift | all 21 receiver tests and 5 health tests ported; one added test on a TestTimeSource |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/crypto/VNCPasswordLogin.kt | Packages/AppleScreenSharing/Sources/ARDCrypto/VNCPasswordLogin.swift | DES through javax.crypto |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/crypto/VNCPasswordLoginTest.kt | none (new code) | upstream has no unit test for it |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/transport/ByteStream.kt | Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Transport.swift | stream half only (Endpoint, ByteStream without isMetered) |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/transport/TcpByteStream.kt | Packages/RemoteDesktopTransport/Sources/RemoteDesktopTransport/TCPByteStream.swift | java.net.Socket; no SOCKS/PAC proxy, no isMetered; exposes the InetAddress reached; addresses tried in turn |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/transport/TcpByteStreamTest.kt | none (new code) | loopback tests |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/connection/ARDError.kt | Packages/AppleScreenSharing/Sources/AppleScreenSharing/ARDError.swift | sealed `ARDException`; coroutine cancellation stays a CancellationException |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/connection/ARDOutbound.kt | Packages/AppleScreenSharing/Sources/AppleScreenSharing/ARDOutbound.swift | unlimited Channel and a writer coroutine; JVM lock for Swift's Mutex |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/connection/ARDConnection.kt | Packages/AppleScreenSharing/Sources/AppleScreenSharing/ARDConnection.swift | coroutine Mutex for the actor's reading side; adds `silence`/`awaitSilence` (the 15 s check upstream keeps in ARDSessionCore.swift) |
| ard-session/src/testFixtures/kotlin/dev/sebastiano/geppetto/session/testing/PipeStream.kt, ScriptedMac.kt | Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/ScriptedMac.swift | control channel only; datagram half (pictures, reports, H.264 encoder) left out; own SRP server arithmetic |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/connection/ScriptedMacTest.kt | Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/ScriptedMacTests.swift | driven through ARDConnection instead of the back end; engine, High Performance and snapshot tests skipped (listed in the file header) |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/connection/OutboundRoomTest.kt | Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/FileTransferLocalTests.swift | OutboundRoomTests only |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/engine/HighPerformanceSession.kt | Packages/AppleScreenSharing/Sources/AppleScreenSharing/ARDEngine.swift, ARDSessionCore.swift, AppleScreenSharingBackend.swift | one display only; no automatic reconnect, HDR or suspend/resume; sound packets go to the app undecoded |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/engine/DecodeStallDetector.kt | Packages/RemoteDesktopDecode/Sources/RemoteDesktopDecode/DecodeStallDetector.swift | upstream MIT note kept |
| app/src/main/kotlin/dev/sebastiano/geppetto/app/audio/PlayoutCushion.kt | Packages/RemoteDesktopMedia/Sources/RemoteDesktopRender/AudioPlayer.swift | `PlayoutCushion` only; upstream MIT note kept |
| app/src/test/kotlin/dev/sebastiano/geppetto/app/audio/PlayoutCushionTest.kt | Packages/RemoteDesktopMedia/Tests/RemoteDesktopRenderTests/AudioPlayerTests.swift | the `PlayoutCushion` tests only |
| app/src/main/kotlin/dev/sebastiano/geppetto/app/audio/SoundPlayer.kt | none (new code) | `MediaCodec` and `AudioTrack`; the stream's format comes from upstream's AudioDecoder.swift |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/engine/DecodeStallDetectorTest.kt | Packages/RemoteDesktopDecode/Tests/RemoteDesktopDecodeTests/VideoDecoderTests.swift | DecodeStallDetectorTests only |
| ard-session/src/testFixtures/kotlin/dev/sebastiano/geppetto/session/testing/ScriptedMedia.kt | Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/ScriptedMac.swift | datagram half and TCP server bridge; loopback port remapping is new |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/engine/HighPerformanceSessionTest.kt | Packages/AppleScreenSharing/Tests/AppleScreenSharingTests/ScriptedMacTests.swift | header lists ported, added and left-out tests |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/Ardctl.kt | Tools/marionettectl/Sources/marionettectl/HighPerformance.swift | password only from GEPPETTO_TEST_PASSWORD |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/ArdctlTest.kt | (new code) | |
| app/src/main/kotlin/dev/sebastiano/geppetto/app/session/HighPerformanceRemoteSession.kt | (new code) | Android glue to HevcRenderer |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/PasteboardArchive.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/PasteboardArchive.swift, ClipboardItem from Packages/RemoteDesktopCore/Sources/RemoteDesktopCore/Capabilities.swift | MIME table instead of UTType; describe() left out |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/PasteboardArchiveTest.kt | Packages/AppleScreenSharing/Tests/ARDProtocolTests/InputAndPasteboardTests.swift | PasteboardArchiveTests suite |
| app/src/main/kotlin/dev/sebastiano/geppetto/app/ui/session/ClipboardSync.kt | (new code) | echo rules follow Packages/MarionetteKit/Sources/MarionetteKit/ClipboardBridge.swift, not ported |
| ard/src/main/kotlin/dev/sebastiano/geppetto/ard/protocol/FileTransfer.kt | Packages/AppleScreenSharing/Sources/ARDProtocol/FileTransfer.swift | dates as java.time.Instant; file URLs as strings |
| ard/src/test/kotlin/dev/sebastiano/geppetto/ard/protocol/FileTransferTest.kt, ard/src/test/resources/fixtures/file-transfer/*.bin | Packages/AppleScreenSharing/Tests/ARDProtocolTests/FileTransferTests.swift, Tests/ARDProtocolTests/Fixtures/file-transfer | fixtures copied unchanged |
| ard-session/src/main/kotlin/dev/sebastiano/geppetto/session/engine/FileTransfers.kt | Packages/AppleScreenSharing/Sources/AppleScreenSharing/ARDFileTransfers.swift | single-file uploads from a stream; downloads staged in a folder; links and resource forks left out |
| ard-session/src/test/kotlin/dev/sebastiano/geppetto/session/engine/FileTransfersTest.kt | (new code) | |
| app/src/main/kotlin/dev/sebastiano/geppetto/app/ui/session/FileTransfer.kt | (new code) | Files sheet and MediaStore saving |
| mac-helper/ (Swift package: Package.swift, Sources/HelperCore/*.swift, Sources/GeppettoHelper/*.swift, Tests/HelperCoreTests/*.swift, Resources/Info.plist, build.sh, TestVectors/interop.json) | (new code) | Geppetto Helper for Mac; SRP-6a from RFC 2945 and RFC 5054, HKDF from RFC 5869; see docs/HELPER.md |
| app/src/main/kotlin/dev/sebastiano/geppetto/app/helper/HelperCrypto.kt, HelperSrp.kt, HelperModels.kt, HelperPairingStore.kt, HelperPairing.kt, HelperClient.kt, HelperDiscovery.kt | (new code) | Android client for the helper; matches mac-helper byte for byte (shared test vectors) |
| app/src/test/kotlin/dev/sebastiano/geppetto/app/helper/HelperTesting.kt, InteropVectorsTest.kt, HelperWireTest.kt, HelperClientTest.kt, LiveHelperTest.kt | (new code) | LiveHelperTest runs the real Swift helper in headless mode when it is built |
