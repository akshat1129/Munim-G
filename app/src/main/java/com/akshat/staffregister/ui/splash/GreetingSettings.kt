package com.akshat.staffregister.ui.splash

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The optional name used in the greeting. */
class GreetingSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("greeting", Context.MODE_PRIVATE)

    private val _name = MutableStateFlow(prefs.getString("name", "") ?: "")
    val name: StateFlow<String> = _name.asStateFlow()

    /** An update of an earlier install (which was surely opened before), rather than a new install. */
    private val updated: Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime > info.firstInstallTime
    }.getOrDefault(false)

    /**
     * True until the app has been opened once (Phase U2: no "Welcome back" on the first open). A
     * phone updated from before U2 has no "opened" flag yet, but it was opened: it is no first open.
     */
    val firstOpen: Boolean get() = !prefs.getBoolean("opened", false) && !updated && !prefs.contains("last_shown_at")

    fun markOpened() {
        if (firstOpen) prefs.edit().putBoolean("opened", true).apply()
    }

    fun setName(value: String) {
        val clean = value.trim().take(30)
        prefs.edit().putString("name", clean).commit()
        _name.value = clean
    }
}
