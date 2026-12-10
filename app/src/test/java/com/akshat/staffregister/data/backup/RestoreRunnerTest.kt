package com.akshat.staffregister.data.backup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Phase S2: a restore runs outside the Settings screen and always reports how it ended. */
@OptIn(ExperimentalCoroutinesApi::class)
class RestoreRunnerTest {
    private val snapshot = sampleSnapshot()

    @Test fun oneRestoreAtATimeAndTheResultWaitsToBeShown() = runTest {
        val gate = CompletableDeferred<Unit>()
        val appScope = TestScope(StandardTestDispatcher(testScheduler))
        val runner = RestoreRunner({ gate.await(); RestoreSummary(1, 2, 3, 4) }, appScope)
        assertTrue(runner.start(snapshot))
        assertEquals(RestoreRunner.State.Running, runner.state.value)
        assertFalse(runner.start(snapshot)) // a second tap does nothing
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(runner.state.value is RestoreRunner.State.Finished)
        runner.acknowledge()
        assertEquals(RestoreRunner.State.Idle, runner.state.value)
    }

    @Test fun noSafetyCopyMeansNoRestoreAndSaysWhy() = runTest {
        val appScope = TestScope(StandardTestDispatcher(testScheduler))
        val runner = RestoreRunner({ throw SafetyCopyException(IOException("disk full")) }, appScope)
        runner.start(snapshot)
        advanceUntilIdle()
        assertEquals(RestoreRunner.State.Finished(BackupMessages.SAFETY_COPY_FAILED), runner.state.value)
    }

    @Test fun anyOtherFailureSaysNothingChanged() = runTest {
        val appScope = TestScope(StandardTestDispatcher(testScheduler))
        val runner = RestoreRunner({ throw IllegalStateException("boom") }, appScope)
        runner.start(snapshot)
        advanceUntilIdle()
        assertEquals(RestoreRunner.State.Finished(BackupMessages.RESTORE_FAILED), runner.state.value)
    }
}
