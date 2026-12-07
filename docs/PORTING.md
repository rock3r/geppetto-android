# Porting conventions

These rules apply to every file ported from Marionette into this repository.

## Licence and provenance

- Port only upstream files that carry `SPDX-License-Identifier: Apache-2.0`. Never read or port
  `Packages/SwiftVNCClient` or `ThirdParty/`.
- Upstream checkout: `/private/tmp/claude-501/s/213822243274/scratchpad/marionette-src/Marionette`,
  commit `854290c3f68b9f6e46e73fc097eb10842d10f0ac`. If that path is gone, clone
  `https://github.com/TuringSoftware/Marionette` at that commit.
- Every ported Kotlin file starts with this header (adjust the path and the "Changed" line):

  ```kotlin
  // Copyright © 2026 Turing Software, LLC
  // SPDX-License-Identifier: Apache-2.0
  // Ported from Marionette Packages/AppleScreenSharing/Sources/ARDProtocol/Wire.swift (upstream 854290c).
  // Changed: translated from Swift to Kotlin.
  ```

- If the upstream file says it follows remotex or rootshell-vnc, keep that sentence in the Kotlin file.
- New files that are not ports (for example SRTP, which upstream delegates to libsrtp) carry only
  `// SPDX-License-Identifier: Apache-2.0` and a line naming the RFCs they implement.
- Add one row per ported file to `docs/PROVENANCE.md`.

## Code

- Kotlin/JVM, no Android imports in `:ard` or `:ard-session`. Crypto uses only `javax.crypto` and
  `java.security`.
- Bytes are `ByteArray`. Wire fields use Kotlin unsigned types (`UByte`, `UShort`, `UInt`, `ULong`)
  where upstream uses unsigned types, so wrap-around and comparisons behave like Swift.
- Parse with `dev.sebastiano.marionette.ard.wire.WireReader`, build with `WireWriter`, and frame with
  `InboundBuffer`. Errors are `WireException.Truncated(needed)` and `WireException.Malformed(reason)`.
- Swift `enum` with payloads becomes a `sealed interface`. Swift `struct` becomes a `data class` when it
  is a value, or a plain `class` when it is mutable state. Swift `OptionSet` becomes a value class over
  an `Int` or `UInt` with constants in its companion.
- Keep upstream's names, structure and doc comments, so a reader can compare the two side by side.
  Translate the comments; do not drop the reasoning in them.
- Package per upstream module: `dev.sebastiano.marionette.ard.wire`, `.crypto`, `.protocol`, `.media`,
  `.srtp`, `.input`.

## Tests

- Port the upstream tests for each file into `src/test/kotlin`, same package, with `kotlin.test`
  (`@Test`, `assertEquals`, `assertContentEquals`, `assertFailsWith`).
- Shared helpers live in `dev.sebastiano.marionette.ard.testing` (`hex(...)`, `bytes(...)`, `toHex()`).
- A file is done when its ported tests pass. If an upstream test depends on code we do not port, leave
  it out and say so in the test file's header.

## Building

- Build and test only through atc: `atc exec gradle tasks :ard:test --brief` from the repository root.
  Do not run `./gradlew` directly and never stop the Gradle daemon.
- Test results: `ard/build/test-results/test/*.xml`.
