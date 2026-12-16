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

    @Test fun nightscoutEntries() {
        val snap = NightscoutSource.parse("""[{"sgv":100,"date":1797000000000,"direction":"Flat"},{"sgv":110,"date":1797000300000,"direction":"FortyFiveUp"},{"type":"cal","date":1797000300000}]""")
        assertEquals(110, snap.current.mgdl)
        assertEquals(4, snap.current.trend)
        assertEquals(1797000300000L, snap.current.timeMs)
        assertEquals(listOf(100, 110), snap.history.map { it.mgdl })
    }

    @Test fun nightscoutAddresses() {
        assertEquals("https://ns.example.com", NightscoutSource.baseOf(" ns.example.com/ "))
        assertEquals("http://nightscout.local:1337", NightscoutSource.baseOf("http://nightscout.local:1337"))
        assertEquals(null, NightscoutSource.baseOf("ftp://x"))
        assertEquals(null, NightscoutSource.baseOf(""))
    }

    @Test fun dexcomReadings() {
        val snap = DexcomShare.parse("""[{"ST":"Date(1797000300000)","WT":"Date(1)","Value":120,"Trend":"Flat"},{"ST":"Date(1797000000000)","Value":90,"Trend":4}]""")
        assertEquals(120, snap.current.mgdl)
        assertEquals(3, snap.current.trend)
        assertEquals(1797000300000L, snap.current.timeMs)
        assertEquals(3, snap.history.first().trend)
    }

    @Test fun emptyReadingsAreAnError() {
        var failed = 0
        for (run in listOf({ NightscoutSource.parse("[]") }, { DexcomShare.parse("[]") }, { NightscoutSource.parse("no json") })) {
            try { run() } catch (e: LluError) { failed++ }
        }
        assertEquals(3, failed)
    }

    @Test fun trendNames() {
        assertEquals(5, Sources.trendOf("DoubleUp"))
        assertEquals(1, Sources.trendOf("SingleDown"))
        assertEquals(0, Sources.trendOf("NotComputable"))
        assertEquals("a94a8fe5ccb19ba61c4c0873d391e987982fbbd3", Sources.sha1("test"))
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

    @Test fun tidepoolConvertsMmolAndComputesTrend() {
        // 5,5 mmol/L son 99 mg/dL; 7,2 mmol/L son 130 mg/dL, 15 minutos después: sube.
        val snap = TidepoolSource.parse("""[{"type":"cbg","value":5.5,"units":"mmol/L","time":"2026-12-15T10:00:00.000Z"},
            {"type":"cbg","value":7.2,"units":"mmol/L","time":"2026-12-15T10:15:00.000Z"}]""")
        assertEquals(130, snap.current.mgdl)
        assertEquals(99, snap.history.first().mgdl)
        assertEquals(4, snap.current.trend) // +31 mg/dL en 15 min: sube 45°
        assertEquals(java.time.Instant.parse("2026-12-15T10:15:00Z").toEpochMilli(), snap.current.timeMs)
    }

    @Test fun tidepoolEmptyIsAnError() {
        try { TidepoolSource.parse("[]"); throw AssertionError("debía fallar") } catch (e: LluError) { }
    }

    @Test fun localSourcesNeedNoAccount() {
        assertTrue(Sources.isLocal(Sources.XDRIP))
        assertTrue(Sources.isLocal(Sources.JUGGLUCO))
        assertFalse(Sources.isLocal(Sources.TIDEPOOL))
    }

    @Test fun vitalFormatting() {
        assertEquals("72", Vital.HEART.format(72.4))
        assertEquals("36.6", Vital.TEMPERATURE.format(36.55).replace(',', '.')) // la coma depende del idioma del equipo
        assertEquals("120/80", Vital.PRESSURE.format(Sample(0, 120.2, 79.8)))
        assertEquals("97", Vital.OXYGEN.format(97.0))
        assertEquals(Vital.WEIGHT, Vital.byId("weight"))
    }

    @Test fun vitalSummaryAndDownsample() {
        val list = (0 until 1000).map { Sample(it * 60_000L, 60.0 + it % 40) }
        val s = Metrics.summary(list)!!
        assertEquals(60.0, s.min, 0.0)
        assertEquals(99.0, s.max, 0.0)
        val small = Metrics.downsample(list, 100)
        assertTrue(small.size in 90..100)
        assertTrue(small.zipWithNext().all { it.first.timeMs < it.second.timeMs })
        assertEquals(null, Metrics.summary(emptyList()))
    }

    @Test fun demoVitalsStayInHumanRange() {
        val now = 1_797_000_000_000L
        val demo = DemoMetrics()
        for (v in Vital.values()) {
            val data = demo.read(v, now - 7 * 86_400_000L, now)
            assertTrue(v.id, data.isNotEmpty())
            assertTrue(v.id, data.all { it.timeMs in now - 7 * 86_400_000L..now })
        }
        assertTrue(demo.read(Vital.HEART, now - 86_400_000L, now).all { it.a in 40.0..120.0 })
        assertTrue(demo.read(Vital.OXYGEN, now - 86_400_000L, now).all { it.a in 90.0..100.0 })
    }

    @Test fun gadgetbridgeTimesAcceptSecondsAndMillis() {
        assertEquals(1_797_000_000_000L, Gb.toMillis(1_797_000_000L))
        assertEquals(1_797_000_000_000L, Gb.toMillis(1_797_000_000_000L))
    }

    @Test fun gadgetbridgeDailyAggregates() {
        val day = 1_797_000_000_000L
        val steps = Gb.dailySum(listOf(Sample(day, 100.0), Sample(day + 60_000, 50.0), Sample(day + 2 * 86_400_000L, 30.0)))
        assertEquals(2, steps.size)
        assertEquals(150.0, steps[0].a, 0.0)
        val rest = Gb.dailyLast(listOf(Sample(day, 60.0), Sample(day + 3_600_000, 58.0), Sample(day + 2 * 86_400_000L, 61.0)))
        assertEquals(58.0, rest[0].a, 0.0)
        assertEquals(2, rest.size)
    }

    @Test fun vitalSources() {
        assertTrue(Vital.HRV.gbOnly && Vital.STRESS.gbOnly)
        assertFalse(Vital.RESTING.gbOnly || Vital.RESTING.hcOnly)
        assertTrue(Vital.PRESSURE.hcOnly && Vital.WEIGHT.hcOnly && Vital.SLEEP.hcOnly)
        assertFalse(Vital.STEPS.gbOnly || Vital.STEPS.hcOnly)
        assertEquals("7:30", Vital.SLEEP.format(7.5))
        val h = 3_600_000L
        val start = 1_700_000_000_000L
        // Dos apps anotan la misma noche (8 h) y una marca 1 h despierto en la otra mitad.
        val night = Night(start, start + 8 * h, listOf(start + 2 * h to start + 3 * h))
        assertEquals(7.0, Gb.sleepByDay(listOf(night)).single().a, 0.001)
        assertEquals(7.0, Gb.sleepByDay(listOf(night, night)).single().a, 0.001)
        assertFalse(Vital.HEART.gbOnly || Vital.HEART.hcOnly)
        assertEquals(Vital.STRESS, Vital.byId("stress"))
    }

    @Test fun huaweiId() {
        assertTrue(isHuaweiId("12345678901234567"))
        assertFalse(isHuaweiId("1234567890123456"))
        assertFalse(isHuaweiId("1234567890123456a"))
    }

    @Test fun lanPairing() {
        assertEquals("5a78aca73b3a63f7f9128ff55f75ab31ec6a199a229a4777ac65789ac7417707", Lan.key("abcd-efgh-2345").encoded.joinToString("") { "%02x".format(it) })
        assertTrue(Lan.newCode().let { it.length == 12 && it.all { c -> c in Lan.ALPHABET } })
        assertEquals("ABCD-EFGH-2345", Lan.pretty("ABCDEFGH2345"))
        val key = Lan.key("ABCDEFGH2345")
        val sealed = Lan.seal(key, "hola".toByteArray(), Lan.REQUEST)
        assertEquals("hola", String(Lan.open(key, sealed, Lan.REQUEST)))
        assertTrue(runCatching { Lan.open(Lan.key("ZZZZZZZZZZZZ"), sealed, Lan.REQUEST) }.isFailure)
        assertTrue(Lan.isLocal(java.net.InetAddress.getByName("10.0.0.5")))
        assertFalse(Lan.isLocal(java.net.InetAddress.getByName("8.8.8.8")))
        // Emparejamiento automático: el mismo resultado que en Windows.
        val (pairKey, number) = Lan.pairKeys(ByteArray(32) { 1 }, ByteArray(91) { 2 }, ByteArray(91) { 3 }, ByteArray(16) { 4 })
        assertEquals("aa61ef6a84ed31d6c84cd4de1c6757ccaa035e62046e9f11837a17fb87948d23", pairKey.encoded.joinToString("") { "%02x".format(it) })
        assertEquals("226624", number)
    }
}
