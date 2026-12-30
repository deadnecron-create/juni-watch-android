package com.juniwatch.health

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class StepHourlyAllocatorTest {
    private val utc = ZoneId.of("UTC")

    @Test fun splitsRecordAcrossHourBoundary() {
        val start = 1_735_732_800_000L // 2025-01-01T00:00:00Z
        val allocations = StepHourlyAllocator.allocate(120.0, start + 30 * 60_000L, start + 90 * 60_000L, utc)
        assertEquals(2, allocations.size)
        assertEquals(120.0, allocations.sumOf { it.steps }, 0.0001)
        assertEquals(60.0, allocations[0].steps, 0.0001)
        assertEquals(60.0, allocations[1].steps, 0.0001)
    }

    @Test fun keepsEntireRecordInItsHour() {
        val start = 1_735_732_800_000L
        val allocations = StepHourlyAllocator.allocate(87.0, start + 5 * 60_000L, start + 20 * 60_000L, utc)
        assertEquals(1, allocations.size)
        assertEquals(87.0, allocations.single().steps, 0.0001)
    }

    @Test fun assignsPointRecordToContainingHour() {
        val start = 1_735_732_800_000L + 17 * 60_000L
        val allocations = StepHourlyAllocator.allocate(12.0, start, start, utc)
        assertEquals(1, allocations.size)
        assertEquals(12.0, allocations.single().steps, 0.0001)
    }

    @Test fun preservesTotalAcrossSeveralHours() {
        val start = 1_735_732_800_000L + 10 * 60_000L
        val end = start + 3 * 60 * 60_000L + 20 * 60_000L
        val allocations = StepHourlyAllocator.allocate(250.0, start, end, utc)
        assertEquals(4, allocations.size)
        assertEquals(250.0, allocations.sumOf { it.steps }, 0.0001)
    }
}
