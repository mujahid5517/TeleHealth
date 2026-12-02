package com.jetbase.telehealth.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.EmergencyContact
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.services.Geofencing
import com.jetbase.telehealth.services.SosResult
import com.jetbase.telehealth.services.SosService
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SosViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    val profile: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val contacts: StateFlow<List<EmergencyContact>> = repo.observeEmergencyContacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var error by mutableStateOf<String?>(null)
    var result by mutableStateOf<SosResult?>(null)
        private set
    var sending by mutableStateOf(false)
        private set

    fun send(context: Context, profile: UserProfile, contacts: List<EmergencyContact>, lat: Double, lon: Double) =
        viewModelScope.launch {
            sending = true
            error = null
            runCatching { SosService.sendAlert(context.applicationContext, profile, contacts, lat, lon) }
                .onSuccess { result = it }
                .onFailure { error = it.message ?: "The emergency alert could not be sent." }
            sending = false
        }

    fun clear() { result = null; error = null }
}

@Composable
fun SosScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: SosViewModel = viewModel(factory = AppViewModelFactory { SosViewModel(repo) })
    val profile by vm.profile.collectAsStateWithLifecycle()
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = TeleHealthThemeTokens.colors
    val geofencing = remember { Geofencing(context) }

    var location by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var locationError by remember { mutableStateOf<String?>(null) }
    var countdown by remember { mutableIntStateOf(0) }
    var sent by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (!locationGranted) {
            locationError = "Location permission is required to share your GPS coordinates."
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val current = geofencing.currentLocation()
                if (current != null) {
                    location = current.latitude to current.longitude
                    locationError = null
                } else {
                    locationError = "GPS signal is unavailable right now."
                }
            } catch (_: SecurityException) {
                locationError = "Location permission is required."
            }
        }
    }

    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1000L)
            countdown--
            if (countdown == 0 && !sent && profile != null) {
                sent = true
                val target = location
                if (target != null) {
                    vm.send(context, profile!!, contacts, target.first, target.second)
                } else {
                    vm.error = "No GPS location available yet. Acquire location before sending."
                }
            }
        }
    }

    val sentResult = vm.result
    LaunchedEffect(sentResult) {
        if (sentResult?.alertSent == true) {
            vm.clear()
            navController.navigate("sos-confirmation/${sentResult.contactsNotified}/${sentResult.smsSent}") {
                launchSingleTop = true
            }
        }
    }

    val pulse = rememberInfiniteTransition(label = "sosPulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "sosScale"
    )

    TeleHealthScaffold(
        title = "Emergency SOS",
        subtitle = "Rapid contact & location alert",
        currentRoute = "sos",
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Emergency Warning Callout
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = tokens.errorContainer,
                border = BorderStroke(1.dp, tokens.error.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = tokens.error,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Life-threatening emergency?",
                            style = MaterialTheme.typography.titleSmall,
                            color = tokens.error,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Call your local emergency services immediately. This tool alerts your saved contacts with a live map link after a ${Config.SOS_COUNTDOWN_SECONDS}-second countdown.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Central SOS Trigger / Countdown Ring
            SectionCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(24.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val isCounting = countdown > 0
                    val isReady = location != null && contacts.isNotEmpty() && !vm.sending && vm.result == null

                    Box(
                        modifier = Modifier.size(184.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(172.dp)
                                .scale(if (isCounting || isReady) pulseScale else 1f)
                                .clip(CircleShape)
                                .background(tokens.error.copy(alpha = if (isCounting) 0.22f else 0.12f))
                        )
                        if (isCounting) {
                            CircularProgressIndicator(
                                progress = { countdown.toFloat() / Config.SOS_COUNTDOWN_SECONDS.toFloat() },
                                modifier = Modifier.size(164.dp),
                                strokeWidth = 6.dp,
                                color = tokens.error,
                                trackColor = tokens.error.copy(alpha = 0.18f)
                            )
                        }
                        Surface(
                            onClick = {
                                if (!isCounting && vm.result == null && !vm.sending) {
                                    if (location == null) {
                                        sent = false
                                        permissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                                Manifest.permission.SEND_SMS
                                            )
                                        )
                                    } else if (contacts.isNotEmpty()) {
                                        countdown = Config.SOS_COUNTDOWN_SECONDS
                                    }
                                }
                            },
                            enabled = contacts.isNotEmpty() && !vm.sending,
                            shape = CircleShape,
                            color = if (contacts.isEmpty()) MaterialTheme.colorScheme.outline else tokens.error,
                            shadowElevation = 8.dp,
                            modifier = Modifier.size(136.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (isCounting) {
                                    Text(
                                        text = countdown.toString(),
                                        fontSize = 42.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "SENDING",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.88f)
                                    )
                                } else if (vm.sending) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Sos,
                                        contentDescription = "SOS",
                                        tint = Color.White,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (location == null) "PREPARE" else "SEND SOS",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = when {
                            vm.sending -> "Sending emergency alert and notifying contacts…"
                            isCounting -> "Sending emergency alert in $countdown seconds…"
                            contacts.isEmpty() -> "Add at least one emergency contact in your Profile first."
                            location == null -> "Tap PREPARE above to verify GPS location & SMS permissions."
                            else -> "GPS locked. Tap SEND SOS to start the ${Config.SOS_COUNTDOWN_SECONDS}-second countdown."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (isCounting) {
                        SecondaryButton(
                            text = "Cancel Emergency Alert",
                            onClick = { countdown = 0; sent = false },
                            contentColor = tokens.error
                        )
                    } else if (location == null && contacts.isNotEmpty() && vm.result == null) {
                        PrimaryButton(
                            text = "Prepare Emergency Alert",
                            onClick = {
                                sent = false
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                        Manifest.permission.SEND_SMS
                                    )
                                )
                            },
                            containerColor = tokens.error,
                            icon = Icons.Rounded.GpsFixed
                        )
                    }
                }
            }

            // Location Status Card
            SectionCard(
                title = "Location Status",
                trailing = {
                    StatusBadge(
                        text = if (location != null) "GPS Ready" else "Waiting",
                        color = if (location != null) tokens.success else tokens.warning
                    )
                }
            ) {
                if (location != null) {
                    val (lat, lon) = location!!
                    InfoRow(
                        icon = Icons.Rounded.GpsFixed,
                        label = "Live GPS Coordinates",
                        value = "%.5f, %.5f".format(lat, lon),
                        tint = tokens.success
                    )
                } else {
                    InfoRow(
                        icon = Icons.Rounded.LocationOff,
                        label = "GPS Position",
                        value = locationError ?: "Location will be captured when you tap Prepare.",
                        tint = if (locationError != null) tokens.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Emergency Contacts Card
            SectionCard(
                title = "Emergency Contacts",
                subtitle = "${contacts.size} contact${if (contacts.size == 1) "" else "s"} configured"
            ) {
                if (contacts.isEmpty()) {
                    EmptyState(
                        title = "No emergency contacts",
                        message = "Add trusted family members or caregivers in your Profile so they can receive your SOS alerts.",
                        actionLabel = "Add Emergency Contact",
                        onAction = { navController.navigate("profile") },
                        icon = Icons.Rounded.Contacts
                    )
                } else {
                    contacts.forEach { contact ->
                        InfoRow(
                            icon = Icons.Rounded.Phone,
                            label = "${contact.name}${if (contact.relationship.isNotBlank()) " (${contact.relationship})" else ""}",
                            value = contact.phone
                        )
                    }
                }
            }

            vm.error?.let { ErrorState(it, onRetry = { vm.clear() }) }

            vm.result?.let { res ->
                SectionCard(
                    title = "Alert Confirmation",
                    trailing = {
                        StatusBadge(
                            text = if (res.alertSent) "Sent" else "Issue",
                            color = if (res.alertSent) tokens.success else tokens.error
                        )
                    }
                ) {
                    InfoRow(
                        icon = Icons.Rounded.CheckCircle,
                        label = "Alert Status",
                        value = if (res.alertSent) "Emergency alert saved & dispatched" else "Alert could not be saved",
                        tint = if (res.alertSent) tokens.success else tokens.error
                    )
                    InfoRow(
                        icon = Icons.Rounded.Contacts,
                        label = "Contacts Notified",
                        value = "${res.contactsNotified} • SMS fallback: ${if (res.smsSent) "Sent" else "Unavailable"}"
                    )
                    res.failureReason?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SecondaryButton(
                        text = "Reset Alert",
                        onClick = { vm.clear(); sent = false; location = null }
                    )
                }
            }
        }
    }
}
