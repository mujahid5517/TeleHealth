package com.jetbase.telehealth.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.AppNotification
import com.jetbase.telehealth.data.Appointment
import com.jetbase.telehealth.data.Clinic
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.Medication
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.VitalReading
import com.jetbase.telehealth.data.displayName
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.isDoctor
import com.jetbase.telehealth.services.Geofencing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val profile: UserProfile? = null,
    val appointments: List<Appointment> = emptyList(),
    val medications: List<Medication> = emptyList(),
    val vitals: List<VitalReading> = emptyList(),
    val notifications: List<AppNotification> = emptyList(),
    val loading: Boolean = true
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    private val nearby = MutableStateFlow<List<Clinic>>(emptyList())
    private val retryCount = MutableStateFlow(0)
    val clinics: StateFlow<List<Clinic>> = nearby

    val state: StateFlow<HomeUiState> = retryCount.flatMapLatest {
        combine(
            repo.observeMyProfile(), repo.observeAppointments(), repo.observeMedications(),
            repo.observeVitalReadings(null), repo.observeNotifications()
        ) { profile, appointments, medications, vitals, notifications ->
            HomeUiState(profile, appointments, medications, vitals, notifications, false)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    /** Recreate the Firestore listeners after a permission/network error. */
    fun retry() {
        repo.clearDataIssue()
        retryCount.value++
    }

    fun loadNearby(latitude: Double, longitude: Double) {
        viewModelScope.launch {
            repo.observeClinics(null, latitude, longitude).collect { nearby.value = it }
        }
    }
}

@Composable
fun HomeScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: HomeViewModel = viewModel(factory = AppViewModelFactory { HomeViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val clinics by vm.clinics.collectAsStateWithLifecycle()
    val dataIssue by repo.dataIssues().collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val geofencing = remember { Geofencing(context) }
    var locationMessage by remember { mutableStateOf<String?>(null) }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch { loadLocation(geofencing, vm, onError = { locationMessage = it }) }
        } else {
            locationMessage = "Location access is off. Nearby facilities are unavailable."
        }
    }

    LaunchedEffect(Unit) {
        if (geofencing.hasFineLocation()) loadLocation(geofencing, vm, onError = { locationMessage = it })
        else locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val profile = state.profile
    val upcoming = state.appointments.filter {
        it.startAt > System.currentTimeMillis() && it.status !in setOf(Config.APPOINTMENT_CANCELLED, Config.APPOINTMENT_COMPLETED)
    }.take(3)
    val latestHeartRate = state.vitals.firstOrNull { it.type == Config.VITAL_HEART_RATE && it.heartRate != null }
    val latestBp = state.vitals.firstOrNull { it.type == Config.VITAL_BLOOD_PRESSURE && it.systolic != null }
    val unread = state.notifications.count { !it.read }

    MainScaffold(
        title = "Hello, ${profile?.displayName()?.substringBefore(" ") ?: "there"} 👋",
        subtitle = if (profile?.isDoctor() == true) "Doctor workspace" else "Your health at a glance",
        currentRoute = "home", navController = navController, isDoctor = profile?.isDoctor() == true,
        actions = {
            IconButton(onClick = { navController.navigate("notifications") }) {
                Icon(Icons.Filled.Notifications, contentDescription = "Notifications")
                if (unread > 0) Text(unread.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {

            if (state.loading) LoadingBox()
            dataIssue?.let { ErrorBox(it, onRetry = { vm.retry() }) }

            SectionCard(title = "Next appointments", trailing = {
                TextButton(onClick = { navController.navigate("appointments") }) { Text("View all") }
            }) {
                if (upcoming.isEmpty()) EmptyState("No upcoming appointments yet.", "Find a doctor") { navController.navigate("care") }
                else upcoming.forEach { appointment ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(appointment.doctorName, style = MaterialTheme.typography.titleMedium)
                            Text(formatDateTime(appointment.startAt), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusChip(appointment.status.replaceFirstChar { it.uppercase() },
                            if (appointment.status == Config.APPOINTMENT_CONFIRMED) com.jetbase.telehealth.ui.theme.Green
                            else com.jetbase.telehealth.ui.theme.Amber)
                    }
                }
            }

            SectionCard(title = "Quick actions") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAction(Icons.Filled.PersonSearch, "Find care") { navController.navigate("care") }
                    QuickAction(Icons.AutoMirrored.Filled.Chat, "Messages") { navController.navigate("messages") }
                    QuickAction(Icons.Filled.Medication, "Medicines") { navController.navigate("medications") }
                    QuickAction(Icons.Filled.Favorite, "Vitals") { navController.navigate("vitals") }
                    QuickAction(Icons.Filled.HealthAndSafety, "Symptoms") { navController.navigate("symptoms") }
                    QuickAction(Icons.Filled.LocalPharmacy, "Nearby") { navController.navigate("locator") }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionCard(title = "Latest vitals", modifier = Modifier.weight(1f)) {
                    InfoRow(Icons.Filled.Favorite, "Heart rate",
                        latestHeartRate?.heartRate?.let { "$it bpm" } ?: "No reading yet")
                    InfoRow(Icons.Filled.HealthAndSafety, "Blood pressure",
                        latestBp?.let { "${it.systolic}/${it.diastolic} mmHg" } ?: "No reading yet")
                }
                SectionCard(title = "Medicine reminders", modifier = Modifier.weight(1f)) {
                    val activeMeds = state.medications.filter { it.enabled }.take(2)
                    if (activeMeds.isEmpty()) Text("No active reminders.", style = MaterialTheme.typography.bodySmall)
                    else activeMeds.forEach { Text("${it.name} • ${it.dosage}", style = MaterialTheme.typography.bodyMedium) }
                }
            }

            SectionCard(title = "Nearby facilities", trailing = {
                TextButton(onClick = { navController.navigate("locator") }) { Text("Map") }
            }) {
                locationMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                if (clinics.isEmpty()) EmptyState("No facilities found. Upload a clinic list in Firestore to see results.")
                else clinics.take(3).forEach { clinic ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(clinic.name, style = MaterialTheme.typography.bodyLarge)
                            Text(clinic.type.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(clinic.distanceKm?.let { "%.1f km".format(it) } ?: "—")
                    }
                }
            }

            androidx.compose.material3.Button(
                onClick = { navController.navigate("sos") },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error, contentColor = androidx.compose.ui.graphics.Color.White
                )
            ) {
                Icon(Icons.Filled.Sos, contentDescription = null)
                androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                Text("Emergency SOS")
            }
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    androidx.compose.material3.Surface(
        onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.padding(2.dp)
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

private suspend fun loadLocation(
    geofencing: Geofencing, vm: HomeViewModel, onError: (String) -> Unit
) {
    val location = try {
        geofencing.currentLocation()
    } catch (e: SecurityException) {
        onError("Location permission is required.")
        null
    }
    if (location != null) vm.loadNearby(location.latitude, location.longitude)
    else onError("GPS location is unavailable right now.")
}

