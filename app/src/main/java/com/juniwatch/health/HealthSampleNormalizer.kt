package com.juniwatch.health

class HealthSampleNormalizer {
    fun normalize(raw: RawHealthSample): NormalizationResult {
        if (raw.id.isBlank()) return rejected(raw, "Sample id is blank")
        if (!raw.value.isFinite()) return rejected(raw, "Value must be finite")
        if (raw.startTimeMillis < 0L || raw.endTimeMillis < 0L) {
            return rejected(raw, "Timestamps must not be negative")
        }
        if (raw.endTimeMillis < raw.startTimeMillis) {
            return rejected(raw, "End time precedes start time")
        }

        val converted = convert(raw.metric, raw.value, raw.unit)
            ?: return rejected(raw, "Unsupported unit '${raw.unit}' for ${raw.metric}")
        if (!isInRange(raw.metric, converted)) {
            return rejected(raw, "Value is outside the accepted range for ${raw.metric}")
        }

        return NormalizationResult.Accepted(
            HealthSample(
                id = raw.id,
                metric = raw.metric,
                value = converted,
                unit = raw.metric.canonicalUnit,
                startTimeMillis = raw.startTimeMillis,
                endTimeMillis = raw.endTimeMillis,
                source = raw.source
            )
        )
    }

    private fun convert(metric: HealthMetric, value: Double, unit: String): Double? {
        val normalizedUnit = unit.trim().lowercase()
        return when (metric) {
            HealthMetric.STEPS -> if (normalizedUnit in setOf("count", "step", "steps")) value else null
            HealthMetric.HEART_RATE -> if (normalizedUnit in setOf("bpm", "beats/min")) value else null
            HealthMetric.SLEEP_DURATION -> when (normalizedUnit) {
                "min", "minute", "minutes" -> value
                "s", "sec", "seconds" -> value / 60.0
                "ms" -> value / 60_000.0
                else -> null
            }
            HealthMetric.ACTIVE_ENERGY -> if (normalizedUnit in setOf("kcal", "kilocalorie", "kilocalories")) value else null
            HealthMetric.DISTANCE -> when (normalizedUnit) {
                "m", "meter", "meters" -> value
                "km", "kilometer", "kilometers" -> value * 1_000.0
                else -> null
            }
        }
    }

    private fun isInRange(metric: HealthMetric, value: Double): Boolean = when (metric) {
        HealthMetric.STEPS -> value in 0.0..1_000_000.0
        HealthMetric.HEART_RATE -> value in 20.0..250.0
        HealthMetric.SLEEP_DURATION -> value in 0.0..1_440.0
        HealthMetric.ACTIVE_ENERGY -> value in 0.0..100_000.0
        HealthMetric.DISTANCE -> value in 0.0..200_000.0
    }

    private fun rejected(raw: RawHealthSample, reason: String) =
        NormalizationResult.Rejected(raw.id, reason)
}
