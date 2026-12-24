// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.BuildConfig
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Gathers a [ProblemReport]. Each part is optional: one that cannot be read says so, and the rest still comes. */
class ReportCollector(private val context: Context, private val graph: AppGraph) {
    suspend fun collect(): ProblemReport = withContext(Dispatchers.IO) {
        val time = ZonedDateTime.now()
        val sessions = graph.sessionLog.read()
        val parts = buildList {
            add(part("phone.txt", "This phone", "Model, Android version, network type and decoders") { phone(time) })
            add(part("settings.txt", "Geppetto's settings", "Your choices, and what kind of address each Mac has") { settings() })
            for ((index, session) in sessions.withIndex()) {
                val (name, text) = session
                add(part("sessions/$name.log", if (index == 0) "Latest session" else "Earlier session", sessionTime(name)) { text })
            }
            add(part("exits.txt", "Crashes and freezes", "Why Android closed Geppetto the last few times") { exits() })
            add(part("app-log.txt", "App log", "Android's log of Geppetto, and of no other app") { logcat() })
        }
        ProblemReport(
            name = "geppetto-report-${time.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}",
            parts = parts,
            about = "Geppetto ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
        )
    }

    /** Scrubs what [read] returns, whatever it is: a part cannot leave that out. */
    private fun part(fileName: String, title: String, summary: String, read: () -> String): ReportPart {
        val text = runCatching(read).getOrElse { "This part could not be read: $it" }
        return ReportPart(fileName, title, summary, graph.scrubber.scrub(text).ifBlank { "Nothing here." })
    }

    private fun sessionTime(name: String): String = runCatching {
        val started = LocalDateTime.parse(name.removePrefix("session-").take(15), DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        "Started on ${started.format(DateTimeFormatter.ofPattern("d MMMM 'at' HH:mm", Locale.ENGLISH))}"
    }.getOrDefault("What Geppetto did, step by step")

    private fun phone(time: ZonedDateTime) = buildString {
        appendLine("Geppetto ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
        appendLine("Helper in this app: ${graph.helperBundle?.version ?: "none"}")
        appendLine("Report made: ${time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx"))}")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}, ${Build.SUPPORTED_ABIS.firstOrNull()})")
        appendLine("Android: ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, patch ${Build.VERSION.SECURITY_PATCH}, build ${Build.DISPLAY}")
        val screen = context.resources.displayMetrics
        appendLine("Screen: ${screen.widthPixels} × ${screen.heightPixels}, density ${screen.density}")
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        appendLine("Memory: ${memory.availMem / MEGABYTE} of ${memory.totalMem / MEGABYTE} MB free")
        appendLine("Battery saver: ${context.getSystemService(PowerManager::class.java).isPowerSaveMode}")
        appendLine()
        appendLine(network())
        appendLine("Decoders:")
        for (type in listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_AUDIO_AAC)) {
            for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                if (info.isEncoder || type !in info.supportedTypes) continue
                val capabilities = info.getCapabilitiesForType(type)
                val size = capabilities.videoCapabilities?.let { ", up to ${it.supportedWidths.upper} × ${it.supportedHeights.upper}" }.orEmpty()
                val profiles = capabilities.profileLevels.map { it.profile }.distinct().joinToString()
                appendLine("  $type: ${info.name}, hardware: ${info.isHardwareAccelerated}$size, profiles $profiles")
            }
        }
    }

    private fun network() = buildString {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val active = connectivity.activeNetwork
        val capabilities = active?.let(connectivity::getNetworkCapabilities)
        if (capabilities == null) {
            append("Network: none")
            return@buildString
        }
        val kinds = listOf(
            NetworkCapabilities.TRANSPORT_WIFI to "Wi-Fi", NetworkCapabilities.TRANSPORT_CELLULAR to "mobile",
            NetworkCapabilities.TRANSPORT_ETHERNET to "Ethernet", NetworkCapabilities.TRANSPORT_VPN to "VPN",
        ).filter { capabilities.hasTransport(it.first) }.joinToString { it.second }
        append("Network: $kinds; metered: ${!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)}")
        connectivity.getLinkProperties(active)?.let { append("; largest packet: ${if (it.mtu > 0) it.mtu else "not said"}") }
    }

    private fun settings() = buildString {
        val settings = graph.settings
        appendLine("Mac display: ${settings.displaySize.value}")
        appendLine("Pointer: ${settings.pointerMode.value}")
        appendLine("Play the Mac's sound: ${settings.playSound.value}")
        appendLine("Autocorrect: ${settings.autocorrect.value}")
        appendLine("Share the clipboard: ${settings.shareClipboard.value}")
        appendLine("Confirm before using a saved password: ${settings.confirmPasswords.value}")
        appendLine("Paired helpers: ${graph.helperStore.helpers().size}")
        appendLine()
        val macs = graph.macStore.macs.value
        appendLine("Saved Macs: ${macs.size}")
        macs.forEachIndexed { index, mac ->
            appendLine("  Mac ${index + 1}: ${addressKind(mac.host)}, port ${mac.port}, signed in securely before: ${mac.provedItself}")
        }
    }

    private fun exits() = buildString {
        val manager = context.getSystemService(ActivityManager::class.java)
        for (exit in manager.getHistoricalProcessExitReasons(null, 0, MAX_EXITS)) {
            val time = Instant.ofEpochMilli(exit.timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            appendLine("$time  ${reason(exit.reason)}, status ${exit.status}, importance ${exit.importance}, memory ${exit.pss / 1024} MB: ${exit.description.orEmpty()}")
            // Only a freeze has its record as text. A native crash's holds pieces of memory, which could be anything.
            if (exit.reason != ApplicationExitInfo.REASON_ANR) continue
            val trace = runCatching { exit.traceInputStream?.use { it.readNBytesCompat(MAX_TRACE) } }.getOrNull() ?: continue
            appendLine(trace.decodeToString().prependIndent("    "))
        }
    }

    private fun reason(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        ApplicationExitInfo.REASON_SIGNALED -> "stopped by a signal"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Android needed memory"
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "freeze"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user or an update"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
        // ApplicationExitInfo.REASON_PACKAGE_UPDATED, from API 34.
        16 -> "Geppetto was updated"
        else -> "reason $code"
    }

    /** Android gives an app only its own lines. */
    private fun logcat(): String {
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", MAX_LOG_LINES.toString(), "$DETAILS_TAG:S", "*:V")
            .redirectErrorStream(true).start()
        try {
            val text = process.inputStream.readNBytesCompat(MAX_LOG).decodeToString()
            process.waitFor(LOGCAT_SECONDS, TimeUnit.SECONDS)
            return text
        } finally {
            process.destroy()
        }
    }

    companion object {
        /** The log tag of notes that may name people and files, in debug builds. Reports leave it out. */
        const val DETAILS_TAG = "GeppettoDetails"
        private const val MEGABYTE = 1024 * 1024
        private const val MAX_EXITS = 10
        private const val MAX_TRACE = 256 * 1024
        private const val MAX_LOG = 1024 * 1024
        private const val MAX_LOG_LINES = 4000
        private const val LOGCAT_SECONDS = 2L
    }
}

/** `InputStream.readNBytes`, which Android has only from API 33. */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (count < 0) break
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}
