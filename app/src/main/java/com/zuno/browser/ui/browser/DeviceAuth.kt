package com.zuno.browser.ui.browser

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * "Confirm it's you" via the framework only (no androidx.biometric dependency), on every API
 * level Zuno supports:
 *  - 30+: BiometricPrompt with BIOMETRIC_WEAK or DEVICE_CREDENTIAL
 *  - 29: BiometricPrompt with device credential allowed
 *  - 26–28: KeyguardManager's confirm-device-credential screen
 */
class DeviceAuth internal constructor(
    private val activity: Activity?,
    private val title: String,
    private val subtitle: String,
    private val launchLegacy: (android.content.Intent) -> Unit,
    private val setPending: ((() -> Unit)?) -> Unit,
) {
    /** True when the device has a fingerprint, face, PIN, pattern or password we can check. */
    fun available(): Boolean {
        val act = activity ?: return false
        if (Build.VERSION.SDK_INT >= 30) {
            val bm = act.getSystemService(BiometricManager::class.java) ?: return false
            return bm.canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
        }
        return act.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    }

    /** True while a prompt is showing (it may take the activity through stop/start). */
    var busy = false
        private set
    private var passedAt = 0L

    /** Whether a prompt is up or just passed: callers that re-lock on resume should skip then. */
    fun settling(): Boolean = busy || android.os.SystemClock.elapsedRealtime() - passedAt < 3_000

    internal fun finish(passed: Boolean) {
        busy = false
        if (passed) passedAt = android.os.SystemClock.elapsedRealtime()
    }

    /** Shows the system prompt; [onSuccess] runs on the main thread only if the user passes it. */
    fun authenticate(onSuccess: () -> Unit) {
        val act = activity ?: return
        if (busy) return
        busy = true
        if (Build.VERSION.SDK_INT >= 29) {
            val builder = BiometricPrompt.Builder(act).setTitle(title).setSubtitle(subtitle)
            if (Build.VERSION.SDK_INT >= 30) builder.setAllowedAuthenticators(AUTHENTICATORS)
            else @Suppress("DEPRECATION") builder.setDeviceCredentialAllowed(true)
            builder.build().authenticate(
                CancellationSignal(),
                ContextCompat.getMainExecutor(act),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        finish(true)
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = finish(false)
                },
            )
        } else {
            val km = act.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            @Suppress("DEPRECATION")
            val intent = km.createConfirmDeviceCredentialIntent(title, subtitle) ?: return finish(false)
            setPending(onSuccess)
            launchLegacy(intent)
        }
    }

    private companion object {
        @android.annotation.SuppressLint("InlinedApi")
        const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    }
}

@Composable
fun rememberDeviceAuth(title: String, subtitle: String): DeviceAuth {
    val activity = LocalActivity.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val currentPending by rememberUpdatedState(pending)
    val holder = remember { arrayOfNulls<DeviceAuth>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val cb = currentPending
        pending = null
        val ok = result.resultCode == Activity.RESULT_OK
        holder[0]?.finish(ok)
        if (ok) cb?.invoke()
    }
    return remember(activity, title, subtitle) {
        DeviceAuth(activity, title, subtitle, launchLegacy = { launcher.launch(it) }, setPending = { pending = it })
            .also { holder[0] = it }
    }
}
