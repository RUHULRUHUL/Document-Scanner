package com.bugbd.pdfocr.library

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.bugbd.pdfocr.R

/**
 * Asks for the phone's own fingerprint, face, PIN or pattern. This keeps others out of the app's lists;
 * it does not encrypt the files, and copies saved outside the app are not covered.
 */
object Lock {
    fun available(context: Context): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return if (Build.VERSION.SDK_INT >= 23) keyguard.isDeviceSecure else keyguard.isKeyguardSecure
    }

    fun ask(activity: FragmentActivity, onPass: () -> Unit) {
        // Only someone who knows the screen lock can switch it off, so without one there is nothing to ask.
        if (!available(activity)) return onPass()
        val prompt = BiometricPrompt(
            activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onPass()
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.unlock_title))
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build()
        )
    }
}
