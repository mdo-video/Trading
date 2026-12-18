package it.mdovideo.trading

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi

/** Sblocco con il blocco schermo del telefono: impronta (o volto) e, se fallisce o la scegli, PIN, sequenza o password. */
object BiometricAuth {
    private const val TITLE = "Trading"
    private const val SUBTITLE = "Conferma che sei tu"

    /** Vero se il telefono ha un blocco schermo: senza, non c'è nulla da chiedere. */
    fun available(ctx: Context): Boolean = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Annullamenti fatti dall'utente: non sono errori da mostrare. */
    fun isCancel(code: Int): Boolean = code == 5 || code == 10 || code == 13

    /** Android 10 o più recente: la richiesta di sistema con impronta e, come alternativa, PIN, sequenza o password. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun prompt(activity: ComponentActivity, onSuccess: () -> Unit, onError: (code: Int, message: String) -> Unit) {
        val builder = BiometricPrompt.Builder(activity).setTitle(TITLE).setSubtitle(SUBTITLE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        builder.build().authenticate(
            CancellationSignal(),
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    onError(errorCode, errString?.toString().orEmpty())
                }
            },
        )
    }

    /** Android 8 e 9: la schermata di conferma del PIN, della sequenza o della password. */
    fun credentialIntent(ctx: Context): Intent? =
        ctx.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(TITLE, SUBTITLE)
}
