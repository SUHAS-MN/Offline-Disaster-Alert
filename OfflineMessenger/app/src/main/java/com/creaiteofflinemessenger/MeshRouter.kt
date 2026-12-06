package com.creaiteofflinemessenger

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.Payload
import org.json.JSONObject
import java.util.LinkedHashSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ReachableDevice(
    val deviceId: String,
    val displayName: String,
    val hops: Int,
    val village: String = ""
)

class MeshRouter(
    private val context: Context,
    private val localDeviceId: String,
    private val localDeviceName: String = "Android Device",
    initialVillage: String = "",
    private val onMessageForThisDevice: (MeshPacket) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onReachableDevicesChanged: (List<ReachableDevice>) -> Unit = {},
    private val onPeerAuthenticated: (String) -> Unit = {},
    private val onPeerLost: (String) -> Unit = {}
) {

    private val client = Nearby.getConnectionsClient(context)

    // Nearby endpoint ID -> authenticated direct peer device ID.
    private val connectedPeers =
        ConcurrentHashMap<String, String>()

    // Device identity claimed by each directly connected endpoint.
    private val endpointPeerClaims =
        ConcurrentHashMap<String, String>()

    private val deviceIdentity = DeviceIdentity()
    private val deviceEncryption = DeviceEncryption()

    private val sessionManager = PeerSessionManager(
        localDeviceId = localDeviceId,
        identity = deviceIdentity,
        encryption = deviceEncryption
    )

    // Authenticated direct neighbors.
    private val authenticatedPeers =
        ConcurrentHashMap.newKeySet<String>()

    // Devices discovered through direct peers and relays.
    private val reachableDevices =
        ConcurrentHashMap<String, ReachableDevice>()

    // Latest announcement packet for each discovered device.
    private val announcementPackets =
        ConcurrentHashMap<String, MeshPacket>()

    private val ANNOUNCE_TYPE = "PEER_ANNOUNCE"

    @Volatile
    private var localVillage: String = initialVillage.trim()

    private data class PendingTypedMessage(
        val packetType: String,
        val plaintext: ByteArray
    )

    private val pendingTypedMessages =
        ConcurrentHashMap<String, MutableList<PendingTypedMessage>>()

    // Message deduplication cache.
    private val seenMessages = LinkedHashSet<String>()

    @Synchronized
    private fun rememberMessage(messageId: String): Boolean {
        if (messageId in seenMessages) return false

        seenMessages.add(messageId)

        while (seenMessages.size > 2000) {
            val iterator = seenMessages.iterator()
            iterator.next()
            iterator.remove()
        }

        return true
    }

    // --------------------------------------------------------
    // REACHABLE DEVICE LIST
    // --------------------------------------------------------

    private fun notifyReachableDevices() {
        val devices = reachableDevices.values.sortedWith(
            compareBy<ReachableDevice> { it.hops }
                .thenBy { it.displayName }
        )

        onReachableDevicesChanged(devices)
    }

    // --------------------------------------------------------
    // LOCAL DEVICE ANNOUNCEMENT
    // --------------------------------------------------------

    fun updateLocalVillage(village: String) {
        val cleaned = village.trim()
        if (cleaned == localVillage && reachableDevices.containsKey(localDeviceId)) return
        localVillage = cleaned
        publishLocalDevice()
    }

    fun getLocalVillage(): String = localVillage

    private fun buildAnnouncementBody(): ByteArray {
        return JSONObject().apply {
            put("name", localDeviceName)
            put("village", localVillage)
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private fun parseAnnouncementBody(bodyText: String): Pair<String, String> {
        val trimmed = bodyText.trim()
        if (trimmed.startsWith("{")) {
            try {
                val json = JSONObject(trimmed)
                val name = json.optString("name", "").ifBlank { "Unknown creAIte Device" }
                val village = json.optString("village", "").trim()
                return name to village
            } catch (_: Exception) {
            }
        }
        return trimmed.ifBlank { "Unknown creAIte Device" } to ""
    }

    private fun publishLocalDevice() {
        val packet = MeshPacket(
            type = ANNOUNCE_TYPE,
            messageId = UUID.randomUUID().toString(),
            senderId = localDeviceId,
            destinationId = MeshPacket.BROADCAST,
            ttl = MeshPacket.DEFAULT_MESSAGE_TTL,
            body = buildAnnouncementBody()
        )

        announcementPackets[localDeviceId] = packet

        // Prevent our own announcement from returning through a relay.
        rememberMessage(packet.messageId)

        sendToAuthenticatedNeighbors(packet)

        reachableDevices[localDeviceId] = ReachableDevice(
            deviceId = localDeviceId,
            displayName = "This device",
            hops = 0,
            village = localVillage
        )

        notifyReachableDevices()
    }

    // --------------------------------------------------------
    // SHARE KNOWN DEVICES WITH A NEW PEER
    // --------------------------------------------------------

    private fun publishKnownDevicesTo(endpointId: String) {
        val peerId = connectedPeers[endpointId] ?: return

        if (!authenticatedPeers.contains(peerId)) return

        announcementPackets.values.forEach { packet ->

            if (packet.senderId == localDeviceId) {
                sendPacket(endpointId, packet)
            } else {
                val forwarded = packet.forwardedCopy()
                    ?: return@forEach

                sendPacket(endpointId, forwarded)
            }
        }
    }

    // --------------------------------------------------------
    // HANDLE DEVICE ANNOUNCEMENTS
    // --------------------------------------------------------

    private fun handleAnnouncement(
        incomingEndpoint: String,
        packet: MeshPacket
    ) {
        if (packet.senderId == localDeviceId) return

        if (packet.destinationId != MeshPacket.BROADCAST) return

        /*
         * IMPORTANT:
         * Do not call rememberMessage() here.
         *
         * forwardPacket() performs deduplication itself.
         * Marking the packet as seen here would prevent
         * forwardPacket() from forwarding it.
         */

        val (name, village) = parseAnnouncementBody(packet.body.toString(Charsets.UTF_8))

        val hops = (
                MeshPacket.DEFAULT_MESSAGE_TTL - packet.ttl + 1
                ).coerceAtLeast(1)

        val existing = reachableDevices[packet.senderId]

        if (
            existing == null ||
            hops < existing.hops ||
            existing.village != village ||
            existing.displayName != name
        ) {
            reachableDevices[packet.senderId] = ReachableDevice(
                deviceId = packet.senderId,
                displayName = name,
                hops = if (existing != null) minOf(existing.hops, hops) else hops,
                village = village
            )

            notifyReachableDevices()
        }

        announcementPackets[packet.senderId] = packet

        // Deduplication happens inside forwardPacket().
        forwardPacket(incomingEndpoint, packet)
    }

    // --------------------------------------------------------
    // PEER CONNECTION
    // --------------------------------------------------------

    fun onPeerConnected(endpointId: String) {
        val hello = MeshPacket(
            type = MeshPacket.TYPE_HELLO,
            messageId = "hello-$localDeviceId",
            senderId = localDeviceId,
            destinationId = MeshPacket.BROADCAST,
            ttl = 1,
            body = ByteArray(0)
        )

        sendPacket(endpointId, hello)

        onStatus("Connected. Waiting for peer identity...")
    }

    fun onPeerDisconnected(endpointId: String) {
        val peerId = connectedPeers.remove(endpointId)

        endpointPeerClaims.remove(endpointId)

        if (peerId != null) {
            authenticatedPeers.remove(peerId)
            sessionManager.removePeer(peerId)
            pendingTypedMessages.remove(peerId)
            onPeerLost(peerId)
        }

        onStatus("Peer disconnected")
    }

    // --------------------------------------------------------
    // RECEIVE PACKETS
    // --------------------------------------------------------

    fun onPayloadReceived(
        incomingEndpoint: String,
        bytes: ByteArray
    ) {
        val packet = MeshPacket.decode(bytes) ?: run {
            onStatus("Invalid packet received")
            return
        }

        when (packet.type) {

            // -----------------------------------------------
            // HELLO
            // -----------------------------------------------

            MeshPacket.TYPE_HELLO -> {
                if (packet.senderId == localDeviceId) return

                endpointPeerClaims[incomingEndpoint] =
                    packet.senderId

                try {
                    val challenge =
                        sessionManager.createChallenge(packet.senderId)

                    sendPacket(incomingEndpoint, challenge)

                    onStatus("Authenticating direct peer...")
                } catch (e: Exception) {
                    onStatus(
                        "Could not start authentication: ${e.message}"
                    )
                }
            }

            // -----------------------------------------------
            // CHALLENGE
            // -----------------------------------------------

            MeshPacket.TYPE_CHALLENGE -> {

                // This challenge belongs to another device.
                if (packet.destinationId != localDeviceId) {
                    forwardPacket(incomingEndpoint, packet)
                    return
                }

                try {
                    val result =
                        sessionManager.handleChallenge(packet)

                    if (result == null) {
                        onStatus("Peer authentication challenge rejected")
                        return
                    }

                    // A direct peer must match its HELLO identity.
                    if (
                        endpointPeerClaims[incomingEndpoint] ==
                        result.peerDeviceId
                    ) {
                        connectedPeers[incomingEndpoint] =
                            result.peerDeviceId

                        authenticatedPeers.add(result.peerDeviceId)

                        publishLocalDevice()
                        publishKnownDevicesTo(incomingEndpoint)
                    }

                    // Send the response back through the incoming route.
                    sendPacket(
                        incomingEndpoint,
                        result.responsePacket
                    )

                    flushPendingMessages(result.peerDeviceId)
                    onPeerAuthenticated(result.peerDeviceId)

                    onStatus("Challenge verified. Sending response...")
                } catch (e: Exception) {
                    onStatus(
                        "Challenge processing failed: ${e.message}"
                    )
                }
            }

            // -----------------------------------------------
            // RESPONSE
            // -----------------------------------------------

            MeshPacket.TYPE_RESPONSE -> {

                // Response belongs to another device.
                if (packet.destinationId != localDeviceId) {
                    forwardPacket(incomingEndpoint, packet)
                    return
                }

                val verified =
                    sessionManager.handleResponse(packet)

                if (!verified) {
                    onStatus("Peer authentication failed")
                    return
                }

                // A relayed response authenticates the original
                // destination, not the immediate relay endpoint.
                if (
                    endpointPeerClaims[incomingEndpoint] ==
                    packet.senderId
                ) {
                    connectedPeers[incomingEndpoint] =
                        packet.senderId

                    authenticatedPeers.add(packet.senderId)

                    publishLocalDevice()
                    publishKnownDevicesTo(incomingEndpoint)
                }

                flushPendingMessages(packet.senderId)
                onPeerAuthenticated(packet.senderId)

                onStatus("End-to-end peer authentication successful")
            }

            // -----------------------------------------------
            // DEVICE ANNOUNCEMENT
            // -----------------------------------------------

            ANNOUNCE_TYPE -> {
                handleAnnouncement(incomingEndpoint, packet)
            }

            // -----------------------------------------------
            // ENCRYPTED MESSAGE
            // -----------------------------------------------

            MeshPacket.TYPE_MESSAGE,
            MeshPacket.TYPE_ALERT_OUTPUT_1,
            MeshPacket.TYPE_ALERT_OUTPUT_2,
            MeshPacket.TYPE_ALERT_OUTPUT_3 -> {
                if (packet.destinationId == localDeviceId) {
                    handleMessage(incomingEndpoint, packet)
                } else {
                    forwardPacket(incomingEndpoint, packet)
                }
            }

            else -> {
                onStatus("Unsupported packet type")
            }
        }
    }

    // --------------------------------------------------------
    // FORWARD PACKETS WITHOUT DECRYPTING
    // --------------------------------------------------------

    private fun forwardPacket(
        incomingEndpoint: String,
        packet: MeshPacket
    ) {
        val incomingPeerId = connectedPeers[incomingEndpoint]

        if (
            incomingPeerId == null ||
            !authenticatedPeers.contains(incomingPeerId) ||
            !sessionManager.isAuthenticated(incomingPeerId)
        ) {
            onStatus(
                "Relay rejected: incoming peer is not authenticated"
            )
            return
        }

        // Deduplicate before forwarding.
        if (!rememberMessage(packet.messageId)) return

        val forwarded = packet.forwardedCopy()

        if (forwarded == null) {
            onStatus("Packet dropped: hop limit reached")
            return
        }

        var forwardedCount = 0

        connectedPeers.entries.forEach { entry ->

            val endpointId = entry.key
            val peerId = entry.value

            if (
                endpointId != incomingEndpoint &&
                authenticatedPeers.contains(peerId) &&
                sessionManager.isAuthenticated(peerId)
            ) {
                // Forward the original encrypted body unchanged.
                sendPacket(endpointId, forwarded)
                forwardedCount++
            }
        }

        if (forwardedCount > 0) {
            onStatus(
                "Relaying packet ($forwardedCount next hop(s))"
            )
        } else {
            onStatus("No authenticated next hop available")
        }
    }

    // --------------------------------------------------------
    // RECEIVE AND DECRYPT DESTINATION MESSAGE
    // --------------------------------------------------------

    private fun handleMessage(
        incomingEndpoint: String,
        packet: MeshPacket
    ) {
        val incomingPeerId = connectedPeers[incomingEndpoint]

        if (
            incomingPeerId == null ||
            !authenticatedPeers.contains(incomingPeerId) ||
            !sessionManager.isAuthenticated(incomingPeerId)
        ) {
            onStatus(
                "Message rejected: incoming peer is not authenticated"
            )
            return
        }

        if (packet.destinationId != localDeviceId) {
            onStatus("Message rejected: wrong destination")
            return
        }

        if (!rememberMessage(packet.messageId)) return

        // Use the original sender's end-to-end shared secret.
        val sharedSecret =
            sessionManager.getSharedSecret(packet.senderId)

        if (sharedSecret == null) {
            onStatus(
                "Message rejected: sender encryption session missing"
            )
            return
        }

        try {
            val plaintext = MessageCrypto.decrypt(
                sharedSecret = sharedSecret,
                encryptedData = packet.body,
                messageId = packet.messageId,
                senderId = packet.senderId,
                destinationId = packet.destinationId
            )

            // Only the intended recipient receives plaintext.
            onMessageForThisDevice(
                packet.copy(body = plaintext)
            )

            onStatus("End-to-end encrypted message received")
        } catch (e: Exception) {
            onStatus("Message decryption failed")
        }
    }

    // --------------------------------------------------------
    // AUTHENTICATE A REMOTE RECIPIENT
    // --------------------------------------------------------

    fun authenticateRecipient(destinationDeviceId: String) {
        if (
            destinationDeviceId.isBlank() ||
            destinationDeviceId == localDeviceId
        ) {
            onStatus("Invalid destination device ID")
            return
        }

        if (sessionManager.isAuthenticated(destinationDeviceId)) {
            onStatus("Destination is already authenticated")
            return
        }

        if (sessionManager.hasActivePendingChallenge(destinationDeviceId)) {
            return
        }

        try {
            val challenge =
                sessionManager.createChallenge(destinationDeviceId)

            rememberMessage(challenge.messageId)

            if (!sendToAuthenticatedNeighbors(challenge)) {
                onStatus("No authenticated relay connection available")
                return
            }

            onStatus("End-to-end authentication request sent")
        } catch (e: Exception) {
            onStatus(
                "Could not authenticate destination: ${e.message}"
            )
        }
    }

    // --------------------------------------------------------
    // SEND ENCRYPTED MESSAGE TO A RECIPIENT
    // --------------------------------------------------------

    fun sendToRecipient(
        destinationDeviceId: String,
        plaintext: ByteArray
    ) {
        sendTypedToRecipient(
            destinationDeviceId = destinationDeviceId,
            packetType = MeshPacket.TYPE_MESSAGE,
            plaintext = plaintext,
            autoAuthenticate = false
        )
    }

    fun sendTypedToRecipient(
        destinationDeviceId: String,
        packetType: String,
        plaintext: ByteArray,
        autoAuthenticate: Boolean = true
    ): Boolean {
        if (destinationDeviceId.isBlank() || destinationDeviceId == localDeviceId) {
            onStatus("Cannot send a message to this device")
            return false
        }

        if (!sessionManager.isAuthenticated(destinationDeviceId)) {
            if (autoAuthenticate && authenticatedPeers.isNotEmpty()) {
                val queue = pendingTypedMessages.getOrPut(destinationDeviceId) {
                    mutableListOf()
                }
                synchronized(queue) {
                    val alreadyQueued = queue.any {
                        it.packetType == packetType && it.plaintext.contentEquals(plaintext)
                    }
                    if (!alreadyQueued) {
                        queue.add(PendingTypedMessage(packetType, plaintext))
                    }
                }
                authenticateRecipient(destinationDeviceId)
                return true
            }
            onStatus("Destination is not end-to-end authenticated")
            return false
        }

        val sharedSecret =
            sessionManager.getSharedSecret(destinationDeviceId)

        if (sharedSecret == null) {
            onStatus("Encryption session not available")
            return false
        }

        return try {
            val messageId = UUID.randomUUID().toString()

            val encryptedBody = MessageCrypto.encrypt(
                sharedSecret = sharedSecret,
                plaintext = plaintext,
                messageId = messageId,
                senderId = localDeviceId,
                destinationId = destinationDeviceId
            )

            val packet = MeshPacket(
                type = packetType,
                messageId = messageId,
                senderId = localDeviceId,
                destinationId = destinationDeviceId,
                ttl = MeshPacket.DEFAULT_MESSAGE_TTL,
                body = encryptedBody
            )

            rememberMessage(messageId)

            if (sendToAuthenticatedNeighbors(packet)) {
                onStatus(
                    "End-to-end encrypted message submitted to relay network"
                )
                true
            } else {
                onStatus("No authenticated relay connection available")
                false
            }

        } catch (e: Exception) {
            onStatus("Encryption failed: ${e.message}")
            false
        }
    }

    private fun flushPendingMessages(peerDeviceId: String) {
        val queued = pendingTypedMessages.remove(peerDeviceId) ?: return
        val items = synchronized(queued) { queued.toList() }
        items.forEach { pending ->
            sendTypedToRecipient(
                destinationDeviceId = peerDeviceId,
                packetType = pending.packetType,
                plaintext = pending.plaintext,
                autoAuthenticate = false
            )
        }
    }

    // --------------------------------------------------------
    // SEND TO AUTHENTICATED NEIGHBORS
    // --------------------------------------------------------

    private fun sendToAuthenticatedNeighbors(
        packet: MeshPacket
    ): Boolean {
        var sentCount = 0

        connectedPeers.entries.forEach { entry ->

            val endpointId = entry.key
            val peerId = entry.value

            if (
                authenticatedPeers.contains(peerId) &&
                sessionManager.isAuthenticated(peerId)
            ) {
                sendPacket(endpointId, packet)
                sentCount++
            }
        }

        return sentCount > 0
    }

    // --------------------------------------------------------
    // LEGACY SINGLE-PEER TEST METHOD
    // --------------------------------------------------------

    fun sendToConnectedPeer(plaintext: ByteArray) {
        val peers = authenticatedPeers.toList()

        if (peers.size != 1) {
            onStatus(
                "Connect exactly one authenticated peer for this test"
            )
            return
        }

        sendToRecipient(peers.first(), plaintext)
    }

    fun sendBroadcast(encryptedBody: ByteArray) {
        onStatus("Broadcast messaging is currently disabled")
    }

    // --------------------------------------------------------
    // SEND PACKET THROUGH NEARBY CONNECTIONS
    // --------------------------------------------------------

    private fun sendPacket(
        endpointId: String,
        packet: MeshPacket
    ) {
        client.sendPayload(
            endpointId,
            Payload.fromBytes(packet.encode())
        ).addOnFailureListener {
            onStatus("Send failed: ${it.message}")
        }
    }

    // --------------------------------------------------------
    // PUBLIC STATUS HELPERS
    // --------------------------------------------------------

    fun isPeerAuthenticated(deviceId: String): Boolean {
        return sessionManager.isAuthenticated(deviceId)
    }

    fun getSharedSecret(deviceId: String): ByteArray? {
        return sessionManager.getSharedSecret(deviceId)
    }

    fun getConnectedPeerCount(): Int {
        return connectedPeers.size
    }

    fun getAuthenticatedPeerCount(): Int {
        return authenticatedPeers.size
    }

    fun getReachableDevices(): List<ReachableDevice> {
        return reachableDevices.values.sortedWith(
            compareBy<ReachableDevice> { it.hops }
                .thenBy { it.displayName }
        )
    }
}