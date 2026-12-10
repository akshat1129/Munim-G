package com.akshat.staffregister.data.backup

import com.akshat.staffregister.domain.DriveBackupLogic
import com.akshat.staffregister.domain.DriveFile
import com.akshat.staffregister.domain.DriveState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Phase S1: automatic Google Drive backup (scope 12.1), against a fake Drive. */
class DriveBackupTest {
    private val day = 86_400_000L

    private fun file(date: String, at: Long, id: String = "$date@$at") = DriveFile(id, DriveBackupLogic.fileName(date, at), at)

    private class FakeDrive : DriveStore {
        val files = mutableListOf<Pair<DriveFile, String>>()
        var offline = false
        var signedOut = false
        private var n = 0
        private fun check() {
            if (offline) throw IOException("no internet")
            if (signedOut) throw DriveAuthException("Sign in again")
        }
        override suspend fun list() = check().let { files.map { it.first } }
        override suspend fun upload(name: String, text: String): DriveFile {
            check()
            val f = DriveFile("f${n++}", name, 1_000L * n)
            files += f to text
            return f
        }
        override suspend fun download(id: String) = check().let { files.first { it.first.id == id }.second }
        override suspend fun delete(id: String) { check(); files.removeAll { it.first.id == id } }
    }

    private class MemoryStatus(override val enabled: Boolean = true) : DriveStatusStore {
        var state = DriveState.WAITING
        var error: String? = null
        override var lastSuccessAt = 0L
        override var lastRows = 0
        override fun setState(state: DriveState, error: String?) { this.state = state; this.error = error }
        override fun markSuccess(atMillis: Long, rows: Int) { lastSuccessAt = atMillis; lastRows = rows; state = DriveState.UP_TO_DATE }
    }

    @Test fun namesCarryTheDayAndOthersAreIgnored() {
        assertEquals("2026-12-05", DriveBackupLogic.dateOf(DriveBackupLogic.fileName("2026-12-05", 123)))
        assertNull(DriveBackupLogic.dateOf("notes.txt"))
        val stray = DriveFile("x", "notes.txt", 1)
        assertTrue(stray !in DriveBackupLogic.toDelete(listOf(stray)))
    }

    @Test fun keepsTheNewestOfEachDayForFourteenDays() {
        val files = (1..20).flatMap { d ->
            val date = "2026-11-%02d".format(d)
            listOf(file(date, d * day), file(date, d * day + 5_000))
        }
        val deleted = DriveBackupLogic.toDelete(files).toSet()
        val kept = files - deleted
        assertEquals(14, kept.size)
        assertEquals((7..20).map { "2026-11-%02d".format(it) }, kept.map { DriveBackupLogic.dateOf(it.name) }.sortedBy { it })
        assertTrue(kept.all { it.createdAt % day == 5_000L }) // the later copy of each day
    }

    @Test fun restoreChoicesAreOnePerDayNewestFirst() {
        val files = listOf(file("2026-12-01", 10), file("2026-12-01", 20), file("2026-12-03", 30), DriveFile("x", "notes.txt", 1))
        val choices = DriveBackupLogic.restoreChoices(files)
        assertEquals(listOf("2026-12-03", "2026-12-01"), choices.map { DriveBackupLogic.dateOf(it.name) })
        assertEquals(20L, choices[1].createdAt)
    }

    @Test fun refusesABrokenOrSuddenlyEmptyBackup() {
        assertTrue(DriveBackupLogic.refuseReason(listOf("duplicate party ids"), 10, 10)!!.contains("safety check"))
        assertTrue(DriveBackupLogic.refuseReason(emptyList(), 0, 40)!!.contains("empty"))
        assertNull(DriveBackupLogic.refuseReason(emptyList(), 0, 0))   // a new, empty app
        assertNull(DriveBackupLogic.refuseReason(emptyList(), 35, 40)) // fewer rows is normal (deletes)
    }

    @Test fun uploadsAValidBackupThatRestoresToTheSameData() = runTest {
        val drive = FakeDrive()
        val status = MemoryStatus()
        val manager = DriveBackupManager({ sampleSnapshotWithRegister() }, status, { "2026-12-05" }, { 42L })
        assertEquals(DriveRunResult.DONE, manager.backUp(drive))
        assertEquals(DriveState.UP_TO_DATE, status.state)
        assertEquals(42L, status.lastSuccessAt)
        assertEquals(sampleSnapshotWithRegister().rowCount, status.lastRows)
        val (f, text) = drive.files.single()
        assertEquals("2026-12-05", DriveBackupLogic.dateOf(f.name))
        assertEquals(sampleSnapshotWithRegister(), BackupCodec.decode(text))
    }

    @Test fun neverUploadsASuddenlyEmptyBackup() = runTest {
        val drive = FakeDrive()
        val status = MemoryStatus().apply { lastRows = 25 }
        val empty = sampleSnapshot().copy(employees = emptyList(), wageRates = emptyList(), attendance = emptyList(), ledger = emptyList())
        val manager = DriveBackupManager({ empty }, status, { "2026-12-05" }, { 1L })
        assertEquals(DriveRunResult.FAILED, manager.backUp(drive))
        assertEquals(DriveState.FAILED, status.state)
        assertTrue(drive.files.isEmpty())
        assertEquals(25, status.lastRows)
    }

    @Test fun waitsForTheInternetAndAsksToSignInAgain() = runTest {
        val drive = FakeDrive().apply { offline = true }
        val status = MemoryStatus()
        val manager = DriveBackupManager({ sampleSnapshot() }, status, { "2026-12-05" }, { 1L })
        assertEquals(DriveRunResult.RETRY, manager.backUp(drive))
        assertEquals(DriveState.WAITING, status.state)
        drive.offline = false
        drive.signedOut = true
        assertEquals(DriveRunResult.FAILED, manager.backUp(drive))
        assertEquals(DriveState.NEEDS_SIGN_IN, status.state)
        assertEquals(0L, status.lastSuccessAt)
    }

    @Test fun tidiesOldCopiesAfterAnUpload() = runTest {
        val drive = FakeDrive()
        val status = MemoryStatus()
        var today = "2026-12-01"
        val manager = DriveBackupManager({ sampleSnapshot() }, status, { today }, { 1L })
        repeat(3) { manager.backUp(drive) } // three the same day: one kept
        assertEquals(1, drive.files.size)
        (2..20).forEach { d -> today = "2026-12-%02d".format(d); manager.backUp(drive) }
        assertEquals(14, drive.files.size)
        assertEquals("2026-12-07", drive.files.map { DriveBackupLogic.dateOf(it.first.name)!! }.min())
    }

    // ----- Phase S2 -----

    /** A Drive whose uploads wait until [gate] opens, counting how many run at once. */
    private class SlowDrive : DriveStore {
        val gate = CompletableDeferred<Unit>()
        var running = 0
        var mostAtOnce = 0
        var uploads = 0
        override suspend fun list() = emptyList<DriveFile>()
        override suspend fun upload(name: String, text: String): DriveFile {
            running++
            mostAtOnce = maxOf(mostAtOnce, running)
            gate.await()
            running--
            uploads++
            return DriveFile("f$uploads", name, uploads.toLong())
        }
        override suspend fun download(id: String) = ""
        override suspend fun delete(id: String) {}
    }

    @Test fun runsNeverOverlap() = runTest {
        val drive = SlowDrive()
        val manager = DriveBackupManager({ sampleSnapshot() }, MemoryStatus(), { "2026-12-05" }, { 1L })
        val a = launch { manager.backUp(drive) }
        val b = launch { manager.backUp(drive) }
        advanceUntilIdle()
        assertEquals(1, drive.mostAtOnce)
        drive.gate.complete(Unit)
        a.join(); b.join()
        assertEquals(2, drive.uploads)
        assertEquals(1, drive.mostAtOnce)
    }

    @Test fun anUploadThatHasStartedIsNotCutOff() = runTest {
        val drive = SlowDrive()
        val status = MemoryStatus()
        val manager = DriveBackupManager({ sampleSnapshot() }, status, { "2026-12-05" }, { 7L })
        val job = launch { manager.backUp(drive) }
        advanceUntilIdle() // the upload is under way
        val cancelling = launch { job.cancelAndJoin() } // a newer change replaces the job
        advanceUntilIdle()
        drive.gate.complete(Unit)
        cancelling.join()
        assertEquals(1, drive.uploads)
        assertEquals(7L, status.lastSuccessAt)
    }
}
