
package com.creaiteofflinemessenger

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object MessageCrypto {

    private const val NONCE_SIZE = 12
    private const val SALT_SIZE = 32
    private const val TAG_SIZE = 128

    private fun hkdf(
        sharedSecret: ByteArray,
        salt: ByteArray,
        info: ByteArray
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")

        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(sharedSecret)

        mac.init(SecretKeySpec(prk, "HmacSHA256"))

        return mac.doFinal(info + byteArrayOf(1)).copyOf(32)
    }

    private fun createAad(
        messageId: String,
        senderId: String,
        destinationId: String
    ): ByteArray {
        val fields = listOf(messageId, senderId, destinationId)
            .map { it.toByteArray(Charsets.UTF_8) }

        val size = fields.sumOf { 4 + it.size }
        val buffer = ByteBuffer.allocate(size)

        fields.forEach {
            buffer.putInt(it.size)
            buffer.put(it)
        }

        return buffer.array()
    }

    fun encrypt(
        sharedSecret: ByteArray,
        plaintext: ByteArray,
        messageId: String,
        senderId: String,
        destinationId: String
    ): ByteArray {

        require(sharedSecret.isNotEmpty())

        val salt = ByteArray(SALT_SIZE)
        SecureRandom().nextBytes(salt)

        val key = hkdf(
            sharedSecret,
            salt,
            "creAIte-message-v1".toByteArray()
        )

        val nonce = ByteArray(NONCE_SIZE)
        SecureRandom().nextBytes(nonce)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")

        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(TAG_SIZE, nonce)
        )

        cipher.updateAAD(
            createAad(messageId, senderId, destinationId)
        )

        val encrypted = cipher.doFinal(plaintext)

        return ByteBuffer.allocate(
            salt.size + nonce.size + encrypted.size
        )
            .put(salt)
            .put(nonce)
            .put(encrypted)
            .array()
    }

    fun decrypt(
        sharedSecret: ByteArray,
        encryptedData: ByteArray,
        messageId: String,
        senderId: String,
        destinationId: String
    ): ByteArray {

        require(sharedSecret.isNotEmpty())
        require(encryptedData.size >= SALT_SIZE + NONCE_SIZE + 16) {
            "Invalid encrypted message"
        }

        val buffer = ByteBuffer.wrap(encryptedData)

        val salt = ByteArray(SALT_SIZE)
        val nonce = ByteArray(NONCE_SIZE)

        buffer.get(salt)
        buffer.get(nonce)

        val encrypted = ByteArray(buffer.remaining())
        buffer.get(encrypted)

        val key = hkdf(
            sharedSecret,
            salt,
            "creAIte-message-v1".toByteArray()
        )

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")

        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(TAG_SIZE, nonce)
        )

        cipher.updateAAD(
            createAad(messageId, senderId, destinationId)
        )

        return cipher.doFinal(encrypted)
    }
}
