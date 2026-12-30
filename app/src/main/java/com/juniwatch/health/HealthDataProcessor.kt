package com.juniwatch.health

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Interval totals are prorated across local days. Overlapping interval coverage
 * is counted once using source priority: Health Connect, Wear OS, Phone, Test.
 * Heart rate is a point observation averaged by sample count. Zero-length
 * interval records are point totals assigned to their start date.
 */
class HealthDataProcessor(private val normalizer: HealthSampleNormalizer = HealthSampleNormalizer()) {
    private val intervalMetrics = setOf(HealthMetric.STEPS, HealthMetric.SLEEP_DURATION, HealthMetric.ACTIVE_ENERGY, HealthMetric.DISTANCE)
    private val sourcePriority = mapOf(
        HealthDataSource.HEALTH_CONNECT to 0, HealthDataSource.WEAR_OS to 1,
        HealthDataSource.PHONE to 2, HealthDataSource.TEST to 3
    )

    fun process(input: List<RawHealthSample>, zoneId: ZoneId = ZoneId.of("UTC")): ProcessingReport {
        val accepted = mutableListOf<HealthSample>()
        val rejected = mutableListOf<NormalizationResult.Rejected>()
        input.forEach { raw ->
            when (val result = normalizer.normalize(raw)) {
                is NormalizationResult.Accepted -> accepted += result.sample
                is NormalizationResult.Rejected -> rejected += result
            }
        }
        val unique = accepted.distinctBy { "${it.source.name}:${it.id}" }
            .sortedWith(compareBy<HealthSample> { it.startTimeMillis }.thenBy { it.id })
        val daily = mutableMapOf<java.time.LocalDate, MutableDay>()
        var overlapSegments = 0

        unique.filter { it.metric in intervalMetrics }.groupBy { it.metric }.forEach { (metric, samples) ->
            val intervals = samples.filter { it.endTimeMillis > it.startTimeMillis }
            samples.filter { it.endTimeMillis == it.startTimeMillis }.forEach { sample ->
                daily.getOrPut(localDate(sample.startTimeMillis, zoneId)) { MutableDay() }
                    .add(metric, sample, sample.value, 0L)
            }
            val boundaries = intervals.flatMap { listOf(it.startTimeMillis, it.endTimeMillis) }.distinct().sorted()
            boundaries.zipWithNext().forEach segment@{ (start, end) ->
                if (end <= start) return@segment
                val active = intervals.filter { it.startTimeMillis < end && it.endTimeMillis > start }
                if (active.isEmpty()) return@segment
                if (active.size > 1) overlapSegments++
                val winner = active.minWith(compareBy<HealthSample> { sourcePriority[it.source] ?: Int.MAX_VALUE }.thenBy { it.id })
                val fraction = (end - start).toDouble() / (winner.endTimeMillis - winner.startTimeMillis).toDouble()
                addAcrossDays(daily, metric, winner, start, end, winner.value * fraction, zoneId)
            }
        }

        unique.filter { it.metric == HealthMetric.HEART_RATE }
            .groupBy { localDate(it.startTimeMillis, zoneId) }
            .forEach { (date, samples) -> samples.forEach { sample ->
                daily.getOrPut(date) { MutableDay() }.add(HealthMetric.HEART_RATE, sample, sample.value, 0L)
            } }

        val summaries = daily.toSortedMap().map { (date, day) ->
            day.toSummary(date.format(DateTimeFormatter.ISO_LOCAL_DATE))
        }
        return ProcessingReport(unique, rejected, accepted.size - unique.size, summaries, overlapSegments)
    }

    private fun addAcrossDays(
        daily: MutableMap<java.time.LocalDate, MutableDay>, metric: HealthMetric, sample: HealthSample,
        startMillis: Long, endMillis: Long, value: Double, zoneId: ZoneId
    ) {
        val duration = endMillis - startMillis
        var cursor = startMillis
        while (cursor < endMillis) {
            val date = localDate(cursor, zoneId)
            val nextDay = date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val pieceEnd = minOf(endMillis, nextDay)
            val pieceDuration = pieceEnd - cursor
            val pieceValue = value * pieceDuration.toDouble() / duration.toDouble()
            daily.getOrPut(date) { MutableDay() }.add(metric, sample, pieceValue, pieceDuration)
            cursor = pieceEnd
        }
    }

    private fun localDate(timestamp: Long, zoneId: ZoneId) =
        Instant.ofEpochMilli(timestamp).atZone(zoneId).toLocalDate()

    private class MutableDay {
        private val totals = mutableMapOf<HealthMetric, Double>()
        private val sampleIds = mutableMapOf<HealthMetric, MutableSet<String>>()
        private val sources = mutableMapOf<HealthMetric, MutableSet<HealthDataSource>>()
        private val durations = mutableMapOf<HealthMetric, Long>()
        private val heartRates = mutableListOf<Double>()

        fun add(metric: HealthMetric, sample: HealthSample, value: Double, duration: Long) {
            sampleIds.getOrPut(metric) { linkedSetOf() } += sample.id
            sources.getOrPut(metric) { linkedSetOf() } += sample.source
            if (metric == HealthMetric.HEART_RATE) {
                heartRates += value
                return
            }
            totals[metric] = (totals[metric] ?: 0.0) + value
            durations[metric] = (durations[metric] ?: 0L) + duration
        }

        fun toSummary(date: String): DailyHealthSummary {
            val provenance = sampleIds.keys.associateWith { metric ->
                MetricProvenance(sampleIds[metric].orEmpty().toSet(), sources[metric].orEmpty().toSet(), durations[metric] ?: 0L)
            }
            return DailyHealthSummary(
                date, totals[HealthMetric.STEPS] ?: 0.0, totals[HealthMetric.SLEEP_DURATION] ?: 0.0,
                totals[HealthMetric.ACTIVE_ENERGY] ?: 0.0, totals[HealthMetric.DISTANCE] ?: 0.0,
                heartRates.takeIf { it.isNotEmpty() }?.average(), provenance
            )
        }
    }
}
