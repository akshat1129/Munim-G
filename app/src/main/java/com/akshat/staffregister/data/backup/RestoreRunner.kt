package com.akshat.staffregister.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs a restore in the app's own scope (Phase S2), so leaving Settings never cancels it, and keeps
 * its result until Settings shows it. One restore at a time.
 */
class RestoreRunner(private val restore: suspend (BackupSnapshot) -> RestoreSummary, private val scope: CoroutineScope) {
    sealed interface State {
        data object Idle : State
        data object Running : State
        /** Finished, with the message to show (what was restored, or why nothing changed). */
        data class Finished(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Starts restoring [snapshot]. False (and nothing starts) while another restore runs. */
    fun start(snapshot: BackupSnapshot): Boolean {
        synchronized(this) {
            if (_state.value == State.Running) return false
            _state.value = State.Running
        }
        scope.launch {
            val message = try {
                BackupMessages.resultText(restore(snapshot))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SafetyCopyException) {
                BackupMessages.SAFETY_COPY_FAILED
            } catch (e: Exception) {
                BackupMessages.RESTORE_FAILED
            }
            _state.value = State.Finished(message)
        }
        return true
    }

    /** The result was shown: back to idle. */
    fun acknowledge() {
        if (_state.value is State.Finished) _state.value = State.Idle
    }
}
