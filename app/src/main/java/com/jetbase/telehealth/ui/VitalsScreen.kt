package com.jetbase.telehealth.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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

@Composable
fun VitalsScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: VitalsViewModel = viewModel(factory = AppViewModelFactory { VitalsViewModel(repo) })
    val readings by vm.readings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val healthConnect = remember { HealthConnectManager(context) }
    var filter by remember { mutableStateOf("all") }
    var type by remember { mutableStateOf(Config.VITAL_HEART_RATE) }
    var heartRate by remember { mutableStateOf("") }
    var systolic by remember { mutableStateOf("") }
    var diastolic by remember { mutableStateOf("") }
    var saveToHealth by remember { mutableStateOf(false) }

    val healthPermissionLauncher = rememberLauncherForActivityResult(healthConnect.permissionRequest()) { granted ->
        if (granted.containsAll(healthConnect.permissions)) {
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

    MainScaffold(title = "Vital signs", subtitle = "Manual entries and Health Connect", currentRoute = "vitals",
        navController = navController) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(title = "Sync from Health Connect") {
                Text("Available readings from Android Health Connect can be imported. No readings are invented.",
                    style = MaterialTheme.typography.bodySmall)
                SecondaryButton("Import readings", {
                    if (!healthConnect.isAvailable()) vm.error = "Health Connect is not available on this device."
                    else scope.launch {
                        if (healthConnect.hasPermissions()) {
                            val since = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
                            vm.importReadings(
                                healthConnect.readHeartRateSince(since) + healthConnect.readBloodPressureSince(since)
                            )
                        } else healthPermissionLauncher.launch(healthConnect.permissions)
                    }
                })
            }

            SectionCard(title = "Add reading") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { type = Config.VITAL_HEART_RATE }) {
                        Text(if (type == Config.VITAL_HEART_RATE) "✓ Heart rate" else "Heart rate")
                    }
                    TextButton(onClick = { type = Config.VITAL_BLOOD_PRESSURE }) {
                        Text(if (type == Config.VITAL_BLOOD_PRESSURE) "✓ Blood pressure" else "Blood pressure")
                    }
                }
                if (type == Config.VITAL_HEART_RATE) {
                    LabelledField(heartRate, { heartRate = it }, "Heart rate (bpm)",
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LabelledField(systolic, { systolic = it }, "Systolic", modifier = Modifier.weight(1f),
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        LabelledField(diastolic, { diastolic = it }, "Diastolic", modifier = Modifier.weight(1f),
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                    }
                }
                TextButton(onClick = { saveToHealth = !saveToHealth }) {
                    Text(if (saveToHealth) "✓ Also save to Health Connect" else "Also save to Health Connect")
                }
                vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                PrimaryButton("Save reading", {
                    val reading = if (type == Config.VITAL_HEART_RATE) {
                        val bpm = heartRate.toIntOrNull()
                        if (bpm == null || bpm !in 1..300) {
                            vm.error = "Enter a heart rate between 1 and 300 bpm."
                            return@PrimaryButton
                        }
                        VitalReading(type = type, heartRate = bpm)
                    } else {
                        val sys = systolic.toIntOrNull()
                        val dia = diastolic.toIntOrNull()
                        if (sys == null || dia == null || sys !in 20..300 || dia !in 10..200 || sys <= dia) {
                            vm.error = "Enter valid systolic and diastolic values."
                            return@PrimaryButton
                        }
                        VitalReading(type = type, systolic = sys, diastolic = dia)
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
                })
            }

            SectionCard(title = "History & trends") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("all" to "All", Config.VITAL_HEART_RATE to "Heart rate", Config.VITAL_BLOOD_PRESSURE to "Blood pressure")
                        .forEach { (value, label) ->
                            TextButton(onClick = { filter = value; vm.setFilter(value) }) {
                                Text(if (filter == value) "✓ $label" else label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                }
                if (readings.isEmpty()) EmptyState("No readings recorded yet.")
                else {
                    TrendChart(
                        values = readings.filter { it.type == Config.VITAL_HEART_RATE }
                            .mapNotNull { it.heartRate?.toFloat() }.takeLast(20),
                        label = "Heart rate (bpm)", color = MaterialTheme.colorScheme.primary
                    )
                    TrendChart(
                        values = readings.filter { it.type == Config.VITAL_BLOOD_PRESSURE }
                            .mapNotNull { it.systolic?.toFloat() }.takeLast(20),
                        label = "Systolic BP (mmHg)", color = MaterialTheme.colorScheme.tertiary
                    )
                    readings.take(10).forEach { reading ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(formatDateTime(reading.recordedAt), style = MaterialTheme.typography.bodySmall)
                            Text(
                                when (reading.type) {
                                    Config.VITAL_HEART_RATE -> "${reading.heartRate} bpm"
                                    else -> "${reading.systolic}/${reading.diastolic} mmHg"
                                } + " · ${reading.source}", style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { vm.delete(reading) }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendChart(values: List<Float>, label: String, color: Color) {
    if (values.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val min = values.minOrNull()!! - 2f
            val max = values.maxOrNull()!! + 2f
            val range = (max - min).coerceAtLeast(1f)
            val stepX = size.width / (values.size - 1).coerceAtLeast(1)
            val points = values.mapIndexed { index, value ->
                Offset(index * stepX, size.height - ((value - min) / range) * size.height)
            }
            points.forEachIndexed { index, point ->
                if (index > 0) drawLine(color, points[index - 1], point, strokeWidth = 3f)
                drawCircle(color, radius = 4f, center = point)
            }
        }
    }
}
