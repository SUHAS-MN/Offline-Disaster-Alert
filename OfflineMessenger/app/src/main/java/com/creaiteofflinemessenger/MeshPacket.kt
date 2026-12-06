
package com.creaiteofflinemessenger

import android.util.Base64
import org.json.JSONObject
import java.util.UUID

data class MeshPacket(
    val type: String,
    val messageId: String,
    val senderId: String,
    val destinationId: String,
    val ttl: Int,
    val body: ByteArray
) {
    fun encode(): ByteArray {
        val json = JSONObject().apply {
            put("type", type)
            put("messageId", messageId)
            put("senderId", senderId)
            put("destinationId", destinationId)
            put("ttl", ttl)
            put("body", Base64.encodeToString(body, Base64.NO_WRAP))
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }
    fun forwardedCopy(): MeshPacket? {
        if (ttl <= 1) return null

        return copy(
            ttl = ttl - 1
        )
    }

    companion object {
        const val DEFAULT_MESSAGE_TTL = 8
        const val TYPE_HELLO = "HELLO"
        const val TYPE_CHALLENGE = "CHALLENGE"
        const val TYPE_RESPONSE = "RESPONSE"
        const val TYPE_AUTH_SUCCESS = "AUTH_SUCCESS"
        const val TYPE_MESSAGE = "MESSAGE"
        const val TYPE_ALERT_OUTPUT_1 = "ALERT_OUTPUT_1"
        const val TYPE_ALERT_OUTPUT_2 = "ALERT_OUTPUT_2"
        const val TYPE_ALERT_OUTPUT_3 = "ALERT_OUTPUT_3"
        const val BROADCAST = "*"

        fun createChallengePacket(
            challenge: HandshakeChallenge,
            ttl: Int = DEFAULT_MESSAGE_TTL
        ): MeshPacket {
            val body = JSONObject().apply {
                put("challengerId", challenge.challengerId)
                put("responderId", challenge.responderId)
                put("nonce", challenge.nonce)
                put("signingPublicKey", challenge.signingPublicKey)
                put("encryptionPublicKey", challenge.encryptionPublicKey)
                put("signature", challenge.signature)
            }.toString().toByteArray(Charsets.UTF_8)

            return MeshPacket(
                type = TYPE_CHALLENGE,
                messageId = UUID.randomUUID().toString(),
                senderId = challenge.challengerId,
                destinationId = challenge.responderId,
                ttl = ttl,
                body = body
            )
        }

        fun createResponsePacket(
            challenge: HandshakeChallenge,
            response: HandshakeResponse,
            ttl: Int = DEFAULT_MESSAGE_TTL
        ): MeshPacket {
            val body = JSONObject().apply {
                put("responderId", response.responderId)
                put("nonce", response.nonce)
                put("signingPublicKey", response.signingPublicKey)
                put("encryptionPublicKey", response.encryptionPublicKey)
                put("signature", response.signature)
            }.toString().toByteArray(Charsets.UTF_8)

            return MeshPacket(
                type = TYPE_RESPONSE,
                messageId = UUID.randomUUID().toString(),
                senderId = response.responderId,
                destinationId = challenge.challengerId,
                ttl = ttl,
                body = body
            )
        }

        fun decodeChallenge(packet: MeshPacket): HandshakeChallenge? {
            return try {
                if (packet.type != TYPE_CHALLENGE) return null
                val json = JSONObject(String(packet.body, Charsets.UTF_8))

                HandshakeChallenge(
                    challengerId = json.getString("challengerId"),
                    responderId = json.getString("responderId"),
                    nonce = json.getString("nonce"),
                    signingPublicKey = json.getString("signingPublicKey"),
                    encryptionPublicKey = json.getString("encryptionPublicKey"),
                    signature = json.getString("signature")
                )
            } catch (_: Exception) {
                null
            }
        }

        fun decodeResponse(packet: MeshPacket): HandshakeResponse? {
            return try {
                if (packet.type != TYPE_RESPONSE) return null
                val json = JSONObject(String(packet.body, Charsets.UTF_8))

                HandshakeResponse(
                    responderId = json.getString("responderId"),
                    nonce = json.getString("nonce"),
                    signingPublicKey = json.getString("signingPublicKey"),
                    encryptionPublicKey = json.getString("encryptionPublicKey"),
                    signature = json.getString("signature")
                )
            } catch (_: Exception) {
                null
            }
        }

        fun createMessage(
            messageId: String,
            senderId: String,
            destinationId: String,
            encryptedBody: ByteArray,
            ttl: Int = DEFAULT_MESSAGE_TTL
        ): MeshPacket {
            return MeshPacket(
                type = TYPE_MESSAGE,
                messageId = messageId,
                senderId = senderId,
                destinationId = destinationId,
                ttl = ttl,
                body = encryptedBody
            )
        }
        fun decode(bytes: ByteArray): MeshPacket? {
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))

                MeshPacket(
                    type = json.getString("type"),
                    messageId = json.getString("messageId"),
                    senderId = json.getString("senderId"),
                    destinationId = json.getString("destinationId"),
                    ttl = json.getInt("ttl"),
                    body = Base64.decode(
                        json.getString("body"),
                        Base64.NO_WRAP
                    )
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
