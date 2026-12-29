package com.juniwatch.health

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class HealthDataProcessorTest {
    private val processor = HealthDataProcessor()

    @Test fun convertsDistanceAndSleepToCanonicalUnits() {
        val report = processor.process(listOf(sample("distance-1", HealthMetric.DISTANCE, 1.5, "km"), sample("sleep-1", HealthMetric.SLEEP_DURATION, 28_800_000.0, "ms")))
        assertEquals(1_500.0, report.samples.first { it.id == "distance-1" }.value, 0.001)
        assertEquals("m", report.samples.first { it.id == "distance-1" }.unit)
        assertEquals(480.0, report.samples.first { it.id == "sleep-1" }.value, 0.001)
        assertEquals("min", report.samples.first { it.id == "sleep-1" }.unit)
    }

    @Test fun rejectsUnsupportedUnitsAndOutOfRangeMeasurements() {
        val report = processor.process(listOf(sample("bad-unit", HealthMetric.HEART_RATE, 80.0, "celsius"), sample("bad-value", HealthMetric.HEART_RATE, 400.0, "bpm")))
        assertTrue(report.samples.isEmpty()); assertEquals(2, report.rejected.size)
    }

    @Test fun removesDuplicatesWithinSameSourceAndKeepsOtherSources() {
        val report = processor.process(listOf(
            sample("same-id", HealthMetric.STEPS, 100.0, "count", HealthDataSource.HEALTH_CONNECT),
            sample("same-id", HealthMetric.STEPS, 100.0, "count", HealthDataSource.HEALTH_CONNECT),
            sample("same-id", HealthMetric.STEPS, 50.0, "count", HealthDataSource.WEAR_OS)
        ))
        assertEquals(2, report.samples.size); assertEquals(1, report.duplicateCount)
        assertEquals(100.0, report.dailySummaries.single().steps, 0.001)
    }

    @Test fun buildsDailySummaryAndAveragesHeartRatePointObservations() {
        val report = processor.process(listOf(
            sample("steps", HealthMetric.STEPS, 8_000.0, "steps"),
            sample("hr-1", HealthMetric.HEART_RATE, 60.0, "bpm"),
            sample("hr-2", HealthMetric.HEART_RATE, 80.0, "bpm", start = 1_735_732_900_000L)
        ), ZoneId.of("UTC"))
        val summary = report.dailySummaries.single()
        assertEquals(8_000.0, summary.steps, 0.001)
        assertEquals(70.0, summary.averageHeartRateBpm!!, 0.001)
        assertEquals(0.0, summary.sleepMinutes, 0.001)
    }

    @Test fun missingHeartRateIsNotInvented() {
        val report = processor.process(listOf(sample("steps", HealthMetric.STEPS, 1.0, "count")))
        assertNull(report.dailySummaries.single().averageHeartRateBpm); assertFalse(report.samples.isEmpty())
    }

    @Test fun splitsIntervalAcrossLocalMidnight() {
        val midnight = 1_735_776_000_000L
        val report = processor.process(listOf(sample("overnight", HealthMetric.STEPS, 100.0, "count", start = midnight - 1_800_000L, end = midnight + 1_800_000L)), ZoneId.of("UTC"))
        assertEquals(2, report.dailySummaries.size)
        assertEquals(50.0, report.dailySummaries[0].steps, 0.001)
        assertEquals(50.0, report.dailySummaries[1].steps, 0.001)
    }

    @Test fun resolvesOverlappingSourcesAndRetainsLineage() {
        val start = 1_735_732_800_000L
        val report = processor.process(listOf(
            sample("wear", HealthMetric.DISTANCE, 1_000.0, "m", HealthDataSource.WEAR_OS, start, start + 60_000L),
            sample("health-connect", HealthMetric.DISTANCE, 600.0, "m", HealthDataSource.HEALTH_CONNECT, start, start + 60_000L)
        ))
        val summary = report.dailySummaries.single()
        assertEquals(600.0, summary.distanceMeters, 0.001)
        assertEquals(1, report.overlapResolvedSegmentCount)
        assertEquals(setOf("health-connect"), summary.provenance[HealthMetric.DISTANCE]!!.sampleIds)
        assertEquals(setOf(HealthDataSource.HEALTH_CONNECT), summary.provenance[HealthMetric.DISTANCE]!!.sources)
    }

    @Test fun reprocessingSameInputIsDeterministic() {
        val input = listOf(sample("a", HealthMetric.STEPS, 120.0, "count", HealthDataSource.HEALTH_CONNECT), sample("b", HealthMetric.STEPS, 80.0, "count", HealthDataSource.WEAR_OS))
        assertEquals(processor.process(input), processor.process(input))
    }

    private fun sample(
        id: String, metric: HealthMetric, value: Double, unit: String,
        source: HealthDataSource = HealthDataSource.TEST,
        start: Long = 1_735_732_800_000L, end: Long = start + 60_000L
    ) = RawHealthSample(id, metric, value, unit, start, end, source)
}
