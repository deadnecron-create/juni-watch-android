package com.juniwatch

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import com.juniwatch.health.DailyHealthSummary
import com.juniwatch.health.HealthConnectDataSource
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun HealthConnectPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sdkStatus = remember { HealthConnectClient.getSdkStatus(context) }
    val client = remember(sdkStatus) {
        if (sdkStatus == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(context) else null
    }
    val requestedPermissions = remember {
        setOf(
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(DistanceRecord::class)
        )
    }
    var grantedPermissions by remember { mutableStateOf<Set<String>>(emptySet()) }
    var summaries by remember { mutableStateOf<List<DailyHealthSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Доступ ещё не проверен.") }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        grantedPermissions = granted
        status = "Разрешено типов данных: " + granted.intersect(requestedPermissions).size + " из " + requestedPermissions.size + "."
    }

    LaunchedEffect(client) {
        if (client != null) {
            try {
                grantedPermissions = client.permissionController.getGrantedPermissions()
                status = "Разрешено типов данных: " + grantedPermissions.intersect(requestedPermissions).size + " из " + requestedPermissions.size + "."
            } catch (_: Exception) {
                status = "Не удалось проверить разрешения Health Connect."
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Health Connect", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            when (sdkStatus) {
                HealthConnectClient.SDK_AVAILABLE -> {
                    Text("Чтение за последние 7 дней. Только чтение, без фонового доступа и без отправки на сервер.")
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    val current = client!!.permissionController.getGrantedPermissions()
                                    grantedPermissions = current
                                    val missing = requestedPermissions - current
                                    if (missing.isEmpty()) {
                                        status = "Все запрошенные разрешения уже выданы."
                                    } else {
                                        status = "Открываю окно разрешений Health Connect…"
                                        permissionLauncher.launch(missing)
                                    }
                                } catch (error: Exception) {
                                    status = "Не удалось открыть разрешения: " +
                                        (error.message ?: error.javaClass.simpleName)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Настроить доступ")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                loading = true
                                try {
                                    val current = client!!.permissionController.getGrantedPermissions()
                                    grantedPermissions = current
                                    if (current.intersect(requestedPermissions).isEmpty()) {
                                        status = "Сначала разреши чтение хотя бы одного типа данных."
                                    } else {
                                        val report = HealthConnectDataSource(client).readRecent(7, current)
                                        summaries = report.dailySummaries
                                        status = "Образцов: " + report.samples.size +
                                            "; отклонено: " + report.rejected.size +
                                            "; перекрытий обработано: " + report.overlapResolvedSegmentCount + "."
                                    }
                                } catch (_: SecurityException) {
                                    status = "Доступ отозван или не выдан. Проверь разрешения Health Connect."
                                } catch (error: Exception) {
                                    status = "Ошибка чтения Health Connect: " + (error.message ?: error.javaClass.simpleName)
                                } finally {
                                    loading = false
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (loading) CircularProgressIndicator() else Text("Считать данные за 7 дней")
                    }
                }
                HealthConnectClient.SDK_UNAVAILABLE -> Text("Health Connect недоступен. Проверь версию Android и установку Health Connect.")
                else -> Text("Health Connect установлен, но требует обновления.")
            }
            summaries.forEach { DailySummaryCard(it) }
        }
    }
}

@Composable
private fun DailySummaryCard(summary: DailyHealthSummary) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(summary.date, fontWeight = FontWeight.SemiBold)
            Text("Шаги: " + summary.steps.toLong())
            Text("Активная энергия: " + String.format(Locale.getDefault(), "%.0f", summary.activeEnergyKcal) + " ккал")
            Text("Расстояние: " + String.format(Locale.getDefault(), "%.0f", summary.distanceMeters) + " м")
            Text("Сон: " + String.format(Locale.getDefault(), "%.0f", summary.sleepMinutes) + " мин")
            val heartRate = summary.averageHeartRateBpm?.let {
                String.format(Locale.getDefault(), "%.0f", it) + " уд/мин"
            } ?: "нет данных"
            Text("Средний пульс: " + heartRate)
        }
    }
}