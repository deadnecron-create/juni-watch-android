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

        fun hour(date: String, instant: Instant): MutableHour {
            val key = instant.toEpochMilli()
            return hourly.getOrPut(date) { mutableMapOf() }.getOrPut(key) { MutableHour(key) }
        }

        val canReadSteps = HealthPermission.getReadPermission(StepsRecord::class) in grantedPermissions
        val canReadCalories = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in grantedPermissions
        val canReadDistance = HealthPermission.getReadPermission(DistanceRecord::class) in grantedPermissions

        val metrics = buildSet {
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
            val stepIntervals = mutableListOf<StepRecordInterval>()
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
                        stepIntervals += StepRecordInterval(
                            record.metadata.id, record.count.toDouble(), start.toEpochMilli(), end.toEpochMilli()
                        )
                    }
                }
                pageToken = response.pageToken
            } while (pageToken != null)

            StepHourlyAllocator.allocateRecords(stepIntervals, zoneId).forEach { allocation ->
                val bucketStart = Instant.ofEpochMilli(allocation.hourStartMillis)
                val date = bucketStart.atZone(zoneId).toLocalDate().toString()
                val target = hour(date, bucketStart)
                target.steps = allocation.steps
            }
        }

        if (HealthPermission.getReadPermission(SleepSessionRecord::class) in grantedPermissions) {
            val records = client.readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = historyRange, pageSize = 1000)
            ).records
            records.forEach { record ->
                val intervals = if (record.stages.isEmpty()) {
                    listOf(record.startTime to record.endTime)
                } else {
                    record.stages.filter {
                        it.stage == SleepSessionRecord.STAGE_TYPE_SLEEPING ||
                            it.stage == SleepSessionRecord.STAGE_TYPE_LIGHT ||
                            it.stage == SleepSessionRecord.STAGE_TYPE_DEEP ||
                            it.stage == SleepSessionRecord.STAGE_TYPE_REM
                    }.map { it.startTime to it.endTime }
                }
                intervals.forEachIndexed { index, interval ->
                    val from = maxOf(interval.first, startInstant)
                    val until = minOf(interval.second, endInstant)
                    if (until.isAfter(from)) {
                        raw += RawHealthSample("health-connect:sleep:${record.metadata.id}:$index",
                            HealthMetric.SLEEP_DURATION,
                            ChronoUnit.MILLIS.between(from, until) / 60_000.0, "min",
                            from.toEpochMilli(), until.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                        var cursor = from
                        while (cursor.isBefore(until)) {
                            val local = cursor.atZone(zoneId)
                            val nextHour = local.truncatedTo(java.time.temporal.ChronoUnit.HOURS)
                                .plusHours(1).toInstant()
                            val segmentEnd = minOf(nextHour, until)
                            val minutes = ChronoUnit.MILLIS.between(cursor, segmentEnd) / 60_000.0
                            val target = hour(local.toLocalDate().toString(), local.truncatedTo(java.time.temporal.ChronoUnit.HOURS).toInstant())
                            target.sleepMinutes = (target.sleepMinutes ?: 0.0) + minutes
                            cursor = segmentEnd
                        }
                    }
                }
            }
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
                    sleepMinutes = item.sleepMinutes
                )
            }
            timelines += DailyHealthTimeline(date.toString(), buckets)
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
        val averageHeartRate: Double? get() = if (heartRateCount > 0) heartRateTotal / heartRateCount else null
    }
}
