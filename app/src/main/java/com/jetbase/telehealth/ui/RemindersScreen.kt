package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Medication
import com.jetbase.telehealth.data.MedicationDose
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.parseDateInput
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RemindersViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    val medications: StateFlow<List<Medication>> = repo.observeMedications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val historyId = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val history: StateFlow<List<MedicationDose>> = historyId.flatMapLatest { id ->
        if (id.isNullOrBlank()) flowOf(emptyList()) else repo.observeDoseHistory(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    fun showHistory(id: String?) { historyId.value = id }

    fun save(medication: Medication, onSaved: (Medication) -> Unit) = viewModelScope.launch {
        error = null; message = null
        repo.saveMedication(medication)
            .onSuccess { saved ->
                message = "Reminder saved."
                onSaved(saved)
            }
            .onFailure { error = it.message ?: "Reminder could not be saved." }
    }

    fun delete(medication: Medication, onDeleted: (String) -> Unit) = viewModelScope.launch {
        repo.deleteMedication(medication.id)
            .onSuccess { onDeleted(medication.id); message = "Reminder removed." }
            .onFailure { error = it.message ?: "Reminder could not be removed." }
    }

    fun markTaken(medication: Medication) = viewModelScope.launch {
        repo.recordDose(medication)
            .onSuccess { message = "Dose recorded." }
            .onFailure { error = it.message ?: "Dose could not be recorded." }
    }

    fun clearMessages() { error = null; message = null }
}

@Composable
fun RemindersScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: RemindersViewModel = viewModel(factory = AppViewModelFactory { RemindersViewModel(repo) })
    val medications by vm.medications.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var dosage by remember { mutableStateOf("") }
    var times by remember { mutableStateOf("08:00") }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }

    MainScaffold(title = "Medication reminders", subtitle = "Never miss a dose", currentRoute = "medications",
        navController = navController) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { showAdd = !showAdd }) { Text(if (showAdd) "Hide form" else "+ Add medication") }
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            vm.error?.let { ErrorBox(it) { vm.clearMessages() } }

            if (showAdd) {
                SectionCard(title = "New medication") {
                    LabelledField(name, { name = it }, "Medication name")
                    LabelledField(dosage, { dosage = it }, "Dosage (e.g. 1 tablet, 10 mg)")
                    LabelledField(times, { times = it }, "Reminder times (HH:mm, comma separated)")
                    LabelledField(start, { start = it }, "Start date (yyyy-MM-dd)")
                    LabelledField(end, { end = it }, "End date (yyyy-MM-dd)")
                    LabelledField(instructions, { instructions = it }, "Instructions (optional)", maxLines = 2, singleLine = false)
                    PrimaryButton("Save reminder", {
                        val startDate = parseDateInput(start)
                        val endDate = parseDateInput(end)
                        val parsedTimes = times.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        if (startDate == null || endDate == null || endDate < startDate) {
                            vm.error = "Enter valid start and end dates."
                        } else if (parsedTimes.isEmpty() || parsedTimes.any { com.jetbase.telehealth.data.parseTimeOfDay(it) == null }) {
                            vm.error = "Enter valid times in HH:mm format."
                        } else {
                            vm.save(
                                Medication(
                                    name = name.trim(), dosage = dosage.trim(), reminderTimes = parsedTimes,
                                    startDate = startDate, endDate = endDate, instructions = instructions.trim()
                                ),
                                onSaved = { saved ->
                                    com.jetbase.telehealth.reminders.ReminderScheduler.schedule(context, saved)
                                    name = ""; dosage = ""; times = "08:00"; start = ""; end = ""; instructions = ""; showAdd = false
                                }
                            )
                        }
                    })
                }
            }

            if (medications.isEmpty()) EmptyState("No medication reminders configured.")
            else medications.forEach { medication ->
                SectionCard(title = medication.name) {
                    Text("${medication.dosage} • ${medication.reminderTimes.joinToString(", ")}",
                        style = MaterialTheme.typography.bodyMedium)
                    Text("${com.jetbase.telehealth.data.formatDate(medication.startDate)} – ${com.jetbase.telehealth.data.formatDate(medication.endDate)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (medication.instructions.isNotBlank()) Text(medication.instructions, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Enabled", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = medication.enabled, onCheckedChange = { enabled ->
                                vm.save(medication.copy(enabled = enabled), onSaved = { saved ->
                                    if (enabled) com.jetbase.telehealth.reminders.ReminderScheduler.schedule(context, saved)
                                    else com.jetbase.telehealth.reminders.ReminderScheduler.cancel(context, saved.id)
                                })
                            })
                        }
                        Row {
                            TextButton(onClick = { vm.markTaken(medication) }) { Text("Taken") }
                            TextButton(onClick = { vm.showHistory(if (history.isEmpty()) medication.id else null) }) {
                                Text("History")
                            }
                            TextButton(onClick = {
                                vm.delete(medication, onDeleted = { id ->
                                    com.jetbase.telehealth.reminders.ReminderScheduler.cancel(context, id)
                                })
                            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }

            if (history.isNotEmpty()) {
                SectionCard(title = "Dose history") {
                    history.take(20).forEach { dose ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(dose.medicationName, style = MaterialTheme.typography.bodyMedium)
                            Text(formatDateTime(dose.takenAt), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
