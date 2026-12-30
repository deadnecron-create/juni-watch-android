package com.juniwatch.health

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class StepHourlyAllocatorTest {
    private val utc = ZoneId.of("UTC")
    private val dayStart = 1_735_732_800_000L

    @Test fun splitsShortRecordAcrossHourBoundaryAndPreservesTotal() {
        val result = StepHourlyAllocator.allocateRecords(
            listOf(StepRecordInterval("a", 120.0, dayStart + 30 * 60_000L, dayStart + 90 * 60_000L)), utc
        )
        assertEquals(2, result.size)
        assertEquals(120.0, result.sumOf { it.steps }, 0.0001)
        assertEquals(60.0, result[0].steps, 0.0001)
        assertEquals(60.0, result[1].steps, 0.0001)
    }

    @Test fun omitsLongDailyRecordInsteadOfInventingNightActivity() {
        val result = StepHourlyAllocator.allocateRecords(
            listOf(StepRecordInterval("daily", 1446.0, dayStart, dayStart + 24 * 60 * 60_000L)), utc
        )
        assertEquals(0, result.size)
    }

    @Test fun resolvesOverlappingShortRecordsOnlyOnce() {
        val result = StepHourlyAllocator.allocateRecords(
            listOf(
                StepRecordInterval("a", 100.0, dayStart, dayStart + 30 * 60_000L),
                StepRecordInterval("b", 200.0, dayStart + 15 * 60_000L, dayStart + 45 * 60_000L)
            ), utc
        )
        // Record a contributes 100; record b contributes only its non-overlapping 15-minute tail (100).
        assertEquals(200.0, result.sumOf { it.steps }, 0.0001)
    }

    @Test fun doesNotCreateZeroBucketsForMissingObservations() {
        val result = StepHourlyAllocator.allocateRecords(emptyList(), utc)
        assertEquals(0, result.size)
    }
}
