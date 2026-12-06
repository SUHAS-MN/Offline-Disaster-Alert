
package com.creaiteofflinemessenger

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement

class DeviceEncryption {

    companion object {
        private const val KEY_ALIAS = "creAIte_ecdh_key_v1"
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
            KeyProperties.PURPOSE_AGREE_KEY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .build()

        generator.initialize(spec)
        return generator.generateKeyPair()
    }

    fun getPublicKeyBase64(): String {
        return Base64.encodeToString(
            getOrCreateKeyPair().public.encoded,
            Base64.NO_WRAP
        )
    }

    fun createSharedSecret(peerPublicKeyBase64: String): ByteArray {
        val peerKeyBytes = Base64.decode(
            peerPublicKeyBase64,
            Base64.NO_WRAP
        )

        val peerPublicKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(peerKeyBytes))

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(getOrCreateKeyPair().private)
        agreement.doPhase(peerPublicKey, true)

        return agreement.generateSecret()
    }
}

