package com.example.vocabvault

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelTransferTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun appendOnlyWithMatchingRange() {
        assertEquals(40L, resumeOffset(206, "bytes 40-99/100", 40, 100))
        assertEquals(0L, resumeOffset(200, null, 40, 100))
        assertThrows(TransferFailure::class.java) { resumeOffset(206, "bytes 0-99/100", 40, 100) }
        assertThrows(TransferFailure::class.java) { resumeOffset(403, null, 0, 100) }
        assertThrows(IOException::class.java) { resumeOffset(503, null, 0, 100) }
    }

    @Test fun shortResponseCanResumeWithoutDuplicatingBytes() = runBlocking {
        val part = directory.newFile("model.part")
        val interrupted = runCatching {
            writeResponse("abc".byteInputStream(), part, 0, 6) {}
        }.exceptionOrNull()
        assertTrue(interrupted is IOException)
        val progress = mutableListOf<Long>()
        val offset = resumeOffset(206, "bytes 3-5/6", part.length(), 6)
        writeResponse("def".byteInputStream(), part, offset, 6) { progress.add(it) }
        assertEquals("abcdef", part.readText())
        assertEquals(listOf(3L, 6L), progress)
    }

    @Test fun ignoredRangeReplacesThePartialFile() = runBlocking {
        val part = directory.newFile("model.part")
        part.writeText("old")
        val offset = resumeOffset(200, null, part.length(), 6)
        writeResponse("abcdef".byteInputStream(), part, offset, 6) {}
        assertEquals("abcdef", part.readText())
    }

    @Test fun installOnlyAfterExactHashMatch() = runBlocking {
        val target = File(directory.root, "model.litertlm")
        val part = directory.newFile("model.part")
        part.writeText("abc")
        val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val error = runCatching { verifyAndInstall(part, target, "0" + digest.drop(1)) }.exceptionOrNull()
        assertTrue(error is TransferFailure)
        assertFalse(target.exists())
        assertFalse(part.exists())
        part.writeText("abc")
        verifyAndInstall(part, target, digest)
        assertEquals("abc", target.readText())
        assertFalse(part.exists())
    }

    @Test fun downloadsUseSeparateWorkFilesAndNotifications() {
        assertEquals(catalog.size, catalog.map { it.workName }.distinct().size)
        assertEquals(catalog.size, catalog.map { it.filename }.distinct().size)
        assertEquals(catalog.size, catalog.map { it.notificationId }.distinct().size)
        assertEquals(catalog.size, catalog.map { it.lock }.distinct().size)
        val gemma = catalog.single { it.id == "gemma-3-1b" }
        assertEquals("model-download", gemma.workName)
        assertEquals("gemma-3-1b-1325ae366d31.litertlm", gemma.filename)
    }

    @Test fun chatOnlyOffersFinishedAndManualFiles() {
        val rows = catalog.mapIndexed { index, spec ->
            DownloadRow(spec, File(directory.root, spec.filename), "", 10, ready = index == 1)
        }
        val manual = directory.newFile("gemma.litertlm")
        val library = LibraryState(rows, listOf(manual))
        assertEquals(listOf(rows[1].file, manual), library.installed)
        assertEquals(listOf(manual), library.copy(rows = rows.drop(2)).installed)
    }
}
