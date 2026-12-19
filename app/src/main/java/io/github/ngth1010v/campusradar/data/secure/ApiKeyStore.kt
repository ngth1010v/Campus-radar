package io.github.ngth1010v.campusradar.data.secure

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API keys, encrypted with a non-exportable AES-256-GCM key in Android Keystore. Ciphertext lives in
 * no_backup/, so it never reaches cloud backup. One file per provider. Never logged.
 */
class ApiKeyStore(private val context: Context) {
    private val dir get() = File(context.noBackupFilesDir, "keys").apply { mkdirs() }

    fun get(provider: String): String? = runCatching {
        val bytes = File(dir, "$provider.bin").takeIf { it.exists() }?.readBytes() ?: return null
        val iv = bytes.copyOfRange(1, 1 + bytes[0])
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(bytes, 1 + iv.size, bytes.size - 1 - iv.size))
    }.getOrNull()

    fun put(provider: String, apiKey: String) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(apiKey.trim().toByteArray())
        File(dir, "$provider.bin").writeBytes(byteArrayOf(iv.size.toByte()) + iv + ct)
    }

    fun has(provider: String) = File(dir, "$provider.bin").exists()

    fun delete(provider: String) {
        File(dir, "$provider.bin").delete()
    }

    /** Delete-all: every key file and the Keystore alias itself. */
    fun wipe() {
        dir.deleteRecursively()
        runCatching { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(ALIAS) }
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /** Masked for display: "AIza…x9Qk". */
    fun masked(provider: String): String? = get(provider)?.let { if (it.length <= 8) "••••" else it.take(4) + "…" + it.takeLast(4) }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "campusradar_api_keys"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
