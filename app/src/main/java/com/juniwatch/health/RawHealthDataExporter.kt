package com.juniwatch.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

/** Foreground-only export of original Health Connect records for diagnostics. */
class RawHealthDataExporter(
    private val client: HealthConnectClient,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    suspend fun exportJson(days: Long = 7, grantedPermissions: Set<String>): String {
        require(days in 1..7)
        val endDate = LocalDate.now(zoneId).plusDays(1)
        val startDate = endDate.minusDays(days)
        val start = startDate.atStartOfDay(zoneId).toInstant()
        val end = endDate.atStartOfDay(zoneId).toInstant()
        val range = TimeRangeFilter.between(start, end)
        val records = JSONObject()
        val counts = JSONObject()

        fun metadata(id: String, clientId: String?, packageName: String, modified: String) =
            JSONObject().put("id", id).put("client_record_id", clientId)
                .put("data_origin_package", packageName).put("last_modified", modified)

        if (HealthPermission.getReadPermission(StepsRecord::class) in grantedPermissions) {
            val items = JSONArray()
            var token: String? = null
            do {
                val page = client.readRecords(ReadRecordsRequest(
                    StepsRecord::class, timeRangeFilter = range, pageSize = 1000, pageToken = token
                ))
                page.records.forEach { r ->
                    items.put(JSONObject()
                        .put("metadata", metadata(r.metadata.id, r.metadata.clientRecordId,
                            r.metadata.dataOrigin.packageName, r.metadata.lastModifiedTime.toString()))
                        .put("start_time", r.startTime.toString()).put("end_time", r.endTime.toString())
                        .put("start_zone_offset", r.startZoneOffset?.toString())
                        .put("end_zone_offset", r.endZoneOffset?.toString())
                        .put("count", r.count).put("unit", "steps"))
                }
                token = page.pageToken
            } while (token != null)
            records.put("steps", items); counts.put("steps", items.length())
        }

        if (HealthPermission.getReadPermission(DistanceRecord::class) in grantedPermissions) {
            val items = JSONArray()
            var token: String? = null
            do {
                val page = client.readRecords(ReadRecordsRequest(
                    DistanceRecord::class, timeRangeFilter = range, pageSize = 1000, pageToken = token
                ))
                page.records.forEach { r ->
                    items.put(JSONObject()
                        .put("metadata", metadata(r.metadata.id, r.metadata.clientRecordId,
                            r.metadata.dataOrigin.packageName, r.metadata.lastModifiedTime.toString()))
                        .put("start_time", r.startTime.toString()).put("end_time", r.endTime.toString())
                        .put("start_zone_offset", r.startZoneOffset?.toString())
                        .put("end_zone_offset", r.endZoneOffset?.toString())
                        .put("distance_meters", r.distance.inMeters).put("unit", "m"))
                }
                token = page.pageToken
            } while (token != null)
            records.put("distance", items); counts.put("distance", items.length())
        }

        if (HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in grantedPermissions) {
            val items = JSONArray()
            var token: String? = null
            do {
                val page = client.readRecords(ReadRecordsRequest(
                    ActiveCaloriesBurnedRecord::class, timeRangeFilter = range, pageSize = 1000, pageToken = token
                ))
                page.records.forEach { r ->
                    items.put(JSONObject()
                        .put("metadata", metadata(r.metadata.id, r.metadata.clientRecordId,
                            r.metadata.dataOrigin.packageName, r.metadata.lastModifiedTime.toString()))
                        .put("start_time", r.startTime.toString()).put("end_time", r.endTime.toString())
                        .put("start_zone_offset", r.startZoneOffset?.toString())
                        .put("end_zone_offset", r.endZoneOffset?.toString())
                        .put("energy_kcal", r.energy.inKilocalories).put("unit", "kcal"))
                }
                token = page.pageToken
            } while (token != null)
            records.put("active_calories", items); counts.put("active_calories", items.length())
        }

        if (HealthPermission.getReadPermission(HeartRateRecord::class) in grantedPermissions) {
            val items = JSONArray()
            var token: String? = null
            do {
                val page = client.readRecords(ReadRecordsRequest(
                    HeartRateRecord::class, timeRangeFilter = range, pageSize = 1000, pageToken = token
                ))
                page.records.forEach { r ->
                    val samples = JSONArray()
                    r.samples.forEach { sample ->
                        samples.put(JSONObject().put("time", sample.time.toString())
                            .put("beats_per_minute", sample.beatsPerMinute))
                    }
                    items.put(JSONObject()
                        .put("metadata", metadata(r.metadata.id, r.metadata.clientRecordId,
                            r.metadata.dataOrigin.packageName, r.metadata.lastModifiedTime.toString()))
                        .put("start_time", r.startTime.toString()).put("end_time", r.endTime.toString())
                        .put("start_zone_offset", r.startZoneOffset?.toString())
                        .put("end_zone_offset", r.endZoneOffset?.toString())
                        .put("samples", samples).put("unit", "bpm"))
                }
                token = page.pageToken
            } while (token != null)
            records.put("heart_rate", items); counts.put("heart_rate", items.length())
        }

        if (HealthPermission.getReadPermission(SleepSessionRecord::class) in grantedPermissions) {
            val items = JSONArray()
            var token: String? = null
            do {
                val page = client.readRecords(ReadRecordsRequest(
                    SleepSessionRecord::class, timeRangeFilter = range, pageSize = 1000, pageToken = token
                ))
                page.records.forEach { r ->
                    val stages = JSONArray()
                    r.stages.forEach { stage ->
                        stages.put(JSONObject().put("start_time", stage.startTime.toString())
                            .put("end_time", stage.endTime.toString()).put("stage", stage.stage))
                    }
                    items.put(JSONObject()
                        .put("metadata", metadata(r.metadata.id, r.metadata.clientRecordId,
                            r.metadata.dataOrigin.packageName, r.metadata.lastModifiedTime.toString()))
                        .put("start_time", r.startTime.toString()).put("end_time", r.endTime.toString())
                        .put("start_zone_offset", r.startZoneOffset?.toString())
                        .put("end_zone_offset", r.endZoneOffset?.toString())
                        .put("title", r.title).put("notes", r.notes).put("stages", stages))
                }
                token = page.pageToken
            } while (token != null)
            records.put("sleep_sessions", items); counts.put("sleep_sessions", items.length())
        }

        return JSONObject()
            .put("schema_version", 1)
            .put("export_type", "juni_watch_raw_health_diagnostic")
            .put("period_days", days)
            .put("period_start", start.toString())
            .put("period_end_exclusive", end.toString())
            .put("timezone", zoneId.id)
            .put("generated_at", java.time.Instant.now().toString())
            .put("granted_permissions", JSONArray(grantedPermissions.sorted()))
            .put("record_counts", counts)
            .put("records", records)
            .toString(2)
    }
}
