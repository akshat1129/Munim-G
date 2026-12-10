package com.akshat.staffregister.data.backup

import android.content.Context
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.domain.DriveBackupLogic
import com.akshat.staffregister.domain.DriveFile
import com.akshat.staffregister.domain.DriveState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/** The app's own area of the owner's Google Drive (scope 12.1). A fake stands in for it in tests. */
interface DriveStore {
    suspend fun list(): List<DriveFile>
    suspend fun upload(name: String, text: String): DriveFile
    suspend fun download(id: String): String
    suspend fun delete(id: String)
}

/** Google needs the owner to sign in (again) before Drive can be used. */
class DriveAuthException(message: String) : Exception(message)

/** What the Drive backup remembers between runs. */
interface DriveStatusStore {
    val enabled: Boolean
    val lastSuccessAt: Long
    val lastRows: Int
    fun setState(state: DriveState, error: String? = null)
    fun markSuccess(atMillis: Long, rows: Int)
}

class DriveSettings(context: Context) : DriveStatusStore {
    private val prefs = context.applicationContext.getSharedPreferences("drive_backup", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean("enabled", false))
    val enabledFlow: StateFlow<Boolean> = _enabled.asStateFlow()
    override val enabled: Boolean get() = _enabled.value

    private val _lastSuccess = MutableStateFlow(prefs.getLong("last_success_at", 0L))
    val lastSuccessFlow: StateFlow<Long> = _lastSuccess.asStateFlow()
    override val lastSuccessAt: Long get() = _lastSuccess.value

    override val lastRows: Int get() = prefs.getInt("last_rows", 0)

    private val _state = MutableStateFlow(
        if (!_enabled.value) DriveState.OFF
        else runCatching { DriveState.valueOf(prefs.getString("state", null) ?: "") }.getOrDefault(DriveState.WAITING)
    )
    val state: StateFlow<DriveState> = _state.asStateFlow()

    private val _error = MutableStateFlow(prefs.getString("error", null))
    val error: StateFlow<String?> = _error.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean("enabled", on).commit()
        _enabled.value = on
        setState(if (on) DriveState.WAITING else DriveState.OFF)
    }

    override fun setState(state: DriveState, error: String?) {
        prefs.edit().putString("state", state.name).putString("error", error).commit()
        _state.value = state
        _error.value = error
    }

    override fun markSuccess(atMillis: Long, rows: Int) {
        prefs.edit().putLong("last_success_at", atMillis).putInt("last_rows", rows).commit()
        _lastSuccess.value = atMillis
        setState(DriveState.UP_TO_DATE)
    }
}

/** How a run ended, for the background job: done, try again later, or give up until something changes. */
enum class DriveRunResult { DONE, RETRY, FAILED }

/**
 * One Drive backup: a complete snapshot of all three laterals, checked first, uploaded, then old
 * copies tidied (one per day, last 14 days). A backup that fails the check, or is suddenly empty,
 * is never uploaded, so it can never replace a good one.
 */
class DriveBackupManager(
    private val snapshot: suspend () -> BackupSnapshot,
    private val status: DriveStatusStore,
    private val today: () -> String = { Dates.today() },
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** One Drive backup at a time: the daily, after-change and "now" jobs never run side by side (Phase S2). */
    private val running = Mutex()

    suspend fun backUp(store: DriveStore): DriveRunResult = running.withLock { backUpOnce(store) }

    private suspend fun backUpOnce(store: DriveStore): DriveRunResult {
        return try {
            val s = snapshot()
            val rows = s.rowCount
            val refuse = DriveBackupLogic.refuseReason(BackupValidator.structuralErrors(s), rows, status.lastRows)
            if (refuse != null) {
                status.setState(DriveState.FAILED, "Not uploaded: $refuse.")
                return DriveRunResult.FAILED
            }
            val now = clock()
            // A newer change replaces a waiting job; once an upload has started, it and the tidy-up
            // of old copies finish first, so a run is never cut off halfway (Phase S2).
            withContext(NonCancellable) {
                store.upload(DriveBackupLogic.fileName(today(), now), BackupCodec.encode(s))
                DriveBackupLogic.toDelete(store.list()).forEach { runCatching { store.delete(it.id) } }
                status.markSuccess(now, rows)
            }
            DriveRunResult.DONE
        } catch (e: CancellationException) {
            throw e
        } catch (e: DriveAuthException) {
            status.setState(DriveState.NEEDS_SIGN_IN, e.message)
            DriveRunResult.FAILED
        } catch (e: IOException) {
            status.setState(DriveState.WAITING, "Waiting for the internet.")
            DriveRunResult.RETRY
        } catch (e: Exception) {
            status.setState(DriveState.FAILED, "Backup failed: ${e.message ?: e.javaClass.simpleName}.")
            DriveRunResult.RETRY
        }
    }
}

/** Every record in the backup (audit rows aside): used to notice a backup that is suddenly empty. */
val BackupSnapshot.rowCount: Int
    get() = employees.size + wageRates.size + attendance.size + ledger.size + parties.size + registerEntries.size +
        itemCategories.size + items.size + bills.size + billLines.size
