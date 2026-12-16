package com.akshat.staffregister.ui.security

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL

/**
 * Fingerprint or face unlock for the PIN lock (Phase S2). Any fingerprint or face the phone itself
 * accepts may open the lock ("weak" covers face unlock on most phones as well as fingerprints).
 * The PIN always works as well, and "Forgot PIN?" still goes through the phone's screen lock.
 */
object Biometrics {
    /** What the phone can do right now. */
    enum class Availability { READY, NOT_SET_UP, NONE }

    fun availability(context: Context): Availability =
        when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Availability.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Availability.NOT_SET_UP
            else -> Availability.NONE
        }

    /**
     * Shows the phone's fingerprint or face prompt. [onSuccess] runs when the phone accepts it;
     * [onFailure] when it is cancelled or the phone gives up (with the phone's own message, or null
     * when the owner chose "Use PIN" or closed it). A single wrong finger only shakes the prompt.
     */
    fun prompt(
        context: Context,
        title: String,
        subtitle: String?,
        onSuccess: () -> Unit,
        onFailure: (String?) -> Unit = {}
    ) {
        val activity = context.findActivity()
        if (activity == null) {
            onFailure(null)
            return
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { subtitle?.let { setSubtitle(it) } }
            .setAllowedAuthenticators(BIOMETRIC_WEAK)
            .setNegativeButtonText("Use PIN")
            .setConfirmationRequired(false)
            .build()
        runCatching {
            BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), resultOf(onSuccess, onFailure)).authenticate(info)
        }.onFailure { onFailure(null) }
    }

    /** Whether the phone can confirm the owner at all: by fingerprint or face, or by its own screen lock. */
    fun canConfirmOwner(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /**
     * Asks for the owner's fingerprint or face, with the phone's screen lock offered in its place.
     * [onFailure] gets the phone's message, or null when the owner closed it.
     */
    fun confirmOwner(context: Context, title: String, subtitle: String, onSuccess: () -> Unit, onFailure: (String?) -> Unit) {
        val activity = context.findActivity()
        if (activity == null) {
            onFailure(null)
            return
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .setConfirmationRequired(false)
            .build()
        runCatching {
            BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), resultOf(onSuccess, onFailure)).authenticate(info)
        }.onFailure { onFailure("The phone could not ask for a fingerprint. Try again.") }
    }

    private fun resultOf(onSuccess: () -> Unit, onFailure: (String?) -> Unit) = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            val quiet = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                errorCode == BiometricPrompt.ERROR_CANCELED
            onFailure(if (quiet) null else errString.toString())
        }
    }
}

/**
 * [Biometrics.availability], checked again whenever the app comes back to the screen, so adding a
 * fingerprint in the phone's Settings and returning shows the switch ready at once.
 */
@Composable
fun rememberBiometricAvailability(): Biometrics.Availability {
    val context = LocalContext.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return remember(lifecycleState) { Biometrics.availability(context) }
}

/** The FragmentActivity behind a Compose context (the prompt needs one; the lock uses it to leave the app). */
tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
