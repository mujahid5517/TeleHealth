package com.jetbase.telehealth.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import com.jetbase.telehealth.data.formatDate
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.formatTime
import com.jetbase.telehealth.data.isDoctor
import com.jetbase.telehealth.data.parseDateTimeInput
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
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

    val selectedDoctor: StateFlow<Doctor?> = selectedDoctorId.flatMapLatest { id ->
        if (id.isNullOrBlank()) flowOf(null) else repo.observeDoctor(id)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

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
            profile.collect { it?.takeIf { p -> p.isDoctor() }?.let { setDoctor(it.uid) } }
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

    fun book(doctorId: String, slotId: String, reason: String, onBooked: (Appointment) -> Unit = {}) = runAction {
        val appointment = repo.bookAppointment(doctorId, slotId, reason).getOrThrow()
        message.value = "Appointment requested with ${appointment.doctorName}."
        onBooked(appointment)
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
        val start = parseDateTimeInput(startText)
            ?: throw IllegalArgumentException("Use yyyy-MM-dd HH:mm for the start time.")
        val end = parseDateTimeInput(endText)
            ?: throw IllegalArgumentException("Use yyyy-MM-dd HH:mm for the end time.")
        val uid = repo.currentUid() ?: throw IllegalStateException("You must be signed in.")
        repo.addAvailabilitySlot(AvailabilitySlot(doctorId = uid, startAt = start, endAt = end)).getOrThrow()
        message.value = "Availability slot added."
    }

    fun deleteSlot(slot: AvailabilitySlot) = runAction {
        repo.deleteAvailabilitySlot(slot.doctorId, slot.id).getOrThrow()
        message.value = "Slot removed."
    }
}

private val DEFAULT_SPECIALIZATIONS = listOf(
    "General Practice",
    "Cardiology",
    "Pediatrics",
    "Dermatology",
    "Psychiatry",
    "Gynecology"
)

@Composable
fun DoctorDiscoveryScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors
    var searchText by remember { mutableStateOf("") }
    var selectedSpec by remember { mutableStateOf("") }
    var availableOnly by remember { mutableStateOf(false) }

    val categories = remember(state.doctors) {
        val dynamic = state.doctors.map { it.specialization.trim() }.filter { it.isNotBlank() }
        (DEFAULT_SPECIALIZATIONS + dynamic).distinctBy { it.lowercase() }
    }
    val featuredDoctors = remember(state.doctors) {
        state.doctors
            .sortedWith(compareByDescending<Doctor> { it.availableSlots > 0 }.thenByDescending { it.rating })
            .take(5)
    }

    TeleHealthScaffold(
        title = "Find a Doctor",
        subtitle = "Verified clinicians & specialists",
        currentRoute = "care",
        navController = navController,
        actions = {
            if (state.profile?.isDoctor() == true) {
                TextButton(onClick = { navController.navigate("availability") }) {
                    Text("My Slots")
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = padding.calculateBottomPadding() + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                TeleHealthSearchBar(
                    query = searchText,
                    onQueryChange = {
                        searchText = it
                        vm.onSearch(it)
                    },
                    placeholder = "Search doctor name, clinic, or city…"
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TeleHealthFilterChip(
                            label = "All Specialists",
                            selected = selectedSpec.isBlank(),
                            onClick = {
                                selectedSpec = ""
                                vm.onSpecialization("")
                            }
                        )
                        categories.forEach { spec ->
                            TeleHealthFilterChip(
                                label = spec,
                                selected = selectedSpec.equals(spec, ignoreCase = true),
                                onClick = {
                                    selectedSpec = if (selectedSpec.equals(spec, ignoreCase = true)) "" else spec
                                    vm.onSpecialization(selectedSpec)
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TeleHealthFilterChip(
                            label = "Available now",
                            selected = availableOnly,
                            onClick = {
                                availableOnly = !availableOnly
                                vm.onAvailableOnly(availableOnly)
                            },
                            leadingIcon = Icons.Rounded.EventAvailable
                        )
                        Text(
                            text = "${state.doctors.size} doctor${if (state.doctors.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            state.error?.let { err ->
                item { ErrorState(err, onRetry = { vm.clearMessage() }) }
            }

            if (searchText.isBlank() && selectedSpec.isBlank() && !availableOnly && featuredDoctors.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(
                            title = "Featured Specialists",
                            subtitle = "Top-rated & verified doctors"
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(featuredDoctors, key = { "featured_${it.uid}" }) { doctor ->
                                FeaturedDoctorCard(
                                    doctor = doctor,
                                    onClick = {
                                        vm.setDoctor(doctor.uid)
                                        navController.navigate("doctor/${doctor.uid}")
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = if (selectedSpec.isBlank()) "All Doctors" else selectedSpec,
                    subtitle = "Tap any profile to view schedule and book"
                )
            }

            if (state.doctors.isEmpty()) {
                item {
                    SectionCard {
                        EmptyState(
                            title = "No matching doctors",
                            message = "Try adjusting your search or clearing the specialization filter.",
                            actionLabel = if (searchText.isNotBlank() || selectedSpec.isNotBlank() || availableOnly) "Reset filters" else null,
                            onAction = {
                                searchText = ""; selectedSpec = ""; availableOnly = false
                                vm.onSearch(""); vm.onSpecialization(""); vm.onAvailableOnly(false)
                            },
                            icon = Icons.Rounded.MedicalServices
                        )
                    }
                }
            } else {
                items(state.doctors, key = { it.uid }) { doctor ->
                    DoctorCard(
                        doctor = doctor,
                        onViewProfile = {
                            vm.setDoctor(doctor.uid)
                            navController.navigate("doctor/${doctor.uid}")
                        },
                        onBook = {
                            vm.setDoctor(doctor.uid)
                            navController.navigate("doctor/${doctor.uid}")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FeaturedDoctorCard(doctor: Doctor, onClick: () -> Unit) {
    val tokens = TeleHealthThemeTokens.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
        modifier = Modifier.width(210.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                ProfileAvatar(name = doctor.name, size = 48.dp, verified = doctor.verified)
                if (doctor.rating > 0.0) {
                    StatusBadge(
                        text = "★ %.1f".format(doctor.rating),
                        color = tokens.warning,
                        showDot = false
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = doctor.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = doctor.specialization.ifBlank { "General Practice" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (doctor.fee > 0) "KSh ${doctor.fee}" else "Free",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (doctor.availableSlots > 0) "${doctor.availableSlots} open" else "Schedule",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (doctor.availableSlots > 0) tokens.success else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun DoctorDetailScreen(navController: NavController, repo: TeleHealthRepository, doctorId: String) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val observedDoctor by vm.selectedDoctor.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors
    var selectedSlot by remember { mutableStateOf<String?>(null) }
    var reason by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val doctor = observedDoctor ?: state.doctors.firstOrNull { it.uid == doctorId }

    LaunchedEffect(doctorId) { vm.setDoctor(doctorId) }

    TeleHealthScaffold(
        title = "Doctor Profile",
        subtitle = doctor?.specialization?.ifBlank { "Verified clinician" },
        currentRoute = "doctor",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() }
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
            if (doctor == null) {
                LoadingIndicator("Loading doctor profile…")
            } else {
                // Hero Profile Card
                SectionCard {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileAvatar(name = doctor.name, size = 72.dp, verified = doctor.verified)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(doctor.name, style = MaterialTheme.typography.titleLarge)
                            Text(
                                doctor.specialization.ifBlank { "General Practice" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (doctor.verified) {
                                    StatusBadge("Verified", tokens.success)
                                }
                                if (doctor.rating > 0.0) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(Icons.Rounded.Star, contentDescription = null, tint = tokens.warning, modifier = Modifier.size(16.dp))
                                        Text(
                                            "${"%.1f".format(doctor.rating)}${if (doctor.reviewCount > 0) " (${doctor.reviewCount})" else ""}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        InfoRow(
                            icon = Icons.Rounded.Verified,
                            label = "Qualifications & Experience",
                            value = doctor.qualifications.ifBlank { "Verified clinical credentials" }
                        )
                        InfoRow(
                            icon = Icons.Rounded.LocalHospital,
                            label = "Clinic & Location",
                            value = listOfNotNull(
                                doctor.clinicName.takeIf { it.isNotBlank() },
                                doctor.city.takeIf { it.isNotBlank() }
                            ).joinToString(" • ").ifBlank { "TeleHealth Virtual Practice" }
                        )
                        InfoRow(
                            icon = Icons.Rounded.Payments,
                            label = "Consultation Fee",
                            value = if (doctor.fee > 0) "KSh ${doctor.fee}" else "No fee set",
                            tint = tokens.success
                        )
                    }
                }

                if (doctor.bio.isNotBlank()) {
                    SectionCard(title = "About") {
                        Text(
                            text = doctor.bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Slot Selection
                val openSlots = availability.filter { it.available && it.startAt > System.currentTimeMillis() }
                SectionCard(
                    title = "Available Time Slots",
                    subtitle = "${openSlots.size} open appointment window${if (openSlots.size == 1) "" else "s"}"
                ) {
                    if (openSlots.isEmpty()) {
                        EmptyState(
                            title = "No open slots",
                            message = "This doctor has no open slots right now. Check back later or send a message.",
                            icon = Icons.Rounded.Schedule
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            openSlots.forEach { slot ->
                                val isSelected = selectedSlot == slot.id
                                Surface(
                                    onClick = { selectedSlot = slot.id },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) tokens.primarySoft else tokens.surfaceSecondary,
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Schedule,
                                                contentDescription = null,
                                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = formatDate(slot.startAt),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "${formatTime(slot.startAt)} – ${formatTime(slot.endAt)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Text(
                                                text = "Select",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Booking Details & Actions
                SectionCard(title = "Consultation Details") {
                    CustomTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = "Reason for visit (optional)",
                        placeholder = "Describe symptoms or questions for the doctor…",
                        maxLines = 3,
                        singleLine = false
                    )

                    state.message?.let { msg ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = tokens.successContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                color = tokens.success,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    state.error?.let { ErrorState(it) }

                    PrimaryButton(
                        text = if (selectedSlot != null) "Book Appointment" else "Select a Time Slot to Book",
                        onClick = { selectedSlot?.let { slot ->
                            vm.book(doctorId, slot, reason) { appointment ->
                                navController.navigate("appointment-confirmation/${appointment.id}")
                            }
                        } },
                        enabled = selectedSlot != null,
                        loading = state.busy,
                        icon = Icons.Rounded.CalendarMonth
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SecondaryButton(
                            text = "Message",
                            onClick = {
                                scope.launch {
                                    repo.startConversation(doctorId).onSuccess { navController.navigate("chat/$it") }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            icon = Icons.AutoMirrored.Rounded.Chat
                        )
                        SecondaryButton(
                            text = "Share Records",
                            onClick = { vm.grantRecordAccess(doctorId) },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.Shield
                        )
                    }
                }
            }
        }
    }
}

private enum class AppointmentFilter(val label: String) {
    UPCOMING("Upcoming"),
    PENDING("Pending"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentsScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableStateOf(AppointmentFilter.UPCOMING) }
    var detailAppointment by remember { mutableStateOf<Appointment?>(null) }
    var rescheduleAppointment by remember { mutableStateOf<Appointment?>(null) }
    var cancelId by remember { mutableStateOf<String?>(null) }
    var cancelReason by remember { mutableStateOf("") }

    val isDoctor = state.profile?.isDoctor() == true

    val upcomingList = state.appointments.filter { it.status == Config.APPOINTMENT_CONFIRMED }
    val pendingList = state.appointments.filter { it.status == Config.APPOINTMENT_REQUESTED }
    val completedList = state.appointments.filter { it.status == Config.APPOINTMENT_COMPLETED }
    val cancelledList = state.appointments.filter { it.status == Config.APPOINTMENT_CANCELLED }

    val visibleList = when (selectedTab) {
        AppointmentFilter.UPCOMING -> upcomingList
        AppointmentFilter.PENDING -> pendingList
        AppointmentFilter.COMPLETED -> completedList
        AppointmentFilter.CANCELLED -> cancelledList
    }

    TeleHealthScaffold(
        title = "Appointments",
        subtitle = if (isDoctor) "Manage patient consultations" else "Your consultations & schedule",
        currentRoute = "appointments",
        navController = navController,
        actions = {
            if (isDoctor) {
                TextButton(onClick = { navController.navigate("availability") }) {
                    Text("Slots")
                }
            } else {
                IconButton(onClick = { navController.navigate("care") }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Book appointment")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            // Segmented Filter Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val counts = mapOf(
                    AppointmentFilter.UPCOMING to upcomingList.size,
                    AppointmentFilter.PENDING to pendingList.size,
                    AppointmentFilter.COMPLETED to completedList.size,
                    AppointmentFilter.CANCELLED to cancelledList.size
                )
                AppointmentFilter.entries.forEach { tab ->
                    val count = counts[tab] ?: 0
                    TeleHealthFilterChip(
                        label = if (count > 0) "${tab.label} ($count)" else tab.label,
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = padding.calculateBottomPadding() + 20.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                state.message?.let { msg ->
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.successContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                color = tokens.success,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
                state.error?.let { err ->
                    item { ErrorState(err, onRetry = { vm.clearMessage() }) }
                }

                if (visibleList.isEmpty()) {
                    item {
                        SectionCard {
                            EmptyState(
                                title = "No ${selectedTab.label.lowercase()} appointments",
                                message = when (selectedTab) {
                                    AppointmentFilter.UPCOMING -> "Confirmed consultations will appear here with quick join links."
                                    AppointmentFilter.PENDING -> "Booking requests waiting for doctor confirmation appear here."
                                    AppointmentFilter.COMPLETED -> "Past completed consultations will be archived here."
                                    AppointmentFilter.CANCELLED -> "Cancelled appointments will show here."
                                },
                                actionLabel = if (!isDoctor && (selectedTab == AppointmentFilter.UPCOMING || selectedTab == AppointmentFilter.PENDING)) {
                                    "Find a Doctor"
                                } else null,
                                onAction = { navController.navigate("care") },
                                icon = Icons.Rounded.CalendarMonth
                            )
                        }
                    }
                } else {
                    items(visibleList, key = { it.id }) { appointment ->
                        val isTerminal = Config.isTerminalAppointmentStatus(appointment.status)
                        AppointmentCard(
                            appointment = appointment,
                            isDoctorUser = isDoctor,
                            onViewDetails = {
                                detailAppointment = null
                                navController.navigate("appointment/${appointment.id}")
                            },
                            onJoinCall = { navController.navigate("video/${appointment.id}") },
                            onConfirm = if (isDoctor && appointment.status == Config.APPOINTMENT_REQUESTED) {
                                { vm.confirm(appointment.id) }
                            } else null,
                            onReschedule = if (!isTerminal) {
                                {
                                    vm.setDoctor(appointment.doctorId)
                                    rescheduleAppointment = appointment
                                }
                            } else null,
                            onCancel = if (!isTerminal) {
                                { cancelId = appointment.id }
                            } else null,
                            onComplete = if (isDoctor && appointment.status == Config.APPOINTMENT_CONFIRMED) {
                                { vm.complete(appointment.id) }
                            } else null
                        )
                    }
                }
            }
        }
    }

    // Appointment Details Modal Sheet
    detailAppointment?.let { appointment ->
        ModalBottomSheet(
            onDismissRequest = { detailAppointment = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Consultation Details", style = MaterialTheme.typography.titleLarge)
                    StatusBadge(
                        text = appointment.status.replaceFirstChar { it.uppercase() },
                        color = when (appointment.status) {
                            Config.APPOINTMENT_CONFIRMED -> tokens.success
                            Config.APPOINTMENT_CANCELLED -> tokens.error
                            Config.APPOINTMENT_COMPLETED -> MaterialTheme.colorScheme.secondary
                            else -> tokens.warning
                        }
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoRow(
                    icon = Icons.Rounded.MedicalServices,
                    label = if (isDoctor) "Patient" else "Doctor",
                    value = if (isDoctor) appointment.patientName else appointment.doctorName
                )
                InfoRow(
                    icon = Icons.Rounded.Schedule,
                    label = "Scheduled Time",
                    value = "${formatDateTime(appointment.startAt)}${if (appointment.endAt > 0) " – ${formatTime(appointment.endAt)}" else ""}"
                )
                InfoRow(
                    icon = Icons.Rounded.Videocam,
                    label = "Consultation Type",
                    value = "Secure Jitsi Video Consultation"
                )
                if (appointment.fee > 0) {
                    InfoRow(
                        icon = Icons.Rounded.Payments,
                        label = "Consultation Fee",
                        value = "KSh ${appointment.fee}",
                        tint = tokens.success
                    )
                }
                if (appointment.reason.isNotBlank()) {
                    InfoRow(
                        icon = Icons.Rounded.CalendarMonth,
                        label = "Reason for Visit",
                        value = appointment.reason
                    )
                }
                val targetChatUser = if (isDoctor) appointment.patientId else appointment.doctorId
                SecondaryButton(
                    text = if (isDoctor) "Message Patient" else "Message Doctor",
                    onClick = {
                        detailAppointment = null
                        scope.launch {
                            repo.startConversation(targetChatUser).onSuccess { navController.navigate("chat/$it") }
                        }
                    },
                    icon = Icons.AutoMirrored.Rounded.Chat
                )
                if (appointment.status == Config.APPOINTMENT_CONFIRMED) {
                    PrimaryButton(
                        text = "Open Video Room",
                        onClick = {
                            detailAppointment = null
                            navController.navigate("video/${appointment.id}")
                        },
                        icon = Icons.Rounded.Videocam
                    )
                }
            }
        }
    }

    // Reschedule Bottom Sheet
    rescheduleAppointment?.let { appointment ->
        ModalBottomSheet(
            onDismissRequest = { rescheduleAppointment = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Reschedule Appointment", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Choose a new available slot with ${appointment.doctorName}.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val openSlots = availability.filter { it.available && it.startAt > System.currentTimeMillis() }
                if (openSlots.isEmpty()) {
                    EmptyState("No alternative slots are currently available.", icon = Icons.Rounded.Schedule)
                } else {
                    openSlots.take(10).forEach { slot ->
                        Surface(
                            onClick = {
                                vm.reschedule(appointment.id, slot.id)
                                rescheduleAppointment = null
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.surfaceSecondary,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${formatDateTime(slot.startAt)} – ${formatTime(slot.endAt)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "Select",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Cancel Confirmation Dialog
    if (cancelId != null) {
        AlertDialog(
            onDismissRequest = { cancelId = null },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Cancel appointment?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "The time slot will be released back to the doctor's schedule. This action cannot be undone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    CustomTextField(
                        value = cancelReason,
                        onValueChange = { cancelReason = it },
                        label = "Cancellation reason (optional)",
                        maxLines = 2,
                        singleLine = false
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.cancel(cancelId!!, cancelReason)
                        cancelId = null
                        cancelReason = ""
                    }
                ) {
                    Text("Cancel appointment", color = tokens.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { cancelId = null }) { Text("Keep appointment") }
            }
        )
    }
}

@Composable
fun AvailabilityScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: CareViewModel = viewModel(factory = AppViewModelFactory { CareViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val availability by vm.availability.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }

    LaunchedEffect(state.profile?.uid) { state.profile?.uid?.let { vm.setDoctor(it) } }

    TeleHealthScaffold(
        title = "Manage Availability",
        subtitle = "Doctor schedule & consultation slots",
        currentRoute = "availability",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.profile?.verified != true) {
                SectionCard(containerColor = tokens.warningContainer) {
                    Text(
                        "Pending Verification",
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.warning,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Your doctor account is awaiting administrator verification. Availability slots can be published once verified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            SectionCard(
                title = "Publish New Slot",
                subtitle = "Format: yyyy-MM-dd HH:mm (24-hour)"
            ) {
                CustomTextField(
                    value = start,
                    onValueChange = { start = it },
                    label = "Start time",
                    placeholder = "2026-12-01 09:00",
                    leadingIcon = Icons.Rounded.Schedule,
                    keyboardType = KeyboardType.Text
                )
                CustomTextField(
                    value = end,
                    onValueChange = { end = it },
                    label = "End time",
                    placeholder = "2026-12-01 09:30",
                    leadingIcon = Icons.Rounded.Schedule,
                    keyboardType = KeyboardType.Text
                )
                state.message?.let {
                    Text(it, color = tokens.success, style = MaterialTheme.typography.bodyMedium)
                }
                state.error?.let { ErrorState(it) }
                PrimaryButton(
                    text = "Add Availability Slot",
                    onClick = {
                        vm.addSlot(start, end)
                        start = ""
                        end = ""
                    },
                    enabled = start.isNotBlank() && end.isNotBlank(),
                    loading = state.busy,
                    icon = Icons.Rounded.Add
                )
            }

            SectionCard(
                title = "Your Schedule",
                subtitle = "${availability.size} slot${if (availability.size == 1) "" else "s"} configured"
            ) {
                if (availability.isEmpty()) {
                    EmptyState("No slots added yet.", icon = Icons.Rounded.CalendarMonth)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        availability.forEach { slot ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = tokens.surfaceSecondary,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = "${formatDateTime(slot.startAt)} – ${formatTime(slot.endAt)}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        StatusBadge(
                                            text = if (slot.available) "Open" else "Booked",
                                            color = if (slot.available) tokens.success else MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    if (slot.appointmentId.isNullOrBlank()) {
                                        IconButton(onClick = { vm.deleteSlot(slot) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Remove slot",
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
    }
}
