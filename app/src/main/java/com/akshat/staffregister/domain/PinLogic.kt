package com.akshat.staffregister.domain

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The optional app lock (scope 12.2; the whole app since Phase S3). Pure rules, unit tested: the PIN
 * is only ever kept as a salted, slow hash; the app locks again after the chosen time away; after
 * five wrong tries in a row each further try waits longer (Phase S2): 30 seconds, 1 minute,
 * 5 minutes, then 15 minutes.
 */
object PinLogic {
    const val LENGTH = 4

    /** When the owner may have the app lock again after it leaves the screen (Phase S3). 0 = at once. */
    val LOCK_AFTER_CHOICES_MS = listOf(0L, 60_000L, 5 * 60_000L, 15 * 60_000L)
    const val DEFAULT_LOCK_AFTER_MS = 0L

    /**
     * After the app itself opened another app (the share sheet, the file picker, Google sign-in),
     * coming back within this time does not lock, so a share or a restore is not interrupted.
     */
    const val RETURN_GRACE_MS = 10 * 60_000L

    /** "Immediately", "After 1 minute", "After 5 minutes". */
    fun lockAfterLabel(ms: Long): String = when {
        ms <= 0 -> "Immediately"
        ms == 60_000L -> "After 1 minute"
        else -> "After ${ms / 60_000} minutes"
    }
    const val TRIES_BEFORE_PAUSE = 5

    /** The first pause, after the fifth wrong try in a row. */
    const val PAUSE_MS = 30_000L

    /** The pause after the 5th, 6th, 7th, and 8th or later wrong try in a row (Phase S2). */
    val PAUSES_MS = listOf(PAUSE_MS, 60_000L, 5 * 60_000L, 15 * 60_000L)
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256

    /** Exactly four digits. */
    fun isValid(pin: String): Boolean = pin.length == LENGTH && pin.all { it in '0'..'9' }

    fun newSalt(random: SecureRandom = SecureRandom()): ByteArray = ByteArray(16).also { random.nextBytes(it) }

    /** PBKDF2 with HMAC-SHA256: the stored form of a PIN. */
    fun hash(pin: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** Compares in constant time, so the check does not leak how many bytes matched. */
    fun matches(pin: String, salt: ByteArray, stored: ByteArray, iterations: Int = ITERATIONS): Boolean =
        isValid(pin) && MessageDigest.isEqual(hash(pin, salt, iterations), stored)

    /**
     * True when the app was away long enough to lock again: [lockAfterMs] or more (0 = any time
     * away). Not when it went to another app the owner opened from it ([returnExpectedAt]) and came
     * back within [RETURN_GRACE_MS] (or the lock time, if longer). A clock set back counts as away.
     */
    fun shouldRelock(backgroundSince: Long?, now: Long, lockAfterMs: Long, returnExpectedAt: Long? = null): Boolean {
        if (backgroundSince == null) return false
        val away = now - backgroundSince
        if (returnExpectedAt != null) {
            val sinceAsked = now - returnExpectedAt
            if (sinceAsked in 0 until maxOf(RETURN_GRACE_MS, lockAfterMs)) return false
        }
        return away < 0 || away >= lockAfterMs
    }

    /** How long [wrongInARow] wrong tries in a row make the owner wait (0 = no pause yet). */
    fun pauseMs(wrongInARow: Int): Long =
        if (wrongInARow < TRIES_BEFORE_PAUSE) 0L
        else PAUSES_MS[minOf(wrongInARow - TRIES_BEFORE_PAUSE, PAUSES_MS.size - 1)]

    /**
     * Milliseconds still to wait before another try (0 = may try now). If the phone's clock was set
     * back since the last wrong try, the whole pause starts again, so turning the clock back never
     * shortens it.
     */
    fun waitMs(wrongInARow: Int, lastWrongAt: Long, now: Long): Long {
        val pause = pauseMs(wrongInARow)
        if (pause == 0L) return 0L
        val elapsed = now - lastWrongAt
        if (elapsed < 0) return pause
        return (pause - elapsed).coerceAtLeast(0)
    }

    /** "Too many wrong tries. Try again in 45 seconds." (or "in 5 minutes"). */
    fun waitText(waitMs: Long): String {
        val seconds = (waitMs + 999) / 1000
        val time = when {
            seconds < 60 -> if (seconds == 1L) "1 second" else "$seconds seconds"
            else -> ((seconds + 59) / 60).let { if (it == 1L) "1 minute" else "$it minutes" }
        }
        return "Too many wrong tries. Try again in $time."
    }
}
