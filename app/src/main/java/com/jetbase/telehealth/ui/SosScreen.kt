package com.jetbase.telehealth.ui

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
    val geofencing = remember { Geofencing(context) }
    var location by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var locationError by remember { mutableStateOf<String?>(null) }
    var countdown by remember { mutableStateOf(0) }
    var sent by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (!locationGranted) {
            locationError = "Location permission is required to share your position."
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val current = geofencing.currentLocation()
                if (current != null) {
                    location = current.latitude to current.longitude
                    locationError = null
                } else {
                    locationError = "GPS is unavailable. You can still add an alert without a location link."
                }
            } catch (e: SecurityException) {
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
                    vm.error = "No location available. Add an emergency contact with a known position before sending."
                }
            }
        }
    }

    MainScaffold(title = "Emergency SOS", subtitle = "Use only in a real emergency", currentRoute = "sos",
        navController = navController) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionCard {
                Text("An alert is only sent after you activate the countdown. Your saved emergency contacts receive an SMS with a map link where location is available.",
                    style = MaterialTheme.typography.bodyMedium)
                Text("If this is a life-threatening emergency, call your local emergency number immediately.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            SectionCard(title = "Emergency contacts") {
                if (contacts.isEmpty()) {
                    EmptyState("No emergency contacts configured.", "Add a contact") { navController.navigate("profile") }
                } else contacts.forEach { contact ->
                    Text("${contact.name} • ${contact.phone}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            locationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            location?.let { (lat, lon) ->
                Text("Location: https://www.google.com/maps/search/?api=1&query=$lat,$lon",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (vm.result == null) {
                PrimaryButton("Prepare emergency alert", {
                    sent = false
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.SEND_SMS)
                    )
                }, enabled = countdown == 0 && contacts.isNotEmpty())
            }

            if (countdown > 0) {
                SectionCard {
                    Text("Emergency alert will send in $countdown seconds", style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.error)
                    SecondaryButton("Cancel countdown", { countdown = 0; sent = false })
                }
            }

            if (location != null && countdown == 0 && vm.result == null) {
                SecondaryButton("Activate ${Config.SOS_COUNTDOWN_SECONDS}-second countdown and send", {
                    countdown = Config.SOS_COUNTDOWN_SECONDS
                }, enabled = !vm.sending)
            }

            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            vm.result?.let { result ->
                SectionCard(title = "Alert status") {
                    Text(if (result.alertSent) "Emergency alert saved." else "Alert could not be saved.",
                        color = if (result.alertSent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Text("Contacts notified: ${result.contactsNotified}")
                    Text("SMS fallback: ${if (result.smsSent) "sent" else "unavailable"}")
                    result.failureReason?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    SecondaryButton("Send another alert", { vm.clear(); sent = false; location = null })
                }
            }
        }
    }
}

