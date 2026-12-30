package com.juniwatch.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Read-only foreground adapter for up to 30 local calendar days. */
class HealthConnectDataSource(
    private val client: HealthConnectClient,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    suspend fun readRecent(days: Long = 7, grantedPermissions: Set<String>): HealthConnectReadResult {
        require(days in 1..30)
        val endDate = LocalDate.now(zoneId).plusDays(1)
        val startDate = endDate.minusDays(days)
        val startInstant = startDate.atStartOfDay(zoneId).toInstant()
        val endInstant = endDate.atStartOfDay(zoneId).toInstant()
        val historyRange = TimeRangeFilter.between(startInstant, endInstant)
        val raw = mutableListOf<RawHealthSample>()
        val hourly = mutableMapOf<String, MutableMap<Long, MutableHour>>()
        val sleepSegments = mutableMapOf<String, MutableList<SleepStateSegment>>()

        fun hour(date: String, instant: Instant): MutableHour {
            val key = instant.toEpochMilli()
            return hourly.getOrPut(date) { mutableMapOf() }.getOrPut(key) { MutableHour(key) }
        }

        fun recordSleepSegment(start: Instant, end: Instant, stage: SleepStage) {
            var cursor = start
            while (cursor.isBefore(end)) {
                val date = cursor.atZone(zoneId).toLocalDate()
                val nextMidnight = date.plusDays(1).atStartOfDay(zoneId).toInstant()
                val segmentEnd = minOf(end, nextMidnight)
                sleepSegments.getOrPut(date.toString()) { mutableListOf() } += SleepStateSegment(
                    cursor.toEpochMilli(), segmentEnd.toEpochMilli(), stage
                )
                cursor = segmentEnd
            }
        }

        val canReadSteps = HealthPermission.getReadPermission(StepsRecord::class) in grantedPermissions
        val canReadCalories = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in grantedPermissions
        val canReadDistance = HealthPermission.getReadPermission(DistanceRecord::class) in grantedPermissions

        val metrics = buildSet {
            if (canReadSteps) add(StepsRecord.COUNT_TOTAL)
            if (canReadCalories) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            if (canReadDistance) add(DistanceRecord.DISTANCE_TOTAL)
        }
        if (metrics.isNotEmpty()) {
            val groups = client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(
                    metrics = metrics,
                    timeRangeFilter = historyRange,
                    timeRangeSlicer = Duration.ofHours(1)
                )
            )
            groups.forEach { group ->
                val date = group.startTime.atZone(zoneId).toLocalDate().toString()
                val target = hour(date, group.startTime)
                group.result[StepsRecord.COUNT_TOTAL]?.let { value ->
                    target.steps = value.toDouble()
                    raw += RawHealthSample("health-connect:steps-hour:${group.startTime.toEpochMilli()}",
                        HealthMetric.STEPS, value.toDouble(), "count", group.startTime.toEpochMilli(),
                        group.endTime.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                }
                group.result[DistanceRecord.DISTANCE_TOTAL]?.let { value ->
                    target.distanceMeters = value.inMeters
                    raw += RawHealthSample("health-connect:distance-hour:${group.startTime.toEpochMilli()}",
                        HealthMetric.DISTANCE, value.inMeters, "m", group.startTime.toEpochMilli(),
                        group.endTime.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                }
                group.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.let { value ->
                    target.activeEnergyKcal = value.inKilocalories
                    raw += RawHealthSample("health-connect:calories-hour:${group.startTime.toEpochMilli()}",
                        HealthMetric.ACTIVE_ENERGY, value.inKilocalories, "kcal", group.startTime.toEpochMilli(),
                        group.endTime.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                }
            }
        }

        if (canReadSteps) {
            var pageToken: String? = null
            do {
                val response = client.readRecords(
                    ReadRecordsRequest(
                        StepsRecord::class,
                        timeRangeFilter = historyRange,
                        pageSize = 1000,
                        pageToken = pageToken
                    )
                )
                response.records.forEach { record ->
                    val start = maxOf(record.startTime, startInstant)
                    val end = minOf(record.endTime, endInstant)
                    if (end.isAfter(start) && record.count > 0L) {
                        raw += RawHealthSample(
                            "health-connect:steps:${record.metadata.id}",
                            HealthMetric.STEPS,
                            record.count.toDouble(),
                            "count",
                            start.toEpochMilli(),
                            end.toEpochMilli(),
                            HealthDataSource.HEALTH_CONNECT
                        )
                    }
                }
                pageToken = response.pageToken
            } while (pageToken != null)
        }

        if (HealthPermission.getReadPermission(SleepSessionRecord::class) in grantedPermissions) {
            var pageToken: String? = null
            do {
                val response = client.readRecords(
                    ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = historyRange, pageSize = 1000, pageToken = pageToken)
                )
                response.records.forEach { record ->
                    val sessionStart = maxOf(record.startTime, startInstant)
                    val sessionEnd = minOf(record.endTime, endInstant)
                    if (!sessionEnd.isAfter(sessionStart)) return@forEach

                    val stageSegments = record.stages.mapNotNull { stageRecord ->
                        val from = maxOf(stageRecord.startTime, sessionStart)
                        val until = minOf(stageRecord.endTime, sessionEnd)
                        if (!until.isAfter(from)) return@mapNotNull null
                        val stage = when (stageRecord.stage) {
                            SleepSessionRecord.STAGE_TYPE_AWAKE -> SleepStage.AWAKE
                            SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStage.LIGHT
                            SleepSessionRecord.STAGE_TYPE_REM -> SleepStage.REM
                            SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStage.DEEP
                            SleepSessionRecord.STAGE_TYPE_SLEEPING -> SleepStage.UNSPECIFIED
                            else -> null
                        } ?: return@mapNotNull null
                        Triple(from, until, stage)
                    }.sortedBy { it.first }

                    if (stageSegments.isEmpty() && record.stages.isEmpty()) {
                        // A session without stage detail is represented as unspecified sleep,
                        // never guessed into light/deep/REM.
                        recordSleepSegment(sessionStart, sessionEnd, SleepStage.UNSPECIFIED)
                        raw += RawHealthSample(
                            "health-connect:sleep:${record.metadata.id}:session",
                            HealthMetric.SLEEP_DURATION,
                            ChronoUnit.MILLIS.between(sessionStart, sessionEnd) / 60_000.0,
                            "min", sessionStart.toEpochMilli(), sessionEnd.toEpochMilli(),
                            HealthDataSource.HEALTH_CONNECT
                        )
                    } else {
                        stageSegments.forEachIndexed { index, item ->
                            recordSleepSegment(item.first, item.second, item.third)
                            if (item.third != SleepStage.AWAKE) {
                                raw += RawHealthSample(
                                    "health-connect:sleep:${record.metadata.id}:$index",
                                    HealthMetric.SLEEP_DURATION,
                                    ChronoUnit.MILLIS.between(item.first, item.second) / 60_000.0,
                                    "min", item.first.toEpochMilli(), item.second.toEpochMilli(),
                                    HealthDataSource.HEALTH_CONNECT
                                )
                            }
                        }
                    }

                    var cursor = sessionStart
                    while (cursor.isBefore(sessionEnd)) {
                        val local = cursor.atZone(zoneId)
                        val hourStart = local.truncatedTo(ChronoUnit.HOURS)
                        val nextHour = hourStart.plusHours(1).toInstant()
                        val segmentEnd = minOf(nextHour, sessionEnd)
                        val minuteWindow = ChronoUnit.MILLIS.between(cursor, segmentEnd)
                        val asleepMillis = stageSegments.filter { it.third != SleepStage.AWAKE }
                            .sumOf { item ->
                                val overlapStart = maxOf(cursor, item.first)
                                val overlapEnd = minOf(segmentEnd, item.second)
                                if (overlapEnd.isAfter(overlapStart)) ChronoUnit.MILLIS.between(overlapStart, overlapEnd) else 0L
                            }.coerceIn(0L, minuteWindow)
                        val awakeMillis = stageSegments.filter { it.third == SleepStage.AWAKE }
                            .sumOf { item ->
                                val overlapStart = maxOf(cursor, item.first)
                                val overlapEnd = minOf(segmentEnd, item.second)
                                if (overlapEnd.isAfter(overlapStart)) ChronoUnit.MILLIS.between(overlapStart, overlapEnd) else 0L
                            }.coerceIn(0L, minuteWindow)
                        val target = hour(local.toLocalDate().toString(), hourStart.toInstant())
                        if (asleepMillis > 0) target.sleepMinutes = (target.sleepMinutes ?: 0.0) + asleepMillis / 60_000.0
                        if (awakeMillis > 0) target.awakeMinutes = (target.awakeMinutes ?: 0.0) + awakeMillis / 60_000.0
                        cursor = segmentEnd
                    }
                }
                pageToken = response.pageToken
            } while (pageToken != null)
        }

        if (HealthPermission.getReadPermission(HeartRateRecord::class) in grantedPermissions) {
            val records = client.readRecords(
                ReadRecordsRequest(HeartRateRecord::class, timeRangeFilter = historyRange, pageSize = 1000)
            ).records
            records.forEach { record ->
                record.samples.forEachIndexed { index, sample ->
                    val local = sample.time.atZone(zoneId)
                    val hourStart = local.truncatedTo(java.time.temporal.ChronoUnit.HOURS).toInstant()
                    val bpm = sample.beatsPerMinute.toDouble()
                    val target = hour(local.toLocalDate().toString(), hourStart)
                    target.heartRateTotal += bpm
                    target.heartRateCount++
                    raw += RawHealthSample("health-connect:heart-rate:${record.metadata.id}:$index",
                        HealthMetric.HEART_RATE, bpm, "bpm", sample.time.toEpochMilli(),
                        sample.time.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                }
            }
        }

        val report = HealthDataProcessor().process(raw, zoneId)
        val timelines = mutableListOf<DailyHealthTimeline>()
        var date = startDate
        while (date < endDate) {
            val values = hourly[date.toString()].orEmpty()
            val buckets = values.values.sortedBy { it.startMillis }.map { item ->
                HourlyHealthBucket(
                    hourStartMillis = item.startMillis,
                    steps = item.steps,
                    distanceMeters = item.distanceMeters,
                    activeEnergyKcal = item.activeEnergyKcal,
                    averageHeartRateBpm = if (item.heartRateCount > 0) item.heartRateTotal / item.heartRateCount else null,
                    sleepMinutes = item.sleepMinutes,
                    awakeMinutes = item.awakeMinutes
                )
            }
            timelines += DailyHealthTimeline(date.toString(), buckets, sleepSegments[date.toString()].orEmpty())
            date = date.plusDays(1)
        }
        return HealthConnectReadResult(report, timelines)
    }

    private class MutableHour(val startMillis: Long) {
        var steps: Double? = null
        var distanceMeters: Double? = null
        var activeEnergyKcal: Double? = null
        var heartRateTotal: Double = 0.0
        var heartRateCount: Int = 0
        var sleepMinutes: Double? = null
        var awakeMinutes: Double? = null
        val averageHeartRate: Double? get() = if (heartRateCount > 0) heartRateTotal / heartRateCount else null
    }
}
