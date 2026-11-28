package com.jetbase.telehealth.services

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.annotation.SuppressLint
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.jetbase.telehealth.MainActivity
import com.jetbase.telehealth.data.Clinic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Fused location access and optional proximity geofences for healthcare facilities. */
class Geofencing(private val context: Context) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context)
    private val geofencingClient = LocationServices.getGeofencingClient(context)

    fun hasFineLocation(): Boolean = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun hasBackgroundLocation(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    /** Returns the best available location. Throws when location permission has not been granted. */
    @SuppressLint("MissingPermission") // Permission is checked immediately below.
    suspend fun currentLocation(): Location? = withContext(Dispatchers.IO) {
        if (!hasFineLocation()) throw SecurityException("Location permission is required.")
        runCatching { fusedClient.lastLocation.await() }.getOrNull()
            ?: runCatching {
                fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null).await()
            }.getOrNull()
    }

    /**
     * Registers proximity geofences around clinics. Android 10+ requires background location
     * access; callers must obtain it explicitly before invoking this method.
     */
    @SuppressLint("MissingPermission") // Permissions are checked before either client call.
    suspend fun addClinicGeofences(clinics: List<Clinic>, radiusMeters: Float = 200f): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasFineLocation() || !hasBackgroundLocation()) {
                    throw SecurityException("Background location permission is required for geofences.")
                }
                val geofences = clinics.filter { it.latitude != 0.0 || it.longitude != 0.0 }.map { clinic ->
                    Geofence.Builder()
                        .setRequestId(clinic.id)
                        .setCircularRegion(clinic.latitude, clinic.longitude, radiusMeters)
                        .setExpirationDuration(Geofence.NEVER_EXPIRE)
                        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                        .build()
                }
                if (geofences.isEmpty()) return@runCatching
                val request = GeofencingRequest.Builder()
                    .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
                    .addGeofences(geofences)
                    .build()
                val pendingIntent = PendingIntent.getActivity(
                    context, 71, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                geofencingClient.addGeofences(request, pendingIntent).await()
            }
        }

    fun removeGeofences() {
        if (hasFineLocation()) geofencingClient.removeGeofences(getGeofencePendingIntent())
    }

    private fun getGeofencePendingIntent(): PendingIntent = PendingIntent.getActivity(
        context, 71, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
