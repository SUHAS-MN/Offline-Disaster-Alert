package com.creaiteofflinemessenger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import java.util.Locale

private val AlertSurfaceWhite = Color.White
private val AlertSage = Color(0xFF246B9A)
private val AlertInk = Color(0xFF172B3F)
private val AlertSecondaryInk = Color(0xFF718294)
private val AlertBorder = Color(0xFFE1E8EF)
private val AlertNavy = Color(0xFF142B42)

private val HazardHighBg = Color(0xFFFEE2E2)
private val HazardHighFg = Color(0xFFB91C1C)
private val HazardMedBg = Color(0xFFFEF3C7)
private val HazardMedFg = Color(0xFFB45309)
private val HazardLowBg = Color(0xFFDCFCE7)
private val HazardLowFg = Color(0xFF15803D)

@Composable
fun AlertsScreen(
    localVillage: String,
    syncState: GatewaySyncState,
    mongoUri: String,
    mongoCollection: String,
    output1Alerts: List<Output1Alert>,
    output2Alerts: List<VillageAlert>,
    output3Alerts: List<RescueAlert>,
    onSaveVillage: (String) -> Unit,
    onToggleGateway: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onRebroadcast: () -> Unit,
    onSaveConnection: (String, String) -> Unit
) {
    var uriDraft by remember(mongoUri) { mutableStateOf(mongoUri) }
    var collectionDraft by remember(mongoCollection) { mutableStateOf(mongoCollection) }
    var showMongoSettings by remember { mutableStateOf(false) }

    val isRescue = DisasterDocument.isRescueRole(localVillage)
    val deviceOptions = listOf("Village A", "Village B", DisasterDocument.ROLE_RESCUE)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "Disaster Alerts",
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            color = AlertInk
        )

        Text(
            "Output 1 goes to all devices. Output 2 goes to matching villages. Output 3 goes to Rescue.",
            fontSize = 13.sp,
            color = AlertSecondaryInk
        )

        // ----------------------------------------------------
        // DEVICE VILLAGE / ROLE IDENTITY CARD
        // ----------------------------------------------------
        Surface(
            color = AlertSurfaceWhite,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, AlertBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "DEVICE VILLAGE / ROLE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = AlertSecondaryInk,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = when {
                            localVillage.isBlank() -> Color(0xFFF1F5F9)
                            isRescue -> HazardHighBg
                            else -> Color(0xFFE5F0F8)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (localVillage.isBlank()) "Unassigned" else localVillage,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                localVillage.isBlank() -> AlertSecondaryInk
                                isRescue -> HazardHighFg
                                else -> AlertSage
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    deviceOptions.forEach { option ->
                        val isCurrent = DisasterDocument.villageTokens(option) ==
                            DisasterDocument.villageTokens(localVillage)
                        FilterChip(
                            selected = isCurrent,
                            onClick = { onSaveVillage(option) },
                            modifier = Modifier.weight(1f),
                            label = {
                                Text(
                                    option,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
        }

        // ----------------------------------------------------
        // OUTPUT 3: RESCUE PRIORITY ALERTS (RESCUE ROLE)
        // ----------------------------------------------------
        if (isRescue || output3Alerts.isNotEmpty()) {
            Text(
                "Rescue Priority Alerts (Output 3 · ${output3Alerts.size})",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = AlertInk
            )

            if (output3Alerts.isEmpty()) {
                EmptyAlertsCard(
                    title = "No rescue priority alerts yet",
                    subtitle = "Output 3 rescue priority and access road instructions will appear here for Rescue devices."
                )
            } else {
                output3Alerts.forEach { alert ->
                    Output3AlertCard(alert)
                }
            }
        }

        // ----------------------------------------------------
        // OUTPUT 2: VILLAGE-SPECIFIC ALERTS
        // ----------------------------------------------------
        if (!isRescue || output2Alerts.isNotEmpty()) {
            Text(
                "Village Impact Alerts (Output 2 · ${output2Alerts.size})",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = AlertInk
            )

            if (output2Alerts.isEmpty()) {
                EmptyAlertsCard(
                    title = "No village alerts for this device",
                    subtitle = if (localVillage.isBlank()) {
                        "Select a Village above (e.g. Village A) for Output 2, or Rescue for Output 3."
                    } else {
                        "Targeted alerts for \"$localVillage\" will appear here when synced or received over mesh."
                    }
                )
            } else {
                output2Alerts.forEach { alert ->
                    Output2AlertCard(alert)
                }
            }
        }

        // ----------------------------------------------------
        // OUTPUT 1: REGIONAL ALERTS (ALL DEVICES)
        // ----------------------------------------------------
        Text(
            "Regional Hazard Alerts (Output 1 · ${output1Alerts.size})",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = AlertInk
        )

        if (output1Alerts.isEmpty()) {
            EmptyAlertsCard(
                title = "No regional alerts yet",
                subtitle = "Output 1 broadcasts from MongoDB will appear here on all connected devices."
            )
        } else {
            output1Alerts.forEach { alert ->
                Output1AlertCard(alert)
            }
        }

        // ----------------------------------------------------
        // MONGODB GATEWAY SYNC CARD
        // ----------------------------------------------------
        Surface(
            color = AlertSurfaceWhite,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, AlertBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "MONGODB GATEWAY SYNC",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = AlertSecondaryInk
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (syncState.gatewayEnabled) "Auto-poll active (10s when online)"
                            else "Gateway polling paused",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AlertInk
                        )
                    }
                    Switch(
                        checked = syncState.gatewayEnabled,
                        onCheckedChange = onToggleGateway
                    )
                }

                Text(
                    syncState.statusText,
                    fontSize = 12.sp,
                    color = AlertSecondaryInk
                )

                if (syncState.output2RoutingSummary.isNotBlank()) {
                    Text(
                        "Output 2 routing: ${syncState.output2RoutingSummary}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = AlertSage
                    )
                }

                if (syncState.output3RoutingSummary.isNotBlank()) {
                    Text(
                        "Output 3 routing: ${syncState.output3RoutingSummary}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = HazardHighFg
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatBadge("Docs", syncState.documentCount.toString(), Modifier.weight(1f))
                    StatBadge("Out 1", syncState.output1DispatchedCount.toString(), Modifier.weight(1f))
                    StatBadge("Out 2", syncState.output2DispatchedCount.toString(), Modifier.weight(1f))
                    StatBadge("Out 3", syncState.output3DispatchedCount.toString(), Modifier.weight(1f))
                }

                if (syncState.lastSyncTime.isNotBlank()) {
                    Text(
                        "Last sync: ${syncState.lastSyncTime}",
                        fontSize = 11.sp,
                        color = AlertSecondaryInk
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onSyncNow,
                        enabled = !syncState.isSyncing,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AlertNavy)
                    ) {
                        Text(if (syncState.isSyncing) "Syncing..." else "Sync Now")
                    }

                    OutlinedButton(
                        onClick = onRebroadcast,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Re-send Mesh")
                    }
                }

                TextButton(
                    onClick = { showMongoSettings = !showMongoSettings },
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text(
                        if (showMongoSettings) "Hide MongoDB Settings" else "Configure MongoDB URI / Collection",
                        fontSize = 12.sp,
                        color = AlertSage
                    )
                }

                if (showMongoSettings) {
                    OutlinedTextField(
                        value = uriDraft,
                        onValueChange = { uriDraft = it },
                        label = { Text("MongoDB URI") },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2,
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = collectionDraft,
                        onValueChange = { collectionDraft = it },
                        label = { Text("Collection Name (optional, blank = auto-detect)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    Button(
                        onClick = {
                            onSaveConnection(uriDraft, collectionDraft)
                            showMongoSettings = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AlertSage)
                    ) {
                        Text("Save & Sync")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatBadge(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xFFF6F8FB),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, AlertBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                value,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AlertInk
            )
            Text(
                label,
                fontSize = 10.sp,
                color = AlertSecondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HazardBadge(hazardLevel: String) {
    val norm = hazardLevel.trim().lowercase(Locale.US)
    val (bg, fg) = when (norm) {
        "high", "critical", "severe" -> HazardHighBg to HazardHighFg
        "medium", "moderate" -> HazardMedBg to HazardMedFg
        else -> HazardLowBg to HazardLowFg
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(20.dp)
    ) {
        Text(
            hazardLevel.uppercase(Locale.US),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = fg
        )
    }
}

@Composable
private fun Output1AlertCard(alert: Output1Alert) {
    Surface(
        color = AlertSurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AlertBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Region ${alert.regionId}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlertInk,
                    modifier = Modifier.weight(1f)
                )
                HazardBadge(alert.regionalHazardLevel)
            }

            if (alert.message.isNotBlank()) {
                Text(
                    alert.message,
                    fontSize = 13.sp,
                    color = AlertInk
                )
            }

            if (alert.zones.isNotEmpty()) {
                HorizontalDivider(color = AlertBorder)
                alert.zones.forEach { zone ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Zone ${zone.zoneId}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AlertInk,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            "Score ${"%.3f".format(Locale.US, zone.susceptibilityScore)} · ${zone.hazardLevel.uppercase(Locale.US)}",
                            fontSize = 12.sp,
                            color = AlertSecondaryInk
                        )
                    }
                }
            }

            if (alert.timestampIso.isNotBlank() || alert.mlSource.isNotBlank()) {
                Text(
                    listOfNotNull(
                        alert.mlSource.takeIf { it.isNotBlank() }?.let { "Source: $it" },
                        alert.timestampIso.takeIf { it.isNotBlank() }
                    ).joinToString(" · "),
                    fontSize = 10.sp,
                    color = AlertSecondaryInk
                )
            }
        }
    }
}

@Composable
private fun Output2AlertCard(alert: VillageAlert) {
    Surface(
        color = AlertSurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (alert.isMostAffected()) 2.dp else 1.dp,
            color = if (alert.isMostAffected()) HazardHighFg else AlertBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    alert.village,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlertInk,
                    modifier = Modifier.weight(1f)
                )
                if (alert.isMostAffected()) {
                    Surface(
                        color = HazardHighFg,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            "MOST AFFECTED",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                HazardBadge(alert.hazardLevel)
            }

            Text(
                "Region ${alert.regionId} · Zone ${alert.zoneId}",
                fontSize = 12.sp,
                color = AlertSecondaryInk
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatBadge(
                    "Impact Score",
                    if (alert.impactScore >= 1.0 && alert.impactScore % 1.0 == 0.0) {
                        alert.impactScore.toInt().toString()
                    } else {
                        "%.2f".format(Locale.US, alert.impactScore)
                    },
                    Modifier.weight(1f)
                )
                StatBadge(
                    "Access Difficulty",
                    "%.2f".format(Locale.US, alert.accessDifficulty),
                    Modifier.weight(1f)
                )
            }

            val roadsText = if (alert.accessRoads.isEmpty()) {
                "Access roads: None listed"
            } else {
                "Access roads: ${alert.accessRoads.joinToString(", ")}"
            }
            Text(
                roadsText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = AlertInk
            )

            if (alert.timestampIso.isNotBlank()) {
                Text(
                    alert.timestampIso,
                    fontSize = 10.sp,
                    color = AlertSecondaryInk
                )
            }
        }
    }
}

@Composable
private fun Output3AlertCard(alert: RescueAlert) {
    Surface(
        color = AlertSurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, HazardHighFg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Region ${alert.regionId}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = AlertInk,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = HazardHighFg,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        "RESCUE PRIORITY",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            if (alert.message.isNotBlank()) {
                Text(
                    alert.message,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = AlertInk
                )
            }

            if (alert.priorityOrder.isNotEmpty()) {
                HorizontalDivider(color = AlertBorder)
                Text(
                    "Priority order: ${
                        alert.priorityOrder.mapIndexed { idx, name -> "${idx + 1}. $name" }
                            .joinToString("  →  ")
                    }",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AlertInk
                )
            }

            val roadsText = if (alert.firstPriorityAccessRoads.isEmpty()) {
                "First priority access roads: None mapped"
            } else {
                "First priority access roads: ${alert.firstPriorityAccessRoads.joinToString(", ")}"
            }
            Text(
                roadsText,
                fontSize = 12.sp,
                color = AlertSage,
                fontWeight = FontWeight.SemiBold
            )

            if (alert.timestampIso.isNotBlank()) {
                Text(
                    alert.timestampIso,
                    fontSize = 10.sp,
                    color = AlertSecondaryInk
                )
            }
        }
    }
}

@Composable
private fun EmptyAlertsCard(title: String, subtitle: String) {
    Surface(
        color = AlertSurfaceWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, AlertBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = AlertInk
            )
            Text(
                subtitle,
                fontSize = 12.sp,
                color = AlertSecondaryInk
            )
        }
    }
}
