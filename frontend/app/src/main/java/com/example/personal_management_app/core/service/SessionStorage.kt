package com.example.personal_management_app.core.service

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

interface SessionStorage {
    fun load(): UserSession?
    fun save(session: UserSession)
    fun clear()
}

class InMemorySessionStorage : SessionStorage {
    private var cached: UserSession? = null

    override fun load(): UserSession? = cached

    override fun save(session: UserSession) {
        cached = session
    }

    override fun clear() {
        cached = null
    }
}

@Singleton
class EncryptedSessionStorage @Inject constructor(
    @ApplicationContext context: Context
) : SessionStorage {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): UserSession? {
        val encodedIv = prefs.getString(KEY_IV, null) ?: return null
        val encodedCiphertext = prefs.getString(KEY_SESSION, null) ?: return null
        return runCatching {
            val iv = Base64.getDecoder().decode(encodedIv)
            val ciphertext = Base64.getDecoder().decode(encodedCiphertext)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
            json.decodeFromString<UserSession>(plaintext)
        }.onFailure {
            clear()
        }.getOrNull()
    }

    override fun save(session: UserSession) {
        runCatching {
            val plaintext = json.encodeToString(session).toByteArray(StandardCharsets.UTF_8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val ciphertext = cipher.doFinal(plaintext)
            prefs.edit()
                .putString(KEY_IV, Base64.getEncoder().encodeToString(cipher.iv))
                .putString(KEY_SESSION, Base64.getEncoder().encodeToString(ciphertext))
                .apply()
        }
    }

    override fun clear() {
        prefs.edit().remove(KEY_IV).remove(KEY_SESSION).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val PREFS_NAME = "auth_session_prefs"
        const val KEY_IV = "session_iv"
        const val KEY_SESSION = "session_ciphertext"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "personal_management_session_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
