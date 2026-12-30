package com.juniwatch

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.juniwatch.health.DailyHealthSummary
import com.juniwatch.health.DailyHealthTimeline
import com.juniwatch.health.HourlyHealthBucket
import com.juniwatch.health.HealthConnectDataSource
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun HealthConnectPanel() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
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
    var timelines by remember { mutableStateOf<List<DailyHealthTimeline>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Доступ ещё не проверен.") }
    var selectedDay by remember { mutableIntStateOf(-1) }

    fun refreshPermissions() {
        scope.launch {
            if (client != null) {
                try {
                    grantedPermissions = client.permissionController.getGrantedPermissions()
                    val count = grantedPermissions.intersect(requestedPermissions).size
                    status = "Разрешено типов данных: $count из ${requestedPermissions.size}."
                } catch (_: Exception) {
                    grantedPermissions = emptySet()
                    status = "Не удалось проверить разрешения Health Connect."
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) {
        refreshPermissions()
    }

    LaunchedEffect(client) { refreshPermissions() }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, client) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (selectedDay >= 0 && selectedDay < summaries.size) {
                val summary = summaries[selectedDay]
                OutlinedButton(onClick = { selectedDay = -1 }) { Text("← Все дни") }
                Text(summary.date, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Почасовые показатели", style = MaterialTheme.typography.titleMedium)
                val timeline = timelines.firstOrNull { it.date == summary.date }
                val zone = java.time.ZoneId.systemDefault()
                val byHour = timeline?.buckets?.associateBy { java.time.Instant.ofEpochMilli(it.hourStartMillis).atZone(zone).hour }.orEmpty()
                HourlyMetricTimeline("Шаги · количество за час (шт.)", byHour) { it.steps }
                HourlyMetricTimeline("Расстояние · метры за час (м)", byHour) { it.distanceMeters }
                HourlyMetricTimeline("Активные калории · за час (ккал)", byHour) { it.activeEnergyKcal }
                HourlyMetricTimeline("Пульс · среднее за час (уд/мин)", byHour) { it.averageHeartRateBpm }
                HourlyMetricTimeline("Сон · минут сна за час (мин)", byHour) { it.sleepMinutes }
                MetricLine("Шаги", summary.steps.toLong().toString())
                MetricLine("Расстояние", formatValue(summary.distanceMeters, "м"))
                MetricLine("Ккал", formatValue(summary.activeEnergyKcal, "ккал"))
                MetricLine("Пульс", summary.averageHeartRateBpm?.let { formatValue(it, "уд/мин") } ?: "Нет данных")
                MetricLine("Сон", formatSleep(summary.sleepMinutes))
                Text("Связанные показатели: шаги — калории, расстояние и пульс; сон — пульс.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("Данные за 7 дней", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Общая сводка по подключённым источникам. Сейчас чтение выполняется из Health Connect; только по нажатию, без фонового доступа и отправки на сервер.")
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (sdkStatus == HealthConnectClient.SDK_AVAILABLE) {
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
                                        summaries = report.report.dailySummaries
                                        timelines = report.timelines
                                        selectedDay = -1
                                        status = "Образцов: ${report.report.samples.size}; отклонено: ${report.report.rejected.size}; перекрытий обработано: ${report.report.overlapResolvedSegmentCount}."
                                    }
                                } catch (_: SecurityException) {
                                    grantedPermissions = emptySet()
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
                    ) { Text(if (loading) "Читаю…" else "Считать данные за 7 дней") }
                    if (summaries.isNotEmpty()) {
                        Text("Дни", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            summaries.forEachIndexed { index, summary ->
                                DayCard(summary, onClick = { selectedDay = index })
                            }
                        }
                        Text("Листай дни по горизонтали и нажми на карточку для подробностей.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (sdkStatus == HealthConnectClient.SDK_UNAVAILABLE) {
                    Text("Health Connect недоступен. Проверь версию Android и установку Health Connect.")
                } else {
                    Text("Health Connect установлен, но требует обновления.")
                }
            }
        }
    }
}

@Composable
private fun DayCard(summary: DailyHealthSummary, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(0.78f),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(formatDate(summary.date), fontWeight = FontWeight.SemiBold)
            Text("Шаги · ${summary.steps.toLong()}")
            Text("Расстояние · ${formatValue(summary.distanceMeters, "м")}")
            Text("Активные калории · ${formatValue(summary.activeEnergyKcal, "ккал")}")
            Text("Сон · ${formatSleep(summary.sleepMinutes)}")
            Text("Пульс · " + (summary.averageHeartRateBpm?.let { formatValue(it, "уд/мин") } ?: "нет данных"))
            Text("Открыть день →", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun HourlyMetricTimeline(
    title: String,
    values: Map<Int, HourlyHealthBucket>,
    value: (HourlyHealthBucket) -> Double?
) {
    var selectedHour by remember(title) { mutableIntStateOf(-1) }
    var zoom by remember(title) { mutableStateOf(1f) }
    val amounts = (0..23).map { hour -> values[hour]?.let(value) }
    val maximum = amounts.filterNotNull().maxOrNull()?.coerceAtLeast(1.0) ?: 1.0

    Text(title, fontWeight = FontWeight.SemiBold)
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val chartWidth = maxWidth * zoom
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(zoom) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        zoom = (zoom * zoomChange).coerceIn(1f, 3f)
                    }
                }
                .horizontalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.width(chartWidth),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                (0..23).forEach { hour ->
                    val amount = amounts[hour]
                    Column(
                        modifier = Modifier.weight(1f).clickable {
                            selectedHour = if (selectedHour == hour) -1 else hour
                        },
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (selectedHour == hour) {
                            Text(
                                amount?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: "Нет данных",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        } else {
                            Text(" ", style = MaterialTheme.typography.labelSmall)
                        }
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier.fillMaxWidth().height(58.dp),
                            contentAlignment = androidx.compose.ui.Alignment.BottomCenter
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .height(if (amount == null || amount <= 0.0) 2.dp
                                        else (58.0 * amount / maximum).toFloat().coerceIn(3f, 58f).dp)
                                    .background(
                                        if (selectedHour == hour) MaterialTheme.colorScheme.primary
                                        else if (amount != null && amount > 0.0) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        androidx.compose.foundation.shape.RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)
                                    )
                            )
                        }
                        Text(String.format(Locale.getDefault(), "%02d", hour), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    Text(
        "Нажми на час, чтобы увидеть значение. Раздвинь двумя пальцами для увеличения шкалы.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun MetricLine(title: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium)
    }
}

private fun formatSleep(value: Double): String = "${(value / 60.0).toInt()} ч ${(value % 60.0).toInt()} мин"

private fun formatValue(value: Double, unit: String): String =
    String.format(Locale.getDefault(), "%.0f %s", value, unit)

private fun formatDate(value: String): String = try {
    LocalDate.parse(value).format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))
} catch (_: Exception) { value }
