package app.calm.nashub.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Passwords and login tokens, encrypted with a key that lives in the phone's Android Keystore
 * (it never leaves the device and isn't part of backups or exports).
 */
class Secrets(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    @Synchronized
    fun put(name: String, value: String?) {
        if (value.isNullOrEmpty()) {
            prefs.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }

    @Synchronized
    fun get(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return runCatching {
            val data = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
            String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    fun nasPassword(nasId: String) = get("pwd_$nasId")
    fun setNasPassword(nasId: String, pwd: String?) = put("pwd_$nasId", pwd)
    fun nasToken(nasId: String) = get("qtoken_$nasId")
    fun setNasToken(nasId: String, token: String?) = put("qtoken_$nasId", token)

    /** Sign-in for web pages that ask with a browser login box (HTTP authentication). */
    fun httpAuth(host: String, realm: String): Pair<String, String>? =
        get("auth_${host}_$realm")?.split('\n', limit = 2)?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    fun setHttpAuth(host: String, realm: String, user: String, pass: String) = put("auth_${host}_$realm", "$user\n$pass")

    fun clearAll() = prefs.edit().clear().apply()

    companion object {
        private const val ALIAS = "nashub_secrets"
    }
}

/**
 * Certificates the user chose to trust, per host (for NAS pages using their own, self-signed certificate).
 * Pinned by SHA-256 fingerprint: if the certificate on that host ever changes, the app asks again.
 */
class CertStore(context: Context) {
    private val prefs = context.getSharedPreferences("certs", Context.MODE_PRIVATE)

    fun isTrusted(host: String, fingerprint: String): Boolean =
        prefs.getStringSet(host.lowercase(), emptySet())!!.contains(fingerprint)

    fun trust(host: String, fingerprint: String) {
        val key = host.lowercase()
        val set = prefs.getStringSet(key, emptySet())!!.toMutableSet().apply { add(fingerprint) }
        prefs.edit().putStringSet(key, set).apply()
    }

    fun clear() = prefs.edit().clear().apply()

    companion object {
        fun fingerprint(cert: X509Certificate): String = fingerprint(cert.encoded)

        fun fingerprint(der: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }
    }
}
