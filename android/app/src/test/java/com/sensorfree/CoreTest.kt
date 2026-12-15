package com.sensorfree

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

    @Test fun historyAndStats() {
        val file = java.io.File.createTempFile("sensorfree", ".csv").apply { delete() }
        val now = System.currentTimeMillis()
        val base = (now - 5 * 3_600_000) / 900_000 * 900_000
        // Cuatro tramos en rango, dos bajos seguidos, uno muy alto.
        val readings = listOf(100, 100, 100, 100, 60, 60, 300).mapIndexed { i, v -> Reading(v, base + i * 900_000L) }
        val store = HistoryStore(file)
        store.add(readings)
        store.add(readings)
        val saved = HistoryStore(file).between(0, Long.MAX_VALUE)
        assertEquals(7, saved.size)
        val stats = Stats.compute(saved, 1)!!
        assertEquals(820 / 7.0, stats.mean, 0.01)
        assertEquals(4 / 7.0, stats.inRange, 0.001)
        assertEquals(Episodes(1, 30, 30), stats.lows)
        assertTrue(Analysis.compute(saved, emptyList(), 1, false)!!.metrics.size >= 9)
        assertEquals(23.8, Analysis.gri(0.01, 0.02, 0.05, 0.10), 0.001)
        file.delete()
    }

    @Test fun updaterOnlyOffersNewerOfficialDownloads() {
        val official = "https://github.com/Izak1904/sensorfree/releases/download/"
        fun release(tag: String, asset: String, url: String = official + tag + "/" + asset, digest: String = "sha256:ab") =
            """{"tag_name":"$tag","assets":[{"name":"$asset","browser_download_url":"$url","digest":"$digest"}]}"""
        val list = "[" + listOf(
            release("v1.0.2-beta", "SensorFree.apk"), release("v1.2.0", "SensorFree.apk"),
            release("v9.0.0", "Otra.apk"), release("v8.0.0", "SensorFree.apk", url = "https://example.com/x.apk"),
            release("v7.0.0", "SensorFree.apk", digest = "")
        ).joinToString(",") + "]"
        assertEquals(Update("1.2.0", official + "v1.2.0/SensorFree.apk", "ab"), Updater.pick(list, "1.1.0"))
        assertEquals(null, Updater.pick(list, "1.2.0"))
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
