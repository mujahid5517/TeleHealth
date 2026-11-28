package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Appointment
import com.jetbase.telehealth.data.AvailabilitySlot
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.Doctor
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.isDoctor
import com.jetbase.telehealth.data.formatTime
import com.jetbase.telehealth.data.parseDateTimeInput
import com.jetbase.telehealth.ui.theme.Amber
import com.jetbase.telehealth.ui.theme.Coral
import com.jetbase.telehealth.ui.theme.Green
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class CareUiState(
    val doctors: List<Doctor> = emptyList(),
    val appointments: List<Appointment> = emptyList(),
    val profile: UserProfile? = null,
    val message: String? = null,
    val error: String? = null,
    val busy: Boolean = false
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CareViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    private val search = MutableStateFlow("")
    private val specialization = MutableStateFlow("")
    private val availableOnly = MutableStateFlow(false)
    private val selectedDoctorId = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)

    val profile: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val doctors: StateFlow<List<Doctor>> = combine(search, specialization, availableOnly) { s, sp, avail ->
        Triple(s, sp, avail)
    }.flatMapLatest { (s, sp, avail) -> repo.observeDoctors(s, sp, avail) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appointments: StateFlow<List<Appointment>> = repo.observeAppointments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availability: StateFlow<List<AvailabilitySlot>> = selectedDoctorId.flatMapLatest { id ->
        if (id.isNullOrBlank()) flowOf(emptyList()) else repo.observeAvailability(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val core = combine(doctors, appointments, profile) { d, a, p -> Triple(d, a, p) }
    private val feedback = combine(message, error, busy) { m, e, b -> Triple(m, e, b) }
    val state: StateFlow<CareUiState> = combine(core, feedback) { c, f ->
        CareUiState(c.first, c.second, c.third, f.first, f.second, f.third)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CareUiState())

    init {
        viewModelScope.launch {
            profile.collect { it?.takeIf { profile -> profile.isDoctor() }?.let { setDoctor(it.uid) } }
        }
    }

    fun onSearch(value: String) { search.value = value }
    fun onSpecialization(value: String) { specialization.value = value }
    fun onAvailableOnly(value: Boolean) { availableOnly.value = value }
    fun setDoctor(uid: String?) { selectedDoctorId.value = uid }
    fun clearMessage() { message.value = null; error.value = null }

    private fun runAction(block: suspend () -> Unit) = viewModelScope.launch {
        busy.value = true
        message.value = null
        error.value = null
        runCatching { block() }.onFailure { error.value = it.message ?: "The action could not be completed." }
        busy.value = false
    }

    fun book(doctorId: String, slotId: String, reason: String) = runAction {
        val appointment = repo.bookAppointment(doctorId, slotId, reason).getOrThrow()
        message.value = "Appointment requested with ${appointment.doctorName}."
    }

    fun confirm(id: String) = runAction {
        repo.confirmAppointment(id).getOrThrow()
        message.value = "Appointment confirmed. A secure meeting room has been created."
    }

    fun cancel(id: String, reason: String) = runAction {
        repo.cancelAppointment(id, reason).getOrThrow()
        message.value = "Appointment cancelled."
    }

    fun reschedule(id: String, slotId: String) = runAction {
        repo.rescheduleAppointment(id, slotId).getOrThrow()
        message.value = "Appointment moved to the selected slot."
    }

    fun complete(id: String) = runAction {
        repo.completeAppointment(id).getOrThrow()
        message.value = "Consultation marked complete."
    }

    fun grantRecordAccess(doctorId: String) = runAction {
        repo.authorizeDoctor(doctorId).getOrThrow()
        message.value = "Doctor can now view your treatment records."
    }

    fun addSlot(startText: String, endText: String) = runAction {
        val start = parseDateTimeInput(startText) ?: throw IllegalArgumentException("Use yyyy-MM-dd HH:mm for the start.")
        val end = parseDateTimeInput(endText) ?: throw IllegalArgumentException("Use yyyy-MM-dd HH:mm for the end.")
        val uid = repo.currentUid() ?: throw IllegalStateException("You must be signed in.")
        repo.addAvailabilitySlot(AvailabilitySlot(doctorId = uid, startAt = start, endAt = end)).getOrThrow()
        message.value = "Availability slot added."
    }

    fun deleteSlot(slot: AvailabilitySlot) = runAction {
        repo.deleteAvailabilitySlot(slot.doctorId, slot.id).getOrThrow()
        message.value = "Slot removed."
    }
}

@Composable
fun DoctorDiscoveryScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    var searchText by remember { mutableStateOf("") }
    var specializationText by remember { mutableStateOf("") }
    var availableOnly by remember { mutableStateOf(false) }
    MainScaffold(title = "Find care", subtitle = "Verified doctors", currentRoute = "care", navController = navController,
        isDoctor = state.profile?.isDoctor() == true) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LabelledField(value = searchText, onValueChange = { searchText = it; vm.onSearch(it) },
                label = "Search by name or specialization")
            LabelledField(value = specializationText,
                onValueChange = { specializationText = it; vm.onSpecialization(it) },
                label = "Specialization (optional)")
            SecondaryButton(if (availableOnly) "Available only ✓" else "Show available only", {
                availableOnly = !availableOnly
                vm.onAvailableOnly(availableOnly)
            })
            state.error?.let { ErrorBox(it) }
            if (state.doctors.isEmpty()) EmptyState("No verified doctors match your search.")
            else state.doctors.forEach { doctor ->
                DoctorCard(doctor) { vm.setDoctor(doctor.uid); navController.navigate("doctor/${doctor.uid}") }
            }
        }
    }
}

@Composable
private fun DoctorCard(doctor: Doctor, onClick: () -> Unit) {
    androidx.compose.material3.Card(onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(doctor.name)
            Column(Modifier.weight(1f)) {
                Text(doctor.name, style = MaterialTheme.typography.titleMedium)
                Text(doctor.specialization, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                Text(listOfNotNull(doctor.city.takeIf { it.isNotBlank() }, doctor.clinicName.takeIf { it.isNotBlank() }).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("★ ${doctor.rating}", style = MaterialTheme.typography.bodySmall)
                Text(if (doctor.fee > 0) "${doctor.fee} KSh" else "Free", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun DoctorDetailScreen(navController: NavController, repo: TeleHealthRepository, doctorId: String) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    var selectedSlot by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val doctor = state.doctors.firstOrNull { it.uid == doctorId }

    LaunchedEffect(doctorId) { vm.setDoctor(doctorId) }
    MainScaffold(title = "Doctor profile", subtitle = doctor?.specialization, currentRoute = "care",
        navController = navController, isDoctor = state.profile?.isDoctor() == true) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (doctor == null) LoadingBox("Loading doctor profile…")
            else {
                SectionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(doctor.name)
                        Column {
                            Text(doctor.name, style = MaterialTheme.typography.titleLarge)
                            Text(doctor.qualifications.ifBlank { "Qualifications not provided" },
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(doctor.bio.ifBlank { "No biography provided yet." }, style = MaterialTheme.typography.bodyMedium)
                    InfoRow(Icons.Filled.Person, "Consultation fee", if (doctor.fee > 0) "${doctor.fee} KSh" else "No fee set")
                }
                SectionCard(title = "Available slots") {
                    val openSlots = availability.filter { it.available && it.startAt > System.currentTimeMillis() }
                    if (openSlots.isEmpty()) EmptyState("This doctor has no open slots yet.")
                    else LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(openSlots, key = { it.id }) { slot ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("${formatDateTime(slot.startAt)} – ${formatTime(slot.endAt)}",
                                    style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { selectedSlot = slot.id }) {
                                    Text(if (selectedSlot == slot.id) "Selected" else "Select")
                                }
                            }
                        }
                    }
                }
                LabelledField(reason, { reason = it }, "Reason for visit (optional)", maxLines = 3, singleLine = false)
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                state.error?.let { ErrorBox(it) }
                PrimaryButton("Book appointment", { selectedSlot?.let { vm.book(doctorId, it, reason) } },
                    enabled = selectedSlot != null && !state.busy)
                SecondaryButton("Message doctor", {
                    scope.launch {
                        repo.startConversation(doctorId).onSuccess { navController.navigate("chat/$it") }
                    }
                })
                SecondaryButton("Grant records access", { vm.grantRecordAccess(doctorId) }, enabled = !state.busy)
            }
        }
    }
}

@Composable
fun AppointmentsScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    var rescheduleId by remember { mutableStateOf<String?>(null) }
    var cancelId by remember { mutableStateOf<String?>(null) }
    var cancelReason by remember { mutableStateOf("") }

    MainScaffold(title = "Appointments", subtitle = "Your consultation history", currentRoute = "care",
        navController = navController, isDoctor = state.profile?.isDoctor() == true) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            state.error?.let { ErrorBox(it) }
            if (state.appointments.isEmpty()) EmptyState("No appointments yet.", "Find a doctor") { navController.navigate("care") }
            else state.appointments.forEach { appointment ->
                SectionCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (state.profile?.isDoctor() == true) appointment.patientName else appointment.doctorName,
                            style = MaterialTheme.typography.titleMedium)
                        StatusChip(appointment.status.replaceFirstChar { it.uppercase() }, when (appointment.status) {
                            Config.APPOINTMENT_CONFIRMED -> Green
                            Config.APPOINTMENT_CANCELLED -> Coral
                            Config.APPOINTMENT_COMPLETED -> Amber
                            else -> Amber
                        })
                    }
                    Text(formatDateTime(appointment.startAt))
                    if (appointment.reason.isNotBlank()) Text(appointment.reason, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.profile?.isDoctor() == true && appointment.status == Config.APPOINTMENT_REQUESTED) {
                            TextButton(onClick = { vm.confirm(appointment.id) }) { Text("Confirm") }
                        }
                        if (appointment.status == Config.APPOINTMENT_CONFIRMED &&
                            appointment.startAt <= System.currentTimeMillis() + 15 * 60 * 1000 &&
                            appointment.startAt >= System.currentTimeMillis() - 12 * 60 * 60 * 1000) {
                            TextButton(onClick = { navController.navigate("video/${appointment.id}") }) {
                                Icon(Icons.Filled.VideoCall, contentDescription = null); Text("Join")
                            }
                        }
                        if (!Config.isTerminalAppointmentStatus(appointment.status)) {
                            TextButton(onClick = {
                                vm.setDoctor(appointment.doctorId)
                                rescheduleId = appointment.id
                            }) { Text("Reschedule") }
                            TextButton(onClick = { cancelId = appointment.id }) {
                                Icon(Icons.Filled.Cancel, contentDescription = null); Text("Cancel")
                            }
                        }
                        if (state.profile?.isDoctor() == true && appointment.status == Config.APPOINTMENT_CONFIRMED) {
                            TextButton(onClick = { vm.complete(appointment.id) }) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null); Text("Complete")
                            }
                        }
                    }
                    if (rescheduleId == appointment.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Choose a new slot", style = MaterialTheme.typography.bodySmall)
                            availability.filter { it.available && it.startAt > System.currentTimeMillis() }
                                .take(8).forEach { slot ->
                                    TextButton(onClick = {
                                        vm.reschedule(appointment.id, slot.id)
                                        rescheduleId = null
                                    }) { Text(formatDateTime(slot.startAt)) }
                                }
                        }
                    }
                }
            }
        }
    }

    if (cancelId != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { cancelId = null },
            title = { Text("Cancel appointment?") },
            text = {
                Column {
                    Text("The slot will be released. This cannot be undone.")
                    LabelledField(cancelReason, { cancelReason = it }, "Reason (optional)")
                }
            },
            confirmButton = { TextButton(onClick = { vm.cancel(cancelId!!, cancelReason); cancelId = null; cancelReason = "" }) {
                Text("Cancel appointment", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(onClick = { cancelId = null }) { Text("Keep appointment") } }
        )
    }
}

@Composable
fun AvailabilityScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }

    LaunchedEffect(state.profile?.uid) { state.profile?.uid?.let { vm.setDoctor(it) } }
    MainScaffold(title = "Manage availability", subtitle = "Doctor workspace", currentRoute = "availability",
        navController = navController, isDoctor = true) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.profile?.verified != true) {
                SectionCard { Text("Your doctor account is pending verification. Availability can be added after verification.",
                    style = MaterialTheme.typography.bodyMedium) }
            }
            SectionCard(title = "Add a slot") {
                LabelledField(start, { start = it }, "Start (yyyy-MM-dd HH:mm)", keyboardType = KeyboardType.Text)
                LabelledField(end, { end = it }, "End (yyyy-MM-dd HH:mm)", keyboardType = KeyboardType.Text)
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                state.error?.let { ErrorBox(it) }
                PrimaryButton("Add slot", { vm.addSlot(start, end); start = ""; end = "" }, enabled = !state.busy)
            }
            SectionCard(title = "Your slots") {
                if (availability.isEmpty()) EmptyState("No slots added yet.")
                else availability.forEach { slot ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(formatDateTime(slot.startAt), style = MaterialTheme.typography.bodyMedium)
                            Text(if (slot.available) "Available" else "Booked", style = MaterialTheme.typography.bodySmall)
                        }
                        if (slot.appointmentId.isNullOrBlank()) TextButton(onClick = { vm.deleteSlot(slot) }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

