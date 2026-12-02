package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.Medication
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.VitalReading
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.isDoctor
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HealthHubUiState(
    val profile: UserProfile? = null,
    val vitals: List<VitalReading> = emptyList(),
    val medications: List<Medication> = emptyList(),
    val loading: Boolean = true
)

class HealthHubViewModel(repo: TeleHealthRepository) : ViewModel() {
    val state: StateFlow<HealthHubUiState> = combine(
        repo.observeMyProfile(),
        repo.observeVitalReadings(null),
        repo.observeMedications()
    ) { profile, vitals, meds ->
        HealthHubUiState(profile, vitals, meds, false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HealthHubUiState())
}

@Composable
fun HealthScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: HealthHubViewModel = viewModel(factory = AppViewModelFactory { HealthHubViewModel(repo) })
    val state by vm.state.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors
    val isDoctor = state.profile?.isDoctor() == true

    val latestHr = state.vitals.firstOrNull { it.type == Config.VITAL_HEART_RATE && it.heartRate != null }
    val latestBp = state.vitals.firstOrNull { it.type == Config.VITAL_BLOOD_PRESSURE && it.systolic != null }
    val activeMeds = state.medications.filter { it.enabled }

    TeleHealthScaffold(
        title = "Health Center",
        subtitle = "Vitals, records, medications & tools",
        currentRoute = "health",
        navController = navController
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 20.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (!isDoctor) {
                SectionHeader(
                    title = "Latest Vitals",
                    actionLabel = "Open Vitals",
                    onAction = { navController.navigate("vitals") }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HealthMetricCard(
                        title = "Heart Rate",
                        value = latestHr?.heartRate?.toString() ?: "—",
                        unit = if (latestHr?.heartRate != null) "bpm" else "",
                        icon = Icons.Rounded.Favorite,
                        accentColor = tokens.error,
                        subtitle = latestHr?.let { formatDateTime(it.recordedAt, withTime = false) } ?: "Tap to log",
                        modifier = Modifier.weight(1f),
                        onClick = { navController.navigate("vitals") }
                    )
                    HealthMetricCard(
                        title = "Blood Pressure",
                        value = latestBp?.let { "${it.systolic}/${it.diastolic}" } ?: "—",
                        unit = if (latestBp != null) "mmHg" else "",
                        icon = Icons.Rounded.MonitorHeart,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        subtitle = latestBp?.let { formatDateTime(it.recordedAt, withTime = false) } ?: "Tap to log",
                        modifier = Modifier.weight(1f),
                        onClick = { navController.navigate("vitals") }
                    )
                }

                SectionCard(
                    title = "Today's Medications",
                    subtitle = "${activeMeds.size} active schedule${if (activeMeds.size == 1) "" else "s"}",
                    trailing = {
                        StatusBadge(
                            text = if (activeMeds.isEmpty()) "None" else "Active",
                            color = if (activeMeds.isEmpty()) tokens.textSecondary else tokens.success
                        )
                    },
                    onClick = { navController.navigate("medications") }
                ) {
                    if (activeMeds.isEmpty()) {
                        Text(
                            text = "No active medication reminders yet. Tap to add your schedule.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        activeMeds.take(3).forEach { med ->
                            InfoRow(
                                icon = Icons.Rounded.Medication,
                                label = med.name,
                                value = "${med.dosage} • ${med.reminderTimes.joinToString(", ")}",
                                tint = tokens.warning
                            )
                        }
                    }
                }
            }

            SectionHeader(
                title = "Care & Monitoring Tools",
                subtitle = "Securely connected to your account"
            )

            SectionCard(contentPadding = PaddingValues(12.dp)) {
                if (isDoctor) {
                    ClickableRow(
                        title = "Manage Availability Slots",
                        subtitle = "Publish and update open consultation windows",
                        icon = Icons.Rounded.Schedule,
                        iconTint = MaterialTheme.colorScheme.primary,
                        onClick = { navController.navigate("availability") }
                    )
                }
                ClickableRow(
                    title = "Medical Records & Prescriptions",
                    subtitle = if (isDoctor) "Open authorized patient health records" else "History, prescriptions, lab results & documents",
                    icon = Icons.Rounded.Description,
                    iconTint = MaterialTheme.colorScheme.primary,
                    onClick = { navController.navigate("records") }
                )
                if (!isDoctor) {
                    ClickableRow(
                        title = "Vitals & Health Connect",
                        subtitle = "Track heart rate, blood pressure, and sync Health Connect",
                        icon = Icons.Rounded.MonitorHeart,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        onClick = { navController.navigate("vitals") }
                    )
                    ClickableRow(
                        title = "Medication Reminders",
                        subtitle = "Schedule daily reminders and log taken doses",
                        icon = Icons.Rounded.Medication,
                        iconTint = tokens.warning,
                        onClick = { navController.navigate("medications") }
                    )
                    ClickableRow(
                        title = "Symptom Checker",
                        subtitle = "Guided triage assessment (not a diagnosis)",
                        icon = Icons.Rounded.HealthAndSafety,
                        iconTint = tokens.success,
                        onClick = { navController.navigate("symptoms") }
                    )
                }
                ClickableRow(
                    title = "Nearby Clinics & Pharmacies",
                    subtitle = "Explore hospitals, clinics, and pharmacies on the map",
                    icon = Icons.Rounded.LocationOn,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    onClick = { navController.navigate("locator") }
                )
                ClickableRow(
                    title = "Emergency SOS",
                    subtitle = "Send urgent GPS alert to your emergency contacts",
                    icon = Icons.Rounded.Sos,
                    iconTint = tokens.error,
                    onClick = { navController.navigate("sos") }
                )
            }
        }
    }
}
