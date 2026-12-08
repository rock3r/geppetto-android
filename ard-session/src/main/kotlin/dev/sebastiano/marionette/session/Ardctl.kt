// Copyright © 2026 Turing Software, LLC
// SPDX-License-Identifier: Apache-2.0
// Ported from Marionette Tools/marionettectl/Sources/marionettectl/HighPerformance.swift (upstream 854290c).
// Changed: translated from Swift to Kotlin, and driven through HighPerformanceSession (the engine the
// app uses) instead of its own copy of the negotiation. The password comes only from the
// environment. No decoding, sound statistics only as counters, no network impairment, no HDR,
// no --tiles (tilesPerFrame is always 1) and no --no-clamp.
package dev.sebastiano.marionette.session

import dev.sebastiano.marionette.session.engine.HighPerformanceSession
import dev.sebastiano.marionette.session.engine.HighPerformanceSession.State
import dev.sebastiano.marionette.session.media.MediaLegStatistics
import dev.sebastiano.marionette.session.transport.Endpoint
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private const val USAGE = """usage: ardctl hp <host[:port]> --user NAME --output FILE [--pixel-formats LIST] [--seconds N] [--size WxH] [--scale N] [--whole-screen-updates]

  Logs in to the Mac's Screen Sharing (session select: a session of this account's own), streams
  in High Performance mode, and writes the HEVC stream as Annex B from the first keyframe on.
  The password is read from the environment variable MARIONETTE_TEST_PASSWORD, never from a flag.

  --pixel-formats  bitmap of pixel formats offered: names (420f, 420v, x420, 444f, 444v, xf44,
                   v0a8, s4as) or numbers (0x1, 1), separated by commas. Default 420f.
  --seconds        how long to record after the first picture. Default 5.
  --size           the virtual display's size in points. Default 1440x900.
  --scale          1 or 2. Default 2.
  --whole-screen-updates  arm the Mac's updates over the whole display at interval 0 (as Apple's
                   viewer does) instead of one pixel a second."""

private class Failure(message: String) : Exception(message)

private class Arguments(args: List<String>) {
    val positional = ArrayList<String>()
    val options = HashMap<String, String>()
    val flags = HashSet<String>()

    init {
        var index = 0
        while (index < args.size) {
            val argument = args[index]
            if (argument.startsWith("--")) {
                val name = argument.removePrefix("--")
                if (name == "password") throw Failure("the password is read from MARIONETTE_TEST_PASSWORD only")
                if (name in setOf("whole-screen-updates", "trace", "help")) {
                    flags += name
                } else {
                    val value = args.getOrNull(index + 1) ?: throw Failure("--$name needs a value")
                    options[name] = value
                    index += 1
                }
            } else {
                positional += argument
            }
            index += 1
        }
    }
}

/** Parses `host`, `host:port`, `[v6]` or `[v6]:port`. */
internal fun parseEndpoint(text: String): Endpoint {
    if (text.startsWith("[")) {
        val close = text.indexOf(']')
        if (close < 0) throw Failure("unterminated IPv6 address in $text")
        val host = text.substring(1, close)
        val rest = text.substring(close + 1)
        val port = if (rest.startsWith(":")) rest.drop(1).toIntOrNull() ?: throw Failure("bad port in $text") else 5900
        return Endpoint(host, port.toUShort())
    }
    val colon = text.lastIndexOf(':')
    if (colon > 0 && text.indexOf(':') == colon) {
        val port = text.substring(colon + 1).toIntOrNull() ?: throw Failure("bad port in $text")
        return Endpoint(text.substring(0, colon), port.toUShort())
    }
    return Endpoint(text, 5900u)
}

/** The pixel-format bitmap of `--pixel-formats`. */
internal fun parsePixelFormats(text: String): ULong {
    val names = mapOf("420f" to 0x1uL, "420v" to 0x2uL, "x420" to 0x4uL, "444f" to 0x8uL, "444v" to 0x10uL, "xf44" to 0x20uL, "v0a8" to 0x40uL, "s4as" to 0x80uL)
    var bitmap = 0uL
    for (part in text.split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
        bitmap = bitmap or (
            names[part]
                ?: (if (part.startsWith("0x")) part.drop(2).toULongOrNull(16) else part.toULongOrNull())
                ?: throw Failure("unknown pixel format $part")
            )
    }
    if (bitmap == 0uL) throw Failure("no pixel format given")
    return bitmap
}

/** What the stream delivered. */
private class StreamRecorder {
    val video = ByteArrayOutputStream()
    var pictures = 0
    var keyframes = 0
    var pictureBytes = 0L
    var firstPicture: TimeSource.Monotonic.ValueTimeMark? = null

    @Synchronized
    fun handle(picture: HighPerformanceSession.Picture) {
        // A decoder can only start at a keyframe, so the file starts at one.
        if (keyframes == 0 && !picture.isKeyframe) return
        if (firstPicture == null) firstPicture = TimeSource.Monotonic.markNow()
        video.write(picture.annexB)
        pictureBytes += picture.annexB.size
        pictures += 1
        if (picture.isKeyframe) keyframes += 1
    }
}

fun main(args: Array<String>) {
    try {
        val arguments = Arguments(args.toList())
        if ("help" in arguments.flags || arguments.positional.firstOrNull() != "hp") {
            println(USAGE)
            exitProcess(if ("help" in arguments.flags) 0 else 2)
        }
        highPerformance(arguments)
        exitProcess(0)
    } catch (failure: Failure) {
        System.err.println("ardctl: ${failure.message}")
        exitProcess(1)
    }
}

private fun highPerformance(arguments: Arguments) {
    val host = arguments.positional.getOrNull(1) ?: throw Failure("a host is required\n$USAGE")
    val endpoint = parseEndpoint(host)
    val user = arguments.options["user"] ?: System.getenv("MARIONETTE_TEST_USER") ?: throw Failure("--user is required")
    val password = System.getenv("MARIONETTE_TEST_PASSWORD") ?: throw Failure("set MARIONETTE_TEST_PASSWORD to the account's password")
    val output = arguments.options["output"] ?: throw Failure("--output is required")
    val size = (arguments.options["size"] ?: "1440x900").split("x").mapNotNull { it.toIntOrNull() }
    if (size.size != 2) throw Failure("--size must look like 1440x900")
    val scale = arguments.options["scale"]?.toIntOrNull() ?: 2
    val seconds = arguments.options["seconds"]?.toDoubleOrNull() ?: 5.0
    val pixelFormats = arguments.options["pixel-formats"]?.let { parsePixelFormats(it) } ?: 0x1uL

    val started = TimeSource.Monotonic.markNow()
    fun log(message: String) {
        val elapsed = started.elapsedNow().inWholeMilliseconds / 1000.0
        println(String.format(Locale.ROOT, "%6.2fs  %s", elapsed, message))
    }

    val recorder = StreamRecorder()
    val session = HighPerformanceSession(
        endpoint, user, password,
        HighPerformanceSession.Options(
            pointWidth = size[0], pointHeight = size[1], scale = scale, pixelFormats = pixelFormats,
            viewerName = "ardctl",
            // This tool does not decode: pictures are acknowledged whole.
            acknowledgesOnAssembly = true,
            armsWholeScreen = "whole-screen-updates" in arguments.flags,
        ),
        diagnostics = { log(it) },
    ) { picture -> recorder.handle(picture) }

    log("connecting to $endpoint as $user, ${size[0]} × ${size[1]} pt at ${scale}x, pixel-format bitmap 0x${pixelFormats.toString(16)}")
    session.start()
    val ended: State.Ended? = runBlocking {
        var lastCounters = TimeSource.Monotonic.markNow()
        var answeredSelect = false
        var lastState: State? = null
        while (true) {
            val state = session.state.value
            if (state != lastState) {
                log("state: $state")
                lastState = state
            }
            when (state) {
                is State.Ended -> return@runBlocking state
                is State.SomeoneElseSignedIn -> if (!answeredSelect) {
                    answeredSelect = true
                    log("session select offered (console user: ${state.consoleUser}); logging in to this account's session")
                    session.chooseOwnSession()
                }
                else -> {}
            }
            val first = synchronized(recorder) { recorder.firstPicture }
            if (first != null && first.elapsedNow() >= seconds.seconds) return@runBlocking null
            if (lastCounters.elapsedNow() >= 1.seconds) {
                lastCounters = TimeSource.Monotonic.markNow()
                val v = session.videoStatistics
                val a = session.audioStatistics
                if (v != null) log(counters(v, a))
            }
            delay(50.milliseconds)
        }
        @Suppress("UNREACHABLE_CODE")
        null
    }

    val video = session.videoStatistics ?: MediaLegStatistics()
    val audio = session.audioStatistics ?: MediaLegStatistics()
    session.close()
    runBlocking { withTimeoutOrNull(3.seconds) { session.awaitClosed() } }

    val bytes = synchronized(recorder) { recorder.video.toByteArray() }
    File(output).writeBytes(bytes)
    val (pictures, keyframes, pictureBytes) = synchronized(recorder) { Triple(recorder.pictures, recorder.keyframes, recorder.pictureBytes) }
    println()
    println("picture leg:  ${video.packets} packets, ${video.bytes} bytes, $pictures pictures ($keyframes keyframes), ${video.losses} losses, ${video.rejected} rejected, ${video.reportsFromServer} reports from the Mac")
    println(
        String.format(
            Locale.ROOT, "              %.1f pictures/s, %.2f Mbit/s, one-way delay %.1f ms",
            pictures / seconds, pictureBytes * 8 / seconds / 1e6, video.oneWayDelay * 1000,
        ),
    )
    println("sound leg:    ${audio.packets} packets, ${audio.rejected} rejected, ${audio.reportsFromServer} reports from the Mac")
    println("wrote $output (${bytes.size} bytes)")
    if (ended != null) throw Failure("the session ended: ${ended.reason}")
    if (pictures == 0) throw Failure("no picture arrived")
}

private fun counters(v: MediaLegStatistics, a: MediaLegStatistics?): String =
    "picture leg: ${v.packets}/${v.expectedPackets} packets, ${v.bytes} B, ${v.rejected} rejected, ${v.stalePackets} stale, " +
        "${v.overflowed} overflowed, ${v.reportsFromServer} reports, codec ${v.codec ?: "-"}, ${v.pictures} pictures, " +
        "${v.keyframes} keyframes, ${v.withheldPictures} withheld ${v.lastWithheld}, ${v.spoiledPictures} broken; " +
        "sound ${a?.packets ?: 0} packets, ${a?.rejected ?: 0} rejected"
