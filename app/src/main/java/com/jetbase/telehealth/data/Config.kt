package com.jetbase.telehealth.data

import com.jetbase.telehealth.BuildConfig

/**
 * Non-secret, app-wide constants. Credentials and API keys must never be placed here.
 */
object Config {
    const val COLLECTION_USERS = "users"
    const val COLLECTION_DOCTORS = "doctors"
    const val COLLECTION_CLINICS = "clinics"
    const val COLLECTION_APPOINTMENTS = "appointments"
    const val COLLECTION_CONVERSATIONS = "conversations"
    const val COLLECTION_MESSAGES = "messages"
    const val COLLECTION_MEDICAL_RECORDS = "medical_records"
    const val COLLECTION_VITAL_READINGS = "vital_readings"
    const val COLLECTION_MEDICATIONS = "medications"
    const val COLLECTION_DOSES = "doses"
    const val COLLECTION_EMERGENCY_CONTACTS = "emergency_contacts"
    const val COLLECTION_DOCTOR_AUTHORIZATIONS = "doctorAuthorizations"
    const val COLLECTION_NOTIFICATIONS = "notifications"
    const val COLLECTION_FCM_TOKENS = "fcm_tokens"
    const val COLLECTION_AVAILABILITY = "availability"
    const val COLLECTION_EMERGENCY_ALERTS = "emergency_alerts"

    const val ROLE_PATIENT = "patient"
    const val ROLE_DOCTOR = "doctor"
    const val ROLE_ADMIN = "admin"
    const val INITIAL_SUPER_ADMIN_UID = "fU9MUwHcKOMbEIBtH1bYLBiiNQy1"

    const val VERIFICATION_PENDING = "PENDING"
    const val VERIFICATION_APPROVED = "APPROVED"
    const val VERIFICATION_REJECTED = "REJECTED"

    const val APPOINTMENT_REQUESTED = "requested"
    const val APPOINTMENT_CONFIRMED = "confirmed"
    const val APPOINTMENT_CANCELLED = "cancelled"
    const val APPOINTMENT_COMPLETED = "completed"

    const val VITAL_HEART_RATE = "heart_rate"
    const val VITAL_BLOOD_PRESSURE = "blood_pressure"

    const val RECORD_NOTE = "note"
    const val RECORD_PRESCRIPTION = "prescription"
    const val RECORD_CONSULTATION = "consultation"
    const val RECORD_LAB_RESULT = "lab_result"
    const val RECORD_DOCUMENT = "document"

    const val CLINIC_HOSPITAL = "hospital"
    const val CLINIC_CLINIC = "clinic"
    const val CLINIC_PHARMACY = "pharmacy"

    const val CHANNEL_APPOINTMENTS = "appointments"
    const val CHANNEL_MESSAGES = "messages"
    const val CHANNEL_MEDICATIONS = "medications"
    const val CHANNEL_EMERGENCY = "emergency"
    const val CHANNEL_UPDATES = "updates"

    const val MAX_MESSAGE_LENGTH = 2000
    const val SOS_COUNTDOWN_SECONDS = 10
    const val EMERGENCY_SMS_PREFIX = "[TeleHealth emergency]"

    /** Public deployment URL only; tokens are issued by the server when a private deployment is used. */
    val JITSI_SERVER_URL: String = BuildConfig.JITSI_SERVER_URL

    fun isDoctorRole(role: String): Boolean = role == ROLE_DOCTOR

    fun isTerminalAppointmentStatus(status: String): Boolean =
        status == APPOINTMENT_CANCELLED || status == APPOINTMENT_COMPLETED
}
