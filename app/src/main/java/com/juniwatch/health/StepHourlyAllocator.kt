package com.juniwatch.health

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class HourlyStepAllocation(val hourStartMillis: Long, val steps: Double)
data class StepRecordInterval(val id: String, val count: Double, val startMillis: Long, val endMillis: Long)

/**
 * Builds conservative hourly totals from short StepsRecord intervals.
 * Long records are retained for daily processing but omitted from hourly
 * timelines because spreading a daily total across hours invents activity.
 * Overlapping short records are resolved once using a stable ID tie-break.
 */
object StepHourlyAllocator {
    private const val MAX_HOURLY_RECORD_DURATION_MILLIS = 60 * 60 * 1000L

    fun allocateRecords(records: List<StepRecordInterval>, zoneId: ZoneId): List<HourlyStepAllocation> {
        records.forEach {
            require(it.count.isFinite() && it.count >= 0.0)
            require(it.endMillis >= it.startMillis)
        }
        val eligible = records.filter {
            it.count > 0.0 && it.endMillis > it.startMillis &&
                it.endMillis - it.startMillis <= MAX_HOURLY_RECORD_DURATION_MILLIS
        }
        val boundaries = eligible.flatMap { listOf(it.startMillis, it.endMillis) }.distinct().sorted()
        val totals = linkedMapOf<Long, Double>()
        boundaries.zipWithNext().forEach { (start, end) ->
            if (end <= start) return@forEach
            val active = eligible.filter { it.startMillis < end && it.endMillis > start }
            if (active.isEmpty()) return@forEach
            val winner = active.minBy { it.id }
            val portion = winner.count * (end - start).toDouble() /
                (winner.endMillis - winner.startMillis).toDouble()
            addAcrossHours(totals, portion, start, end, zoneId)
        }
        return totals.entries.sortedBy { it.key }.map { HourlyStepAllocation(it.key, it.value) }
    }

    private fun addAcrossHours(
        totals: MutableMap<Long, Double>, value: Double, startMillis: Long, endMillis: Long, zoneId: ZoneId
    ) {
        val duration = (endMillis - startMillis).toDouble()
        var cursor = startMillis
        while (cursor < endMillis) {
            val hour = Instant.ofEpochMilli(cursor).atZone(zoneId).truncatedTo(ChronoUnit.HOURS)
            val hourStart = hour.toInstant().toEpochMilli()
            val nextHour = hour.plusHours(1).toInstant().toEpochMilli()
            val segmentEnd = minOf(endMillis, nextHour)
            val portion = value * (segmentEnd - cursor).toDouble() / duration
            totals[hourStart] = (totals[hourStart] ?: 0.0) + portion
            cursor = segmentEnd
        }
    }
}
