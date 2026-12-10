package com.akshat.staffregister.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.akshat.staffregister.domain.PinLogic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the PIN's salted hash is kept, never the PIN itself; also the wrong-try count (so closing
 * the app does not reset the pause) and whether fingerprint or face unlock is on (Phase S2).
 * The "security" preferences are left out of Android's own backup (res/xml backup rules).
 */
interface PinStore {
    var salt: ByteArray?
    var hash: ByteArray?
    var wrongInARow: Int
    var lastWrongAt: Long
    var biometricOn: Boolean
    /** How long the app may be away before it locks again (Phase S3; 0 = immediately). */
    var lockAfterMs: Long
}

class PrefsPinStore(context: Context) : PinStore {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("security", Context.MODE_PRIVATE)

    override var salt: ByteArray?
        get() = prefs.getString("pin_salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) { prefs.edit().putString("pin_salt", value?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).commit() }

    override var hash: ByteArray?
        get() = prefs.getString("pin_hash", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) { prefs.edit().putString("pin_hash", value?.let { Base64.encodeToString(it, Base64.NO_WRAP) }).commit() }

    override var wrongInARow: Int
        get() = prefs.getInt("wrong_in_a_row", 0)
        set(value) { prefs.edit().putInt("wrong_in_a_row", value).commit() }

    override var lastWrongAt: Long
        get() = prefs.getLong("last_wrong_at", 0L)
        set(value) { prefs.edit().putLong("last_wrong_at", value).commit() }

    override var biometricOn: Boolean
        get() = prefs.getBoolean("biometric_on", false)
        set(value) { prefs.edit().putBoolean("biometric_on", value).commit() }

    override var lockAfterMs: Long
        get() = prefs.getLong("lock_after_ms", PinLogic.DEFAULT_LOCK_AFTER_MS)
        set(value) { prefs.edit().putLong("lock_after_ms", value).commit() }
}

/**
 * The app lock (scope 12.2; the whole app since Phase S3). Locked whenever a PIN is set and it has
 * not been entered in this visit. Unlocking lasts until the app has been away for the chosen time
 * ([lockAfterMs], immediately by default) or is closed.
 *
 * Every PIN typed anywhere (the lock screen, Change PIN, Remove PIN, turning fingerprint unlock on)
 * goes through [unlock] or [confirm], so all of them count towards the same pause, and the count is
 * saved. The checks hash the PIN slowly on purpose: call them off the main thread.
 */
class PinLock(private val store: PinStore, private val clock: () -> Long = System::currentTimeMillis) {
    private val _hasPin = MutableStateFlow(store.hash != null)
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    private val _locked = MutableStateFlow(store.hash != null)
    /** True while the app must show the lock screen. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private val _biometricOn = MutableStateFlow(store.hash != null && store.biometricOn)
    /** True when fingerprint or face may open the lock as well as the PIN (Phase S2). */
    val biometricOn: StateFlow<Boolean> = _biometricOn.asStateFlow()

    private val _lockAfterMs = MutableStateFlow(store.lockAfterMs)
    /** How long the app may be away before it locks again (Phase S3). */
    val lockAfterMs: StateFlow<Long> = _lockAfterMs.asStateFlow()

    private var backgroundSince: Long? = null
    private var returnExpectedAt: Long? = null

    fun setLockAfter(ms: Long) {
        store.lockAfterMs = ms
        _lockAfterMs.value = ms
    }

    /**
     * The app is about to open another app for the owner (share sheet, file picker, Google sign-in):
     * coming back from it soon does not lock (Phase S3).
     */
    fun expectReturn() {
        returnExpectedAt = clock()
    }

    /** Milliseconds to wait before the next try after several wrong ones (0 = may try). */
    @Synchronized
    fun waitMs(): Long = PinLogic.waitMs(store.wrongInARow, store.lastWrongAt, clock())

    /** True when [pin] is right; the lock then opens. Wrong tries count towards the pause. */
    @Synchronized
    fun unlock(pin: String): Boolean {
        if (!confirm(pin)) return false
        _locked.value = false
        return true
    }

    /**
     * Checks [pin] where the PIN is asked again (Change PIN, Remove PIN, turning fingerprint unlock
     * on). Counts towards the same pause as the lock screen; false while a pause runs.
     */
    @Synchronized
    fun confirm(pin: String): Boolean {
        if (waitMs() > 0) return false
        if (matches(pin)) {
            clearWrongTries()
            return true
        }
        store.wrongInARow = store.wrongInARow + 1
        store.lastWrongAt = clock()
        return false
    }

    private fun matches(pin: String): Boolean {
        val salt = store.salt ?: return false
        val hash = store.hash ?: return false
        return PinLogic.matches(pin, salt, hash)
    }

    private fun clearWrongTries() {
        if (store.wrongInARow != 0) store.wrongInARow = 0
    }

    /** Sets (or replaces) the PIN. The app stays unlocked for this visit. Fingerprint unlock stays as it was. */
    @Synchronized
    fun setPin(pin: String): Boolean {
        if (!PinLogic.isValid(pin)) return false
        val salt = PinLogic.newSalt()
        store.salt = salt
        store.hash = PinLogic.hash(pin, salt)
        _hasPin.value = true
        _locked.value = false
        clearWrongTries()
        return true
    }

    /** Turns the PIN off (after the current PIN, or the phone's own screen lock, was confirmed), and fingerprint unlock with it. */
    @Synchronized
    fun removePin() {
        store.hash = null
        store.salt = null
        store.biometricOn = false
        _biometricOn.value = false
        _hasPin.value = false
        _locked.value = false
        clearWrongTries()
    }

    /** Fingerprint or face unlock on or off. Only possible while a PIN is set; the caller asks for the PIN first. */
    @Synchronized
    fun setBiometricOn(on: Boolean): Boolean {
        if (on && !_hasPin.value) return false
        store.biometricOn = on
        _biometricOn.value = on
        return true
    }

    /** The phone confirmed the owner's fingerprint or face: the lock opens, as with the right PIN. */
    @Synchronized
    fun unlockWithBiometric(): Boolean {
        if (!_biometricOn.value) return false
        clearWrongTries()
        _locked.value = false
        return true
    }

    fun onBackground() {
        backgroundSince = clock()
    }

    fun onForeground() {
        if (_hasPin.value && PinLogic.shouldRelock(backgroundSince, clock(), _lockAfterMs.value, returnExpectedAt)) {
            _locked.value = true
        }
        backgroundSince = null
        returnExpectedAt = null
    }
}
