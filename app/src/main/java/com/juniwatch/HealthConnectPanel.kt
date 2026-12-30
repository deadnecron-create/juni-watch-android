package com.juniwatch

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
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
                SleepStateTimeline(byHour)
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
private fun SleepStateTimeline(values: Map<Int, HourlyHealthBucket>) {
    var selectedHour by remember { mutableIntStateOf(-1) }
    var zoom by remember { mutableStateOf(1f) }
    val sleep = (0..23).map { values[it]?.sleepMinutes }
    val awake = (0..23).map { values[it]?.awakeMinutes }
    val observed = (0..23).any { sleep[it] != null || awake[it] != null }

    Text("Сон · сон и бодрствование", fontWeight = FontWeight.SemiBold)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (selectedHour in 0..23 && (sleep[selectedHour] != null || awake[selectedHour] != null)) {
                "Сон ${sleep[selectedHour]?.let { "%.0f".format(Locale.getDefault(), it) } ?: "—"} мин · " +
                    "Бодрствование ${awake[selectedHour]?.let { "%.0f".format(Locale.getDefault(), it) } ?: "—"} мин"
            } else if (selectedHour in 0..23) "Нет данных" else "Выбери час",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            if (selectedHour in 0..23) "%02d:00–%02d:00".format(selectedHour, (selectedHour + 1) % 24)
            else if (observed) "Состояние внутри зарегистрированных сессий сна"
            else "Нет данных о сессиях сна",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val axisWidth = 38.dp
        val plotWidth = maxWidth - axisWidth
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
            Box(
                modifier = Modifier.weight(1f)
                    .pointerInput(Unit) {
                        detectTransformGestures(panZoomLock = false) { _, _, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(1f, 4f)
                        }
                    }
                    .horizontalScroll(rememberScrollState())
            ) {
                Column(modifier = Modifier.width(plotWidth * zoom)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(26.dp),
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        (0..23).forEach { hour ->
                            val s = sleep[hour]
                            val a = awake[hour]
                            val hasData = s != null || a != null
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth().clickable {
                                    selectedHour = if (selectedHour == hour) -1 else hour
                                },
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().height(24.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant,
                                            androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                                ) {
                                    val total = (s ?: 0.0) + (a ?: 0.0)
                                    val sleepFraction = if (total > 0.0) (s ?: 0.0) / total else 0.0
                                    if (hasData && sleepFraction > 0.0) {
                                        Box(modifier = Modifier.weight(sleepFraction.toFloat()).fillMaxWidth()
                                            .background(if (selectedHour == hour) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)))
                                    }
                                    if (hasData && sleepFraction < 1.0) {
                                        Box(modifier = Modifier.weight((1.0 - sleepFraction).toFloat()).fillMaxWidth()
                                            .background(androidx.compose.ui.graphics.Color(0xFFE89A45)))
                                    }
                                }
                            }
                        }
                    }
                    val tickEveryHours = when {
                        zoom >= 3.5f -> 1
                        zoom >= 2.5f -> 2
                        zoom >= 1.5f -> 3
                        else -> 6
                    }
                    val ticks = (0..23).filter { it % tickEveryHours == 0 }
                    val axisColor = MaterialTheme.colorScheme.outlineVariant
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                        val y = 1.dp.toPx()
                        drawLine(axisColor, androidx.compose.ui.geometry.Offset(0f, y),
                            androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
                        ticks.forEach { hour ->
                            val x = size.width * hour / 24f
                            drawLine(axisColor, androidx.compose.ui.geometry.Offset(x, y),
                                androidx.compose.ui.geometry.Offset(x, y + 6.dp.toPx()), 1.dp.toPx())
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        ticks.forEach { hour ->
                            Text(hour.toString(), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("(ч)", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Box(Modifier.width(axisWidth).height(44.dp)) {
                val axisColor = MaterialTheme.colorScheme.outlineVariant
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    drawLine(axisColor, androidx.compose.ui.geometry.Offset(1.dp.toPx(), 0f),
                        androidx.compose.ui.geometry.Offset(1.dp.toPx(), size.height), 1.dp.toPx())
                }
            }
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
    val observedMax = amounts.filterNotNull().maxOrNull() ?: 0.0
    val axisMax = if (observedMax <= 0.0) 10.0 else kotlin.math.ceil(observedMax / 10.0) * 10.0
    val chartHeight = 58.dp

    Text(title, fontWeight = FontWeight.SemiBold)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                if (selectedHour in 0..23) {
                    amounts[selectedHour]?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: "Нет данных"
                } else "Выбери час",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                if (selectedHour in 0..23) "%02d:00–%02d:00".format(selectedHour, (selectedHour + 1) % 24)
                else "Значение и временной отрезок",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val axisWidth = 38.dp
        val plotWidth = maxWidth - axisWidth
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectTransformGestures(panZoomLock = false) { _, _, zoomChange, _ ->
                            // Pinch distance controls horizontal chart zoom regardless of gesture direction.
                            zoom = (zoom * zoomChange).coerceIn(1f, 4f)
                        }
                    }
                    .horizontalScroll(rememberScrollState())
            ) {
                Column(modifier = Modifier.width(plotWidth * zoom)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(chartHeight),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.Bottom
                    ) {
                        (0..23).forEach { hour ->
                            val amount = amounts[hour]
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth().clickable {
                                    selectedHour = if (selectedHour == hour) -1 else hour
                                },
                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                androidx.compose.foundation.layout.Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.72f)
                                        .height(if (amount == null || amount <= 0.0) 2.dp
                                            else (chartHeight.value * amount / axisMax).toFloat().coerceIn(2f, chartHeight.value).dp)
                                        .background(
                                            if (selectedHour == hour) MaterialTheme.colorScheme.primary
                                            else if (amount != null && amount > 0.0) MaterialTheme.colorScheme.primary.copy(alpha = 0.68f)
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                            androidx.compose.foundation.shape.RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                                        )
                                )
                            }
                        }
                    }
                    val axisLineColor = MaterialTheme.colorScheme.outlineVariant
                    val tickEveryHours = when {
                        zoom >= 3.5f -> 1
                        zoom >= 2.5f -> 2
                        zoom >= 1.5f -> 3
                        else -> 6
                    }
                    val tickHours = (0..23).filter { it % tickEveryHours == 0 }
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxWidth().height(18.dp)) {
                        val y = 1.dp.toPx()
                        drawLine(axisLineColor, androidx.compose.ui.geometry.Offset(0f, y),
                            androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 1.dp.toPx())
                        tickHours.forEach { hour ->
                            val x = size.width * hour / 24f
                            drawLine(axisLineColor,
                                androidx.compose.ui.geometry.Offset(x, y),
                                androidx.compose.ui.geometry.Offset(x, y + 6.dp.toPx()), strokeWidth = 1.dp.toPx())
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().height(20.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        tickHours.forEach { hour ->
                            Text(hour.toString(), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("(ч)", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Box(
                // Match the full plot column, including the time-label row, so the
                // value axis starts at the same top edge as the bars.
                modifier = Modifier.width(axisWidth).height(chartHeight + 18.dp + 20.dp)
            ) {
                val sideAxisLineColor = MaterialTheme.colorScheme.outlineVariant
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val axisX = 1.dp.toPx()
                    drawLine(
                        sideAxisLineColor,
                        androidx.compose.ui.geometry.Offset(axisX, 0f),
                        androidx.compose.ui.geometry.Offset(axisX, chartHeight.toPx() + 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                Text(
                    formatAxisValue(axisMax),
                    modifier = Modifier.align(androidx.compose.ui.Alignment.TopEnd),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatAxisValue(value: Double): String =
    String.format(Locale.getDefault(), "%.0f", value)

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
