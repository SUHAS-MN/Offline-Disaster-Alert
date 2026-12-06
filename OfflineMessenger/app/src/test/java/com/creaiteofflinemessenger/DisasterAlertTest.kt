package com.creaiteofflinemessenger

import org.bson.BsonArray
import org.bson.BsonDateTime
import org.bson.BsonDocument
import org.bson.BsonDouble
import org.bson.BsonInt32
import org.bson.BsonObjectId
import org.bson.BsonString
import org.bson.types.ObjectId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DisasterAlertTest {

    @Test
    fun parsesMongoUriCorrectly() {
        val config = MongoWireClient.parseUri(
            "mongodb+srv://user_1:p%40ssword@cluster0.example.mongodb.net/offline_disaster_alert"
        )
        assertTrue(config.isSrv)
        assertEquals("user_1", config.username)
        assertEquals("p@ssword", config.password)
        assertEquals("offline_disaster_alert", config.database)
        assertEquals("cluster0.example.mongodb.net", config.hosts.first().host)
        assertTrue(config.useTls)
    }

    @Test
    fun parsesBsonDisasterDocumentAndRoundTripsJson() {
        val oid = ObjectId("6b14590a1886ef6481780527")
        val doc = BsonDocument("_id", BsonObjectId(oid))
            .append("region_id", BsonString("R"))
            .append(
                "output_1",
                BsonDocument("region_id", BsonString("R"))
                    .append(
                        "zones",
                        BsonArray(
                            listOf(
                                BsonDocument("zone_id", BsonString("A"))
                                    .append("susceptibility_score", BsonDouble(0.8697993159294128))
                                    .append("hazard_level", BsonString("high")),
                                BsonDocument("zone_id", BsonString("B"))
                                    .append("susceptibility_score", BsonDouble(0.6647220849990845))
                                    .append("hazard_level", BsonString("high"))
                            )
                        )
                    )
                    .append("regional_hazard_level", BsonString("high"))
                    .append("message", BsonString("Region R has a high demo hazard level."))
            )
            .append(
                "output_2",
                BsonDocument("region_id", BsonString("R"))
                    .append("most_affected_village", BsonString("Village A"))
                    .append(
                        "villages",
                        BsonArray(
                            listOf(
                                BsonDocument("zone_id", BsonString("A"))
                                    .append("village", BsonString("Village A"))
                                    .append("hazard_level", BsonString("high"))
                                    .append("impact_score", BsonDouble(0.7828193843364716))
                                    .append("access_difficulty", BsonDouble(0.7))
                                    .append("access_roads", BsonArray(listOf(BsonString("Road X"), BsonString("Road Y")))),
                                BsonDocument("zone_id", BsonString("B"))
                                    .append("village", BsonString("Village B"))
                                    .append("hazard_level", BsonString("high"))
                                    .append("impact_score", BsonDouble(0.23265272974967954))
                                    .append("access_difficulty", BsonDouble(0.3))
                                    .append("access_roads", BsonArray())
                            )
                        )
                    )
            )
            .append(
                "output_3",
                BsonDocument("region_id", BsonString("R"))
                    .append("priority_order", BsonArray(listOf(BsonString("Village A"), BsonString("Village B"))))
                    .append("first_priority_access_roads", BsonArray(listOf(BsonString("Road X"), BsonString("Road Y"))))
                    .append(
                        "message",
                        BsonString("Demo rescue priority: Village A → Village B. Mapped access to Village A: Road X and Road Y.")
                    )
            )
            .append("ml_source", BsonString("live"))
            .append("createdAt", BsonDateTime(1796495626707L))
            .append("updatedAt", BsonDateTime(1796495626707L))
            .append("__v", BsonInt32(0))

        val parsed = DisasterDocument.fromBsonDocument(doc)
        assertNotNull(parsed)
        parsed!!

        assertEquals("6b14590a1886ef6481780527", parsed.documentId)
        assertEquals("R", parsed.regionId)
        assertEquals("live", parsed.mlSource)

        val o1 = parsed.output1!!
        assertEquals("high", o1.regionalHazardLevel)
        assertEquals("Region R has a high demo hazard level.", o1.message)
        assertEquals(2, o1.zones.size)
        assertEquals("A", o1.zones[0].zoneId)

        val o1RoundTrip = Output1Alert.fromJsonBytes(o1.toJsonBytes())
        assertNotNull(o1RoundTrip)
        assertEquals(o1.effectiveVersionKey(), o1RoundTrip!!.effectiveVersionKey())
        assertEquals(2, o1RoundTrip.zones.size)

        assertEquals(2, parsed.output2Villages.size)
        val vA = parsed.output2Villages[0]
        assertEquals("Village A", vA.village)
        assertTrue(vA.isMostAffected())
        assertEquals(listOf("Road X", "Road Y"), vA.accessRoads)

        val vB = parsed.output2Villages[1]
        assertEquals("Village B", vB.village)
        assertFalse(vB.isMostAffected())
        assertTrue(vB.accessRoads.isEmpty())

        val vARoundTrip = VillageAlert.fromJsonBytes(vA.toJsonBytes())
        assertNotNull(vARoundTrip)
        assertEquals(vA.effectiveVersionKey(), vARoundTrip!!.effectiveVersionKey())
        assertEquals(listOf("Road X", "Road Y"), vARoundTrip.accessRoads)

        val o3 = parsed.output3
        assertNotNull(o3)
        o3!!
        assertEquals("R", o3.regionId)
        assertEquals(listOf("Village A", "Village B"), o3.priorityOrder)
        assertEquals(listOf("Road X", "Road Y"), o3.firstPriorityAccessRoads)

        val o3RoundTrip = RescueAlert.fromJsonBytes(o3.toJsonBytes())
        assertNotNull(o3RoundTrip)
        assertEquals(o3.effectiveVersionKey(), o3RoundTrip!!.effectiveVersionKey())
        assertEquals(listOf("Road X", "Road Y"), o3RoundTrip.firstPriorityAccessRoads)
    }

    @Test
    fun normalizesVillageNamesConsistently() {
        assertEquals(
            DisasterDocument.normalizeVillage("  Village A "),
            DisasterDocument.normalizeVillage("village_a")
        )
    }

    @Test
    fun matchesOnlyTargetVillageDevicesForOutput2() {
        assertTrue(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "Village A",
                peerDisplayName = "Pixel 7",
                targetVillage = "Village A",
                targetZoneId = "A"
            )
        )
        assertTrue(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "A",
                peerDisplayName = "Pixel 7",
                targetVillage = "Village A",
                targetZoneId = "A"
            )
        )
        assertTrue(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "",
                peerDisplayName = "Village B",
                targetVillage = "Village B",
                targetZoneId = "B"
            )
        )
        assertTrue(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "Village A",
                peerDisplayName = "Pixel 7",
                targetVillage = "A_VILLAGE",
                targetZoneId = "A"
            )
        )
        assertTrue(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "Zone B",
                peerDisplayName = "Pixel 7",
                targetVillage = "B_VILLAGE",
                targetZoneId = "B"
            )
        )
        assertFalse(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "Village B",
                peerDisplayName = "Pixel 7",
                targetVillage = "A_VILLAGE",
                targetZoneId = "A"
            )
        )
        assertFalse(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "Village B",
                peerDisplayName = "Village A",
                targetVillage = "Village A",
                targetZoneId = "A"
            )
        )
        assertFalse(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "",
                peerDisplayName = "Pixel 7",
                targetVillage = "Village A",
                targetZoneId = "A"
            )
        )
    }

    @Test
    fun matchesOnlyRescueDevicesForOutput3AndExcludesOutput2() {
        assertTrue(DisasterDocument.doesPeerMatchRescue("Rescue", "Pixel 7"))
        assertTrue(DisasterDocument.doesPeerMatchRescue("Rescue Team", "Pixel 7"))
        assertTrue(DisasterDocument.doesPeerMatchRescue("", "Rescue Device"))
        assertFalse(DisasterDocument.doesPeerMatchRescue("Village A", "Rescue Device"))
        assertFalse(DisasterDocument.doesPeerMatchRescue("B_VILLAGE", "Pixel 7"))
        assertFalse(
            DisasterDocument.doesPeerMatchVillage(
                peerVillage = "Rescue",
                peerDisplayName = "Pixel 7",
                targetVillage = "A_VILLAGE",
                targetZoneId = "A"
            )
        )
    }
}
