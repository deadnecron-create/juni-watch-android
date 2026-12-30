package com.juniwatch

import androidx.compose.foundation.background
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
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
import com.juniwatch.health.RawHealthDataExporter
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
    var status by remember { mutableStateOf("Статистика ещё не загружена.") }
    var selectedDay by remember { mutableIntStateOf(-1) }

    fun refreshPermissions() {
        if (loading || client == null) return
        scope.launch {
            loading = true
            try {
                val current = client.permissionController.getGrantedPermissions()
                grantedPermissions = current
                if (current.intersect(requestedPermissions).isEmpty()) {
                    summaries = emptyList()
                    timelines = emptyList()
                    status = "Нет доступных источников данных. Проверь разрешения Health Connect."
                } else {
                    val report = HealthConnectDataSource(client).readRecent(7, current)
                    summaries = report.report.dailySummaries
                    timelines = report.timelines
                    selectedDay = -1
                    status = if (summaries.isEmpty()) "За последние 7 дней данных пока нет."
                        else "Статистика обновлена автоматически."
                }
            } catch (_: SecurityException) {
                grantedPermissions = emptySet()
                status = "Доступ к Health Connect отозван. Проверь разрешения источника."
            } catch (error: Exception) {
                status = "Не удалось обновить статистику: " + (error.message ?: error.javaClass.simpleName)
            } finally {
                loading = false
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                loading = true
                try {
                    val activeClient = client ?: error("Health Connect недоступен.")
                    val current = activeClient.permissionController.getGrantedPermissions()
                    grantedPermissions = current
                    val json = RawHealthDataExporter(activeClient).exportJson(7, current)
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("Не удалось открыть файл для записи.")
                    status = "Диагностический экспорт за 7 дней сохранён."
                } catch (_: SecurityException) {
                    status = "Нет разрешения на чтение части данных. Проверь доступ Health Connect."
                } catch (error: Exception) {
                    status = "Ошибка экспорта: " + (error.message ?: error.javaClass.simpleName)
                } finally {
                    loading = false
                }
            }
        }
    }

    androidx.compose.runtime.DisposableEffect(lifecycleOwner, client) {
        refreshPermissions()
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
                SleepStageTimeline(timeline?.sleepSegments.orEmpty())
                MetricLine("Шаги", summary.steps.toLong().toString())
                MetricLine("Расстояние", formatValue(summary.distanceMeters, "м"))
                MetricLine("Ккал", formatValue(summary.activeEnergyKcal, "ккал"))
                MetricLine("Пульс", summary.averageHeartRateBpm?.let { formatValue(it, "уд/мин") } ?: "Нет данных")
                MetricLine("Сон", formatSleep(summary.sleepMinutes))
                Text("Связанные показатели: шаги — калории, расстояние и пульс; сон — пульс.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("Данные за 7 дней", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                val connectedSources = buildList {
                    if (grantedPermissions.intersect(requestedPermissions).isNotEmpty()) add("Health Connect")
                }
                Text(
                    "Общая сводка по подключённым источникам. Источники: " +
                        (connectedSources.takeIf { it.isNotEmpty() }?.joinToString() ?: "нет")
                )
                if (loading) {
                    Text("Обновляю статистику…", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (status.isNotBlank() && status != "Статистика обновлена автоматически.") {
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (sdkStatus == HealthConnectClient.SDK_AVAILABLE) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("juni-watch-raw-health-7d.json") },
                        enabled = !loading && grantedPermissions.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (loading) "Готовлю экспорт…" else "Экспортировать все сырые данные за 7 дней")
                    }
                    if (summaries.isNotEmpty()) {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val dayCardWidth = maxWidth * 0.78f
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                summaries.forEachIndexed { index, summary ->
                                    DayCard(
                                        summary,
                                        cardWidth = dayCardWidth,
                                        onClick = { selectedDay = index }
                                    )
                                }
                            }
                        }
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
private fun DayCard(summary: DailyHealthSummary, cardWidth: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(cardWidth),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Text(
                formatDate(summary.date),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp
                )
                androidx.compose.material3.HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = 1.dp
                )
            }
            DayMetricRow("Шаги", summary.steps.toLong().toString())
            DayMetricRow("Расстояние", formatValue(summary.distanceMeters, "м"))
            DayMetricRow("Активные калории", formatValue(summary.activeEnergyKcal, "ккал"))
            DayMetricRow("Сон", formatSleep(summary.sleepMinutes))
            DayMetricRow("Пульс", summary.averageHeartRateBpm?.let { formatValue(it, "уд/мин") } ?: "нет данных", showDivider = false)
        }
    }
}

@Composable
private fun DayMetricRow(label: String, value: String, showDivider: Boolean = true) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                value,
                modifier = Modifier.padding(start = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                style = MaterialTheme.typography.bodyLarge
            )
        }
        if (showDivider) {
            androidx.compose.material3.HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                thickness = 0.7.dp
            )
        }
    }
}

@Composable
private fun SleepStageTimeline(segments: List<com.juniwatch.health.SleepStateSegment>) {
    val observed = segments.filter { it.endMillis > it.startMillis }
    if (observed.isEmpty()) {
        Text("Сон · нет данных о стадиях", fontWeight = FontWeight.SemiBold)
        return
    }

    val zone = java.time.ZoneId.systemDefault()
    val first = observed.minOf { it.startMillis }
    val last = observed.maxOf { it.endMillis }
    val rangeStart = first
    val rangeEnd = last
    val range = (rangeEnd - rangeStart).toDouble().coerceAtLeast(1.0)
    val stages = listOf(
        com.juniwatch.health.SleepStage.AWAKE to androidx.compose.ui.graphics.Color(0xFFE5A34F),
        com.juniwatch.health.SleepStage.LIGHT to androidx.compose.ui.graphics.Color(0xFF78A9E8),
        com.juniwatch.health.SleepStage.REM to androidx.compose.ui.graphics.Color(0xFF9573C7),
        com.juniwatch.health.SleepStage.DEEP to androidx.compose.ui.graphics.Color(0xFF4659A8)
    )
    val merged = stages.associate { (stage, _) ->
        stage to observed.filter { it.stage == stage }.sortedBy { it.startMillis }
            .fold(mutableListOf<Pair<Long, Long>>()) { acc, item ->
                val previous = acc.lastOrNull()
                if (previous != null && item.startMillis <= previous.second) {
                    acc[acc.lastIndex] = previous.first to maxOf(previous.second, item.endMillis)
                } else acc += item.startMillis to item.endMillis
                acc
            }
    }
    val asleepMillis = observed.filter { it.stage != com.juniwatch.health.SleepStage.AWAKE &&
        it.stage != com.juniwatch.health.SleepStage.UNSPECIFIED }.sumOf { it.endMillis - it.startMillis }
    val sleepMinutes = java.time.Duration.ofMillis(asleepMillis).toMinutes()
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val laneBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
    val sleepHours = range / 3_600_000.0
    val tickHours = when {
        sleepHours <= 6.0 -> 1.0
        sleepHours <= 10.0 -> 2.0
        sleepHours <= 16.0 -> 3.0
        else -> 6.0
    }
    val tickOffsets = generateSequence(0.0) { it + tickHours }
        .takeWhile { it < sleepHours - 0.001 }.toList() + sleepHours
    val beforeLabel = java.time.Instant.ofEpochMilli(first).atZone(zone).minusHours(1).hour.toString()
    val sleepStartLabel = java.time.Instant.ofEpochMilli(first).atZone(zone).hour.toString()
    val sleepEndLabel = java.time.Instant.ofEpochMilli(last).atZone(zone).hour.toString()
    val afterLabel = java.time.Instant.ofEpochMilli(last).atZone(zone).plusHours(1).hour.toString()

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Сон", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text("${sleepMinutes / 60} ч ${sleepMinutes % 60} мин", fontWeight = FontWeight.SemiBold)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.weight(1f).background(laneBackground,
                    androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(vertical = 5.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) { Text("Час до сна", style = MaterialTheme.typography.labelSmall, color = textColor) }
            Box(
                modifier = Modifier.weight(3f).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(vertical = 5.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) { Text("Сон", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
            Box(
                modifier = Modifier.weight(1f).background(laneBackground,
                    androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(vertical = 5.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) { Text("Час после сна", style = MaterialTheme.typography.labelSmall, color = textColor) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).height(112.dp)
                    .background(laneBackground, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("☾", style = MaterialTheme.typography.headlineMedium, color = textColor)
            }
            androidx.compose.foundation.Canvas(
                modifier = Modifier.weight(sleepHours.toFloat().coerceAtLeast(1f)).height(112.dp)
            ) {
                val laneHeight = size.height / 4f
                stages.forEachIndexed { index, (stage, color) ->
                    val top = index * laneHeight
                    drawRect(laneBackground, androidx.compose.ui.geometry.Offset(0f, top),
                        androidx.compose.ui.geometry.Size(size.width, laneHeight))
                    if (index > 0) drawLine(axisColor.copy(alpha = 0.45f),
                        androidx.compose.ui.geometry.Offset(0f, top),
                        androidx.compose.ui.geometry.Offset(size.width, top), 1.dp.toPx())
                    merged[stage].orEmpty().forEach { (segmentStart, segmentEnd) ->
                        val left = ((segmentStart - rangeStart) / range).toFloat() * size.width
                        val right = ((segmentEnd - rangeStart) / range).toFloat() * size.width
                        drawRoundRect(color,
                            androidx.compose.ui.geometry.Offset(left, top + 3.dp.toPx()),
                            androidx.compose.ui.geometry.Size((right - left).coerceAtLeast(2.dp.toPx()),
                                laneHeight - 6.dp.toPx()),
                            androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()))
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f).height(112.dp)
                    .background(laneBackground, androidx.compose.foundation.shape.RoundedCornerShape(16.dp)),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("☀", style = MaterialTheme.typography.headlineMedium, color = textColor)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(beforeLabel, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = textColor)
            Text(sleepStartLabel, modifier = Modifier.weight(0.01f), style = MaterialTheme.typography.labelSmall, color = textColor)
            Row(modifier = Modifier.weight(sleepHours.toFloat().coerceAtLeast(1f)), horizontalArrangement = Arrangement.SpaceBetween) {
                tickOffsets.forEach { offset ->
                    val instant = java.time.Instant.ofEpochMilli(rangeStart + (offset * 3_600_000).toLong())
                    Text(instant.atZone(zone).hour.toString(), style = MaterialTheme.typography.labelSmall, color = textColor)
                }
            }
            Text(sleepEndLabel, modifier = Modifier.weight(0.01f), style = MaterialTheme.typography.labelSmall, color = textColor)
            Text(afterLabel, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = textColor)
        }
        Text("Фактические сегменты сна", style = MaterialTheme.typography.labelSmall, color = textColor)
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
    val transformState = rememberTransformableState { zoomChange, _, _ ->
        zoom = (zoom * zoomChange).coerceIn(1f, 4f)
    }
    val amounts = (0..23).map { hour -> values[hour]?.let(value) }
    val observedMax = amounts.filterNotNull().maxOrNull() ?: 0.0
    val axisMax = if (observedMax <= 0.0) 10.0 else kotlin.math.ceil(observedMax / 10.0) * 10.0
    val chartHeight = 58.dp

    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        if (zoom > 1.01f) {
            OutlinedButton(onClick = { zoom = 1f }) { Text("1×") }
        }
    }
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
                    .transformable(state = transformState)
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
