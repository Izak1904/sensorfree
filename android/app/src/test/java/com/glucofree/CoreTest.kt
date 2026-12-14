package com.glucofree

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    @Test fun parsesGraphWithUtcTimes() {
        val data = JSONObject(
            """{"connection":{"glucoseMeasurement":{"FactoryTimestamp":"1/1/1970 1:00:00 PM","ValueInMgPerDl":105,"TrendArrow":3}},
                "graphData":[{"FactoryTimestamp":"1/1/1970 12:45:00 PM","ValueInMgPerDl":98}]}"""
        )
        val snapshot = LibreLinkUp.parseGraph(data)
        assertEquals(105, snapshot.current.mgdl)
        assertEquals(13 * 3_600_000L, snapshot.current.timeMs)
        assertEquals(98, snapshot.history.first().mgdl)
    }

    @Test fun levelsAndStaleness() {
        val now = 100 * 60_000L
        assertEquals(Level.URGENT_LOW, Limits().level(Reading(55, now), now))
        assertEquals(Level.IN_RANGE, Limits().level(Reading(180, now), now))
        assertEquals(Level.STALE, Limits().level(Reading(105, now - 15 * 60_000), now))
    }

    @Test fun watchOnlyOnBigChanges() {
        val notifier = ChangeNotifier()
        assertEquals(0, notifier.change(100, 15))
        assertEquals(null, notifier.change(115, 15))
        assertEquals(16, notifier.change(116, 15))
        assertEquals(-20, notifier.change(96, 15))
    }

    @Test fun alertPolicy() {
        val policy = AlertPolicy()
        val now = 1_000_000_000L
        assertTrue(policy.shouldAlert(Level.LOW, 15, now))
        assertFalse(policy.shouldAlert(Level.LOW, 15, now + 60_000))
        assertTrue(policy.shouldAlert(Level.LOW, 15, now + 16 * 60_000))
        policy.snoozedUntil = now + 60 * 60_000
        assertFalse(policy.shouldAlert(Level.LOW, 15, now + 40 * 60_000))
        assertTrue(policy.shouldAlert(Level.URGENT_LOW, 15, now + 41 * 60_000))
    }
}
