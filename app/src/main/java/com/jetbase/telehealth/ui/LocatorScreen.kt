package com.jetbase.telehealth.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import com.jetbase.telehealth.data.Clinic
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.TeleHealthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LocatorViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    private val type = MutableStateFlow<String?>(null)
    private val location = MutableStateFlow<Pair<Double, Double>?>(null)

    val clinics: StateFlow<List<Clinic>> = combine(type, location) { t, l -> t to l }
        .flatMapLatest { (t, l) -> repo.observeClinics(t, l?.first, l?.second) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setType(value: String?) { type.value = value }
    fun setLocation(latitude: Double, longitude: Double) { location.value = latitude to longitude }
}

@Composable
fun LocatorScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: LocatorViewModel = viewModel(factory = AppViewModelFactory { LocatorViewModel(repo) })
    val clinics by vm.clinics.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val geofencing = remember { com.jetbase.telehealth.services.Geofencing(context) }
    var filter by remember { mutableStateOf<String?>(null) }
    var locationMessage by remember { mutableStateOf<String?>(null) }
    var userLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 2f)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { loadLocation(geofencing, vm, onError = { locationMessage = it }, onSuccess = { userLocation = it }) }
        else locationMessage = "Location permission denied. Showing all facilities without distances."
    }

    LaunchedEffect(Unit) {
        if (geofencing.hasFineLocation()) loadLocation(geofencing, vm,
            onError = { locationMessage = it }, onSuccess = { userLocation = it })
        else permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    LaunchedEffect(userLocation) {
        userLocation?.let { (lat, lon) ->
            camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 13f))
        }
    }

    MainScaffold(title = "Nearby facilities", subtitle = "Hospitals, clinics and pharmacies", currentRoute = "locator",
        navController = navController) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(null to "All", Config.CLINIC_HOSPITAL to "Hospitals", Config.CLINIC_CLINIC to "Clinics",
                    Config.CLINIC_PHARMACY to "Pharmacies").forEach { (value, label) ->
                    TextButton(onClick = { filter = value; vm.setType(value) }) {
                        Text(if (filter == value) "✓ $label" else label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            locationMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            GoogleMap(
                modifier = Modifier.fillMaxWidth().height(260.dp),
                cameraPositionState = camera,
                onMapClick = { }
            ) {
                userLocation?.let { (lat, lon) ->
                    Marker(state = MarkerState(LatLng(lat, lon)), title = "You are here")
                }
                clinics.filter { it.latitude != 0.0 || it.longitude != 0.0 }.forEach { clinic ->
                    Marker(
                        state = MarkerState(LatLng(clinic.latitude, clinic.longitude)),
                        title = clinic.name,
                        snippet = clinic.address
                    )
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(clinics, key = { it.id }) { clinic ->
                    androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth(),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(clinic.name, style = MaterialTheme.typography.titleMedium)
                                Text(clinic.distanceKm?.let { "%.1f km".format(it) } ?: "—")
                            }
                            Text(clinic.type.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall)
                            Text(clinic.address, style = MaterialTheme.typography.bodyMedium)
                            if (clinic.openHours.isNotBlank()) Text(clinic.openHours, style = MaterialTheme.typography.bodySmall)
                            Row {
                                if (clinic.phone.isNotBlank()) {
                                    TextButton(onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${clinic.phone}")))
                                        }
                                    }) { Text("Call") }
                                }
                                TextButton(onClick = {
                                    val destination = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${clinic.latitude},${clinic.longitude}")
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, destination)) }
                                }) { Text("Directions") }
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun loadLocation(
    geofencing: com.jetbase.telehealth.services.Geofencing,
    vm: LocatorViewModel,
    onError: (String) -> Unit,
    onSuccess: (Pair<Double, Double>) -> Unit
) {
    val location = try {
        geofencing.currentLocation()
    } catch (e: SecurityException) {
        onError("Location permission is required.")
        null
    }
    if (location != null) {
        vm.setLocation(location.latitude, location.longitude)
        onSuccess(location.latitude to location.longitude)
    } else {
        onError("GPS is unavailable. Showing all facilities without distances.")
    }
}
