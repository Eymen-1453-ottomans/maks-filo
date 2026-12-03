// MAKS Filo – parmak izi / yüz tanıma ile giriş (bilgiler cihazda şifreli saklanır)
package tr.com.maks.filo.core

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlin.coroutines.resume

@Serializable data class SavedLogin(val id: String, val password: String)

object Biometric {
    lateinit var activity: FragmentActivity
    private val prefs by lazy {
        val key = MasterKey.Builder(activity).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(activity, "maks_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }
    /** Cihazda parmak izi / yüz tanıma kurulu mu? */
    fun available(c: Context = activity): Boolean =
        BiometricManager.from(c).canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    fun enabled(kind: String): Boolean = try { Prefs.bool("bio_$kind") && prefs.getString("login_$kind", null) != null } catch (e: Exception) { false }
    fun enable(kind: String, id: String, password: String) {
        prefs.edit().putString("login_$kind", JSON.encodeToString(SavedLogin.serializer(), SavedLogin(id, password))).apply()
        Prefs.setBool("bio_$kind", true)
    }
    fun disable(kind: String) { try { prefs.edit().remove("login_$kind").apply() } catch (_: Exception) {}; Prefs.setBool("bio_$kind", false) }

    /** Parmak izi / yüz sorulur; onaylanırsa true */
    suspend fun authenticate(): Boolean = suspendCancellableCoroutine { cont ->
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(true) }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { if (cont.isActive) cont.resume(false) }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("MAKS Filo").setSubtitle(t("bio_reason"))
            .setAllowedAuthenticators(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
            .setNegativeButtonText(t("cancel")).build()
        prompt.authenticate(info)
    }
    /** Önce biyometrik doğrulama, sonra kayıtlı giriş bilgisi */
    suspend fun unlock(kind: String): SavedLogin? {
        val raw = try { prefs.getString("login_$kind", null) } catch (e: Exception) { null } ?: return null
        if (!authenticate()) return null
        return try { JSON.decodeFromString(SavedLogin.serializer(), raw) } catch (e: Exception) { null }
    }
}
