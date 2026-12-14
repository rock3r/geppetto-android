// SPDX-License-Identifier: Apache-2.0
// Tests for FileTransfers, written for this port. The download replays messages shaped like those
// in upstream's file-transfer fixtures.
package dev.sebastiano.geppetto.session.engine

import dev.sebastiano.geppetto.ard.protocol.FileTransferItem
import dev.sebastiano.geppetto.ard.protocol.FileTransferMessage
import dev.sebastiano.geppetto.ard.protocol.FileTransferMessage.Body
import dev.sebastiano.geppetto.ard.protocol.FileTransferSummary
import dev.sebastiano.geppetto.ard.wire.WireReader
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

class FileTransfersTest {
    private val sent = CopyOnWriteArrayList<FileTransferMessage>()

    private fun transfers() = FileTransfers(
        send = { sent += FileTransferMessage.parse(WireReader(it)) },
        waitForSendRoom = { },
        answerTimeout = 2.seconds,
    )

    private suspend fun waitFor(predicate: () -> Boolean) = withTimeout(5.seconds) { while (!predicate()) yield() }

    private class Source(override val name: String, val bytes: ByteArray) : UploadSource {
        override val size: Long get() = bytes.size.toLong()

        override fun open() = ByteArrayInputStream(bytes)
    }

    @Test fun anUploadSendsTheFileAndReturnsTheSavedName() { runBlocking {
        val transfers = transfers()
        val bytes = ByteArray(150_000) { it.toByte() }
        val upload = async { transfers.upload(Source("photo.jpg", bytes), "~/Downloads") }
        waitFor { sent.any { it.body == Body.End } }
        val id = sent.first().transferID
        transfers.receive(FileTransferMessage(id, Body.Received("photo 2.jpg", 0u)))
        assertEquals("photo 2.jpg", upload.await())

        val bodies = sent.map { it.body }
        assertEquals(Body.Destination("~/Downloads"), bodies[0])
        val summary = assertIs<Body.Summary>(bodies[1]).summary
        assertEquals(FileTransferSummary(1u, 150_000u, 151_552u, 1u, 0u), summary)
        val item = assertIs<Body.Item>(bodies[2]).item
        assertEquals(FileTransferItem.Kind.File, item.kind)
        assertEquals("photo.jpg", item.name)
        assertEquals(150_000uL, item.dataSize)
        val pieces = bodies.filterIsInstance<Body.Data>()
        assertEquals(listOf(65536, 65536, 18928), pieces.map { it.bytes.size })
        assertContentEquals(bytes, pieces.fold(ByteArray(0)) { a, b -> a + b.bytes })
        assertEquals(Body.End, bodies.last())
    } }

    @Test fun aRefusedUploadSaysWhere() { runBlocking {
        val transfers = transfers()
        val upload = async { runCatching { transfers.upload(Source("a.txt", byteArrayOf(1)), "/System") } }
        waitFor { sent.any { it.body == Body.End } }
        transfers.receive(FileTransferMessage(sent.first().transferID, Body.Received("a.txt", 5u)))
        val failure = assertIs<FileTransferFailure.Refused>(upload.await().exceptionOrNull())
        assertEquals("/System", failure.directory)
    } }

    @Test fun anUnansweredUploadTimesOut() { runBlocking {
        val failure = runCatching { transfers().upload(Source("a.txt", byteArrayOf(1)), "~") }.exceptionOrNull()
        assertIs<FileTransferFailure.NoAnswer>(failure)
    } }

    @Test fun aShortSourceFails() { runBlocking {
        val short = object : UploadSource {
            override val name = "short.bin"
            override val size = 10L

            override fun open() = ByteArrayInputStream(ByteArray(4))
        }
        assertIs<FileTransferFailure.SourceChanged>(runCatching { transfers().upload(short, "~") }.exceptionOrNull())
        assertEquals(Body.End, sent.last().body)
    } }

    @Test fun aDownloadBuildsTheFolderAndPicksAFreeName() { runBlocking {
        val directory = Files.createTempDirectory("download").toFile()
        try {
            java.io.File(directory, "linkdir").mkdir()
            val transfers = transfers()
            val download = async { transfers.download("/Users/dev/linkdir", directory) }
            waitFor { sent.isNotEmpty() }
            val fetch = sent.single()
            assertEquals(Body.Fetch("/Users/dev/linkdir"), fetch.body)
            val id = fetch.transferID
            val folder = FileTransferItem.Kind.Folder
            val file = FileTransferItem.Kind.File
            fun item(name: String, depth: Int, kind: FileTransferItem.Kind, size: Long = 0) =
                Body.Item(FileTransferItem(kind = kind, name = name, depth = depth.toUShort(), mode = 0u, dataSize = size.toULong()))
            for (
            body in listOf(
                Body.Summary(FileTransferSummary(0u, 15u, 8192u, 2u, 2u)),
                item("linkdir", 0, folder),
                item("a.txt", 1, file, 5),
                Body.Data("hello".encodeToByteArray()),
                item("sub", 1, folder),
                item("b.txt", 2, file, 10),
                Body.Data("0123456789".encodeToByteArray()),
                Body.End,
            )
            ) {
                transfers.receive(FileTransferMessage(id, body))
            }
            val made = download.await()
            assertEquals("linkdir 2", made.name)
            assertEquals("hello", java.io.File(made, "a.txt").readText())
            assertEquals("0123456789", java.io.File(made, "sub/b.txt").readText())
            assertTrue(directory.listFiles()!!.none { it.name.startsWith(".geppetto-partial") })
        } finally {
            directory.deleteRecursively()
        }
    } }

    @Test fun aMissingPathIsNotFoundAndLeavesNothing() { runBlocking {
        val directory = Files.createTempDirectory("download").toFile()
        try {
            val transfers = transfers()
            val download = async { runCatching { transfers.download("/nope", directory) } }
            waitFor { sent.isNotEmpty() }
            transfers.receive(FileTransferMessage(sent.single().transferID, Body.Aborted(-43)))
            assertIs<FileTransferFailure.NotFound>(download.await().exceptionOrNull())
            assertTrue(directory.listFiles()!!.isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    } }

    @Test fun closingFailsTransfersInProgress() { runBlocking {
        val directory = Files.createTempDirectory("download").toFile()
        try {
            val transfers = transfers()
            val download = async { runCatching { transfers.download("/a", directory) } }
            waitFor { sent.isNotEmpty() }
            transfers.close()
            assertIs<FileTransferFailure.SessionEnded>(download.await().exceptionOrNull())
            assertFailsWith<FileTransferFailure.SessionEnded> { transfers.download("/b", directory) }
        } finally {
            directory.deleteRecursively()
        }
    } }
}
