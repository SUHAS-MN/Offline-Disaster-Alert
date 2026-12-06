
package com.creaiteofflinemessenger

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

class DeviceIdentity {

    companion object {
        private const val KEY_ALIAS = "creAIte_device_identity_v1"
    }

    @Synchronized
    fun getOrCreateKeyPair(): KeyPair {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)

        if (keyStore.containsAlias(KEY_ALIAS)) {
            val privateKey =
                keyStore.getKey(KEY_ALIAS, null) as java.security.PrivateKey

            val publicKey =
                keyStore.getCertificate(KEY_ALIAS).publicKey

            return KeyPair(publicKey, privateKey)
        }

        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            "AndroidKeyStore"
        )

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or
                    KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(
                ECGenParameterSpec("secp256r1")
            )
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()

        generator.initialize(spec)

        return generator.generateKeyPair()
    }

    fun getDeviceId(): String {
        val publicKey = getOrCreateKeyPair().public.encoded

        val hash = MessageDigest.getInstance("SHA-256")
            .digest(publicKey)

        return hash.joinToString("") {
            (it.toInt() and 0xff)
                .toString(16)
                .padStart(2, '0')
        }
    }

    fun getPublicKeyBase64(): String {
        return Base64.encodeToString(
            getOrCreateKeyPair().public.encoded,
            Base64.NO_WRAP
        )
    }

    fun sign(data: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA256withECDSA")

        signature.initSign(getOrCreateKeyPair().private)
        signature.update(data)

        return signature.sign()
    }

    fun verify(
        data: ByteArray,
        signedData: ByteArray,
        publicKeyBase64: String
    ): Boolean {
        return try {
            val publicKeyBytes = Base64.decode(
                publicKeyBase64,
                Base64.NO_WRAP
            )

            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(
                    X509EncodedKeySpec(publicKeyBytes)
                )

            val signature = Signature.getInstance("SHA256withECDSA")

            signature.initVerify(publicKey)
            signature.update(data)

            signature.verify(signedData)
        } catch (exception: Exception) {
            false
        }
    }
}

