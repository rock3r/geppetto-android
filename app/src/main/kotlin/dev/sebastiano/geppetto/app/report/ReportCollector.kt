// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.PowerManager
import android.text.format.DateFormat
import dev.sebastiano.geppetto.app.AppGraph
import dev.sebastiano.geppetto.app.BuildConfig
import dev.sebastiano.geppetto.app.R
import dev.sebastiano.geppetto.app.helper.HelperClient
import dev.sebastiano.geppetto.app.helper.HelperProbe
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Gathers a [ProblemReport]. Each part is optional: one that cannot be read says so, and the rest still comes. */
class ReportCollector(private val context: Context, private val graph: AppGraph) {
    suspend fun collect(): ProblemReport = withContext(Dispatchers.IO) {
        val time = ZonedDateTime.now()
        val sessions = graph.sessionLog.read()
        // At the same time as the rest: it can take some seconds.
        val mac = async { macReport() }
        val parts = buildList {
            add(part("phone.txt", context.getString(R.string.report_phone), context.getString(R.string.report_phone_text)) { phone(time) })
            add(part("settings.txt", context.getString(R.string.report_settings), context.getString(R.string.report_settings_text)) { settings() })
            for ((index, session) in sessions.withIndex()) {
                val (name, text) = session
                add(part("sessions/$name.log", if (index == 0) context.getString(R.string.report_session_latest) else context.getString(R.string.report_session_earlier), sessionTime(name)) { text })
            }
            val (about, log) = mac.await()
            add(part("mac.txt", context.getString(R.string.report_mac), context.getString(R.string.report_mac_text)) { about })
            if (log != null) add(part("mac-log.txt", context.getString(R.string.report_mac_log), context.getString(R.string.report_mac_log_text)) { log })
            add(part("exits.txt", context.getString(R.string.report_exits), context.getString(R.string.report_exits_text)) { exits() })
            add(part("app-log.txt", context.getString(R.string.report_app_log), context.getString(R.string.report_app_log_text)) { logcat() })
        }
        ProblemReport(
            name = "geppetto-report-${time.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}",
            parts = parts,
            about = "Geppetto ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
        )
    }

    /** The helper's report about the Mac of the latest session, or why there is none. */
    private suspend fun macReport(): MacReportText {
        val last = graph.lastSession ?: return MacReportText("Connect to a Mac first, and make the report after that. It then has the Mac's side too.")
        val mac = graph.macStore.find(last.macId)
        val helper = mac?.helperId?.let(graph.helperStore::helper)
            ?: return MacReportText("This phone is not paired with Geppetto Helper on the Mac.")
        return try {
            withTimeoutOrNull(MAC_LIMIT) {
                val port = HelperProbe.findById(last.host, helper.id) ?: return@withTimeoutOrNull MacReportText("Geppetto Helper did not answer.")
                val client = HelperClient.connect(last.host, port, helper, graph.helperStore)
                client.use {
                    if ("report" !in it.features) return@use MacReportText("Geppetto Helper ${it.version} is too old for this. Update it first.")
                    if ("account" in it.features && mac.username.isNotBlank() && it.isAccountOf(mac.username) == false) {
                        return@use MacReportText("Geppetto Helper runs for another user of the Mac.")
                    }
                    val report = it.report()
                    MacReportText(report.about, report.log)
                }
            } ?: MacReportText("Geppetto Helper took too long.")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            MacReportText("Geppetto Helper could not be asked: $error")
        }
    }

    private data class MacReportText(val about: String, val log: String? = null)

    /** Scrubs what [read] returns, whatever it is: a part cannot leave that out. */
    private fun part(fileName: String, title: String, summary: String, read: () -> String): ReportPart {
        val text = runCatching(read).getOrElse { "This part could not be read: $it" }
        return ReportPart(fileName, title, summary, graph.scrubber.scrub(text).ifBlank { "Nothing here." })
    }

    private fun sessionTime(name: String): String = runCatching {
        val started = LocalDateTime.parse(name.removePrefix("session-").take(15), DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val locale = context.resources.configuration.locales[0]
        val day = started.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale))
        context.getString(R.string.report_session_started, day, started.format(DateTimeFormatter.ofPattern("HH:mm")))
    }.getOrDefault(context.getString(R.string.report_session_text))

    private fun phone(time: ZonedDateTime) = buildString {
        appendLine("Geppetto ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE})")
        appendLine("Helper in this app: ${graph.helperBundle?.version?.let { "version $it" } ?: "none"}")
        appendLine("Report made: ${time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx"))}")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}, ${Build.SUPPORTED_ABIS.firstOrNull()})")
        appendLine("Android: ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, patch ${Build.VERSION.SECURITY_PATCH}, build ${Build.DISPLAY}")
        val screen = context.resources.displayMetrics
        appendLine("Screen: ${screen.widthPixels} × ${screen.heightPixels}, density ${screen.density}")
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        appendLine("Memory: ${memory.availMem / MEGABYTE} of ${memory.totalMem / MEGABYTE} MB free")
        appendLine("Battery saver: ${context.getSystemService(PowerManager::class.java).isPowerSaveMode}")
        appendLine()
        appendLine(describeNetwork(context))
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

    private fun settings() = buildString {
        val settings = graph.settings
        appendLine("Mac display: ${settings.displaySize.value}")
        appendLine("Pointer: ${settings.pointerMode.value}")
        appendLine("Play the Mac's sound: ${settings.playSound.value}")
        appendLine("Autocorrect: ${settings.autocorrect.value}")
        appendLine("Share the clipboard: ${settings.shareClipboard.value}")
        appendLine("Confirm before using a saved password: ${settings.confirmPasswords.value}")
        val tailnet = graph.tailnet.state.value
        appendLine("Tailscale key: ${tailnet.hasKey}, Macs in the tailnet: ${tailnet.macs.size}, problem: ${tailnet.problem ?: "none"}")
        appendLine("Paired helpers: ${graph.helperStore.helpers().size}")
        appendLine()
        val macs = graph.macStore.macs.value
        appendLine("Saved Macs: ${macs.size}")
        macs.forEachIndexed { index, mac ->
            appendLine("  Mac ${index + 1}: ${addressKind(mac.host)}, port ${mac.port}, signed in securely before: ${mac.provedItself}, " +
                "VPN address by hand: ${mac.vpnHost?.let(::addressKind) ?: "none"}, " +
                "other addresses: ${mac.otherAddresses.joinToString { addressKind(it.address) }.ifEmpty { "none" }}")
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
        private val MAC_LIMIT = 30.seconds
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
