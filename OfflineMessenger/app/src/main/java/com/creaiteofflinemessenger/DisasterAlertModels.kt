package com.creaiteofflinemessenger

import org.bson.BsonArray
import org.bson.BsonDocument
import org.bson.BsonType
import org.bson.BsonValue
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ZoneHazard(
    val zoneId: String,
    val susceptibilityScore: Double,
    val hazardLevel: String
)

data class Output1Alert(
    val documentId: String,
    val regionId: String,
    val regionalHazardLevel: String,
    val message: String,
    val zones: List<ZoneHazard>,
    val mlSource: String = "",
    val timestampIso: String = "",
    val versionKey: String = ""
) {
    fun effectiveVersionKey(): String {
        if (versionKey.isNotBlank()) return versionKey
        val zonesSig = zones.joinToString(",") { "${it.zoneId}:${it.hazardLevel}:${it.susceptibilityScore}" }
        return "$documentId|$timestampIso|$regionId|$regionalHazardLevel|$message|$zonesSig"
    }

    fun toJsonBytes(): ByteArray {
        val zonesArr = JSONArray().apply {
            zones.forEach { zone ->
                put(
                    JSONObject().apply {
                        put("zone_id", zone.zoneId)
                        put("susceptibility_score", zone.susceptibilityScore)
                        put("hazard_level", zone.hazardLevel)
                    }
                )
            }
        }
        val json = JSONObject().apply {
            put("document_id", documentId)
            put("region_id", regionId)
            put("regional_hazard_level", regionalHazardLevel)
            put("message", message)
            put("zones", zonesArr)
            put("ml_source", mlSource)
            put("timestamp_iso", timestampIso)
            put("version_key", effectiveVersionKey())
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    fun toChatNotification(): String {
        val zoneSummary = if (zones.isEmpty()) {
            ""
        } else {
            " (" + zones.joinToString(", ") {
                "Zone ${it.zoneId}: ${it.hazardLevel.uppercase(Locale.US)} ${"%.2f".format(Locale.US, it.susceptibilityScore)}"
            } + ")"
        }
        return "[ALERT · Region $regionId] Hazard: ${regionalHazardLevel.uppercase(Locale.US)} — $message$zoneSummary"
    }

    companion object {
        fun fromJsonBytes(bytes: ByteArray): Output1Alert? {
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                val zonesArr = json.optJSONArray("zones") ?: JSONArray()
                val zones = buildList {
                    for (i in 0 until zonesArr.length()) {
                        val z = zonesArr.optJSONObject(i) ?: continue
                        add(
                            ZoneHazard(
                                zoneId = z.optString("zone_id", ""),
                                susceptibilityScore = z.optDouble("susceptibility_score", 0.0),
                                hazardLevel = z.optString("hazard_level", "unknown")
                            )
                        )
                    }
                }
                Output1Alert(
                    documentId = json.optString("document_id", ""),
                    regionId = json.optString("region_id", ""),
                    regionalHazardLevel = json.optString("regional_hazard_level", "unknown"),
                    message = json.optString("message", ""),
                    zones = zones,
                    mlSource = json.optString("ml_source", ""),
                    timestampIso = json.optString("timestamp_iso", ""),
                    versionKey = json.optString("version_key", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class VillageAlert(
    val documentId: String,
    val regionId: String,
    val mostAffectedVillage: String,
    val zoneId: String,
    val village: String,
    val hazardLevel: String,
    val impactScore: Double,
    val accessDifficulty: Double,
    val accessRoads: List<String>,
    val timestampIso: String = "",
    val versionKey: String = ""
) {
    fun effectiveVersionKey(): String {
        if (versionKey.isNotBlank()) return versionKey
        val roadsSig = accessRoads.joinToString(",")
        return "$documentId|$timestampIso|$regionId|$village|$zoneId|$hazardLevel|$impactScore|$accessDifficulty|$roadsSig"
    }

    fun isMostAffected(): Boolean {
        return mostAffectedVillage.isNotBlank() &&
            mostAffectedVillage.trim().equals(village.trim(), ignoreCase = true)
    }

    fun toJsonBytes(): ByteArray {
        val roadsArr = JSONArray().apply {
            accessRoads.forEach { put(it) }
        }
        val json = JSONObject().apply {
            put("document_id", documentId)
            put("region_id", regionId)
            put("most_affected_village", mostAffectedVillage)
            put("zone_id", zoneId)
            put("village", village)
            put("hazard_level", hazardLevel)
            put("impact_score", impactScore)
            put("access_difficulty", accessDifficulty)
            put("access_roads", roadsArr)
            put("timestamp_iso", timestampIso)
            put("version_key", effectiveVersionKey())
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    fun toChatNotification(): String {
        val roadsText = if (accessRoads.isEmpty()) "None mapped" else accessRoads.joinToString(", ")
        val mostTag = if (isMostAffected()) " [MOST AFFECTED]" else ""
        return "[VILLAGE ALERT · $village$mostTag] Region $regionId · Zone $zoneId · Hazard: ${hazardLevel.uppercase(Locale.US)} · Impact: ${"%.2f".format(Locale.US, impactScore)} · Access diff: ${"%.2f".format(Locale.US, accessDifficulty)} · Roads: $roadsText"
    }

    companion object {
        fun fromJsonBytes(bytes: ByteArray): VillageAlert? {
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                val roadsArr = json.optJSONArray("access_roads") ?: JSONArray()
                val roads = buildList {
                    for (i in 0 until roadsArr.length()) {
                        val r = roadsArr.optString(i, "").trim()
                        if (r.isNotEmpty()) add(r)
                    }
                }
                VillageAlert(
                    documentId = json.optString("document_id", ""),
                    regionId = json.optString("region_id", ""),
                    mostAffectedVillage = json.optString("most_affected_village", ""),
                    zoneId = json.optString("zone_id", ""),
                    village = json.optString("village", ""),
                    hazardLevel = json.optString("hazard_level", "unknown"),
                    impactScore = json.optDouble("impact_score", 0.0),
                    accessDifficulty = json.optDouble("access_difficulty", 0.0),
                    accessRoads = roads,
                    timestampIso = json.optString("timestamp_iso", ""),
                    versionKey = json.optString("version_key", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class RescueAlert(
    val documentId: String,
    val regionId: String,
    val priorityOrder: List<String>,
    val firstPriorityAccessRoads: List<String>,
    val message: String,
    val timestampIso: String = "",
    val versionKey: String = ""
) {
    fun effectiveVersionKey(): String {
        if (versionKey.isNotBlank()) return versionKey
        val orderSig = priorityOrder.joinToString(">")
        val roadsSig = firstPriorityAccessRoads.joinToString(",")
        return "$documentId|$timestampIso|$regionId|$orderSig|$roadsSig|$message"
    }

    fun toJsonBytes(): ByteArray {
        val orderArr = JSONArray().apply {
            priorityOrder.forEach { put(it) }
        }
        val roadsArr = JSONArray().apply {
            firstPriorityAccessRoads.forEach { put(it) }
        }
        val json = JSONObject().apply {
            put("document_id", documentId)
            put("region_id", regionId)
            put("priority_order", orderArr)
            put("first_priority_access_roads", roadsArr)
            put("message", message)
            put("timestamp_iso", timestampIso)
            put("version_key", effectiveVersionKey())
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    fun toChatNotification(): String {
        val orderText = if (priorityOrder.isEmpty()) "N/A" else priorityOrder.joinToString(" → ")
        val roadsText = if (firstPriorityAccessRoads.isEmpty()) "None mapped" else firstPriorityAccessRoads.joinToString(", ")
        return "[RESCUE PRIORITY · Region $regionId] Order: $orderText · Roads: $roadsText — $message"
    }

    companion object {
        fun fromJsonBytes(bytes: ByteArray): RescueAlert? {
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                val orderArr = json.optJSONArray("priority_order") ?: JSONArray()
                val order = buildList {
                    for (i in 0 until orderArr.length()) {
                        val v = orderArr.optString(i, "").trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
                val roadsArr = json.optJSONArray("first_priority_access_roads") ?: JSONArray()
                val roads = buildList {
                    for (i in 0 until roadsArr.length()) {
                        val r = roadsArr.optString(i, "").trim()
                        if (r.isNotEmpty()) add(r)
                    }
                }
                RescueAlert(
                    documentId = json.optString("document_id", ""),
                    regionId = json.optString("region_id", ""),
                    priorityOrder = order,
                    firstPriorityAccessRoads = roads,
                    message = json.optString("message", ""),
                    timestampIso = json.optString("timestamp_iso", ""),
                    versionKey = json.optString("version_key", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class DisasterDocument(
    val documentId: String,
    val regionId: String,
    val output1: Output1Alert?,
    val output2Villages: List<VillageAlert>,
    val output3: RescueAlert? = null,
    val mlSource: String,
    val createdAtIso: String,
    val updatedAtIso: String
) {
    val versionKey: String
        get() = "$documentId|$updatedAtIso|${output1?.effectiveVersionKey() ?: ""}|${output2Villages.joinToString(";") { it.effectiveVersionKey() }}|${output3?.effectiveVersionKey() ?: ""}"

    companion object {
        const val ROLE_RESCUE = "Rescue"

        fun isRescueRole(value: String): Boolean {
            val norm = normalizeVillage(value)
            if (norm.isEmpty()) return false
            if (norm == "rescue" || norm == "rescueteam" || norm == "rescuepeople" || norm == "rescuer") {
                return true
            }
            return "rescue" in villageTokens(value)
        }

        fun doesPeerMatchRescue(
            peerVillageOrRole: String,
            peerDisplayName: String
        ): Boolean {
            if (peerVillageOrRole.trim().isNotEmpty()) {
                return isRescueRole(peerVillageOrRole)
            }
            return isRescueRole(peerDisplayName)
        }

        fun normalizeVillage(name: String): String {
            return name.trim()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]"), "")
        }

        fun villageTokens(name: String): List<String> {
            return name.trim()
                .lowercase(Locale.US)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.isNotEmpty() }
                .distinct()
                .sorted()
        }

        private fun matchesCandidate(
            candidate: String,
            targetVillage: String,
            targetZoneId: String
        ): Boolean {
            val candNorm = normalizeVillage(candidate)
            if (candNorm.isEmpty()) return false

            val targetNorm = normalizeVillage(targetVillage)
            if (candNorm == targetNorm) return true

            val candTokens = villageTokens(candidate)
            val targetTokens = villageTokens(targetVillage)
            if (candTokens.isNotEmpty() && candTokens == targetTokens) return true

            val zoneNorm = normalizeVillage(targetZoneId)
            if (zoneNorm.isNotEmpty()) {
                if (candNorm == zoneNorm) return true
                if (candTokens == listOf(zoneNorm, "zone").sorted()) return true
            }

            if ("village$candNorm" == targetNorm || "${candNorm}village" == targetNorm) {
                return true
            }
            return false
        }

        fun doesPeerMatchVillage(
            peerVillage: String,
            peerDisplayName: String,
            targetVillage: String,
            targetZoneId: String = ""
        ): Boolean {
            if (normalizeVillage(targetVillage).isEmpty()) return false

            if (peerVillage.trim().isNotEmpty()) {
                if (isRescueRole(peerVillage)) return false
                return matchesCandidate(peerVillage, targetVillage, targetZoneId)
            }

            if (isRescueRole(peerDisplayName)) return false
            return matchesCandidate(peerDisplayName, targetVillage, targetZoneId)
        }

        private fun asBsonDocumentOrParse(value: BsonValue?): BsonDocument? {
            if (value == null || value.isNull) return null
            if (value.isDocument) return value.asDocument()
            if (value.isString) {
                val raw = value.asString().value.trim()
                if (raw.startsWith("{")) {
                    return try {
                        BsonDocument.parse(raw)
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            return null
        }

        fun fromBsonDocument(doc: BsonDocument): DisasterDocument? {
            val docId = bsonIdString(doc["_id"])
            val topRegionId = bsonString(doc["region_id"])
            val mlSource = bsonString(doc["ml_source"])
            val createdAtIso = bsonTimestampIso(doc["createdAt"])
            val updatedAtIso = bsonTimestampIso(doc["updatedAt"]).ifBlank { createdAtIso }

            val output1Doc = asBsonDocumentOrParse(doc["output_1"])
            val output1 = output1Doc?.let { o1 ->
                val regionId = bsonString(o1["region_id"]).ifBlank { topRegionId }
                val zonesArray = o1["zones"]?.takeIf { it.isArray }?.asArray() ?: BsonArray()
                val zones = zonesArray.mapNotNull { item ->
                    if (!item.isDocument) return@mapNotNull null
                    val z = item.asDocument()
                    ZoneHazard(
                        zoneId = bsonString(z["zone_id"]),
                        susceptibilityScore = bsonDouble(z["susceptibility_score"]),
                        hazardLevel = bsonString(z["hazard_level"]).ifBlank { "unknown" }
                    )
                }
                Output1Alert(
                    documentId = docId,
                    regionId = regionId,
                    regionalHazardLevel = bsonString(o1["regional_hazard_level"]).ifBlank { "unknown" },
                    message = bsonString(o1["message"]),
                    zones = zones,
                    mlSource = mlSource,
                    timestampIso = updatedAtIso
                ).let { alert ->
                    alert.copy(versionKey = alert.effectiveVersionKey())
                }
            }

            val output2Doc = asBsonDocumentOrParse(doc["output_2"])
            val output2Villages = if (output2Doc != null) {
                val regionId = bsonString(output2Doc["region_id"]).ifBlank { topRegionId }
                val mostAffected = bsonString(output2Doc["most_affected_village"])
                val villagesArr = output2Doc["villages"]?.takeIf { it.isArray }?.asArray() ?: BsonArray()
                villagesArr.mapNotNull { item ->
                    if (!item.isDocument) return@mapNotNull null
                    val v = item.asDocument()
                    val villageName = bsonString(v["village"])
                        .ifBlank { bsonString(v["village_name"]) }
                        .ifBlank { bsonString(v["villageName"]) }
                        .ifBlank { bsonString(v["name"]) }
                        .trim()
                    if (villageName.isEmpty()) return@mapNotNull null
                    val roadsArr = v["access_roads"]?.takeIf { it.isArray }?.asArray() ?: BsonArray()
                    val roads = roadsArr.mapNotNull { r ->
                        bsonString(r).trim().takeIf { it.isNotEmpty() }
                    }
                    VillageAlert(
                        documentId = docId,
                        regionId = regionId,
                        mostAffectedVillage = mostAffected,
                        zoneId = bsonString(v["zone_id"]),
                        village = villageName,
                        hazardLevel = bsonString(v["hazard_level"]).ifBlank { "unknown" },
                        impactScore = bsonDouble(v["impact_score"]),
                        accessDifficulty = bsonDouble(v["access_difficulty"]),
                        accessRoads = roads,
                        timestampIso = updatedAtIso
                    ).let { alert ->
                        alert.copy(versionKey = alert.effectiveVersionKey())
                    }
                }
            } else {
                emptyList()
            }

            val output3Doc = asBsonDocumentOrParse(doc["output_3"])
            val output3 = output3Doc?.let { o3 ->
                val regionId = bsonString(o3["region_id"]).ifBlank { topRegionId }
                val orderArr = o3["priority_order"]?.takeIf { it.isArray }?.asArray() ?: BsonArray()
                val order = orderArr.mapNotNull { item ->
                    bsonString(item).trim().takeIf { it.isNotEmpty() }
                }
                val roadsArr = o3["first_priority_access_roads"]?.takeIf { it.isArray }?.asArray() ?: BsonArray()
                val roads = roadsArr.mapNotNull { item ->
                    bsonString(item).trim().takeIf { it.isNotEmpty() }
                }
                val message = bsonString(o3["message"]).trim()
                if (order.isEmpty() && roads.isEmpty() && message.isEmpty()) {
                    null
                } else {
                    RescueAlert(
                        documentId = docId,
                        regionId = regionId,
                        priorityOrder = order,
                        firstPriorityAccessRoads = roads,
                        message = message,
                        timestampIso = updatedAtIso
                    ).let { alert ->
                        alert.copy(versionKey = alert.effectiveVersionKey())
                    }
                }
            }

            if (output1 == null && output2Villages.isEmpty() && output3 == null) {
                return null
            }

            return DisasterDocument(
                documentId = docId,
                regionId = topRegionId.ifBlank {
                    output1?.regionId
                        ?: output2Villages.firstOrNull()?.regionId
                        ?: output3?.regionId
                        ?: ""
                },
                output1 = output1,
                output2Villages = output2Villages,
                output3 = output3,
                mlSource = mlSource,
                createdAtIso = createdAtIso,
                updatedAtIso = updatedAtIso
            )
        }

        private fun bsonIdString(value: BsonValue?): String {
            if (value == null) return ""
            return when (value.bsonType) {
                BsonType.OBJECT_ID -> value.asObjectId().value.toHexString()
                BsonType.STRING -> value.asString().value
                BsonType.INT32 -> value.asInt32().value.toString()
                BsonType.INT64 -> value.asInt64().value.toString()
                else -> value.toString()
            }
        }

        private fun bsonString(value: BsonValue?): String {
            if (value == null || value.isNull) return ""
            return when (value.bsonType) {
                BsonType.STRING -> value.asString().value
                BsonType.INT32 -> value.asInt32().value.toString()
                BsonType.INT64 -> value.asInt64().value.toString()
                BsonType.DOUBLE -> value.asDouble().value.toString()
                BsonType.BOOLEAN -> value.asBoolean().value.toString()
                else -> ""
            }
        }

        private fun bsonDouble(value: BsonValue?): Double {
            if (value == null || value.isNull) return 0.0
            return when (value.bsonType) {
                BsonType.DOUBLE -> value.asDouble().value
                BsonType.INT32 -> value.asInt32().value.toDouble()
                BsonType.INT64 -> value.asInt64().value.toDouble()
                BsonType.DECIMAL128 -> value.asDecimal128().value.bigDecimalValue().toDouble()
                BsonType.STRING -> value.asString().value.toDoubleOrNull() ?: 0.0
                else -> 0.0
            }
        }

        private fun bsonTimestampIso(value: BsonValue?): String {
            if (value == null || value.isNull) return ""
            return when (value.bsonType) {
                BsonType.DATE_TIME -> formatUtcIso(value.asDateTime().value)
                BsonType.STRING -> value.asString().value
                BsonType.TIMESTAMP -> formatUtcIso(value.asTimestamp().time.toLong() * 1000L)
                else -> ""
            }
        }

        private fun formatUtcIso(epochMillis: Long): String {
            val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            formatter.timeZone = TimeZone.getTimeZone("UTC")
            return formatter.format(Date(epochMillis))
        }
    }
}
