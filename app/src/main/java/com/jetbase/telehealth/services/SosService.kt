package com.jetbase.telehealth.services

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.jetbase.telehealth.TeleHealthApp
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.EmergencyAlert
import com.jetbase.telehealth.data.EmergencyContact
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.displayName

data class SosResult(
    val alertSent: Boolean,
    val contactsNotified: Int,
    val smsSent: Boolean,
    val failureReason: String? = null
)

/**
 * Sends an alert only after the UI has obtained explicit confirmation and retrieved a location.
 * SMS is used as a device-side fallback; app users are additionally notified by a Cloud Function.
 */
object SosService {
    suspend fun sendAlert(
        context: Context,
        profile: UserProfile,
        contacts: List<EmergencyContact>,
        latitude: Double,
        longitude: Double
    ): SosResult {
        val locationUrl = "https://www.google.com/maps/search/?api=1&query=$latitude,$longitude"
        val message = "${Config.EMERGENCY_SMS_PREFIX} ${profile.displayName()} needs help. " +
            "Location: $locationUrl"
        var smsSent = false
        var failureReason: String? = null

        if (contacts.isEmpty()) {
            failureReason = "No emergency contacts are configured."
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            contacts.forEach { contact ->
                runCatching {
                    val manager = SmsManager.getDefault()
                    val parts = manager.divideMessage(message)
                    if (parts.size == 1) {
                        manager.sendTextMessage(contact.phone, null, message, null, null)
                    } else {
                        manager.sendMultipartTextMessage(contact.phone, null, ArrayList(parts), null, null)
                    }
                    smsSent = true
                }.onFailure { error ->
                    failureReason = error.message ?: "SMS could not be sent."
                }
            }
        } else {
            failureReason = "SMS permission was not granted; the in-app alert was still sent."
        }

        val alert = EmergencyAlert(
            userId = profile.uid, userName = profile.displayName(),
            latitude = latitude, longitude = longitude, locationUrl = locationUrl,
            message = message, contactsNotified = if (smsSent) contacts.size else 0,
            smsSent = smsSent
        )
        val saved = runCatching { TeleHealthApp.instance.repository.sendEmergencyAlert(alert) }
        saved.onFailure { error ->
            failureReason = failureReason ?: error.message ?: "The alert could not be saved."
        }
        Notifications.show(
            context, Config.CHANNEL_EMERGENCY, "Emergency alert sent",
            if (smsSent) "Your emergency contacts were notified with your location."
            else "Your alert was saved, but an SMS fallback was not available.",
            "sos"
        )
        return SosResult(
            alertSent = saved.isSuccess,
            contactsNotified = if (smsSent) contacts.size else 0,
            smsSent = smsSent,
            failureReason = failureReason
        )
    }
}
