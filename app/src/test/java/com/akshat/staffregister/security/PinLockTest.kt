package com.akshat.staffregister.security

import com.akshat.staffregister.domain.PinLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase S1: the optional PIN (scope 12.2). Phase S2: growing pauses, fingerprint/face.
 * Phase S3: a lock for the whole app, with a chosen time before it locks again.
 */
class PinLockTest {
    private class MemoryStore : PinStore {
        override var salt: ByteArray? = null
        override var hash: ByteArray? = null
        override var wrongInARow: Int = 0
        override var lastWrongAt: Long = 0L
        override var biometricOn: Boolean = false
        override var lockAfterMs: Long = PinLogic.DEFAULT_LOCK_AFTER_MS
    }

    private var now = 1_000_000L
    private val store = MemoryStore()
    private fun lock() = PinLock(store) { now }

    @Test fun onlyFourDigitsAreAPin() {
        assertTrue(PinLogic.isValid("0420"))
        assertFalse(PinLogic.isValid("420"))
        assertFalse(PinLogic.isValid("04201"))
        assertFalse(PinLogic.isValid("04a0"))
        assertFalse(lock().setPin("12"))
    }

    @Test fun offByDefaultSoNothingIsLocked() {
        val l = lock()
        assertFalse(l.hasPin.value)
        assertFalse(l.locked.value)
        l.onBackground(); now += 10 * 60_000; l.onForeground()
        assertFalse(l.locked.value)
    }

    @Test fun thePinIsStoredOnlyAsASaltedHash() {
        lock().setPin("2580")
        val hash = store.hash!!
        assertEquals(32, hash.size)
        assertFalse(String(hash, Charsets.ISO_8859_1).contains("2580"))
        // The same PIN with another salt gives another hash.
        val other = PinLogic.hash("2580", PinLogic.newSalt())
        assertNotEquals(hash.toList(), other.toList())
        assertTrue(PinLogic.matches("2580", store.salt!!, hash))
        assertFalse(PinLogic.matches("2581", store.salt!!, hash))
    }

    @Test fun aSetPinLocksTheNextVisitAndOpensWithTheRightPin() {
        lock().setPin("2580")
        val next = lock() // the app opened again
        assertTrue(next.hasPin.value)
        assertTrue(next.locked.value)
        assertFalse(next.unlock("1111"))
        assertTrue(next.locked.value)
        assertTrue(next.unlock("2580"))
        assertFalse(next.locked.value)
    }

    @Test fun locksAgainImmediatelyByDefault() {
        val l = lock()
        l.setPin("2580")
        assertFalse(l.locked.value)
        l.onBackground(); now += 1_000; l.onForeground()
        assertTrue(l.locked.value)
    }

    @Test fun locksAgainOnlyAfterTheChosenTime() {
        val l = lock()
        l.setPin("2580")
        l.setLockAfter(5 * 60_000L)
        l.onBackground(); now += 5 * 60_000L - 1; l.onForeground()
        assertFalse(l.locked.value)
        l.onBackground(); now += 5 * 60_000L; l.onForeground()
        assertTrue(l.locked.value)
        // The choice is kept for the next visit.
        assertEquals(5 * 60_000L, lock().lockAfterMs.value)
    }

    @Test fun comingBackFromAShareTheAppOpenedDoesNotLock() {
        val l = lock()
        l.setPin("2580")
        l.expectReturn(); l.onBackground(); now += 3 * 60_000L; l.onForeground()
        assertFalse(l.locked.value)
        // Used once: the next time away locks as usual.
        l.onBackground(); now += 1_000; l.onForeground()
        assertTrue(l.locked.value)
    }

    @Test fun theShareGraceEndsAfterTenMinutes() {
        val l = lock()
        l.setPin("2580")
        l.expectReturn(); l.onBackground(); now += PinLogic.RETURN_GRACE_MS; l.onForeground()
        assertTrue(l.locked.value)
    }

    @Test fun aClockSetBackCountsAsAway() {
        assertTrue(PinLogic.shouldRelock(backgroundSince = 100_000, now = 50_000, lockAfterMs = 15 * 60_000L))
        assertFalse(PinLogic.shouldRelock(backgroundSince = null, now = 50_000, lockAfterMs = 0))
    }

    @Test fun lockAfterChoicesReadPlainly() {
        assertEquals(
            listOf("Immediately", "After 1 minute", "After 5 minutes", "After 15 minutes"),
            PinLogic.LOCK_AFTER_CHOICES_MS.map { PinLogic.lockAfterLabel(it) }
        )
    }

    @Test fun fiveWrongTriesMeanAShortPause() {
        lock().setPin("2580")
        val l = lock()
        repeat(5) { assertFalse(l.unlock("0000")) }
        assertEquals(PinLogic.PAUSE_MS, l.waitMs())
        assertFalse(l.unlock("2580")) // even the right PIN waits
        now += PinLogic.PAUSE_MS
        assertEquals(0L, l.waitMs())
        assertTrue(l.unlock("2580"))
    }

    @Test fun changingAndRemovingThePin() {
        val l = lock()
        l.setPin("2580")
        assertTrue(l.confirm("2580"))
        l.setPin("1397")
        assertFalse(l.confirm("2580"))
        assertTrue(l.confirm("1397"))
        l.removePin()
        assertNull(store.hash)
        assertNull(store.salt)
        assertFalse(l.hasPin.value)
        assertFalse(lock().locked.value)
    }

    // ----- Phase S2 -----

    @Test fun pausesGrowWithEveryWrongTryAfterTheFifth() {
        assertEquals(0L, PinLogic.pauseMs(4))
        assertEquals(30_000L, PinLogic.pauseMs(5))
        assertEquals(60_000L, PinLogic.pauseMs(6))
        assertEquals(5 * 60_000L, PinLogic.pauseMs(7))
        assertEquals(15 * 60_000L, PinLogic.pauseMs(8))
        assertEquals(15 * 60_000L, PinLogic.pauseMs(30))
    }

    @Test fun eachWrongTryAfterAPauseBringsALongerOne() {
        lock().setPin("2580")
        val l = lock()
        repeat(5) { assertFalse(l.unlock("0000")) }
        now += PinLogic.pauseMs(5)
        assertFalse(l.unlock("0000"))
        assertEquals(60_000L, l.waitMs())
        now += 60_000L
        assertFalse(l.unlock("0000"))
        assertEquals(5 * 60_000L, l.waitMs())
    }

    @Test fun theCountSurvivesTheAppBeingClosed() {
        lock().setPin("2580")
        val first = lock()
        repeat(5) { first.unlock("0000") }
        val reopened = lock() // killing the app no longer resets the pause
        assertEquals(PinLogic.PAUSE_MS, reopened.waitMs())
        assertFalse(reopened.unlock("2580"))
        now += PinLogic.PAUSE_MS
        assertTrue(reopened.unlock("2580"))
        assertEquals(0, store.wrongInARow)
    }

    @Test fun changeAndRemoveCountTowardsTheSamePause() {
        val l = lock()
        l.setPin("2580")
        repeat(5) { assertFalse(l.confirm("1111")) }
        assertTrue(l.waitMs() > 0)
        assertFalse(l.confirm("2580")) // the right PIN waits too
        now += PinLogic.PAUSE_MS
        assertTrue(l.confirm("2580"))
        assertEquals(0L, l.waitMs())
    }

    @Test fun settingTheClockBackNeverShortensAPause() {
        lock().setPin("2580")
        val l = lock()
        repeat(5) { l.unlock("0000") }
        now -= 24 * 3_600_000L
        assertEquals(PinLogic.PAUSE_MS, l.waitMs())
    }

    @Test fun theWaitIsSaidInSecondsOrMinutes() {
        assertEquals("Too many wrong tries. Try again in 30 seconds.", PinLogic.waitText(30_000))
        assertEquals("Too many wrong tries. Try again in 1 second.", PinLogic.waitText(400))
        assertEquals("Too many wrong tries. Try again in 1 minute.", PinLogic.waitText(60_000))
        assertEquals("Too many wrong tries. Try again in 5 minutes.", PinLogic.waitText(4 * 60_000 + 1))
        assertEquals("Too many wrong tries. Try again in 15 minutes.", PinLogic.waitText(15 * 60_000))
    }

    @Test fun fingerprintUnlockNeedsAPinAndGoesWithIt() {
        val l = lock()
        assertFalse(l.setBiometricOn(true)) // no PIN yet
        assertFalse(l.biometricOn.value)
        l.setPin("2580")
        assertTrue(l.setBiometricOn(true))
        assertTrue(lock().biometricOn.value) // remembered
        l.setPin("1397")
        assertTrue(l.biometricOn.value) // a new PIN keeps it
        l.removePin()
        assertFalse(l.biometricOn.value)
        assertFalse(store.biometricOn)
    }

    @Test fun fingerprintOpensTheLockAndClearsWrongTries() {
        lock().setPin("2580")
        val off = lock()
        assertFalse(off.unlockWithBiometric()) // not turned on
        assertTrue(off.locked.value)
        off.setBiometricOn(true)
        val l = lock()
        repeat(3) { l.unlock("0000") }
        assertTrue(l.unlockWithBiometric())
        assertFalse(l.locked.value)
        assertEquals(0, store.wrongInARow)
    }
}
