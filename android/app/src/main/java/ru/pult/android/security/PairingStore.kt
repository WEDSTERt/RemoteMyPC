package ru.pult.android.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Хранилище данных сопряжения (docs/protocol.md, раздел 4.1 и 7).
 * Токен шифруется AES/GCM ключом из Android Keystore (ключ не покидает устройство).
 * Адреса и отпечаток хранятся открыто: это не секрет, но нужны для переподключения.
 */
class PairingStore(context: Context) {

    private val prefs = context.getSharedPreferences("pult_secure", Context.MODE_PRIVATE)

    /** Сохранённые данные ПК после сопряжения. */
    data class Saved(
        val token: String,
        val fingerprint: String,
        val host: String?,
        val tailscaleHost: String?,
        val port: Int,
        val serverName: String,
    )

    fun save(data: Saved) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(data.token.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_FINGERPRINT, data.fingerprint)
            .putString(KEY_HOST, data.host)
            .putString(KEY_TS_HOST, data.tailscaleHost)
            .putInt(KEY_PORT, data.port)
            .putString(KEY_SERVER_NAME, data.serverName)
            .apply()
    }

    /** Сохранённые данные или null, если сопряжения не было. */
    fun load(): Saved? {
        val cipherText = prefs.getString(KEY_CIPHER, null) ?: return null
        val iv = prefs.getString(KEY_IV, null) ?: return null
        val fingerprint = prefs.getString(KEY_FINGERPRINT, null) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(TAG_BITS, Base64.decode(iv, Base64.NO_WRAP)),
        )
        val token = String(cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP)), Charsets.UTF_8)
        return Saved(
            token = token,
            fingerprint = fingerprint,
            host = prefs.getString(KEY_HOST, null),
            tailscaleHost = prefs.getString(KEY_TS_HOST, null),
            port = prefs.getInt(KEY_PORT, 8765),
            serverName = prefs.getString(KEY_SERVER_NAME, null) ?: "ПК",
        )
    }

    /** Обновить только адреса (после ответа auth, раздел 4.2). */
    fun updateAddresses(host: String?, tailscaleHost: String?, port: Int) {
        prefs.edit()
            .putString(KEY_HOST, host)
            .putString(KEY_TS_HOST, tailscaleHost)
            .putInt(KEY_PORT, port)
            .apply()
    }

    /** Забыть сопряжение (отзыв на телефоне или удаление данных). */
    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pult_token_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val KEY_CIPHER = "token_cipher"
        const val KEY_IV = "token_iv"
        const val KEY_FINGERPRINT = "fingerprint"
        const val KEY_HOST = "host"
        const val KEY_TS_HOST = "tailscale_host"
        const val KEY_PORT = "port"
        const val KEY_SERVER_NAME = "server_name"
    }
}
