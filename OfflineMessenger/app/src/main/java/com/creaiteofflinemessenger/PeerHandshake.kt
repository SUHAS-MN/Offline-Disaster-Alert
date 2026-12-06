
package com.creaiteofflinemessenger

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.LinkedHashSet

data class HandshakeChallenge(
    val challengerId: String,
    val responderId: String,
    val nonce: String,
    val signingPublicKey: String,
    val encryptionPublicKey: String,
    val signature: String
)

data class HandshakeResponse(
    val responderId: String,
    val nonce: String,
    val signingPublicKey: String,
    val encryptionPublicKey: String,
    val signature: String
)

class PeerHandshake(
    private val identity: DeviceIdentity,
    private val encryption: DeviceEncryption
) {

    private val usedIncomingNonces = LinkedHashSet<String>()
    private val pendingOutgoingNonces = LinkedHashSet<String>()

    private fun calculateDeviceId(publicKey: String): String {
        val bytes = Base64.decode(publicKey, Base64.NO_WRAP)

        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") {
                (it.toInt() and 0xff)
                    .toString(16)
                    .padStart(2, '0')
            }
    }

    private fun challengeData(
        challengerId: String,
        responderId: String,
        nonce: String,
        signingKey: String,
        encryptionKey: String
    ): ByteArray {
        return (
                "creAIte-challenge-v3\n" +
                        challengerId + "\n" +
                        responderId + "\n" +
                        nonce + "\n" +
                        signingKey + "\n" +
                        encryptionKey
                ).toByteArray(Charsets.UTF_8)
    }

    private fun responseData(
        challenge: HandshakeChallenge,
        responseSigningKey: String,
        responseEncryptionKey: String
    ): ByteArray {
        return (
                "creAIte-response-v3\n" +
                        challenge.challengerId + "\n" +
                        challenge.responderId + "\n" +
                        challenge.nonce + "\n" +
                        challenge.signingPublicKey + "\n" +
                        challenge.encryptionPublicKey + "\n" +
                        responseSigningKey + "\n" +
                        responseEncryptionKey
                ).toByteArray(Charsets.UTF_8)
    }

    @Synchronized
    private fun remember(
        set: LinkedHashSet<String>,
        nonce: String
    ): Boolean {
        if (!set.add(nonce)) return false

        while (set.size > 2000) {
            val iterator = set.iterator()
            iterator.next()
            iterator.remove()
        }

        return true
    }

    @Synchronized
    fun createChallenge(peerId: String): HandshakeChallenge {
        require(peerId.isNotBlank())
        require(peerId != identity.getDeviceId())

        val random = ByteArray(32)
        SecureRandom().nextBytes(random)

        val nonce = Base64.encodeToString(
            random,
            Base64.NO_WRAP
        )

        val signingKey = identity.getPublicKeyBase64()
        val encryptionKey = encryption.getPublicKeyBase64()

        val data = challengeData(
            identity.getDeviceId(),
            peerId,
            nonce,
            signingKey,
            encryptionKey
        )

        check(remember(pendingOutgoingNonces, nonce))

        return HandshakeChallenge(
            challengerId = identity.getDeviceId(),
            responderId = peerId,
            nonce = nonce,
            signingPublicKey = signingKey,
            encryptionPublicKey = encryptionKey,
            signature = Base64.encodeToString(
                identity.sign(data),
                Base64.NO_WRAP
            )
        )
    }

    @Synchronized
    fun createResponse(
        challenge: HandshakeChallenge
    ): HandshakeResponse {

        require(challenge.responderId == identity.getDeviceId())

        require(challenge.challengerId != identity.getDeviceId())

        require(
            calculateDeviceId(challenge.signingPublicKey) ==
                    challenge.challengerId
        )

        val challengeValid = identity.verify(
            challengeData(
                challenge.challengerId,
                challenge.responderId,
                challenge.nonce,
                challenge.signingPublicKey,
                challenge.encryptionPublicKey
            ),
            Base64.decode(challenge.signature, Base64.NO_WRAP),
            challenge.signingPublicKey
        )

        require(challengeValid) {
            "Invalid challenge signature"
        }

        check(
            remember(usedIncomingNonces, challenge.nonce)
        ) {
            "Challenge replay detected"
        }

        val responseSigningKey = identity.getPublicKeyBase64()
        val responseEncryptionKey = encryption.getPublicKeyBase64()

        val data = responseData(
            challenge,
            responseSigningKey,
            responseEncryptionKey
        )

        return HandshakeResponse(
            responderId = identity.getDeviceId(),
            nonce = challenge.nonce,
            signingPublicKey = responseSigningKey,
            encryptionPublicKey = responseEncryptionKey,
            signature = Base64.encodeToString(
                identity.sign(data),
                Base64.NO_WRAP
            )
        )
    }

    @Synchronized
    fun verifyResponse(
        challenge: HandshakeChallenge,
        response: HandshakeResponse
    ): Boolean {

        return try {
            if (challenge.challengerId != identity.getDeviceId()) {
                return false
            }

            if (challenge.signingPublicKey != identity.getPublicKeyBase64()) {
                return false
            }

            if (response.responderId != challenge.responderId) {
                return false
            }

            if (response.nonce != challenge.nonce) {
                return false
            }

            if (
                calculateDeviceId(response.signingPublicKey) !=
                response.responderId
            ) {
                return false
            }

            val data = responseData(
                challenge,
                response.signingPublicKey,
                response.encryptionPublicKey
            )

            val valid = identity.verify(
                data,
                Base64.decode(response.signature, Base64.NO_WRAP),
                response.signingPublicKey
            )

            if (!valid) return false

            pendingOutgoingNonces.remove(challenge.nonce)

        } catch (e: Exception) {
            false
        }
    }
}
