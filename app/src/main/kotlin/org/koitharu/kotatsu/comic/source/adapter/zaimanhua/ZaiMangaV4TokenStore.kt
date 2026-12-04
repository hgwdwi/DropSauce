package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * App-private V4 bearer-token storage.
 *
 * The token is encrypted with an Android Keystore AES-256-GCM key and written only beneath
 * noBackupFilesDir. No password is accepted or stored here. Callers must obtain the bearer token
 * through a legitimate user-authorized flow and explicitly ask the user before saving it.
 */
internal class ZaiMangaV4TokenStore(context: Context) {

    private val appContext = context.applicationContext
    private val file = AtomicFile(File(appContext.noBackupFilesDir, TOKEN_FILE_NAME))

    @Synchronized
    fun save(token: String) {
        require(isValidToken(token)) { "账户 Token 格式无效" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val payload = byteArrayOf(VERSION) + cipher.iv + encrypted
        var output: java.io.FileOutputStream? = null
        try {
            output = file.startWrite()
            output.write(payload)
            file.finishWrite(output)
        } catch (failure: Throwable) {
            output?.let(file::failWrite)
            throw failure
        }
    }

    @Synchronized
    fun read(): String? {
        if (!file.baseFile.isFile) return null
        return try {
            val payload = file.openRead().use { input ->
                require(input.available() in MIN_PAYLOAD_BYTES..MAX_PAYLOAD_BYTES)
                input.readBytes()
            }
            require(payload[0] == VERSION)
            val iv = payload.copyOfRange(1, 1 + GCM_IV_BYTES)
            val ciphertext = payload.copyOfRange(1 + GCM_IV_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val token = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            if (isValidToken(token)) token else null
        } catch (_: Exception) {
            clear()
            null
        }
    }

    @Synchronized
    fun clear() {
        file.delete()
        runCatching {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun isValidToken(token: String): Boolean = isValidZaiMangaV4Token(token)
    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "drop_sauce_zaimanhua_v4_bearer"
        const val TOKEN_FILE_NAME = "zaimanhua-v4-token.bin"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val MIN_PAYLOAD_BYTES = 1 + GCM_IV_BYTES + 16
        const val MAX_PAYLOAD_BYTES = 1 + GCM_IV_BYTES + MAX_TOKEN_CHARS + 16
        const val MAX_TOKEN_CHARS = 4096
        val TOKEN_PATTERN = Regex("[A-Za-z0-9._~+/-]{1,4096}={0,}")
    }
}

/** Shared validation for persisted and outbound bearer tokens; rejects header injection. */
internal fun isValidZaiMangaV4Token(token: String): Boolean =
    token.length in 1..4096 && Regex("[A-Za-z0-9._~+/-]{1,4096}={0,}").matches(token)
