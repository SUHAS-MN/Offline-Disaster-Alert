
package com.creaiteofflinemessenger

import java.util.concurrent.ConcurrentHashMap

data class ChallengeResult(
    val peerDeviceId: String,
    val responsePacket: MeshPacket
)

class PeerSessionManager(
    private val localDeviceId: String,
    private val identity: DeviceIdentity,
    private val encryption: DeviceEncryption
) {

    private val handshake = PeerHandshake(identity, encryption)

    private val pendingChallenges =
        ConcurrentHashMap<String, HandshakeChallenge>()

    private val pendingChallengeTimestamps =
        ConcurrentHashMap<String, Long>()

    private val sharedSecrets =
        ConcurrentHashMap<String, ByteArray>()

    fun hasActivePendingChallenge(
        peerDeviceId: String,
        maxAgeMs: Long = 15_000L
    ): Boolean {
        if (!pendingChallenges.containsKey(peerDeviceId)) return false
        val createdAt = pendingChallengeTimestamps[peerDeviceId] ?: return false
        return (System.currentTimeMillis() - createdAt) <= maxAgeMs
    }

    fun createChallenge(peerDeviceId: String): MeshPacket {
        val challenge = handshake.createChallenge(peerDeviceId)
        pendingChallenges[peerDeviceId] = challenge
        pendingChallengeTimestamps[peerDeviceId] = System.currentTimeMillis()

        return MeshPacket.createChallengePacket(challenge)
    }

    fun handleChallenge(packet: MeshPacket): ChallengeResult? {
        val challenge =
            MeshPacket.decodeChallenge(packet) ?: return null

        if (challenge.challengerId != packet.senderId) return null
        if (challenge.responderId != localDeviceId) return null

        val response = handshake.createResponse(challenge)
            ?: return null

        val secret = encryption.createSharedSecret(
            challenge.encryptionPublicKey
        )

        sharedSecrets[challenge.challengerId] = secret

        val responsePacket =
            MeshPacket.createResponsePacket(challenge, response)

        return ChallengeResult(
            peerDeviceId = challenge.challengerId,
            responsePacket = responsePacket
        )
    }

    fun handleResponse(packet: MeshPacket): Boolean {
        val response =
            MeshPacket.decodeResponse(packet) ?: return false

        if (response.responderId != packet.senderId) return false

        val challenge =
            pendingChallenges[response.responderId] ?: return false

        val verified = handshake.verifyResponse(
            challenge,
            response
        )

        if (!verified) return false

        val secret = encryption.createSharedSecret(
            response.encryptionPublicKey
        )

        sharedSecrets[response.responderId] = secret
        pendingChallenges.remove(response.responderId)
        pendingChallengeTimestamps.remove(response.responderId)

        return true
    }

    fun getSharedSecret(peerDeviceId: String): ByteArray? {
        return sharedSecrets[peerDeviceId]?.copyOf()
    }

    fun isAuthenticated(peerDeviceId: String): Boolean {
        return sharedSecrets.containsKey(peerDeviceId)
    }

    fun removePeer(peerDeviceId: String) {
        sharedSecrets.remove(peerDeviceId)
        pendingChallenges.remove(peerDeviceId)
        pendingChallengeTimestamps.remove(peerDeviceId)
    }
}
