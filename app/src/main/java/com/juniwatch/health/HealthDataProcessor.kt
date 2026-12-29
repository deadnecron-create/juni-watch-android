package com.juniwatch.health

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class HealthDataProcessor(
    private val normalizer: HealthSampleNormalizer = HealthSampleNormalizer()
) {
    fun process(
        input: List<RawHealthSample>,
        zoneId: ZoneId = ZoneId.of("UTC")
    ): ProcessingReport {
        val accepted = mutableListOf<HealthSample>()
        val rejected = mutableListOf<NormalizationResult.Rejected>()
        input.forEach { raw ->
            when (val result = normalizer.normalize(raw)) {
                is NormalizationResult.Accepted -> accepted += result.sample
                is NormalizationResult.Rejected -> rejected += result
            }
        }

        val unique = accepted
            .distinctBy { "${it.source.name}:${it.id}" }
            .sortedWith(compareBy<HealthSample> { it.startTimeMillis }.thenBy { it.id })

        val summaries = unique
            .groupBy { sample ->
                Instant.ofEpochMilli(sample.startTimeMillis)
                    .atZone(zoneId)
                    .toLocalDate()
            }
            .toSortedMap()
            .map { (date, daySamples) ->
                fun sum(metric: HealthMetric) =
                    daySamples.filter { it.metric == metric }.sumOf { it.value }

                val heartRates = daySamples.filter { it.metric == HealthMetric.HEART_RATE }
                DailyHealthSummary(
                    date = date.format(DateTimeFormatter.ISO_LOCAL_DATE),
                    steps = sum(HealthMetric.STEPS),
                    sleepMinutes = sum(HealthMetric.SLEEP_DURATION),
                    activeEnergyKcal = sum(HealthMetric.ACTIVE_ENERGY),
                    distanceMeters = sum(HealthMetric.DISTANCE),
                    averageHeartRateBpm = heartRates
                        .takeIf { it.isNotEmpty() }
                        ?.map { it.value }
                        ?.average()
                )
            }

        return ProcessingReport(
            samples = unique,
            rejected = rejected,
            duplicateCount = accepted.size - unique.size,
            dailySummaries = summaries
        )
    }
}
