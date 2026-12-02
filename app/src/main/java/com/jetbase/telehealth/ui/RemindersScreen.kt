package com.jetbase.telehealth.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Medication
import com.jetbase.telehealth.data.MedicationDose
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.formatDate
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.parseDateInput
import com.jetbase.telehealth.data.parseTimeOfDay
import com.jetbase.telehealth.reminders.ReminderScheduler
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class RemindersViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    val medications: StateFlow<List<Medication>> = repo.observeMedications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val historyId = MutableStateFlow<String?>(null)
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
                message = "Medication reminder saved."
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
            .onSuccess { message = "Recorded dose for ${medication.name}." }
            .onFailure { error = it.message ?: "Dose could not be recorded." }
    }

    fun clearMessages() { error = null; message = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: RemindersViewModel = viewModel(factory = AppViewModelFactory { RemindersViewModel(repo) })
    val medications by vm.medications.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val tokens = TeleHealthThemeTokens.colors

    var showEditorSheet by remember { mutableStateOf(false) }
    var editingMed by remember { mutableStateOf<Medication?>(null) }
    var deleteTarget by remember { mutableStateOf<Medication?>(null) }

    var name by remember { mutableStateOf("") }
    var dosage by remember { mutableStateOf("") }
    var times by remember { mutableStateOf("08:00") }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }

    fun openEditor(med: Medication?) {
        editingMed = med
        if (med == null) {
            name = ""; dosage = ""; times = "08:00"; start = ""; end = ""; instructions = ""
        } else {
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            name = med.name
            dosage = med.dosage
            times = med.reminderTimes.joinToString(", ")
            start = if (med.startDate > 0) fmt.format(Date(med.startDate)) else ""
            end = if (med.endDate > 0) fmt.format(Date(med.endDate)) else ""
            instructions = med.instructions
        }
        showEditorSheet = true
    }

    val activeMeds = medications.filter { it.enabled }

    TeleHealthScaffold(
        title = "Medication Reminders",
        subtitle = "Daily schedule & dose tracking",
        currentRoute = "medications",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() },
        actions = {
            IconButton(onClick = { openEditor(null) }) {
                Icon(Icons.Rounded.Add, contentDescription = "Add medication")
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Today's Schedule Timeline Card
            SectionCard(
                title = "Today's Medications",
                subtitle = "${activeMeds.size} active prescription${if (activeMeds.size == 1) "" else "s"}",
                containerColor = tokens.primarySoft
            ) {
                if (activeMeds.isEmpty()) {
                    Text(
                        text = "No active reminders for today. Add a medication to receive scheduled notifications.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    val timelineItems = activeMeds.flatMap { med ->
                        med.reminderTimes.map { t -> t to med }
                    }.sortedBy { parseTimeOfDay(it.first) ?: Int.MAX_VALUE }

                    timelineItems.forEach { (time, med) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                StatusBadge(text = time, color = MaterialTheme.colorScheme.primary, showDot = false)
                                Column(Modifier.weight(1f)) {
                                    Text(med.name, style = MaterialTheme.typography.titleSmall)
                                    Text(med.dosage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { vm.markTaken(med) }) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(4.dp))
                                    Text("Take")
                                }
                            }
                        }
                    }
                }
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

            PrimaryButton(
                text = "Add Medication Reminder",
                onClick = { openEditor(null) },
                icon = Icons.Rounded.Add
            )

            SectionHeader(
                title = "All Medications",
                subtitle = "${medications.size} saved"
            )

            if (medications.isEmpty()) {
                SectionCard {
                    EmptyState(
                        title = "No medications configured",
                        message = "Set up medication schedules with daily reminders and track every dose taken.",
                        actionLabel = "Add Medication",
                        onAction = { openEditor(null) },
                        icon = Icons.Rounded.Medication
                    )
                }
            } else {
                medications.forEach { medication ->
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (medication.enabled) tokens.primarySoft else tokens.surfaceSecondary,
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Medication,
                                            contentDescription = null,
                                            tint = if (medication.enabled) MaterialTheme.colorScheme.primary else tokens.textSecondary
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(medication.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        medication.dosage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            Switch(
                                checked = medication.enabled,
                                onCheckedChange = { enabled ->
                                    vm.save(medication.copy(enabled = enabled), onSaved = { saved ->
                                        if (enabled) ReminderScheduler.schedule(context, saved)
                                        else ReminderScheduler.cancel(context, saved.id)
                                    })
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            Text(
                                text = "${medication.reminderTimes.joinToString(", ")} • ${medication.reminderTimes.size}x daily",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Text(
                            text = "Schedule: ${formatDate(medication.startDate)} – ${formatDate(medication.endDate)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (medication.instructions.isNotBlank()) {
                            Text(
                                text = medication.instructions,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { vm.markTaken(medication) }) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Mark Taken")
                            }
                            Row {
                                IconButton(onClick = { vm.showHistory(medication.id) }) {
                                    Icon(Icons.Rounded.History, contentDescription = "Dose history")
                                }
                                IconButton(onClick = { openEditor(medication) }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit medication")
                                }
                                IconButton(onClick = { deleteTarget = medication }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete medication", tint = tokens.error)
                                }
                            }
                        }
                    }
                }
            }

            if (history.isNotEmpty()) {
                SectionCard(
                    title = "Dose History",
                    trailing = {
                        TextButton(onClick = { vm.showHistory(null) }) { Text("Hide") }
                    }
                ) {
                    history.take(20).forEach { dose ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(dose.medicationName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(formatDateTime(dose.takenAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (showEditorSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEditorSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (editingMed == null) "Add Medication" else "Edit Medication",
                    style = MaterialTheme.typography.titleLarge
                )
                CustomTextField(name, { name = it }, "Medication name", placeholder = "e.g., Amoxicillin")
                CustomTextField(dosage, { dosage = it }, "Dosage", placeholder = "e.g., 500 mg, 1 capsule")
                CustomTextField(
                    times,
                    { times = it },
                    "Reminder times (HH:mm, comma separated)",
                    placeholder = "08:00, 20:00",
                    leadingIcon = Icons.Rounded.Schedule
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CustomTextField(
                        start,
                        { start = it },
                        "Start (yyyy-MM-dd)",
                        placeholder = "2026-12-01",
                        modifier = Modifier.weight(1f)
                    )
                    CustomTextField(
                        end,
                        { end = it },
                        "End (yyyy-MM-dd)",
                        placeholder = "2026-12-10",
                        modifier = Modifier.weight(1f)
                    )
                }
                CustomTextField(
                    instructions,
                    { instructions = it },
                    "Instructions (optional)",
                    placeholder = "Take with food",
                    maxLines = 2,
                    singleLine = false
                )
                PrimaryButton(
                    text = if (editingMed == null) "Save Reminder" else "Update Reminder",
                    onClick = {
                        val startDate = parseDateInput(start)
                        val endDate = parseDateInput(end)
                        val parsedTimes = times.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        if (startDate == null || endDate == null || endDate < startDate) {
                            vm.error = "Enter valid start and end dates in yyyy-MM-dd format."
                            showEditorSheet = false
                        } else if (parsedTimes.isEmpty() || parsedTimes.any { parseTimeOfDay(it) == null }) {
                            vm.error = "Enter valid 24-hour times in HH:mm format."
                            showEditorSheet = false
                        } else {
                            val base = editingMed ?: Medication()
                            vm.save(
                                base.copy(
                                    name = name.trim(),
                                    dosage = dosage.trim(),
                                    reminderTimes = parsedTimes,
                                    startDate = startDate,
                                    endDate = endDate,
                                    instructions = instructions.trim()
                                ),
                                onSaved = { saved ->
                                    ReminderScheduler.schedule(context, saved)
                                    showEditorSheet = false
                                }
                            )
                        }
                    },
                    enabled = name.isNotBlank() && dosage.isNotBlank()
                )
            }
        }
    }

    deleteTarget?.let { target ->
        ConfirmationDialog(
            title = "Delete reminder?",
            message = "This removes \"${target.name}\" and cancels scheduled notifications.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                vm.delete(target, onDeleted = { id -> ReminderScheduler.cancel(context, id) })
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }
}
