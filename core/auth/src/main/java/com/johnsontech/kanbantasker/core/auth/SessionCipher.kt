package com.johnsontech.kanbantasker.core.auth

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject

data class EncryptedValue(
    val ciphertext: ByteArray,
    val iv: ByteArray,
    val keyVersion: Int = 1,
)

class SessionCipher
    @Inject
    constructor() {
        fun encrypt(value: ByteArray): EncryptedValue {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            return EncryptedValue(cipher.doFinal(value), cipher.iv)
        }

        fun decrypt(value: EncryptedValue): ByteArray {
            require(value.keyVersion == 1) { "Unsupported session-key version." }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, value.iv))
            return cipher.doFinal(value.ciphertext)
        }

        fun deleteKey() {
            val store = keyStore()
            store.deleteEntry(KEY_ALIAS)
            check(!store.containsAlias(KEY_ALIAS)) { "The previous session key is still present." }
        }

        private fun getOrCreateKey(): SecretKey {
            val store = keyStore()
            (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
                init(
                    KeyGenParameterSpec
                        .Builder(
                            KEY_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .setRandomizedEncryptionRequired(true)
                        .build(),
                )
                generateKey()
            }
        }

        private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }

        private companion object {
            const val KEYSTORE_PROVIDER = "AndroidKeyStore"
            const val KEY_ALIAS = "kanban_tasker_session_v1"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val TAG_LENGTH_BITS = 128
        }
    }
