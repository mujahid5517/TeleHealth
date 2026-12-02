package com.jetbase.telehealth.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.VitalReading
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.health.HealthConnectManager
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VitalsViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    private val all = repo.observeVitalReadings(null)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val filter = MutableStateFlow("all")

    val readings: StateFlow<List<VitalReading>> = combine(all, filter) { list, type ->
        if (type == "all") list else list.filter { it.type == type }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    fun setFilter(value: String) { filter.value = value }

    fun add(reading: VitalReading, toHealthConnect: suspend (VitalReading) -> Result<Unit>) = viewModelScope.launch {
        error = null
        message = null
        repo.addVitalReading(reading)
            .onSuccess {
                message = "Reading saved."
                if (repo.currentUid() != null) toHealthConnect(reading)
            }
            .onFailure { error = it.message ?: "Reading could not be saved." }
    }

    fun delete(reading: VitalReading) = viewModelScope.launch {
        repo.deleteVitalReading(reading.id)
            .onFailure { error = it.message ?: "Reading could not be deleted." }
    }

    fun importReadings(items: List<VitalReading>) = viewModelScope.launch {
        val known = all.value.map { it.type to it.recordedAt }.toSet()
        var count = 0
        items.filter { (it.type to it.recordedAt) !in known }.forEach { reading ->
            if (repo.addVitalReading(reading).isSuccess) count++
        }
        message = if (count > 0) "$count Health Connect reading(s) imported." else "No new Health Connect readings found."
    }

    fun clearMessages() { error = null; message = null }
}

private enum class DateRangeFilter(val label: String, val days: Int?) {
    SEVEN_DAYS("7 Days", 7),
    THIRTY_DAYS("30 Days", 30),
    ALL("All Time", null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VitalsScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: VitalsViewModel = viewModel(factory = AppViewModelFactory { VitalsViewModel(repo) })
    val readings by vm.readings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = TeleHealthThemeTokens.colors
    val healthConnect = remember { HealthConnectManager(context) }

    var typeFilter by remember { mutableStateOf("all") }
    var dateRange by remember { mutableStateOf(DateRangeFilter.THIRTY_DAYS) }
    var showAddSheet by remember { mutableStateOf(false) }

    var entryType by remember { mutableStateOf(Config.VITAL_HEART_RATE) }
    var heartRate by remember { mutableStateOf("") }
    var systolic by remember { mutableStateOf("") }
    var diastolic by remember { mutableStateOf("") }
    var saveToHealth by remember { mutableStateOf(false) }

    val hcAvailable = remember { healthConnect.isAvailable() }
    var hcGranted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (hcAvailable) hcGranted = healthConnect.hasPermissions()
    }

    val healthPermissionLauncher = rememberLauncherForActivityResult(healthConnect.permissionRequest()) { granted ->
        hcGranted = granted.containsAll(healthConnect.permissions)
        if (hcGranted) {
            scope.launch {
                val since = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
                vm.importReadings(
                    healthConnect.readHeartRateSince(since) + healthConnect.readBloodPressureSince(since)
                )
            }
        } else {
            vm.error = "Health Connect permissions were not granted."
        }
    }

    val rangedReadings = remember(readings, dateRange) {
        val days = dateRange.days
        if (days == null) readings
        else {
            val cutoff = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
            readings.filter { it.recordedAt >= cutoff }
        }
    }

    val latestHr = rangedReadings.firstOrNull { it.type == Config.VITAL_HEART_RATE && it.heartRate != null }
    val latestBp = rangedReadings.firstOrNull { it.type == Config.VITAL_BLOOD_PRESSURE && it.systolic != null }

    TeleHealthScaffold(
        title = "Vitals & Health Sync",
        subtitle = "Real readings only — never fabricated",
        currentRoute = "vitals",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() },
        actions = {
            IconButton(onClick = { showAddSheet = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Log vital reading")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Health Connect Sync Card
            SectionCard(
                title = "Android Health Connect",
                trailing = {
                    StatusBadge(
                        text = when {
                            !hcAvailable -> "Unavailable"
                            hcGranted -> "Connected"
                            else -> "Not linked"
                        },
                        color = when {
                            !hcAvailable -> tokens.textSecondary
                            hcGranted -> tokens.success
                            else -> tokens.warning
                        }
                    )
                }
            ) {
                Text(
                    text = "Import verified heart rate and blood pressure measurements directly from Health Connect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SecondaryButton(
                    text = "Sync from Health Connect",
                    icon = Icons.Rounded.Sync,
                    onClick = {
                        if (!hcAvailable) {
                            vm.error = "Health Connect is not available on this device."
                        } else {
                            scope.launch {
                                if (healthConnect.hasPermissions()) {
                                    hcGranted = true
                                    val since = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
                                    vm.importReadings(
                                        healthConnect.readHeartRateSince(since) + healthConnect.readBloodPressureSince(since)
                                    )
                                } else {
                                    healthPermissionLauncher.launch(healthConnect.permissions)
                                }
                            }
                        }
                    }
                )
            }

            vm.message?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.successContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, color = tokens.success, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                }
            }
            vm.error?.let { ErrorState(it, onRetry = { vm.clearMessages() }) }

            // Summary Metric Cards
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HealthMetricCard(
                    title = "Latest Heart Rate",
                    value = latestHr?.heartRate?.toString() ?: "—",
                    unit = if (latestHr != null) "bpm" else "",
                    icon = Icons.Rounded.Favorite,
                    accentColor = tokens.error,
                    subtitle = latestHr?.let { formatDateTime(it.recordedAt, withTime = false) } ?: "No reading",
                    modifier = Modifier.weight(1f)
                )
                HealthMetricCard(
                    title = "Latest Blood Pressure",
                    value = latestBp?.let { "${it.systolic}/${it.diastolic}" } ?: "—",
                    unit = if (latestBp != null) "mmHg" else "",
                    icon = Icons.Rounded.MonitorHeart,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    subtitle = latestBp?.let { formatDateTime(it.recordedAt, withTime = false) } ?: "No reading",
                    modifier = Modifier.weight(1f)
                )
            }

            PrimaryButton(
                text = "Log New Vital Reading",
                onClick = { showAddSheet = true },
                icon = Icons.Rounded.Add
            )

            // Date & Type Filters
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DateRangeFilter.entries.forEach { range ->
                        TeleHealthFilterChip(
                            label = range.label,
                            selected = dateRange == range,
                            onClick = { dateRange = range }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("all" to "All Vitals", Config.VITAL_HEART_RATE to "Heart Rate", Config.VITAL_BLOOD_PRESSURE to "Blood Pressure")
                        .forEach { (value, label) ->
                            TeleHealthFilterChip(
                                label = label,
                                selected = typeFilter == value,
                                onClick = {
                                    typeFilter = value
                                    vm.setFilter(value)
                                }
                            )
                        }
                }
            }

            // Interactive Trend Charts
            val hrSeries = rangedReadings.filter { it.type == Config.VITAL_HEART_RATE }
                .mapNotNull { it.heartRate?.toFloat() }.reversed().takeLast(20)
            val bpSeries = rangedReadings.filter { it.type == Config.VITAL_BLOOD_PRESSURE }
                .mapNotNull { it.systolic?.toFloat() }.reversed().takeLast(20)

            if (hrSeries.isNotEmpty()) {
                SectionCard(title = "Heart Rate Trend", subtitle = "Beats per minute (bpm)") {
                    ModernTrendChart(
                        values = hrSeries,
                        unit = "bpm",
                        lineColor = tokens.error
                    )
                }
            }

            if (bpSeries.isNotEmpty()) {
                SectionCard(title = "Systolic Blood Pressure Trend", subtitle = "Millimeters of mercury (mmHg)") {
                    ModernTrendChart(
                        values = bpSeries,
                        unit = "mmHg",
                        lineColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Historical Readings List
            SectionCard(
                title = "Reading History",
                subtitle = "${rangedReadings.size} recorded measurement${if (rangedReadings.size == 1) "" else "s"}"
            ) {
                if (rangedReadings.isEmpty()) {
                    EmptyState(
                        title = "No readings in this range",
                        message = "Log a manual reading or sync from Health Connect to track your trends.",
                        icon = Icons.Rounded.MonitorHeart
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rangedReadings.take(25).forEach { reading ->
                            val isHr = reading.type == Config.VITAL_HEART_RATE
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = tokens.surfaceSecondary,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isHr) Icons.Rounded.Favorite else Icons.Rounded.MonitorHeart,
                                            contentDescription = null,
                                            tint = if (isHr) tokens.error else MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = if (isHr) "${reading.heartRate} bpm" else "${reading.systolic}/${reading.diastolic} mmHg",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "${formatDateTime(reading.recordedAt)} • ${reading.source.replace('_', ' ')}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = { vm.delete(reading) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete reading",
                                            tint = tokens.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Log Vital Reading", style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TeleHealthFilterChip(
                        label = "Heart Rate",
                        selected = entryType == Config.VITAL_HEART_RATE,
                        onClick = { entryType = Config.VITAL_HEART_RATE },
                        leadingIcon = Icons.Rounded.Favorite
                    )
                    TeleHealthFilterChip(
                        label = "Blood Pressure",
                        selected = entryType == Config.VITAL_BLOOD_PRESSURE,
                        onClick = { entryType = Config.VITAL_BLOOD_PRESSURE },
                        leadingIcon = Icons.Rounded.MonitorHeart
                    )
                }

                if (entryType == Config.VITAL_HEART_RATE) {
                    CustomTextField(
                        value = heartRate,
                        onValueChange = { heartRate = it },
                        label = "Heart rate (bpm)",
                        placeholder = "e.g. 72",
                        keyboardType = KeyboardType.Number
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CustomTextField(
                            value = systolic,
                            onValueChange = { systolic = it },
                            label = "Systolic (mmHg)",
                            placeholder = "120",
                            modifier = Modifier.weight(1f),
                            keyboardType = KeyboardType.Number
                        )
                        CustomTextField(
                            value = diastolic,
                            onValueChange = { diastolic = it },
                            label = "Diastolic (mmHg)",
                            placeholder = "80",
                            modifier = Modifier.weight(1f),
                            keyboardType = KeyboardType.Number
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Also write to Health Connect", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = saveToHealth, onCheckedChange = { saveToHealth = it })
                }

                PrimaryButton(
                    text = "Save Reading",
                    onClick = {
                        val reading = if (entryType == Config.VITAL_HEART_RATE) {
                            val bpm = heartRate.toIntOrNull()
                            if (bpm == null || bpm !in 1..300) {
                                vm.error = "Enter a heart rate between 1 and 300 bpm."
                                showAddSheet = false
                                return@PrimaryButton
                            }
                            VitalReading(type = entryType, heartRate = bpm)
                        } else {
                            val sys = systolic.toIntOrNull()
                            val dia = diastolic.toIntOrNull()
                            if (sys == null || dia == null || sys !in 20..300 || dia !in 10..200 || sys <= dia) {
                                vm.error = "Enter valid systolic and diastolic values."
                                showAddSheet = false
                                return@PrimaryButton
                            }
                            VitalReading(type = entryType, systolic = sys, diastolic = dia)
                        }
                        val writeToHealth: suspend (VitalReading) -> Result<Unit> = { item ->
                            if (!saveToHealth || !healthConnect.hasPermissions()) Result.success(Unit)
                            else if (item.type == Config.VITAL_HEART_RATE) {
                                healthConnect.writeHeartRate(item.heartRate!!, item.recordedAt)
                            } else {
                                healthConnect.writeBloodPressure(item.systolic!!, item.diastolic!!, item.recordedAt)
                            }
                        }
                        vm.add(reading, writeToHealth)
                        heartRate = ""; systolic = ""; diastolic = ""
                        showAddSheet = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ModernTrendChart(
    values: List<Float>,
    unit: String,
    lineColor: Color
) {
    if (values.isEmpty()) return
    val minVal = values.minOrNull() ?: 0f
    val maxVal = values.maxOrNull() ?: 0f
    val avgVal = values.average().toFloat()
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Min: ${minVal.toInt()} $unit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Avg: ${avgVal.toInt()} $unit", style = MaterialTheme.typography.labelSmall, color = lineColor, fontWeight = FontWeight.SemiBold)
            Text("Max: ${maxVal.toInt()} $unit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(145.dp)
                .padding(vertical = 6.dp)
        ) {
            val paddedMin = minVal - 4f
            val paddedMax = maxVal + 4f
            val range = (paddedMax - paddedMin).coerceAtLeast(1f)
            val stepX = if (values.size <= 1) size.width else size.width / (values.size - 1)

            // Horizontal guide lines
            listOf(0f, 0.5f, 1f).forEach { fraction ->
                val y = size.height * fraction
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                )
            }

            val points = values.mapIndexed { index, value ->
                val x = if (values.size == 1) size.width / 2f else index * stepX
                val y = size.height - ((value - paddedMin) / range) * size.height
                Offset(x, y)
            }

            if (points.size > 1) {
                val strokePath = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 1 until points.size) {
                        val prev = points[i - 1]
                        val curr = points[i]
                        val midX = (prev.x + curr.x) / 2f
                        cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(strokePath)
                    lineTo(points.last().x, size.height)
                    lineTo(points.first().x, size.height)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.24f), lineColor.copy(alpha = 0.0f))
                    )
                )
                drawPath(
                    path = strokePath,
                    color = lineColor,
                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            points.forEach { point ->
                drawCircle(color = Color.White, radius = 8f, center = point)
                drawCircle(color = lineColor, radius = 5f, center = point)
            }
        }
    }
}
