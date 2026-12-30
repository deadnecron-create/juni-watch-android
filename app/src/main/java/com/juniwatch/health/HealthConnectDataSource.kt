package com.juniwatch.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Read-only foreground adapter for up to 30 local calendar days. */
class HealthConnectDataSource(
    private val client: HealthConnectClient,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    suspend fun readRecent(days: Long = 7, grantedPermissions: Set<String>): ProcessingReport {
        require(days in 1..30)
        val endDate = java.time.LocalDate.now(zoneId).plusDays(1)
        val startDate = endDate.minusDays(days)
        val raw = mutableListOf<RawHealthSample>()
        val canReadSteps = HealthPermission.getReadPermission(StepsRecord::class) in grantedPermissions
        val canReadCalories = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in grantedPermissions
        val canReadDistance = HealthPermission.getReadPermission(DistanceRecord::class) in grantedPermissions

        var date = startDate
        while (date < endDate) {
            val start = date.atStartOfDay(zoneId).toInstant()
            val end = date.plusDays(1).atStartOfDay(zoneId).toInstant()
            val range = TimeRangeFilter.between(start, end)

            if (canReadSteps) {
                val value = client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), range))[StepsRecord.COUNT_TOTAL]
                if (value != null && value > 0L) raw += RawHealthSample("health-connect:steps:" + date,
                    HealthMetric.STEPS, value.toDouble(), "count", start.toEpochMilli(), end.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
            }
            if (canReadCalories) {
                val value = client.aggregate(AggregateRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL), range))[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]
                if (value != null && value.inKilocalories > 0.0) raw += RawHealthSample("health-connect:active-calories:" + date,
                    HealthMetric.ACTIVE_ENERGY, value.inKilocalories, "kcal", start.toEpochMilli(), end.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
            }
            if (canReadDistance) {
                val value = client.aggregate(AggregateRequest(setOf(DistanceRecord.DISTANCE_TOTAL), range))[DistanceRecord.DISTANCE_TOTAL]
                if (value != null && value.inMeters > 0.0) raw += RawHealthSample("health-connect:distance:" + date,
                    HealthMetric.DISTANCE, value.inMeters, "m", start.toEpochMilli(), end.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
            }
            date = date.plusDays(1)
        }

        val historyRange = TimeRangeFilter.between(startDate.atStartOfDay(zoneId).toInstant(), endDate.atStartOfDay(zoneId).toInstant())
        if (HealthPermission.getReadPermission(SleepSessionRecord::class) in grantedPermissions) {
            val records = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, timeRangeFilter = historyRange, pageSize = 1000)).records
            records.forEach { record ->
                val sleepStages = record.stages.filter {
                    it.stage == SleepSessionRecord.STAGE_TYPE_SLEEPING ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_LIGHT ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_DEEP ||
                        it.stage == SleepSessionRecord.STAGE_TYPE_REM
                }
                if (record.stages.isEmpty()) {
                    val minutes = ChronoUnit.MILLIS.between(record.startTime, record.endTime) / 60_000.0
                    if (minutes > 0.0) raw += RawHealthSample("health-connect:sleep:" + record.metadata.id,
                        HealthMetric.SLEEP_DURATION, minutes, "min", record.startTime.toEpochMilli(), record.endTime.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                } else {
                    sleepStages.forEachIndexed { index, stage ->
                        val minutes = ChronoUnit.MILLIS.between(stage.startTime, stage.endTime) / 60_000.0
                        if (minutes > 0.0) raw += RawHealthSample("health-connect:sleep:" + record.metadata.id + ":" + index,
                            HealthMetric.SLEEP_DURATION, minutes, "min", stage.startTime.toEpochMilli(), stage.endTime.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                    }
                }
            }
        }
        if (HealthPermission.getReadPermission(HeartRateRecord::class) in grantedPermissions) {
            val records = client.readRecords(ReadRecordsRequest(HeartRateRecord::class, timeRangeFilter = historyRange, pageSize = 1000)).records
            records.forEach { record ->
                record.samples.forEachIndexed { index, sample ->
                    raw += RawHealthSample("health-connect:heart-rate:" + record.metadata.id + ":" + index,
                        HealthMetric.HEART_RATE, sample.beatsPerMinute.toDouble(), "bpm",
                        sample.time.toEpochMilli(), sample.time.toEpochMilli(), HealthDataSource.HEALTH_CONNECT)
                }
            }
        }
        return HealthDataProcessor().process(raw, zoneId)
    }
}