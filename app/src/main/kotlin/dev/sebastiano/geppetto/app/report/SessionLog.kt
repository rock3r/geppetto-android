// SPDX-License-Identifier: Apache-2.0
package dev.sebastiano.geppetto.app.report

import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * A small log of the last sessions, kept in [folder] so that a problem can be looked at after it
 * happened. It is always on, and it never leaves the phone unless the user sends a report.
 *
 * Every line goes through [scrub] before it is written, and straight to the file, so the log of a
 * session that crashed the app is still there. One session keeps its first lines, which say how it
 * started, and its last ones: at most three times [partBytes]. Only the last [keep] sessions stay.
 */
class SessionLog(
    private val folder: File,
    private val scrub: (String) -> String,
    private val keep: Int = 8,
    private val partBytes: Int = 64 * 1024,
    private val now: () -> ZonedDateTime = { ZonedDateTime.now(ZoneId.systemDefault()) },
) {
    /** One session's log. Safe to call from any thread; it never throws. */
    inner class Entry internal constructor(private val name: String) {
        private val start = File(folder, "$name$START")
        private val older = File(folder, "$name$OLDER")
        private val recent = File(folder, "$name$RECENT")
        private var isStarting = true
        private var last: String? = null
        private var repeats = 0

        fun note(text: String) = synchronized(this@SessionLog) {
            // The decoder can ask for the same thing sixty times a second.
            if (text == last) {
                repeats += 1
                return@synchronized
            }
            flush()
            last = text
            write(text)
        }

        /** Writes how often the last line came again. */
        internal fun flush() {
            if (repeats > 0) write("(the line above came $repeats more times)")
            repeats = 0
            last = null
        }

        private fun write(text: String) {
            runCatching {
                val clean = scrub(text.take(MAX_NOTE)).trimEnd().replace("\n", "\n    ")
                val line = "${TIME.format(now())}  $clean\n".encodeToByteArray()
                folder.mkdirs()
                if (isStarting && start.length() + line.size > partBytes) isStarting = false
                if (!isStarting && recent.length() + line.size > partBytes) {
                    older.delete()
                    recent.renameTo(older)
                }
                (if (isStarting) start else recent).appendBytes(line)
            }
        }
    }

    private var current: Entry? = null
    private var opened = 0

    /** Starts the log of a new session. */
    @Synchronized
    fun open(title: String): Entry {
        current?.flush()
        val entry = Entry("session-${NAME.format(now())}-${"%03d".format(++opened % 1000)}")
        current = entry
        entry.note(title)
        prune()
        return entry
    }

    /** Adds to the session opened last, or to a log of its own when there has been none since the app started. */
    @Synchronized
    fun note(text: String) = (current ?: open("no session yet")).note(text)

    /** Each session's name and log, the newest first. */
    @Synchronized
    fun read(): List<Pair<String, String>> {
        current?.flush()
        return sessions().entries.sortedByDescending { it.key }.map { (name, files) ->
            val byPart = files.associateBy { it.name.removePrefix(name) }
            val text = buildString {
                byPart[START]?.let { append(it.readText()) }
                if (byPart[OLDER] != null) append("    … the log was too long here …\n")
                byPart[OLDER]?.let { append(it.readText()) }
                byPart[RECENT]?.let { append(it.readText()) }
            }
            name to text
        }
    }

    private fun sessions(): Map<String, List<File>> =
        folder.listFiles().orEmpty().filter { it.name.startsWith("session-") }.groupBy { it.name.substringBefore('.') }

    private fun prune() {
        for ((_, files) in sessions().entries.sortedByDescending { it.key }.drop(keep)) files.forEach { it.delete() }
    }

    private companion object {
        const val START = ".1.log"
        const val OLDER = ".2.log"
        const val RECENT = ".3.log"
        const val MAX_NOTE = 16 * 1024
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
        val NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
    }
}

/** Writes a crash to [log] before Android closes the app. */
fun logCrashes(log: SessionLog) {
    val next = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching { log.note("CRASH on thread ${thread.name}\n${error.stackTraceToString()}") }
        next?.uncaughtException(thread, error)
    }
}
