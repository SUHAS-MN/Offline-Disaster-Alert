package com.creaiteofflinemessenger

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

data class GatewaySyncState(
    val gatewayEnabled: Boolean = true,
    val isSyncing: Boolean = false,
    val statusText: String = "Ready to sync",
    val lastSyncTime: String = "",
    val documentCount: Int = 0,
    val output1DispatchedCount: Int = 0,
    val output2DispatchedCount: Int = 0,
    val output3DispatchedCount: Int = 0,
    val output2RoutingSummary: String = "",
    val output3RoutingSummary: String = "",
    val knownDocumentVillages: List<String> = emptyList()
)

class MongoSyncManager(
    context: Context,
    private val localDeviceId: String,
    private val localDeviceName: String = "",
    private val meshRouter: MeshRouter,
    private val onLocalOutput1: (Output1Alert) -> Unit,
    private val onLocalOutput2: (VillageAlert) -> Unit,
    private val onLocalOutput3: (RescueAlert) -> Unit = {},
    private val onStateChanged: (GatewaySyncState) -> Unit
) {
    companion object {
        const val DEFAULT_MONGO_URI =
            "mongodb+srv://suhasmngowda40_db_user:wJR8sPLkKJYtBA0f@cluster0.hdhmvun.mongodb.net/offline_disaster_alert"

        private const val PREFS_NAME = "creaite_alert_prefs"
        private const val KEY_VILLAGE = "local_village"
        private const val KEY_MONGO_URI = "mongo_uri"
        private const val KEY_COLLECTION = "mongo_collection"
        private const val KEY_GATEWAY_ENABLED = "gateway_enabled"
        private const val POLL_INTERVAL_SECONDS = 10L
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val wireClient = MongoWireClient()
    private val executor = Executors.newSingleThreadScheduledExecutor()

    private var pollFuture: ScheduledFuture<*>? = null

    @Volatile
    private var currentState = GatewaySyncState(
        gatewayEnabled = isGatewayEnabled()
    )

    private val latestDocuments = Collections.synchronizedMap(LinkedHashMap<String, DisasterDocument>())
    private val seenLocalOutput1 = ConcurrentHashMap.newKeySet<String>()
    private val seenLocalOutput2 = ConcurrentHashMap.newKeySet<String>()
    private val seenLocalOutput3 = ConcurrentHashMap.newKeySet<String>()
    private val dispatchedOutput1 = ConcurrentHashMap.newKeySet<String>()
    private val dispatchedOutput2 = ConcurrentHashMap.newKeySet<String>()
    private val dispatchedOutput3 = ConcurrentHashMap.newKeySet<String>()

    fun getLocalVillage(): String {
        return prefs.getString(KEY_VILLAGE, "")?.trim().orEmpty()
    }

    fun setLocalVillage(village: String) {
        val previous = getLocalVillage()
        val cleaned = village.trim()
        if (!previous.equals(cleaned, ignoreCase = true)) {
            seenLocalOutput2.clear()
            seenLocalOutput3.clear()
        }
        prefs.edit().putString(KEY_VILLAGE, cleaned).apply()
        meshRouter.updateLocalVillage(cleaned)
        deliverLocalMatchesForVillage(cleaned)
    }

    fun getMongoUri(): String {
        return prefs.getString(KEY_MONGO_URI, DEFAULT_MONGO_URI)?.trim().orEmpty()
            .ifBlank { DEFAULT_MONGO_URI }
    }

    fun getCollectionName(): String {
        return prefs.getString(KEY_COLLECTION, "")?.trim().orEmpty()
    }

    fun isGatewayEnabled(): Boolean {
        return prefs.getBoolean(KEY_GATEWAY_ENABLED, true)
    }

    fun updateConnectionSettings(uri: String, collectionName: String) {
        val cleanUri = uri.trim().ifBlank { DEFAULT_MONGO_URI }
        val cleanCol = collectionName.trim()
        prefs.edit()
            .putString(KEY_MONGO_URI, cleanUri)
            .putString(KEY_COLLECTION, cleanCol)
            .apply()
    }

    fun setGatewayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_GATEWAY_ENABLED, enabled).apply()
        updateState { it.copy(gatewayEnabled = enabled) }
        if (enabled) {
            startPolling()
        } else {
            stopPolling()
            updateState { it.copy(isSyncing = false, statusText = "Gateway polling paused") }
        }
    }

    fun startPolling() {
        if (!isGatewayEnabled()) {
            updateState { it.copy(gatewayEnabled = false, statusText = "Gateway polling paused") }
            return
        }
        if (pollFuture != null && pollFuture?.isCancelled == false) return
        pollFuture = executor.scheduleWithFixedDelay(
            { runSyncCycle(manual = false) },
            1L,
            POLL_INTERVAL_SECONDS,
            TimeUnit.SECONDS
        )
    }

    fun stopPolling() {
        pollFuture?.cancel(false)
        pollFuture = null
    }

    fun shutdown() {
        stopPolling()
        executor.shutdownNow()
    }

    fun syncNow() {
        executor.execute {
            runSyncCycle(manual = true)
        }
    }

    fun onMeshTopologyChanged() {
        executor.execute {
            reconcileMeshDeliveries()
        }
    }

    fun onPeerDisconnected(peerDeviceId: String) {
        val suffix = "::$peerDeviceId"
        dispatchedOutput1.removeIf { it.endsWith(suffix) }
        dispatchedOutput2.removeIf { it.endsWith(suffix) }
        dispatchedOutput3.removeIf { it.endsWith(suffix) }
    }

    fun rebroadcastLatest() {
        executor.execute {
            dispatchedOutput1.clear()
            dispatchedOutput2.clear()
            dispatchedOutput3.clear()
            reconcileMeshDeliveries()
        }
    }

    private fun runSyncCycle(manual: Boolean) {
        if (!manual && !isGatewayEnabled()) return

        if (!hasInternetConnection()) {
            updateState {
                it.copy(
                    isSyncing = false,
                    statusText = "Offline — mesh relay only (waiting for internet)"
                )
            }
            return
        }

        val uri = getMongoUri()
        val collection = getCollectionName()

        updateState {
            it.copy(
                isSyncing = true,
                statusText = if (collection.isBlank()) {
                    "Syncing from MongoDB (auto-detecting collection)..."
                } else {
                    "Syncing from MongoDB ($collection)..."
                }
            )
        }

        try {
            val docs = wireClient.fetchDisasterDocuments(
                uri = uri,
                collectionName = collection,
                limitPerCollection = 20
            )

            synchronized(latestDocuments) {
                latestDocuments.clear()
                docs.forEach { doc ->
                    val key = doc.documentId.ifBlank { doc.versionKey }
                    latestDocuments[key] = doc
                }
            }

            deliverLocalAlerts(docs)
            reconcileMeshDeliveries()

            val knownVillages = docs
                .flatMap { it.output2Villages }
                .map { it.village.trim() }
                .filter { it.isNotEmpty() }
                .distinct()

            val timeText = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val statusMessage = if (docs.isEmpty()) {
                "Connected to MongoDB · No alert documents uploaded yet"
            } else {
                "Synced ${docs.size} document(s) from MongoDB"
            }

            updateState {
                it.copy(
                    isSyncing = false,
                    statusText = statusMessage,
                    lastSyncTime = timeText,
                    documentCount = docs.size,
                    output1DispatchedCount = dispatchedOutput1.size,
                    output2DispatchedCount = dispatchedOutput2.size,
                    output3DispatchedCount = dispatchedOutput3.size,
                    knownDocumentVillages = knownVillages
                )
            }
        } catch (e: Exception) {
            val detail = e.message?.take(140) ?: e.javaClass.simpleName
            updateState {
                it.copy(
                    isSyncing = false,
                    statusText = "MongoDB sync error: $detail"
                )
            }
        }
    }

    private fun deliverLocalAlerts(docs: List<DisasterDocument>) {
        val localVillage = getLocalVillage()
        docs.forEach { doc ->
            doc.output1?.let { o1 ->
                if (seenLocalOutput1.add(o1.effectiveVersionKey())) {
                    onLocalOutput1(o1)
                }
            }

            doc.output2Villages.forEach { vAlert ->
                if (
                    DisasterDocument.doesPeerMatchVillage(
                        peerVillage = localVillage,
                        peerDisplayName = localDeviceName,
                        targetVillage = vAlert.village,
                        targetZoneId = vAlert.zoneId
                    )
                ) {
                    if (seenLocalOutput2.add(vAlert.effectiveVersionKey())) {
                        onLocalOutput2(vAlert)
                    }
                }
            }

            doc.output3?.let { o3 ->
                if (DisasterDocument.doesPeerMatchRescue(localVillage, localDeviceName)) {
                    if (seenLocalOutput3.add(o3.effectiveVersionKey())) {
                        onLocalOutput3(o3)
                    }
                }
            }
        }
    }

    private fun deliverLocalMatchesForVillage(village: String) {
        val docsSnapshot = synchronized(latestDocuments) { latestDocuments.values.toList() }
        docsSnapshot.forEach { doc ->
            doc.output2Villages.forEach { vAlert ->
                if (
                    DisasterDocument.doesPeerMatchVillage(
                        peerVillage = village,
                        peerDisplayName = localDeviceName,
                        targetVillage = vAlert.village,
                        targetZoneId = vAlert.zoneId
                    )
                ) {
                    if (seenLocalOutput2.add(vAlert.effectiveVersionKey())) {
                        onLocalOutput2(vAlert)
                    }
                }
            }

            doc.output3?.let { o3 ->
                if (DisasterDocument.doesPeerMatchRescue(village, localDeviceName)) {
                    if (seenLocalOutput3.add(o3.effectiveVersionKey())) {
                        onLocalOutput3(o3)
                    }
                }
            }
        }
        onMeshTopologyChanged()
    }

    private fun reconcileMeshDeliveries() {
        val docsSnapshot = synchronized(latestDocuments) { latestDocuments.values.toList() }
        if (docsSnapshot.isEmpty()) return

        val peers = meshRouter.getReachableDevices()
            .filter { it.deviceId != localDeviceId }
        val localVillage = getLocalVillage()

        val routingParts = mutableListOf<String>()
        var rescueSummary = ""

        docsSnapshot.forEach { doc ->
            doc.output1?.let { o1 ->
                val payload = o1.toJsonBytes()
                val versionKey = o1.effectiveVersionKey()
                peers.forEach { peer ->
                    val dispatchKey = "$versionKey::${peer.deviceId}"
                    if (!dispatchedOutput1.contains(dispatchKey)) {
                        val queuedOrSent = meshRouter.sendTypedToRecipient(
                            destinationDeviceId = peer.deviceId,
                            packetType = MeshPacket.TYPE_ALERT_OUTPUT_1,
                            plaintext = payload,
                            autoAuthenticate = true
                        )
                        if (queuedOrSent) {
                            dispatchedOutput1.add(dispatchKey)
                        }
                    }
                }
            }

            doc.output2Villages.forEach { vAlert ->
                val payload = vAlert.toJsonBytes()
                val versionKey = vAlert.effectiveVersionKey()

                val matchingPeers = peers.filter { peer ->
                    DisasterDocument.doesPeerMatchVillage(
                        peerVillage = peer.village,
                        peerDisplayName = peer.displayName,
                        targetVillage = vAlert.village,
                        targetZoneId = vAlert.zoneId
                    )
                }

                val localMatches = DisasterDocument.doesPeerMatchVillage(
                    peerVillage = localVillage,
                    peerDisplayName = localDeviceName,
                    targetVillage = vAlert.village,
                    targetZoneId = vAlert.zoneId
                )

                matchingPeers.forEach { peer ->
                    val dispatchKey = "$versionKey::${peer.deviceId}"
                    if (!dispatchedOutput2.contains(dispatchKey)) {
                        val queuedOrSent = meshRouter.sendTypedToRecipient(
                            destinationDeviceId = peer.deviceId,
                            packetType = MeshPacket.TYPE_ALERT_OUTPUT_2,
                            plaintext = payload,
                            autoAuthenticate = true
                        )
                        if (queuedOrSent) {
                            dispatchedOutput2.add(dispatchKey)
                        }
                    }
                }

                if (doc == docsSnapshot.firstOrNull()) {
                    val totalTargets = matchingPeers.size + (if (localMatches) 1 else 0)
                    val targetDesc = if (totalTargets > 0) {
                        "$totalTargets device(s)"
                    } else {
                        "no device assigned"
                    }
                    routingParts.add("${vAlert.village} → $targetDesc")
                }
            }

            doc.output3?.let { o3 ->
                val payload = o3.toJsonBytes()
                val versionKey = o3.effectiveVersionKey()
                val rescuePeers = peers.filter { peer ->
                    DisasterDocument.doesPeerMatchRescue(
                        peerVillageOrRole = peer.village,
                        peerDisplayName = peer.displayName
                    )
                }
                val localIsRescue = DisasterDocument.doesPeerMatchRescue(
                    peerVillageOrRole = localVillage,
                    peerDisplayName = localDeviceName
                )

                rescuePeers.forEach { peer ->
                    val dispatchKey = "$versionKey::${peer.deviceId}"
                    if (!dispatchedOutput3.contains(dispatchKey)) {
                        val queuedOrSent = meshRouter.sendTypedToRecipient(
                            destinationDeviceId = peer.deviceId,
                            packetType = MeshPacket.TYPE_ALERT_OUTPUT_3,
                            plaintext = payload,
                            autoAuthenticate = true
                        )
                        if (queuedOrSent) {
                            dispatchedOutput3.add(dispatchKey)
                        }
                    }
                }

                if (doc == docsSnapshot.firstOrNull()) {
                    val totalRescue = rescuePeers.size + (if (localIsRescue) 1 else 0)
                    rescueSummary = if (totalRescue > 0) {
                        "Rescue → $totalRescue device(s)"
                    } else {
                        "Rescue → no device assigned"
                    }
                }
            }
        }

        val summary = routingParts.joinToString(" · ")
        updateState {
            it.copy(
                output1DispatchedCount = dispatchedOutput1.size,
                output2DispatchedCount = dispatchedOutput2.size,
                output3DispatchedCount = dispatchedOutput3.size,
                output2RoutingSummary = summary,
                output3RoutingSummary = rescueSummary
            )
        }
    }

    private fun hasInternetConnection(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun updateState(transform: (GatewaySyncState) -> GatewaySyncState) {
        val next = transform(currentState)
        currentState = next
        onStateChanged(next)
    }
}
