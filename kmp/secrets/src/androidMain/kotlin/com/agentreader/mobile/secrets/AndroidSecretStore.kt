package com.agentreader.mobile.secrets

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore: an AES-GCM key that never leaves the TEE/StrongBox, with the ciphertext in a
 * private file. No extra dependency, and the credential is unreadable without the device unlock.
 */
class AndroidSecretStore(context: Context, private val alias: String) : SecretStore {

    private val file = File(context.filesDir, "secrets.bin")
    private val lock = Any()

    override fun get(key: String): String? = synchronized(lock) {
        val blob = readAll()[key] ?: return null
        runCatching { decrypt(blob) }.getOrNull()
    }

    override fun put(key: String, value: String?) {
        synchronized(lock) {
            val all = readAll().toMutableMap()
            if (value.isNullOrBlank()) {
                all.remove(key)
            } else {
                val blob = runCatching { encrypt(value) }.getOrNull() ?: return
                all[key] = blob
            }
            writeAll(all)
        }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(value.toByteArray())
        // iv || ciphertext, base64: the IV is not secret and has to be stored next to the body.
        val combined = ByteArray(iv.size + body.size)
        iv.copyInto(combined)
        body.copyInto(combined, iv.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String {
        val combined = Base64.decode(blob, Base64.NO_WRAP)
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val body = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(body))
    }

    private fun readAll(): Map<String, String> = runCatching {
        if (!file.exists()) return@runCatching emptyMap()
        file.readLines()
            .filter { it.isNotBlank() && '\t' in it }
            .associate { line -> line.substringBefore('\t') to line.substringAfter('\t') }
    }.getOrDefault(emptyMap())

    private fun writeAll(values: Map<String, String>) {
        file.parentFile?.mkdirs()
        val text = values.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        file.writeText(text)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}

/**
 * The Android host hands over its `Application` context once, at startup.
 *
 * A KMP common API cannot take a `Context`, and threading one through every caller of
 * `createSecretStore` would leak Android types into `:ui`. Failing loudly beats silently storing
 * credentials in a place nobody can read.
 */
object SecretsAndroid {

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    internal fun requireContext(): Context = appContext
        ?: error("SecretsAndroid.init(context) 必须在 Application.onCreate 里调用")
}

actual fun createSecretStore(namespace: String, directory: String): SecretStore =
    AndroidSecretStore(SecretsAndroid.requireContext(), "$namespace.secrets")
