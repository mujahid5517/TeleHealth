package com.jetbase.telehealth.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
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
import com.jetbase.telehealth.ui.theme.TealPrimary
import com.jetbase.telehealth.ui.theme.TealPrimaryDark
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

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
            repo.observeMyProfile(),
            repo.observeAppointments(),
            repo.observeMedications(),
            repo.observeVitalReadings(null),
            repo.observeNotifications()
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
    val tokens = TeleHealthThemeTokens.colors
    var locationMessage by remember { mutableStateOf<String?>(null) }

    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch { loadLocation(geofencing, vm, onError = { locationMessage = it }) }
        } else {
            locationMessage = "Location access is off. Nearby clinics are unavailable."
        }
    }

    LaunchedEffect(Unit) {
        if (geofencing.hasFineLocation()) loadLocation(geofencing, vm, onError = { locationMessage = it })
        else locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val profile = state.profile
    val isDoctor = profile?.isDoctor() == true
    val firstName = profile?.displayName()?.substringBefore(" ")?.takeIf { it.isNotBlank() } ?: "there"
    val now = System.currentTimeMillis()
    val upcomingAppointments = state.appointments.filter {
        it.startAt > now - 2 * 60 * 60 * 1000 &&
            it.status !in setOf(Config.APPOINTMENT_CANCELLED, Config.APPOINTMENT_COMPLETED)
    }.sortedBy { it.startAt }
    val nextAppointment = upcomingAppointments.firstOrNull()
    val latestHeartRate = state.vitals.firstOrNull { it.type == Config.VITAL_HEART_RATE && it.heartRate != null }
    val latestBp = state.vitals.firstOrNull { it.type == Config.VITAL_BLOOD_PRESSURE && it.systolic != null }
    val recentVitals = state.vitals.take(3)
    val unreadCount = state.notifications.count { !it.read }
    val activeMedCount = state.medications.count { it.enabled }

    TeleHealthScaffold(
        currentRoute = "home",
        navController = navController
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(bottom = padding.calculateBottomPadding() + 20.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // A. Top Header
            HomeTopHeader(
                greeting = timeGreeting(),
                name = firstName,
                subtitle = if (isDoctor) "Clinical workspace" else "Stay on top of your health",
                unreadCount = unreadCount,
                onMessagesClick = { navController.navigate("messages") },
                onNotificationsClick = { navController.navigate("notifications") },
                onAvatarClick = { navController.navigate("profile") }
            )

            if (state.loading) {
                LoadingIndicator("Syncing your care dashboard…")
            }

            dataIssue?.let { ErrorState(it, onRetry = { vm.retry() }) }

            // B. Health Overview Card
            AnimatedEntrance(delayMillis = 20) {
                HealthOverviewCard(
                    isDoctor = isDoctor,
                    upcomingCount = upcomingAppointments.size,
                    activeMedCount = activeMedCount,
                    latestHeartRate = latestHeartRate?.heartRate,
                    onPrimaryAction = {
                        navController.navigate(if (isDoctor) "availability" else "care")
                    }
                )
            }

            // C. Upcoming Appointment Card
            AnimatedEntrance(delayMillis = 60) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Upcoming Appointment",
                        actionLabel = "View all",
                        onAction = { navController.navigate("appointments") }
                    )
                    if (nextAppointment == null) {
                        SectionCard {
                            EmptyState(
                                title = "No upcoming consultations",
                                message = if (isDoctor) {
                                    "You have no scheduled consultations right now."
                                } else {
                                    "Schedule a video visit with a verified specialist at a time that works for you."
                                },
                                actionLabel = if (isDoctor) "Manage slots" else "Find a doctor",
                                onAction = { navController.navigate(if (isDoctor) "availability" else "care") },
                                icon = Icons.Rounded.CalendarMonth
                            )
                        }
                    } else {
                        AppointmentCard(
                            appointment = nextAppointment,
                            isDoctorUser = isDoctor,
                            onViewDetails = { navController.navigate("appointments") },
                            onJoinCall = { navController.navigate("video/${nextAppointment.id}") }
                        )
                    }
                }
            }

            // D. Quick Actions
            AnimatedEntrance(delayMillis = 100) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Quick Actions",
                        subtitle = if (isDoctor) "Manage consultations & patient tools" else "Essential care tools in one tap"
                    )
                    val actions = remember(isDoctor) {
                        if (isDoctor) {
                            listOf(
                                QuickActionItem("Availability", Icons.Rounded.Schedule, TealPrimary, "availability"),
                                QuickActionItem("Messages", Icons.AutoMirrored.Rounded.Chat, Color(0xFF4A90E2), "messages"),
                                QuickActionItem("Patient Records", Icons.Rounded.Description, Color(0xFF075B66), "records"),
                                QuickActionItem("Appointments", Icons.Rounded.CalendarMonth, Color(0xFF16A36A), "appointments"),
                                QuickActionItem("Nearby Clinics", Icons.Rounded.LocationOn, Color(0xFFF5A623), "locator"),
                                QuickActionItem("Emergency SOS", Icons.Rounded.Sos, Color(0xFFE5484D), "sos")
                            )
                        } else {
                            listOf(
                                QuickActionItem("Find a Doctor", Icons.Rounded.PersonSearch, TealPrimary, "care"),
                                QuickActionItem("Book Visit", Icons.Rounded.CalendarMonth, Color(0xFF4A90E2), "care"),
                                QuickActionItem("Medical Records", Icons.Rounded.Description, Color(0xFF075B66), "records"),
                                QuickActionItem("Symptom Checker", Icons.Rounded.HealthAndSafety, Color(0xFF16A36A), "symptoms"),
                                QuickActionItem("Medications", Icons.Rounded.Medication, Color(0xFFF5A623), "medications"),
                                QuickActionItem("Nearby Clinics", Icons.Rounded.LocationOn, Color(0xFF3B82F6), "locator")
                            )
                        }
                    }
                    QuickActionsGrid(actions = actions, onNavigate = { navController.navigate(it) })
                }
            }

            // E. Health Statistics (Real data only)
            if (!isDoctor) {
                AnimatedEntrance(delayMillis = 140) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(
                            title = "Health Statistics",
                            subtitle = "Latest verified vitals & entries",
                            actionLabel = "All vitals",
                            onAction = { navController.navigate("vitals") }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HealthMetricCard(
                                title = "Heart Rate",
                                value = latestHeartRate?.heartRate?.toString() ?: "—",
                                unit = if (latestHeartRate?.heartRate != null) "bpm" else "",
                                icon = Icons.Rounded.Favorite,
                                accentColor = tokens.error,
                                subtitle = latestHeartRate?.let { formatDateTime(it.recordedAt, withTime = false) }
                                    ?: "No reading yet",
                                statusLabel = latestHeartRate?.heartRate?.let {
                                    when {
                                        it in 60..100 -> "Normal"
                                        it < 60 -> "Low"
                                        else -> "Elevated"
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                onClick = { navController.navigate("vitals") }
                            )
                            HealthMetricCard(
                                title = "Blood Pressure",
                                value = latestBp?.let { "${it.systolic}/${it.diastolic}" } ?: "—",
                                unit = if (latestBp != null) "mmHg" else "",
                                icon = Icons.Rounded.MonitorHeart,
                                accentColor = MaterialTheme.colorScheme.secondary,
                                subtitle = latestBp?.let { formatDateTime(it.recordedAt, withTime = false) }
                                    ?: "No reading yet",
                                statusLabel = latestBp?.let {
                                    val sys = it.systolic ?: 0
                                    val dia = it.diastolic ?: 0
                                    when {
                                        sys in 90..120 && dia in 60..80 -> "Optimal"
                                        sys > 130 || dia > 85 -> "High"
                                        else -> "Tracked"
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                onClick = { navController.navigate("vitals") }
                            )
                        }

                        if (recentVitals.isNotEmpty()) {
                            SectionCard(
                                title = "Recent Health Readings",
                                trailing = {
                                    Text(
                                        text = "${recentVitals.size} latest",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            ) {
                                recentVitals.forEach { reading ->
                                    val isHr = reading.type == Config.VITAL_HEART_RATE
                                    InfoRow(
                                        icon = if (isHr) Icons.Rounded.Favorite else Icons.Rounded.MonitorHeart,
                                        label = "${if (isHr) "Heart rate" else "Blood pressure"} • ${reading.source.replace('_', ' ')}",
                                        value = if (isHr) {
                                            "${reading.heartRate} bpm • ${formatDateTime(reading.recordedAt)}"
                                        } else {
                                            "${reading.systolic}/${reading.diastolic} mmHg • ${formatDateTime(reading.recordedAt)}"
                                        },
                                        tint = if (isHr) tokens.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Nearby Facilities Preview
            AnimatedEntrance(delayMillis = 170) {
                SectionCard(
                    title = "Nearby Clinics & Pharmacies",
                    trailing = {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = tokens.primarySoft,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { navController.navigate("locator") }
                        ) {
                            Text(
                                text = "Open Map",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                ) {
                    locationMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (clinics.isEmpty()) {
                        Text(
                            "Enable location or open the map to browse hospitals, clinics, and pharmacies near you.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        clinics.take(3).forEach { clinic ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { navController.navigate("locator") }
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        clinic.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${clinic.type.replaceFirstChar { it.uppercase() }} • ${clinic.address}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusBadge(
                                    text = clinic.distanceKm?.let { "%.1f km".format(it) } ?: "Nearby",
                                    color = MaterialTheme.colorScheme.primary,
                                    showDot = false
                                )
                            }
                        }
                    }
                }
            }

            // F. Emergency SOS Card
            AnimatedEntrance(delayMillis = 200) {
                EmergencySosBanner(onClick = { navController.navigate("sos") })
            }
        }
    }
}

@Composable
private fun HomeTopHeader(
    greeting: String,
    name: String,
    subtitle: String,
    unreadCount: Int,
    onMessagesClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    onAvatarClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ProfileAvatar(
                name = name,
                size = 46.dp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onAvatarClick)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "$greeting, $name",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMessagesClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Chat,
                    contentDescription = "Messages",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = onNotificationsClick) {
                BadgedBox(
                    badge = {
                        if (unreadCount > 0) {
                            Badge(containerColor = MaterialTheme.colorScheme.error) {
                                Text(if (unreadCount > 9) "9+" else unreadCount.toString())
                            }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Notifications,
                        contentDescription = "Notifications",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun HealthOverviewCard(
    isDoctor: Boolean,
    upcomingCount: Int,
    activeMedCount: Int,
    latestHeartRate: Int?,
    onPrimaryAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 6.dp
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(TealPrimary, TealPrimaryDark)
                    )
                )
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isDoctor) "Ready for today's consultations" else "Your care, connected",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isDoctor) {
                                "Review upcoming video visits, respond to patients, and update your availability."
                            } else {
                                "Book video consultations, track vitals, and manage prescriptions securely."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.86f)
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isDoctor) Icons.Rounded.Videocam else Icons.Rounded.HealthAndSafety,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OverviewStatPill(
                        label = "Upcoming",
                        value = "$upcomingCount visit${if (upcomingCount == 1) "" else "s"}",
                        modifier = Modifier.weight(1f)
                    )
                    if (!isDoctor) {
                        OverviewStatPill(
                            label = "Reminders",
                            value = "$activeMedCount active",
                            modifier = Modifier.weight(1f)
                        )
                        OverviewStatPill(
                            label = "Heart rate",
                            value = latestHeartRate?.let { "$it bpm" } ?: "Not logged",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = TealPrimaryDark
                    )
                ) {
                    Text(
                        text = if (isDoctor) "Manage Availability Slots" else "Book a Consultation",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.14f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class QuickActionItem(
    val label: String,
    val icon: ImageVector,
    val tint: Color,
    val route: String
)

@Composable
private fun QuickActionsGrid(
    actions: List<QuickActionItem>,
    onNavigate: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { item ->
                    Surface(
                        onClick = { onNavigate(item.route) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 1.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = item.tint.copy(alpha = 0.13f),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = item.label,
                                        tint = item.tint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun EmergencySosBanner(onClick: () -> Unit) {
    val tokens = TeleHealthThemeTokens.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = tokens.errorContainer,
        border = BorderStroke(1.dp, tokens.error.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = tokens.error,
                modifier = Modifier.size(46.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Sos,
                        contentDescription = "Emergency SOS",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Emergency Assistance (SOS)",
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.error,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Alert your saved emergency contacts with your live GPS location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusBadge(text = "Open", color = tokens.error, showDot = false)
        }
    }
}

private fun timeGreeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }
}

private suspend fun loadLocation(
    geofencing: Geofencing,
    vm: HomeViewModel,
    onError: (String) -> Unit
) {
    val location = try {
        geofencing.currentLocation()
    } catch (_: SecurityException) {
        onError("Location permission is required.")
        null
    }
    if (location != null) {
        vm.loadNearby(location.latitude, location.longitude)
    } else {
        onError("GPS location is unavailable right now.")
    }
}
