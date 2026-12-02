package com.jetbase.telehealth.data

/**
 * Firestore-backed domain models.
 *
 * Timestamps are epoch milliseconds so that models stay compatible with Firestore rules,
 * Cloud Functions and JVM unit tests. Never store passwords or Jitsi tokens in these models.
 */

data class UserProfile(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val role: String = Config.ROLE_PATIENT,
    val verified: Boolean = false,
    val verificationStatus: String = "",
    val specialization: String = "",
    val licenseNumber: String = "",
    val qualifications: String = "",
    val yearsExperience: Int = 0,
    val experienceRange: String = "",
    val bio: String = "",
    val clinicId: String = "",
    val clinicName: String = "",
    val city: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

sealed interface AuthenticatedAccount {
    val profile: UserProfile
    data class Patient(override val profile: UserProfile) : AuthenticatedAccount
    data class Doctor(override val profile: UserProfile, val doctor: com.jetbase.telehealth.data.Doctor, val status: String) : AuthenticatedAccount
    data class Admin(override val profile: UserProfile) : AuthenticatedAccount
}

data class Doctor(
    val uid: String = "",
    val name: String = "",
    val specialization: String = "",
    val qualifications: String = "",
    val bio: String = "",
    val yearsExperience: Int = 0,
    val experienceRange: String = "",
    val fee: Long = 0L,
    val rating: Double = 0.0,
    val reviewCount: Int = 0,
    val clinicId: String = "",
    val clinicName: String = "",
    val city: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val verified: Boolean = false,
    val verificationStatus: String = Config.VERIFICATION_PENDING,
    val active: Boolean = true,
    val availableSlots: Int = 0,
    val photoUrl: String = "",
    val createdAt: Long = 0L
)

data class AdminDashboardSummary(
    val totalPatients: Int = 0,
    val totalDoctors: Int = 0,
    val pendingApplications: Int = 0,
    val approvedDoctors: Int = 0,
    val rejectedApplications: Int = 0,
    val recentActivity: List<AdminActivity> = emptyList()
)

data class AdminActivity(
    val id: String = "",
    val doctorUid: String = "",
    val title: String = "",
    val name: String = "",
    val status: String = "",
    val createdAt: Long = 0L
)

data class DoctorApplication(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val specialization: String = "",
    val qualification: String = "",
    val licenseNumber: String = "",
    val experienceRange: String = "",
    val hospital: String = "",
    val biography: String = "",
    val licenseDocumentUrl: String = "",
    val createdAt: Long = 0L,
    val verificationStatus: String = "PENDING"
)

data class AdminPatientSummary(
    val uid: String = "",
    val fullName: String = "",
    val email: String = "",
    val phoneNumber: String = "",
    val city: String = "",
    val createdAt: Long = 0L
)

data class DoctorVerificationAudit(
    val id: String = "",
    val doctorUid: String = "",
    val adminUid: String = "",
    val previousStatus: String = "",
    val newStatus: String = "",
    val decidedAt: Long = 0L,
    val rejectionReason: String = ""
)

data class AvailabilitySlot(
    val id: String = "",
    val doctorId: String = "",
    val startAt: Long = 0L,
    val endAt: Long = 0L,
    val available: Boolean = true,
    val appointmentId: String? = null
)

data class Clinic(
    val id: String = "",
    val name: String = "",
    val type: String = Config.CLINIC_CLINIC,
    val address: String = "",
    val phone: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val openHours: String = "",
    val distanceKm: Double? = null
)

data class Appointment(
    val id: String = "",
    val patientId: String = "",
    val doctorId: String = "",
    val patientName: String = "",
    val doctorName: String = "",
    val slotId: String = "",
    val startAt: Long = 0L,
    val endAt: Long = 0L,
    val status: String = Config.APPOINTMENT_REQUESTED,
    val reason: String = "",
    val fee: Long = 0L,
    val meetingId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val cancellationReason: String = ""
)

data class Conversation(
    val id: String = "",
    val patientId: String = "",
    val doctorId: String = "",
    val participantIds: List<String> = emptyList(),
    val lastMessage: String = "",
    val lastMessageAt: Long = 0L,
    val unreadCounts: Map<String, Int> = emptyMap(),
    val updatedAt: Long = 0L
)

data class ChatMessage(
    val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val createdAt: Long = 0L,
    val readBy: List<String> = emptyList()
)

data class MedicalRecord(
    val id: String = "",
    val patientId: String = "",
    val type: String = Config.RECORD_NOTE,
    val title: String = "",
    val summary: String = "",
    val body: String = "",
    val documentUrl: String = "",
    val documentName: String = "",
    val mimeType: String = "",
    val createdBy: String = "",
    val createdByName: String = "",
    val appointmentId: String = "",
    val createdAt: Long = 0L
)

data class VitalReading(
    val id: String = "",
    val userId: String = "",
    val type: String = Config.VITAL_HEART_RATE,
    val heartRate: Int? = null,
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val recordedAt: Long = 0L,
    val source: String = "manual",
    val note: String = ""
)

data class Medication(
    val id: String = "",
    val userId: String = "",
    val name: String = "",
    val dosage: String = "",
    val reminderTimes: List<String> = emptyList(),
    val startDate: Long = 0L,
    val endDate: Long = 0L,
    val enabled: Boolean = true,
    val timezone: String = "",
    val instructions: String = "",
    val createdAt: Long = 0L
)

data class MedicationDose(
    val id: String = "",
    val medicationId: String = "",
    val userId: String = "",
    val medicationName: String = "",
    val scheduledAt: Long = 0L,
    val takenAt: Long = 0L,
    val status: String = "taken"
)

/** Explicit, patient-controlled permission for a doctor to read treatment records. */
data class DoctorAuthorization(
    val id: String = "",
    val patientId: String = "",
    val doctorId: String = "",
    val doctorName: String = "",
    val createdAt: Long = 0L,
    val source: String = "manual",
    val appointmentId: String = "",
    val active: Boolean = true
)

data class EmergencyContact(
    val id: String = "",
    val userId: String = "",
    val name: String = "",
    val phone: String = "",
    val relationship: String = "",
    val createdAt: Long = 0L
)

data class AppNotification(
    val id: String = "",
    val userId: String = "",
    val type: String = "",
    val title: String = "",
    val body: String = "",
    val route: String = "",
    val referenceId: String = "",
    val read: Boolean = false,
    val createdAt: Long = 0L
)

data class EmergencyAlert(
    val id: String = "",
    val userId: String = "",
    val userName: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val locationUrl: String = "",
    val message: String = "",
    val contactsNotified: Int = 0,
    val smsSent: Boolean = false,
    val createdAt: Long = 0L
)

/** Information required to join a consultation. The room identifier is never shown to the user. */
data class VideoMeetingInfo(
    val appointmentId: String = "",
    val roomName: String = "",
    val serverUrl: String = Config.JITSI_SERVER_URL,
    val displayName: String = "",
    val subject: String = ""
)

fun UserProfile.displayName(): String = fullName.ifBlank { email }
fun UserProfile.isDoctor(): Boolean = Config.isDoctorRole(role)
