package com.jetbase.telehealth.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocalPharmacy
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.jetbase.telehealth.services.Geofencing
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class LocatorViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    private val type = MutableStateFlow<String?>(null)
    private val location = MutableStateFlow<Pair<Double, Double>?>(null)

    val clinics: StateFlow<List<Clinic>> = combine(type, location) { t, l -> t to l }
        .flatMapLatest { (t, l) -> repo.observeClinics(t, l?.first, l?.second) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setType(value: String?) { type.value = value }
    fun setLocation(latitude: Double, longitude: Double) { location.value = latitude to longitude }
}

private enum class LocatorViewMode { SPLIT, MAP_ONLY, LIST_ONLY }

@Composable
fun LocatorScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: LocatorViewModel = viewModel(factory = AppViewModelFactory { LocatorViewModel(repo) })
    val clinics by vm.clinics.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = TeleHealthThemeTokens.colors
    val geofencing = remember { Geofencing(context) }

    var filter by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var viewMode by remember { mutableStateOf(LocatorViewMode.SPLIT) }
    var locationMessage by remember { mutableStateOf<String?>(null) }
    var userLocation by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    val camera = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 2f)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch {
                loadLocation(geofencing, vm, onError = { locationMessage = it }, onSuccess = { userLocation = it })
            }
        } else {
            locationMessage = "Location permission denied. Showing facilities without distances."
        }
    }

    LaunchedEffect(Unit) {
        if (geofencing.hasFineLocation()) {
            loadLocation(geofencing, vm, onError = { locationMessage = it }, onSuccess = { userLocation = it })
        } else {
            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    LaunchedEffect(userLocation) {
        userLocation?.let { (lat, lon) ->
            camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 13f))
        }
    }

    val filteredClinics = remember(clinics, searchQuery) {
        val term = searchQuery.trim()
        if (term.isBlank()) clinics
        else clinics.filter {
            it.name.contains(term, ignoreCase = true) ||
                it.address.contains(term, ignoreCase = true) ||
                it.type.contains(term, ignoreCase = true)
        }
    }

    TeleHealthScaffold(
        title = "Nearby Facilities",
        subtitle = "Hospitals, clinics & pharmacies",
        currentRoute = "locator",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() },
        actions = {
            IconButton(onClick = {
                userLocation?.let { (lat, lon) ->
                    scope.launch {
                        camera.animate(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 13.5f))
                    }
                } ?: permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            }) {
                Icon(Icons.Rounded.MyLocation, contentDescription = "Center on my location")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TeleHealthSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Search hospitals, clinics, pharmacies…"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        null to "All",
                        Config.CLINIC_HOSPITAL to "Hospitals",
                        Config.CLINIC_CLINIC to "Clinics",
                        Config.CLINIC_PHARMACY to "Pharmacies"
                    ).forEach { (value, label) ->
                        TeleHealthFilterChip(
                            label = label,
                            selected = filter == value,
                            onClick = { filter = value; vm.setType(value) }
                        )
                    }
                }
            }

            // Map / Split / List View Toggle
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = tokens.surfaceSecondary,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ViewModeButton(
                        label = "Map & List",
                        icon = Icons.Rounded.LocationOn,
                        selected = viewMode == LocatorViewMode.SPLIT,
                        onClick = { viewMode = LocatorViewMode.SPLIT },
                        modifier = Modifier.weight(1f)
                    )
                    ViewModeButton(
                        label = "Map",
                        icon = Icons.Rounded.Map,
                        selected = viewMode == LocatorViewMode.MAP_ONLY,
                        onClick = { viewMode = LocatorViewMode.MAP_ONLY },
                        modifier = Modifier.weight(1f)
                    )
                    ViewModeButton(
                        label = "List (${filteredClinics.size})",
                        icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        selected = viewMode == LocatorViewMode.LIST_ONLY,
                        onClick = { viewMode = LocatorViewMode.LIST_ONLY },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            locationMessage?.let {
                Text(it, color = tokens.warning, style = MaterialTheme.typography.bodySmall)
            }

            if (viewMode != LocatorViewMode.LIST_ONLY) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = if (viewMode == LocatorViewMode.MAP_ONLY) {
                        Modifier.fillMaxWidth().weight(1f).padding(bottom = 12.dp)
                    } else {
                        Modifier.fillMaxWidth().height(230.dp)
                    }
                ) {
                    GoogleMap(
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)),
                        cameraPositionState = camera,
                        onMapClick = { }
                    ) {
                        userLocation?.let { (lat, lon) ->
                            Marker(state = MarkerState(LatLng(lat, lon)), title = "You are here")
                        }
                        filteredClinics.filter { it.latitude != 0.0 || it.longitude != 0.0 }.forEach { clinic ->
                            Marker(
                                state = MarkerState(LatLng(clinic.latitude, clinic.longitude)),
                                title = clinic.name,
                                snippet = clinic.address,
                                onClick = {
                                    navController.navigate("facility/${clinic.id}")
                                    true
                                }
                            )
                        }
                    }
                }
            }

            if (viewMode != LocatorViewMode.MAP_ONLY) {
                if (filteredClinics.isEmpty()) {
                    SectionCard {
                        EmptyState(
                            title = "No facilities found",
                            message = "Try switching categories or clearing your search query.",
                            icon = Icons.Rounded.LocalHospital
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredClinics, key = { it.id }) { clinic ->
                            ClinicFacilityCard(
                                clinic = clinic,
                                onOpenDetails = { navController.navigate("facility/${clinic.id}") },
                                onFocusMap = {
                                    if (clinic.latitude != 0.0 || clinic.longitude != 0.0) {
                                        if (viewMode == LocatorViewMode.LIST_ONLY) viewMode = LocatorViewMode.SPLIT
                                        scope.launch {
                                            camera.animate(
                                                CameraUpdateFactory.newLatLngZoom(
                                                    LatLng(clinic.latitude, clinic.longitude),
                                                    15f
                                                )
                                            )
                                        }
                                    }
                                },
                                onCall = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${clinic.phone}")))
                                    }
                                },
                                onDirections = {
                                    val destination = Uri.parse(
                                        "https://www.google.com/maps/dir/?api=1&destination=${clinic.latitude},${clinic.longitude}"
                                    )
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, destination)) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewModeButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ClinicFacilityCard(
    clinic: Clinic,
    onOpenDetails: () -> Unit,
    onFocusMap: () -> Unit,
    onCall: () -> Unit,
    onDirections: () -> Unit
) {
    val tokens = TeleHealthThemeTokens.colors
    val typeIcon = when (clinic.type) {
        Config.CLINIC_HOSPITAL -> Icons.Rounded.LocalHospital
        Config.CLINIC_PHARMACY -> Icons.Rounded.LocalPharmacy
        else -> Icons.Rounded.MedicalServices
    }
    val typeColor = when (clinic.type) {
        Config.CLINIC_HOSPITAL -> tokens.error
        Config.CLINIC_PHARMACY -> tokens.success
        else -> MaterialTheme.colorScheme.primary
    }

    SectionCard(onClick = onOpenDetails, contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = typeColor.copy(alpha = 0.12f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(typeIcon, contentDescription = null, tint = typeColor, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = clinic.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    clinic.distanceKm?.let { dist ->
                        StatusBadge(
                            text = "%.1f km".format(dist),
                            color = MaterialTheme.colorScheme.primary,
                            showDot = false
                        )
                    }
                }
                Text(
                    text = clinic.type.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.labelSmall,
                    color = typeColor,
                    fontWeight = FontWeight.SemiBold
                )
                if (clinic.address.isNotBlank()) {
                    Text(
                        text = clinic.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (clinic.openHours.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Text(
                            text = clinic.openHours,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (clinic.phone.isNotBlank()) {
                TextButton(onClick = onCall) {
                    Icon(Icons.Rounded.Phone, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Call")
                }
            }
            TextButton(onClick = onDirections) {
                Icon(Icons.Rounded.Directions, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Directions")
            }
        }
    }
}

private suspend fun loadLocation(
    geofencing: Geofencing,
    vm: LocatorViewModel,
    onError: (String) -> Unit,
    onSuccess: (Pair<Double, Double>) -> Unit
) {
    val location = try {
        geofencing.currentLocation()
    } catch (_: SecurityException) {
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
