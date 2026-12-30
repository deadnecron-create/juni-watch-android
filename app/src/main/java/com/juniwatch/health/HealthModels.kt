package com.juniwatch.health

enum class HealthMetric(val canonicalUnit: String) {
    STEPS("count"), HEART_RATE("bpm"), SLEEP_DURATION("min"), ACTIVE_ENERGY("kcal"), DISTANCE("m")
}
enum class HealthDataSource { HEALTH_CONNECT, WEAR_OS, PHONE, TEST }
data class RawHealthSample(val id: String, val metric: HealthMetric, val value: Double, val unit: String, val startTimeMillis: Long, val endTimeMillis: Long, val source: HealthDataSource)
data class HealthSample(val id: String, val metric: HealthMetric, val value: Double, val unit: String, val startTimeMillis: Long, val endTimeMillis: Long, val source: HealthDataSource)
sealed interface NormalizationResult {
    data class Accepted(val sample: HealthSample) : NormalizationResult
    data class Rejected(val sampleId: String, val reason: String) : NormalizationResult
}
data class MetricProvenance(val sampleIds: Set<String>, val sources: Set<HealthDataSource>, val contributingDurationMillis: Long)
data class DailyHealthSummary(
    val date: String, val steps: Double, val sleepMinutes: Double, val activeEnergyKcal: Double,
    val distanceMeters: Double, val averageHeartRateBpm: Double?,
    val provenance: Map<HealthMetric, MetricProvenance> = emptyMap()
)

/** One local wall-clock hour. Null means the source supplied no observation for that metric. */
data class HourlyHealthBucket(
    val hourStartMillis: Long,
    val steps: Double? = null,
    val distanceMeters: Double? = null,
    val activeEnergyKcal: Double? = null,
    val averageHeartRateBpm: Double? = null,
    val sleepMinutes: Double? = null,
    val awakeMinutes: Double? = null
)

enum class SleepStage { AWAKE, LIGHT, REM, DEEP, UNSPECIFIED }
data class SleepStateSegment(
    val startMillis: Long,
    val endMillis: Long,
    val stage: SleepStage
)

data class DailyHealthTimeline(
    val date: String,
    val buckets: List<HourlyHealthBucket>,
    val sleepSegments: List<SleepStateSegment> = emptyList()
)

data class HealthConnectReadResult(
    val report: ProcessingReport,
    val timelines: List<DailyHealthTimeline>
)

data class ProcessingReport(
    val samples: List<HealthSample>, val rejected: List<NormalizationResult.Rejected>,
    val duplicateCount: Int, val dailySummaries: List<DailyHealthSummary>,
    val overlapResolvedSegmentCount: Int = 0
)
