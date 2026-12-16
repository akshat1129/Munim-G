package com.akshat.staffregister

import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akshat.staffregister.core.Dates
import com.akshat.staffregister.domain.Greetings
import com.akshat.staffregister.ui.navigation.StaffNavHost
import com.akshat.staffregister.ui.splash.EntranceSplash
import com.akshat.staffregister.ui.theme.StaffTheme
import com.akshat.staffregister.ui.theme.ThemeMode
import java.time.LocalTime
import kotlin.random.Random
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.fragment.app.FragmentActivity
import com.akshat.staffregister.ui.security.AppLock
import android.os.Build
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** A FragmentActivity (a ComponentActivity underneath) because the fingerprint/face prompt needs one (Phase S2). */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Phones stay upright: sideways there is too little height for the lists.
        // Tablets (and an unfolded foldable) may turn freely. Checked on every
        // create, so folding or unfolding a phone picks the right rule.
        requestedOrientation =
            if (resources.configuration.smallestScreenWidthDp < 600) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as StaffApp).container
        val fromNotification = intent?.getBooleanExtra(EXTRA_OPEN_TODAY, false) == true ||
            intent?.getBooleanExtra(EXTRA_OPEN_BACKUP, false) == true ||
            intent?.getBooleanExtra(EXTRA_OPEN_CARRY_OVER, false) == true
        if (savedInstanceState == null) handleIntent(intent)

        // The entrance plays on every open (a tap skips it). It is left out when opened from a
        // reminder, when the system has animations turned off, and when the screen is only being
        // recreated (rotation etc.).
        val showSplash = savedInstanceState == null && !fromNotification && ValueAnimator.areAnimatorsEnabled()
        val greetings = container.greetingSettings
        val firstOpen = greetings.firstOpen
        val greetingTitle = Greetings.title(LocalTime.now().hour, greetings.name.value, Random.Default, firstOpen)
        val greetingSubtitle = Greetings.subtitle(Random.Default, firstOpen)
        greetings.markOpened()

        val themeSettings = container.themeSettings
        // Paint the window in the chosen theme before the first frame, so nothing flashes white.
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val startDark = when (themeSettings.mode.value) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        window.setBackgroundDrawable(ColorDrawable(windowColor(startDark)))
        // With the app lock on, the recent-apps screen shows no picture of the books (Android 13+).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            lifecycleScope.launch { container.pinLock.hasPin.collect { setRecentsScreenshotEnabled(!it) } }
        }
        setContent {
            val mode by themeSettings.mode.collectAsStateWithLifecycle()
            val dark = when (mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Keep the status and navigation bar icons readable when the app theme differs from the system's.
            DisposableEffect(dark) {
                window.setBackgroundDrawable(ColorDrawable(windowColor(dark)))
                enableEdgeToEdge(
                    // Every screen starts with the red ledger header, so the status bar icons are always light.
                    statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.argb(0xE6, 0xF3, 0xEA, 0xDA),
                        android.graphics.Color.argb(0xE6, 0x1E, 0x16, 0x12)
                    ) { dark }
                )
                onDispose { }
            }
            StaffTheme(darkTheme = dark) {
                var splashDone by rememberSaveable { mutableStateOf(!showSplash) }
                val locked by container.pinLock.locked.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    // The app loads underneath while the entrance plays.
                    StaffNavHost(showPermissionPrompt = splashDone && !locked)
                    // The app lock (Phase S3) covers everything once the entrance is over.
                    if (splashDone) AppLock()
                    if (!splashDone) {
                        EntranceSplash(
                            dark = dark,
                            title = greetingTitle,
                            subtitle = greetingSubtitle,
                            onFinished = { splashDone = true }
                        )
                    }
                }
            }
        }
    }

    // The app lock (scope 12.2, Phase S3) closes again after the chosen time away.
    override fun onStart() {
        super.onStart()
        (application as StaffApp).container.pinLock.onForeground()
        // Back on screen: a new day may have begun meanwhile (Phase S2).
        (application as StaffApp).container.todayClock.refresh()
    }

    override fun onStop() {
        super.onStop()
        // A screen rebuilt for dark mode or font size is not "away".
        if (!isChangingConfigurations) (application as StaffApp).container.pinLock.onBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Attendance reminder -> today's register. Backup reminder -> Settings (backup section). Carry-over reminder -> its list. */
    private fun handleIntent(intent: Intent?) {
        val container = (application as StaffApp).container
        if (intent?.getBooleanExtra(EXTRA_OPEN_TODAY, false) == true) {
            container.attendanceDateRequest.value = Dates.today()
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_BACKUP, false) == true) {
            container.openSettingsRequest.value = true
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_CARRY_OVER, false) == true) {
            container.openCarryOverRequest.value = true
        }
    }

    private fun windowColor(dark: Boolean): Int =
        if (dark) android.graphics.Color.rgb(0x16, 0x10, 0x0D) else android.graphics.Color.rgb(0xFB, 0xF6, 0xEC)

    companion object {
        const val EXTRA_OPEN_TODAY = "open_attendance_today"
        const val EXTRA_OPEN_BACKUP = "open_backup_settings"
        const val EXTRA_OPEN_CARRY_OVER = "open_carry_over"
    }
}
