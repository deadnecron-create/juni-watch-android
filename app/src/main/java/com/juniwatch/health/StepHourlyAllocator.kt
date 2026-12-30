package com.juniwatch.health

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class HourlyStepAllocation(val hourStartMillis: Long, val steps: Double)

/**
 * Distributes a StepsRecord count across the local-hour buckets it overlaps.
 * Health Connect supplies a total for the record interval, not an intra-record
 * step timestamp, so proportional allocation is an explicit approximation.
 */
object StepHourlyAllocator {
    fun allocate(
        count: Double,
        startMillis: Long,
        endMillis: Long,
        zoneId: ZoneId
    ): List<HourlyStepAllocation> {
        require(count.isFinite() && count >= 0.0)
        require(endMillis >= startMillis)
        if (count == 0.0) return emptyList()

        if (endMillis == startMillis) {
            val start = Instant.ofEpochMilli(startMillis).atZone(zoneId)
                .truncatedTo(ChronoUnit.HOURS).toInstant().toEpochMilli()
            return listOf(HourlyStepAllocation(start, count))
        }

        val duration = (endMillis - startMillis).toDouble()
        val result = mutableListOf<HourlyStepAllocation>()
        var cursor = startMillis
        while (cursor < endMillis) {
            val localHour = Instant.ofEpochMilli(cursor).atZone(zoneId)
                .truncatedTo(ChronoUnit.HOURS)
            val hourStart = localHour.toInstant().toEpochMilli()
            val nextHour = localHour.plusHours(1).toInstant().toEpochMilli()
            val segmentEnd = minOf(endMillis, nextHour)
            val portion = count * (segmentEnd - cursor).toDouble() / duration
            result += HourlyStepAllocation(hourStart, portion)
            cursor = segmentEnd
        }
        return result
    }
}
