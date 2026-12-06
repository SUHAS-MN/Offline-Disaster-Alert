package com.creaiteofflinemessenger

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*

private val AppBackground = Color(0xFFF2F5F9)
private val SurfaceWhite = Color.White
private val Sage = Color(0xFF246B9A)
private val SageLight = Color(0xFFE5F0F8)
private val Ink = Color(0xFF172B3F)
private val SecondaryInk = Color(0xFF718294)
private val Border = Color(0xFFE1E8EF)
private val ConnectedGreen = Color(0xFF23845D)
private val HeaderNavy = Color(0xFF142B42)

class MainActivity : ComponentActivity() {

    private val serviceId = "com.creaite.offlinemessenger"
    private val strategy = Strategy.P2P_CLUSTER

    private var status by mutableStateOf("Ready")
    private var localVillage by mutableStateOf("")
    private var gatewaySyncState by mutableStateOf(GatewaySyncState())
    private var mongoUriInput by mutableStateOf(MongoSyncManager.DEFAULT_MONGO_URI)
    private var mongoCollectionInput by mutableStateOf("")

    private val messages = mutableStateListOf<String>()
    private val output1Alerts = mutableStateListOf<Output1Alert>()
    private val output2Alerts = mutableStateListOf<VillageAlert>()
    private val output3Alerts = mutableStateListOf<RescueAlert>()
    private val seenOutput1Keys = HashSet<String>()
    private val seenOutput2Keys = HashSet<String>()
    private val seenOutput3Keys = HashSet<String>()
    private val reachableDevices = mutableStateListOf<ReachableDevice>()
    private val connectedEndpoints = mutableStateListOf<String>()
    private val selectedDeviceIds = mutableStateListOf<String>()

    private lateinit var mongoSyncManager: MongoSyncManager

    private val deviceIdentity: DeviceIdentity by lazy {
        DeviceIdentity()
    }

    private val localDeviceId: String by lazy {
        deviceIdentity.getDeviceId()
    }

    // Use the Android device name, falling back to its model.
    private val localDeviceName: String by lazy {
        val configuredName = Settings.Global.getString(
            contentResolver,
            "device_name"
        )

        configuredName?.takeIf { it.isNotBlank() }
            ?: Build.MODEL
            ?: "Android Device"
    }

    private val meshRouter: MeshRouter by lazy {
        MeshRouter(
            context = this@MainActivity,
            localDeviceId = localDeviceId,
            localDeviceName = localDeviceName,
            initialVillage = localVillage,

            onMessageForThisDevice = { packet ->
                runOnUiThread {
                    when (packet.type) {
                        MeshPacket.TYPE_ALERT_OUTPUT_1 -> {
                            Output1Alert.fromJsonBytes(packet.body)?.let { alert ->
                                recordOutput1Alert(alert)
                            }
                        }

                        MeshPacket.TYPE_ALERT_OUTPUT_2 -> {
                            VillageAlert.fromJsonBytes(packet.body)?.let { alert ->
                                recordOutput2Alert(alert)
                            }
                        }

                        MeshPacket.TYPE_ALERT_OUTPUT_3 -> {
                            RescueAlert.fromJsonBytes(packet.body)?.let { alert ->
                                recordOutput3Alert(alert)
                            }
                        }

                        else -> {
                            val receivedText = String(
                                packet.body,
                                Charsets.UTF_8
                            )
                            messages.add("Peer: $receivedText")
                        }
                    }
                }
            },

            onStatus = { newStatus ->
                runOnUiThread {
                    status = newStatus
                }
            },

            onReachableDevicesChanged = { devices ->
                runOnUiThread {
                    reachableDevices.clear()
                    reachableDevices.addAll(devices)

                    // Keep selections only for devices still known.
                    val currentIds = devices.map { it.deviceId }.toSet()
                    selectedDeviceIds.retainAll(currentIds)

                    if (::mongoSyncManager.isInitialized) {
                        mongoSyncManager.onMeshTopologyChanged()
                    }
                }
            },

            onPeerAuthenticated = {
                if (::mongoSyncManager.isInitialized) {
                    mongoSyncManager.onMeshTopologyChanged()
                }
            },

            onPeerLost = { peerId ->
                if (::mongoSyncManager.isInitialized) {
                    mongoSyncManager.onPeerDisconnected(peerId)
                }
            }
        )
    }

    private fun recordOutput1Alert(alert: Output1Alert) {
        val key = alert.effectiveVersionKey()
        if (!seenOutput1Keys.add(key)) return
        output1Alerts.add(0, alert)
        messages.add(alert.toChatNotification())
    }

    private fun recordOutput2Alert(alert: VillageAlert) {
        val key = alert.effectiveVersionKey()
        if (!seenOutput2Keys.add(key)) return
        output2Alerts.add(0, alert)
        messages.add(alert.toChatNotification())
    }

    private fun recordOutput3Alert(alert: RescueAlert) {
        val key = alert.effectiveVersionKey()
        if (!seenOutput3Keys.add(key)) return
        output3Alerts.add(0, alert)
        messages.add(alert.toChatNotification())
    }

    // --------------------------------------------------------
    // PERMISSIONS
    // --------------------------------------------------------

    private val permissionsLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            if (results.values.all { it }) {
                status = "Permissions granted. Ready."
            } else {
                status = "Nearby permissions were not granted."
            }
        }

    private fun requiredPermissions(): Array<String> {
        val result = mutableListOf<String>()

        result.add(Manifest.permission.ACCESS_FINE_LOCATION)
        result.add(Manifest.permission.ACCESS_COARSE_LOCATION)

        if (Build.VERSION.SDK_INT >= 31) {
            result.add(Manifest.permission.BLUETOOTH_SCAN)
            result.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            result.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        if (Build.VERSION.SDK_INT >= 33) {
            result.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }

        if (Build.VERSION.SDK_INT >= 37) {
            result.add("android.permission.ACCESS_LOCAL_NETWORK")
        }

        return result.distinct().toTypedArray()
    }

    private fun hasPermissions(): Boolean {
        return requiredPermissions().all {
            ContextCompat.checkSelfPermission(this, it) ==
                    PackageManager.PERMISSION_GRANTED
        }
    }

    private fun ensurePermissions() {
        if (hasPermissions()) {
            status = "Permissions granted. Ready."
        } else {
            permissionsLauncher.launch(requiredPermissions())
        }
    }

    // --------------------------------------------------------
    // MULTI-DEVICE SELECTION
    // --------------------------------------------------------

    private fun toggleDeviceSelection(deviceId: String) {
        if (deviceId == localDeviceId) return

        if (selectedDeviceIds.contains(deviceId)) {
            selectedDeviceIds.remove(deviceId)
        } else {
            selectedDeviceIds.add(deviceId)
        }
    }

    private fun selectAllDevices() {
        reachableDevices
            .filter { it.deviceId != localDeviceId }
            .forEach { device ->
                if (!selectedDeviceIds.contains(device.deviceId)) {
                    selectedDeviceIds.add(device.deviceId)
                }
            }
    }

    private fun clearDeviceSelection() {
        selectedDeviceIds.clear()
    }

    // --------------------------------------------------------
    // AUTHENTICATE SELECTED RECIPIENTS
    // --------------------------------------------------------

    private fun authenticateRecipient() {
        val destinations = selectedDeviceIds.toList()

        if (destinations.isEmpty()) {
            status = "Select at least one recipient."
            return
        }

        destinations.forEach { deviceId ->
            meshRouter.authenticateRecipient(deviceId)
        }

        status = "Authentication requested for ${destinations.size} device(s)."
    }

    // --------------------------------------------------------
    // SEND TO MULTIPLE RECIPIENTS
    // --------------------------------------------------------

    private fun sendMessage(message: String) {
        val text = message.trim()
        val destinations = selectedDeviceIds.toList()

        if (text.isEmpty()) return

        if (destinations.isEmpty()) {
            status = "Select at least one recipient first."
            return
        }

        val messageBytes = text.toByteArray(Charsets.UTF_8)

        destinations.forEach { deviceId ->
            meshRouter.sendToRecipient(
                deviceId,
                messageBytes
            )
        }

        messages.add("You → ${destinations.size} device(s): $text")

        status =
            "Submission attempted for ${destinations.size} recipient(s)."
    }

    // --------------------------------------------------------
    // CONNECTION LIFECYCLE
    // --------------------------------------------------------

    private val connectionLifecycleCallback =
        object : ConnectionLifecycleCallback() {

            override fun onConnectionInitiated(
                endpointId: String,
                connectionInfo: ConnectionInfo
            ) {
                runOnUiThread {
                    status =
                        "Connection request from ${connectionInfo.endpointName}"
                }

                Nearby.getConnectionsClient(this@MainActivity)
                    .acceptConnection(endpointId, payloadCallback)
            }

            override fun onConnectionResult(
                endpointId: String,
                result: ConnectionResolution
            ) {
                runOnUiThread {
                    if (result.status.isSuccess) {

                        if (!connectedEndpoints.contains(endpointId)) {
                            connectedEndpoints.add(endpointId)
                        }

                        meshRouter.onPeerConnected(endpointId)

                        status =
                            "Connected to ${connectedEndpoints.size} device(s)"

                        messages.add("Connected to peer")

                    } else {
                        status =
                            "Connection failed: ${result.status.statusCode}"
                    }
                }
            }

            override fun onDisconnected(endpointId: String) {
                runOnUiThread {
                    connectedEndpoints.remove(endpointId)
                    meshRouter.onPeerDisconnected(endpointId)
                    status = "Peer disconnected"
                }
            }
        }

    // --------------------------------------------------------
    // PAYLOAD CALLBACK
    // --------------------------------------------------------

    private val payloadCallback = object : PayloadCallback() {

        override fun onPayloadReceived(
            endpointId: String,
            payload: Payload
        ) {
            if (payload.type == Payload.Type.BYTES) {
                val bytes = payload.asBytes() ?: return

                meshRouter.onPayloadReceived(
                    incomingEndpoint = endpointId,
                    bytes = bytes
                )
            }
        }

        override fun onPayloadTransferUpdate(
            endpointId: String,
            update: PayloadTransferUpdate
        ) {
            // Transfer progress can be added later.
        }
    }

    // --------------------------------------------------------
    // DISCOVERY CALLBACK
    // --------------------------------------------------------

    private val endpointDiscoveryCallback =
        object : EndpointDiscoveryCallback() {

            override fun onEndpointFound(
                endpointId: String,
                info: DiscoveredEndpointInfo
            ) {
                runOnUiThread {
                    status = "Found ${info.endpointName}"
                }

                Nearby.getConnectionsClient(this@MainActivity)
                    .requestConnection(
                        localDeviceName,
                        endpointId,
                        connectionLifecycleCallback
                    )
                    .addOnFailureListener {
                        runOnUiThread {
                            status = "Connection request failed: ${it.message}"
                        }
                    }
            }

            override fun onEndpointLost(endpointId: String) {
                // Mesh reachability is managed by MeshRouter.
            }
        }

    // --------------------------------------------------------
    // ADVERTISING
    // --------------------------------------------------------

    private fun startAdvertising() {
        if (!hasPermissions()) {
            ensurePermissions()
            return
        }

        Nearby.getConnectionsClient(this)
            .startAdvertising(
                localDeviceName,
                serviceId,
                connectionLifecycleCallback,
                AdvertisingOptions.Builder()
                    .setStrategy(strategy)
                    .build()
            )
            .addOnSuccessListener {
                status = "Advertising as $localDeviceName"
            }
            .addOnFailureListener {
                status = "Advertising failed: ${it.message}"
            }
    }

    // --------------------------------------------------------
    // DISCOVERY
    // --------------------------------------------------------

    private fun startDiscovery() {
        if (!hasPermissions()) {
            ensurePermissions()
            return
        }

        Nearby.getConnectionsClient(this)
            .startDiscovery(
                serviceId,
                endpointDiscoveryCallback,
                DiscoveryOptions.Builder()
                    .setStrategy(strategy)
                    .build()
            )
            .addOnSuccessListener {
                status = "Discovering nearby devices"
            }
            .addOnFailureListener {
                status = "Discovery failed: ${it.message}"
            }
    }

    // --------------------------------------------------------
    // ACTIVITY
    // --------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mongoSyncManager = MongoSyncManager(
            context = this,
            localDeviceId = localDeviceId,
            localDeviceName = localDeviceName,
            meshRouter = meshRouter,
            onLocalOutput1 = { alert ->
                runOnUiThread {
                    recordOutput1Alert(alert)
                }
            },
            onLocalOutput2 = { alert ->
                runOnUiThread {
                    recordOutput2Alert(alert)
                }
            },
            onLocalOutput3 = { alert ->
                runOnUiThread {
                    recordOutput3Alert(alert)
                }
            },
            onStateChanged = { nextState ->
                runOnUiThread {
                    gatewaySyncState = nextState
                }
            }
        )

        localVillage = mongoSyncManager.getLocalVillage()
        mongoUriInput = mongoSyncManager.getMongoUri()
        mongoCollectionInput = mongoSyncManager.getCollectionName()
        meshRouter.updateLocalVillage(localVillage)
        mongoSyncManager.startPolling()

        ensurePermissions()

        setContent {
            CreAIteTheme {
                MessengerScreen(
                    status = status,
                    messages = messages,
                    reachableDevices = reachableDevices,
                    localDeviceId = localDeviceId,
                    localDeviceName = localDeviceName,
                    localVillage = localVillage,
                    selectedDeviceIds = selectedDeviceIds.toList(),
                    isConnected = connectedEndpoints.isNotEmpty(),
                    gatewaySyncState = gatewaySyncState,
                    mongoUri = mongoUriInput,
                    mongoCollection = mongoCollectionInput,
                    output1Alerts = output1Alerts,
                    output2Alerts = output2Alerts,
                    output3Alerts = output3Alerts,

                    onToggleDevice = ::toggleDeviceSelection,
                    onSelectAll = ::selectAllDevices,
                    onClearSelection = ::clearDeviceSelection,
                    onAuthenticate = ::authenticateRecipient,
                    onAdvertise = ::startAdvertising,
                    onDiscover = ::startDiscovery,
                    onSend = ::sendMessage,
                    onSaveVillage = { newVillage ->
                        val cleaned = newVillage.trim()
                        if (!localVillage.equals(cleaned, ignoreCase = true)) {
                            output2Alerts.clear()
                            seenOutput2Keys.clear()
                            output3Alerts.clear()
                            seenOutput3Keys.clear()
                        }
                        localVillage = cleaned
                        mongoSyncManager.setLocalVillage(localVillage)
                    },
                    onToggleGateway = { enabled ->
                        mongoSyncManager.setGatewayEnabled(enabled)
                    },
                    onSyncNow = {
                        mongoSyncManager.syncNow()
                    },
                    onRebroadcast = {
                        mongoSyncManager.rebroadcastLatest()
                    },
                    onSaveConnection = { uri, collection ->
                        mongoSyncManager.updateConnectionSettings(uri, collection)
                        mongoUriInput = mongoSyncManager.getMongoUri()
                        mongoCollectionInput = mongoSyncManager.getCollectionName()
                        mongoSyncManager.syncNow()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        if (::mongoSyncManager.isInitialized) {
            mongoSyncManager.shutdown()
        }
        Nearby.getConnectionsClient(this).stopAllEndpoints()
        super.onDestroy()
    }
}

// ============================================================
// THEME
// ============================================================

@Composable
private fun CreAIteTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Sage,
        onPrimary = Color.White,
        secondary = ConnectedGreen,
        background = AppBackground,
        surface = SurfaceWhite,
        onSurface = Ink,
        onBackground = Ink
    )

    MaterialTheme(
        colorScheme = colors,
        typography = Typography(),
        content = content
    )
}

// ============================================================
// TABS
// ============================================================

private enum class MainTab(val title: String, val symbol: String) {
    CHATS("Chats", "▤"),
    ALERTS("Alerts", "⚠"),
    NETWORK("Network", "⌁"),
    DEVICES("Devices", "▣")
}

// ============================================================
// MAIN SCREEN
// ============================================================

@Composable
private fun MessengerScreen(
    status: String,
    messages: List<String>,
    reachableDevices: List<ReachableDevice>,
    localDeviceId: String,
    localDeviceName: String,
    localVillage: String,
    selectedDeviceIds: List<String>,
    isConnected: Boolean,
    gatewaySyncState: GatewaySyncState,
    mongoUri: String,
    mongoCollection: String,
    output1Alerts: List<Output1Alert>,
    output2Alerts: List<VillageAlert>,
    output3Alerts: List<RescueAlert>,
    onToggleDevice: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onAuthenticate: () -> Unit,
    onAdvertise: () -> Unit,
    onDiscover: () -> Unit,
    onSend: (String) -> Unit,
    onSaveVillage: (String) -> Unit,
    onToggleGateway: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onRebroadcast: () -> Unit,
    onSaveConnection: (String, String) -> Unit
) {
    var selectedTab by remember { mutableStateOf(MainTab.CHATS) }

    val deviceOptions = listOf("Village A", "Village B", DisasterDocument.ROLE_RESCUE)

    Scaffold(
        containerColor = AppBackground,
        bottomBar = {
            NavigationBar(
                containerColor = SurfaceWhite
            ) {
                MainTab.values().forEach { tab ->
                    val alertCount = output1Alerts.size + output2Alerts.size + output3Alerts.size
                    val tabLabel = if (tab == MainTab.ALERTS && alertCount > 0) {
                        "Alerts ($alertCount)"
                    } else {
                        tab.title
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = {
                            Text(tab.symbol, fontSize = 20.sp)
                        },
                        label = {
                            Text(tabLabel, fontSize = 11.sp)
                        }
                    )
                }
            }
        }
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {

            AppHeader(
                localDeviceName = localDeviceName,
                localVillage = localVillage,
                isConnected = isConnected
            )

            when (selectedTab) {

                MainTab.CHATS -> ChatsScreen(
                    messages = messages,
                    selectedCount = selectedDeviceIds.size,
                    onSend = onSend
                )

                MainTab.ALERTS -> AlertsScreen(
                    localVillage = localVillage,
                    syncState = gatewaySyncState,
                    mongoUri = mongoUri,
                    mongoCollection = mongoCollection,
                    output1Alerts = output1Alerts,
                    output2Alerts = output2Alerts,
                    output3Alerts = output3Alerts,
                    onSaveVillage = onSaveVillage,
                    onToggleGateway = onToggleGateway,
                    onSyncNow = onSyncNow,
                    onRebroadcast = onRebroadcast,
                    onSaveConnection = onSaveConnection
                )

                MainTab.NETWORK -> NetworkScreen(
                    status = status,
                    isConnected = isConnected,
                    localDeviceId = localDeviceId,
                    localDeviceName = localDeviceName,
                    localVillage = localVillage,
                    deviceOptions = deviceOptions,
                    reachableDevices = reachableDevices,
                    selectedDeviceIds = selectedDeviceIds,
                    onToggleDevice = onToggleDevice,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection,
                    onAuthenticate = onAuthenticate,
                    onAdvertise = onAdvertise,
                    onDiscover = onDiscover,
                    onSaveVillage = onSaveVillage
                )

                MainTab.DEVICES -> DevicesScreen(
                    reachableDevices = reachableDevices,
                    localDeviceId = localDeviceId,
                    selectedDeviceIds = selectedDeviceIds,
                    onToggleDevice = onToggleDevice,
                    onSelectAll = onSelectAll,
                    onClearSelection = onClearSelection
                )
            }
        }
    }
}

// ============================================================
// HEADER
// ============================================================

@Composable
private fun AppHeader(
    localDeviceName: String,
    localVillage: String,
    isConnected: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(HeaderNavy)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Box(
            modifier = Modifier
                .size(44.dp)
                .background(Color.White, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "c",
                color = HeaderNavy,
                fontSize = 29.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                "creAIte",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Text(
                if (localVillage.isNotBlank()) "$localDeviceName · $localVillage" else localDeviceName,
                fontSize = 11.sp,
                color = Color(0xFFB9CAD8),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            color = if (isConnected) Color(0xFF1D493F)
            else Color(0xFF263F55),
            shape = RoundedCornerShape(25.dp)
        ) {
            Text(
                if (isConnected) "Connected" else "Ready",
                modifier = Modifier.padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                ),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ============================================================
// CHAT SCREEN
// ============================================================

@Composable
private fun ChatsScreen(
    messages: List<String>,
    selectedCount: Int,
    onSend: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {

        Column(
            modifier = Modifier.padding(20.dp)
        ) {
            Text(
                "Messages",
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                color = Ink
            )

            Spacer(Modifier.height(5.dp))

            Text(
                if (selectedCount > 0) {
                    "$selectedCount recipient(s) selected"
                } else {
                    "Select recipients in Network or Devices"
                },
                fontSize = 13.sp,
                color = SecondaryInk
            )
        }

        if (messages.isEmpty()) {
            EmptyChatState(
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages) { message ->

                    val isMine = message.startsWith("You →")
                    val isSystem = message == "Connected to peer"
                    val isAlert = message.startsWith("[ALERT") ||
                        message.startsWith("[VILLAGE ALERT") ||
                        message.startsWith("[RESCUE PRIORITY")

                    if (isSystem) {
                        Text(
                            "Connected to peer",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            color = SecondaryInk,
                            fontSize = 11.sp
                        )
                    } else if (isAlert) {
                        Surface(
                            color = Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                message,
                                modifier = Modifier.padding(12.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF991B1B)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isMine) {
                                Arrangement.End
                            } else {
                                Arrangement.Start
                            }
                        ) {
                            Column(
                                modifier = Modifier.widthIn(max = 290.dp)
                            ) {
                                Text(
                                    if (isMine) "You" else "Nearby device",
                                    fontSize = 10.sp,
                                    color = SecondaryInk
                                )

                                Surface(
                                    color = if (isMine) Color(0xFF2563EB) else SurfaceWhite,
                                    shape = RoundedCornerShape(16.dp),
                                    border = if (isMine) null else BorderStroke(1.dp, Border)
                                ) {
                                    Text(
                                        message.substringAfter(":").trim(),
                                        modifier = Modifier.padding(14.dp),
                                        fontSize = 14.sp,
                                        color = if (isMine) Color.White else Ink
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = Border)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceWhite)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Write a message…") },
                singleLine = true,
                shape = RoundedCornerShape(25.dp)
            )

            Button(
                onClick = {
                    if (input.isNotBlank()) {
                        onSend(input.trim())
                        input = ""
                    }
                },
                enabled = input.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sage
                )
            ) {
                Text("Send")
            }
        }
    }
}

// ============================================================
// EMPTY CHAT
// ============================================================

@Composable
private fun EmptyChatState(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(25.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("✉", color = Sage, fontSize = 38.sp)

            Spacer(Modifier.height(15.dp))

            Text(
                "Your chats start here",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = Ink
            )

            Spacer(Modifier.height(7.dp))

            Text(
                "Select one or more recipients from Network or Devices to send encrypted messages.",
                fontSize = 13.sp,
                color = SecondaryInk
            )
        }
    }
}

// ============================================================
// NETWORK SCREEN
// ============================================================

@Composable
private fun NetworkScreen(
    status: String,
    isConnected: Boolean,
    localDeviceId: String,
    localDeviceName: String,
    localVillage: String,
    deviceOptions: List<String>,
    reachableDevices: List<ReachableDevice>,
    selectedDeviceIds: List<String>,
    onToggleDevice: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onAuthenticate: () -> Unit,
    onAdvertise: () -> Unit,
    onDiscover: () -> Unit,
    onSaveVillage: (String) -> Unit
) {
    val devices = reachableDevices
        .filter { it.deviceId != localDeviceId }
        .sortedBy { it.hops }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp)
    ) {

        Text(
            "Network",
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            color = Ink
        )

        Text(
            "Discover and connect with devices across the mesh.",
            fontSize = 13.sp,
            color = SecondaryInk
        )

        Surface(
            color = SurfaceWhite,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(17.dp)) {
                Text(
                    "CONNECTION STATUS",
                    fontSize = 10.sp,
                    color = SecondaryInk,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    if (isConnected) "Connected to nearby device(s)"
                    else "No direct connections",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink
                )

                Spacer(Modifier.height(7.dp))

                Text(
                    status,
                    fontSize = 12.sp,
                    color = SecondaryInk
                )
            }
        }

        Text(
            "YOUR DEVICE",
            fontSize = 10.sp,
            color = SecondaryInk,
            fontWeight = FontWeight.Bold
        )

        Surface(
            color = SurfaceWhite,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(15.dp)) {
                Text(
                    localDeviceName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink
                )

                Text(
                    "Village / Role: ${localVillage.ifBlank { "Not set" }}",
                    fontSize = 12.sp,
                    color = if (localVillage.isBlank()) SecondaryInk else Sage,
                    fontWeight = FontWeight.Medium
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    deviceOptions.forEach { v ->
                        val isCurrent = DisasterDocument.villageTokens(v) ==
                            DisasterDocument.villageTokens(localVillage)
                        FilterChip(
                            selected = isCurrent,
                            onClick = { onSaveVillage(v) },
                            modifier = Modifier.weight(1f),
                            label = {
                                Text(
                                    v,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }

                Text(
                    "ID: ${localDeviceId.take(20)}…",
                    fontSize = 10.sp,
                    color = SecondaryInk
                )
            }
        }

        Text(
            "QUICK ACTIONS",
            fontSize = 10.sp,
            color = SecondaryInk,
            fontWeight = FontWeight.Bold
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onAdvertise,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = HeaderNavy
                )
            ) {
                Text("Advertise")
            }

            Button(
                onClick = onDiscover,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Sage
                )
            ) {
                Text("Discover")
            }
        }

        HorizontalDivider(color = Border)

        Text(
            "Available devices (${devices.size})",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = Ink
        )

        Text(
            "Tap a device card to select or deselect it.",
            fontSize = 12.sp,
            color = SecondaryInk
        )

        if (devices.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onSelectAll,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Select All")
                }

                OutlinedButton(
                    onClick = onClearSelection,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear")
                }
            }

            devices.forEach { device ->
                DeviceCard(
                    device = device,
                    isSelected = selectedDeviceIds.contains(device.deviceId),
                    onClick = { onToggleDevice(device.deviceId) }
                )
            }
        } else {
            EmptyDevicesCard()
        }

        Text(
            "${selectedDeviceIds.size} recipient(s) selected",
            color = Sage,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )

        Button(
            onClick = onAuthenticate,
            enabled = selectedDeviceIds.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = Sage
            )
        ) {
            Text("Authenticate Selected Devices")
        }

        Text(
            "Authenticate recipients before sending encrypted messages.",
            fontSize = 12.sp,
            color = SecondaryInk
        )
    }
}

// ============================================================
// DEVICES SCREEN
// ============================================================

@Composable
private fun DevicesScreen(
    reachableDevices: List<ReachableDevice>,
    localDeviceId: String,
    selectedDeviceIds: List<String>,
    onToggleDevice: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit
) {
    val devices = reachableDevices
        .filter { it.deviceId != localDeviceId }
        .sortedBy { it.hops }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {

        Text(
            "Devices",
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            color = Ink
        )

        Text(
            "Devices announced across your mesh network.",
            fontSize = 13.sp,
            color = SecondaryInk
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${devices.size} devices found",
                modifier = Modifier.weight(1f),
                color = SecondaryInk,
                fontSize = 13.sp
            )

            Text(
                "${selectedDeviceIds.size} selected",
                color = Sage,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (devices.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onSelectAll,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Select All")
                }

                OutlinedButton(
                    onClick = onClearSelection,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear")
                }
            }
        }

        if (devices.isEmpty()) {
            EmptyDevicesCard()
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 15.dp)
            ) {
                items(
                    items = devices,
                    key = { it.deviceId }
                ) { device ->
                    DeviceCard(
                        device = device,
                        isSelected = selectedDeviceIds.contains(device.deviceId),
                        onClick = { onToggleDevice(device.deviceId) }
                    )
                }
            }
        }
    }
}

// ============================================================
// DEVICE CARD
// ============================================================

@Composable
private fun DeviceCard(
    device: ReachableDevice,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (isSelected) SageLight else SurfaceWhite,
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(
            if (isSelected) 2.dp else 1.dp,
            if (isSelected) Sage else Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            Box(
                modifier = Modifier
                    .size(43.dp)
                    .background(Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    device.displayName.firstOrNull()?.uppercase() ?: "D",
                    color = Sage,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    device.displayName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    if (device.hops == 1) {
                        "1 hop · Directly reachable"
                    } else {
                        "${device.hops} hops · Via mesh relay(s)"
                    },
                    fontSize = 11.sp,
                    color = SecondaryInk
                )

                Text(
                    if (device.village.isNotBlank()) "Village: ${device.village}"
                    else "Village: Unassigned",
                    fontSize = 11.sp,
                    color = if (device.village.isNotBlank()) Sage else SecondaryInk,
                    fontWeight = if (device.village.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal
                )

                Text(
                    "ID: ${device.deviceId.take(12)}…",
                    fontSize = 9.sp,
                    color = SecondaryInk
                )
            }

            Spacer(Modifier.width(8.dp))

            Text(
                if (isSelected) "✓" else "Select",
                color = if (isSelected) ConnectedGreen else SecondaryInk,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ============================================================
// EMPTY DEVICE LIST
// ============================================================

@Composable
private fun EmptyDevicesCard() {
    Surface(
        color = SurfaceWhite,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("⌕", color = Sage, fontSize = 30.sp)



            Spacer(Modifier.height(12.dp))

            Text(
                "No devices discovered",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink
            )

            Spacer(Modifier.height(5.dp))

            Text(
                "Go to Network and start advertising or discovering to find other devices.",
                fontSize = 12.sp,
                color = SecondaryInk
            )
        }
    }
}
