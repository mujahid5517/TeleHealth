package com.jetbase.telehealth.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Transaction
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import java.util.TimeZone
import java.util.UUID

sealed interface AuthState {
    data object Loading : AuthState
    data class SignedIn(val uid: String) : AuthState
    data object SignedOut : AuthState
}

/** Legacy numeric compatibility; the selected exact range is stored separately. */
private fun experienceYearsApproximation(range: String): Int = when (range) {
    "Less than 1 year" -> 0
    "1–2 years" -> 1
    "3–5 years" -> 3
    "6–10 years" -> 6
    "11–15 years" -> 11
    "16–20 years" -> 16
    "More than 20 years" -> 21
    else -> 0
}

interface TeleHealthRepository {
    fun authState(): Flow<AuthState>
    fun currentUid(): String?

    /**
     * Non-fatal data-access problems (for example, stale Firestore rules).
     * Snapshot listeners never close their Flow with an exception: a failed
     * listener emits its safe empty value and reports the problem here so the
     * UI can show an error state without crashing the process.
     */
    fun dataIssues(): StateFlow<String?>
    fun clearDataIssue()

    suspend fun registerPatient(name: String, email: String, password: String, phone: String): Result<Unit>
    suspend fun registerDoctor(
        name: String, email: String, password: String, phone: String,
        specialization: String, licenseNumber: String, qualifications: String,
        yearsExperience: String = "", hospital: String = "", biography: String = ""
    ): Result<Unit>
    suspend fun retryDoctorProfile(
        name: String, email: String, phone: String, specialization: String,
        licenseNumber: String, qualifications: String, yearsExperience: String,
        hospital: String, biography: String
    ): Result<Unit>
    suspend fun getMyProfile(): Result<UserProfile?>
    suspend fun resolveAuthenticatedAccount(): Result<AuthenticatedAccount>
    suspend fun isCurrentUserAdmin(): Result<Boolean>
    suspend fun getAdminDashboard(): Result<AdminDashboardSummary>
    suspend fun getDoctorApplications(status: String): Result<List<DoctorApplication>>
    suspend fun getDoctorApplication(doctorUid: String): Result<DoctorApplication>
    suspend fun getAdminPatients(): Result<List<AdminPatientSummary>>
    suspend fun reviewDoctorApplication(doctorUid: String, approved: Boolean, reason: String = ""): Result<Unit>
    suspend fun getDoctorVerificationAudit(doctorUid: String): Result<List<DoctorVerificationAudit>>
    suspend fun login(email: String, password: String): Result<Unit>
    suspend fun sendPasswordReset(email: String): Result<Unit>
    fun currentEmail(): String?
    suspend fun sendEmailVerification(): Result<Unit>
    suspend fun refreshEmailVerification(): Result<Boolean>
    fun logout()
    suspend fun updateProfile(profile: UserProfile): Result<Unit>
    fun observeMyProfile(): Flow<UserProfile?>
    fun observeUser(uid: String): Flow<UserProfile?>

    fun observeDoctors(search: String, specialization: String, availableOnly: Boolean): Flow<List<Doctor>>
    fun observeDoctor(uid: String): Flow<Doctor?>
    fun observeAvailability(doctorId: String): Flow<List<AvailabilitySlot>>
    suspend fun addAvailabilitySlot(slot: AvailabilitySlot): Result<Unit>
    suspend fun updateAvailabilitySlot(slot: AvailabilitySlot): Result<Unit>
    suspend fun deleteAvailabilitySlot(doctorId: String, slotId: String): Result<Unit>

    fun observeClinics(type: String?, latitude: Double?, longitude: Double?): Flow<List<Clinic>>

    fun observeAppointments(): Flow<List<Appointment>>
    fun observeAppointment(appointmentId: String): Flow<Appointment?>
    suspend fun bookAppointment(doctorId: String, slotId: String, reason: String): Result<Appointment>
    suspend fun confirmAppointment(appointmentId: String): Result<Unit>
    suspend fun rescheduleAppointment(appointmentId: String, newSlotId: String): Result<Unit>
    suspend fun cancelAppointment(appointmentId: String, reason: String): Result<Unit>
    suspend fun completeAppointment(appointmentId: String): Result<Unit>
    suspend fun getVideoMeetingInfo(appointmentId: String): Result<VideoMeetingInfo>

    fun observeConversations(): Flow<List<Conversation>>
    fun observeConversation(conversationId: String): Flow<Conversation?>
    suspend fun startConversation(doctorId: String): Result<String>
    fun observeMessages(conversationId: String): Flow<List<ChatMessage>>
    suspend fun sendMessage(conversationId: String, text: String): Result<Unit>
    suspend fun markConversationRead(conversationId: String): Result<Unit>

    fun observeDoctorAuthorizations(): Flow<List<DoctorAuthorization>>
    suspend fun authorizeDoctor(doctorId: String): Result<Unit>
    suspend fun revokeDoctorAuthorization(doctorId: String): Result<Unit>

    fun observeMedicalRecords(patientId: String): Flow<List<MedicalRecord>>
    suspend fun addMedicalRecord(record: MedicalRecord, documentUri: Uri?, fileName: String): Result<Unit>
    suspend fun deleteMedicalRecord(record: MedicalRecord): Result<Unit>

    fun observeVitalReadings(type: String?): Flow<List<VitalReading>>
    suspend fun addVitalReading(reading: VitalReading): Result<Unit>
    suspend fun deleteVitalReading(readingId: String): Result<Unit>

    fun observeMedications(): Flow<List<Medication>>
    suspend fun getMedicationsOnce(): List<Medication>
    suspend fun saveMedication(medication: Medication): Result<Medication>
    suspend fun deleteMedication(medicationId: String): Result<Unit>
    fun observeDoseHistory(medicationId: String): Flow<List<MedicationDose>>
    suspend fun recordDose(medication: Medication): Result<Unit>

    fun observeEmergencyContacts(): Flow<List<EmergencyContact>>
    suspend fun saveEmergencyContact(contact: EmergencyContact): Result<Unit>
    suspend fun deleteEmergencyContact(contactId: String): Result<Unit>

    fun observeNotifications(): Flow<List<AppNotification>>
    suspend fun markNotificationRead(notificationId: String): Result<Unit>
    suspend fun markAllNotificationsRead(): Result<Unit>
    suspend fun updateFcmToken(token: String): Result<Unit>
    suspend fun sendEmergencyAlert(alert: EmergencyAlert): Result<Unit>
}

/** The only class that performs Firebase database or storage operations. */
class FirebaseRepository(
    private val context: Context,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance(),
    private val storage: FirebaseStorage = FirebaseStorage.getInstance()
) : TeleHealthRepository {

    private val _dataIssue = MutableStateFlow<String?>(null)

    override fun dataIssues(): StateFlow<String?> = _dataIssue.asStateFlow()
    override fun clearDataIssue() { _dataIssue.value = null }

    /**
     * Listener callbacks run on Firestore executor threads. Throwing there (or
     * closing a callbackFlow with the error) escapes into the app's uncaught
     * exception handler, which a third-party SDK may replace with a fatal one.
     * Log and surface the problem instead so the app stays usable.
     */
    private fun reportListenerError(operation: String, error: Exception) {
        Log.w("FirebaseRepository", "$operation failed", error)
        val message = if (error is FirebaseFirestoreException &&
            error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        ) {
            "Firestore access was denied. Deploy the current firestore.rules to this project, then reopen the app."
        } else {
            "Could not refresh $operation: ${error.message ?: "unknown error"}."
        }
        _dataIssue.value = message
    }

    override fun authState(): Flow<AuthState> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            trySend(if (user == null) AuthState.SignedOut else AuthState.SignedIn(user.uid))
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    override fun currentUid(): String? = auth.currentUser?.uid

    private fun requireUid(): String = currentUid() ?: throw IllegalStateException("You must be signed in.")

    private suspend fun profileOnce(uid: String): UserProfile? =
        db.collection(Config.COLLECTION_USERS).document(uid).get().await().toObject(UserProfile::class.java)

    private suspend fun updateFcmTokenFor(uid: String) {
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            db.collection(Config.COLLECTION_USERS).document(uid)
                .collection(Config.COLLECTION_FCM_TOKENS).document(token)
                .set(mapOf("createdAt" to System.currentTimeMillis())).await()
        }
    }

    /**
     * An Auth account without a Firestore profile would silently skip signup
     * validation and land the user on home with no data. Remove it so the user
     * can retry cleanly after fixing the underlying rules/network problem.
     */
    private suspend fun rollbackSignup(uid: String) {
        runCatching {
            val current = auth.currentUser
            if (current?.uid == uid) current.delete().await()
        }
    }

    override suspend fun registerPatient(
        name: String, email: String, password: String, phone: String
    ): Result<Unit> = runCatching {
        require(name.isNotBlank()) { "Enter your full name." }
        require(phone.isNotBlank()) { "Enter a phone number." }
        val created = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val uid = created.user?.uid ?: error("Account could not be created.")
        try {
            val now = System.currentTimeMillis()
            val profile = UserProfile(
                uid = uid, fullName = name.trim(), email = email.trim(), phone = phone.trim(),
                role = Config.ROLE_PATIENT, verified = false, createdAt = now, updatedAt = now
            )
            db.collection(Config.COLLECTION_USERS).document(uid).set(profile).await()
            created.user?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())?.await()
            updateFcmTokenFor(uid)
        } catch (t: Throwable) {
            rollbackSignup(uid)
            throw t
        }
    }

    override suspend fun registerDoctor(
        name: String, email: String, password: String, phone: String,
        specialization: String, licenseNumber: String, qualifications: String,
        yearsExperience: String, hospital: String, biography: String
    ): Result<Unit> = runCatching {
        require(name.isNotBlank()) { "Enter your full name." }
        require(specialization.isNotBlank()) { "Enter your specialization." }
        require(licenseNumber.isNotBlank()) { "Enter your license number." }
        require(qualifications.isNotBlank()) { "Select your medical qualification." }
        require(yearsExperience in EXPERIENCE_RANGES) { "Select your years of experience." }
        require(biography.isNotBlank()) { "Select or enter a professional biography." }
        val created = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val uid = created.user?.uid ?: error("Account could not be created.")
        try {
            writeDoctorProfiles(uid, name, email, phone, specialization, licenseNumber,
                qualifications, yearsExperience, hospital, biography)
        } catch (t: Throwable) {
            throw DoctorProfileSaveException(uid, t)
        }
        runCatching {
            created.user?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())?.await()
        }
        updateFcmTokenFor(uid)
    }

    private suspend fun writeDoctorProfiles(
        uid: String, name: String, email: String, phone: String, specialization: String,
        licenseNumber: String, qualifications: String, yearsExperience: String,
        hospital: String, biography: String
    ) {
        require(auth.currentUser?.uid == uid) { "Sign in with the account being registered, then retry profile setup." }
        require(specialization.isNotBlank()) { "Enter your specialization." }
        require(licenseNumber.isNotBlank()) { "Enter your license number." }
        require(qualifications.isNotBlank()) { "Select your medical qualification." }
        require(yearsExperience in EXPERIENCE_RANGES) { "Select your years of experience." }
        require(biography.isNotBlank()) { "Select or enter a professional biography." }
        val now = System.currentTimeMillis()
        val user = UserProfile(
            uid = uid, fullName = name.trim(), email = email.trim(), phone = phone.trim(),
            role = Config.ROLE_DOCTOR, verified = false,
            verificationStatus = Config.VERIFICATION_PENDING,
            specialization = specialization.trim(), licenseNumber = licenseNumber.trim(),
            qualifications = qualifications.trim(), yearsExperience = experienceYearsApproximation(yearsExperience),
            experienceRange = yearsExperience.trim(),
            bio = biography.trim(), clinicName = hospital.trim(), createdAt = now, updatedAt = now
        )
        val doctor = Doctor(
            uid = uid, name = name.trim(), specialization = specialization.trim(),
            qualifications = qualifications.trim(), yearsExperience = experienceYearsApproximation(yearsExperience),
            experienceRange = yearsExperience.trim(),
            bio = biography.trim(), clinicName = hospital.trim(), verified = false,
            verificationStatus = Config.VERIFICATION_PENDING, active = false,
            availableSlots = 0, createdAt = now
        )
        val batch = db.batch()
        batch.set(db.collection(Config.COLLECTION_USERS).document(uid), user)
        batch.set(db.collection(Config.COLLECTION_DOCTORS).document(uid), doctor)
        batch.commit().await()
    }

    override suspend fun retryDoctorProfile(
        name: String, email: String, phone: String, specialization: String,
        licenseNumber: String, qualifications: String, yearsExperience: String,
        hospital: String, biography: String
    ): Result<Unit> = runCatching {
        val uid = requireUid()
        // A client can lose the response after Firestore committed the atomic
        // batch. Treat that retry as success without rewriting timestamps or
        // potentially overwriting a verification decision made in the meantime.
        val userRef = db.collection(Config.COLLECTION_USERS).document(uid)
        val doctorRef = db.collection(Config.COLLECTION_DOCTORS).document(uid)
        val existing = userRef.get().await()
        val existingDoctor = doctorRef.get().await()
        if (existing.exists() && existingDoctor.exists() &&
            existing.getString("uid") == uid && existing.getString("role") == Config.ROLE_DOCTOR &&
            existingDoctor.getString("uid") == uid
        ) return@runCatching
        writeDoctorProfiles(uid, name, email, phone, specialization, licenseNumber,
            qualifications, yearsExperience, hospital, biography)
    }

    override suspend fun getMyProfile(): Result<UserProfile?> = runCatching {
        val uid = requireUid()
        profileOnce(uid)
    }

    override suspend fun resolveAuthenticatedAccount(): Result<AuthenticatedAccount> = runCatching {
        var stage = "auth_user"
        var diagnosticUid = "unavailable"
        try {
        val user = auth.currentUser ?: error("Your sign-in session has ended. Sign in again.")
        val uid = user.uid
        diagnosticUid = uid
        Log.i(AUTH_DIAGNOSTICS, "stage=auth_user result=success uid=$uid")
        stage = "id_token_refresh"
        val claims = user.getIdToken(true).await().claims
        val hasAdminClaim = claims["admin"] == true
        val isDesignatedAdmin = uid == Config.INITIAL_SUPER_ADMIN_UID
        Log.i(AUTH_DIAGNOSTICS, "stage=id_token_refresh result=success uid=$uid adminClaim=$hasAdminClaim designatedAdmin=$isDesignatedAdmin")
        if (hasAdminClaim && !isDesignatedAdmin) {
            error("This account has an administrator claim but is not the configured initial administrator. Access was denied.")
        }
        if (isDesignatedAdmin && !hasAdminClaim) {
            stage = "admin_claim_authorization"
            error("Administrator access is not initialized: Firebase Auth custom claim admin=true is missing for the configured Super Admin UID. Run the trusted bootstrap first.")
        }

        val users = db.collection(Config.COLLECTION_USERS)
        val doctors = db.collection(Config.COLLECTION_DOCTORS)
        stage = "user_profile_lookup"
        Log.i(AUTH_DIAGNOSTICS, "stage=$stage uid=$uid collection=${Config.COLLECTION_USERS} documentId=$uid")
        var userSnapshot = users.document(uid).get().await()
        var rawRole = userSnapshot.getString("role")?.trim()?.lowercase().orEmpty()
        Log.i(AUTH_DIAGNOSTICS, "stage=$stage uid=$uid exists=${userSnapshot.exists()} role=${rawRole.ifBlank { "missing" }}")

        // The claim is the authority. Repairing a missing/malformed Admin profile
        // is only possible after the trusted claim and configured UID both match.
        if (hasAdminClaim && (!userSnapshot.exists() || rawRole != Config.ROLE_ADMIN ||
                userSnapshot.getString("role") != Config.ROLE_ADMIN ||
                userSnapshot.getString("uid")?.let { it != uid } == true)) {
            stage = "admin_profile_recovery"
            recoverAuthenticatedProfile()
            stage = "user_profile_lookup_after_recovery"
            userSnapshot = users.document(uid).get().await()
            rawRole = userSnapshot.getString("role")?.trim()?.lowercase().orEmpty()
        }

        if (!userSnapshot.exists() || rawRole.isBlank() || userSnapshot.getString("role") != rawRole ||
            userSnapshot.getString("uid") != uid) {
            stage = "account_profile_recovery"
            recoverAuthenticatedProfile()
            stage = "user_profile_lookup_after_recovery"
            userSnapshot = users.document(uid).get().await()
            rawRole = userSnapshot.getString("role")?.trim()?.lowercase().orEmpty()
        } else if (userSnapshot.getString("fullName").isNullOrBlank() ||
            userSnapshot.getString("email").isNullOrBlank() ||
            (!user.email.isNullOrBlank() && !userSnapshot.getString("email").equals(user.email, ignoreCase = true))) {
            stage = "account_profile_field_recovery"
            recoverAuthenticatedProfile()
            stage = "user_profile_lookup_after_recovery"
            userSnapshot = users.document(uid).get().await()
            rawRole = userSnapshot.getString("role")?.trim()?.lowercase().orEmpty()
        }

        if (!userSnapshot.exists()) error("Your ${roleLabel(claims)} profile is missing at users/$uid. Profile recovery did not complete.")
        stage = "user_profile_validation"
        val profile = userSnapshot.toObject(UserProfile::class.java)
            ?: error("Your account profile is malformed. Contact support to repair it.")
        Log.i(AUTH_DIAGNOSTICS, "stage=$stage uid=$uid uidMatches=${profile.uid == uid} role=${userSnapshot.getString("role") ?: "missing"} fullNamePresent=${profile.fullName.isNotBlank()} emailPresent=${profile.email.isNotBlank()}")
        if (profile.uid != uid) {
            error("Your account profile UID does not match your authenticated UID. The account was not modified.")
        }
        val normalizedRole = userSnapshot.getString("role")?.trim()?.lowercase().orEmpty()

        if (hasAdminClaim) {
            stage = "admin_profile_authorization"
            if (normalizedRole != Config.ROLE_ADMIN) {
                error("The authorized administrator profile could not be restored. Contact the Firebase project administrator.")
            }
            stage = "role_resolution_admin"
            return@runCatching AuthenticatedAccount.Admin(profile)
        }
        if (normalizedRole == Config.ROLE_ADMIN) {
            error("This profile is marked ADMIN but its trusted Firebase administrator claim is missing. Admin access was denied; run the secure bootstrap or contact support.")
        }

        when (normalizedRole) {
            Config.ROLE_PATIENT -> {
                stage = "patient_profile_validation"
                val doctorSnapshot = doctors.document(uid).get().await()
                if (doctorSnapshot.exists()) error("Patient and doctor profiles conflict for this account. Contact support; no records were changed.")
                AuthenticatedAccount.Patient(profile)
            }
            Config.ROLE_DOCTOR -> {
                stage = "doctor_profile_lookup"
                Log.i(AUTH_DIAGNOSTICS, "stage=$stage uid=$uid collection=${Config.COLLECTION_DOCTORS} documentId=$uid")
                var doctorSnapshot = doctors.document(uid).get().await()
                Log.i(AUTH_DIAGNOSTICS, "stage=$stage uid=$uid exists=${doctorSnapshot.exists()}")
                if (!doctorSnapshot.exists() || doctorSnapshot.getString("uid")?.let { it != uid } == true) {
                    stage = "doctor_profile_recovery"
                    recoverAuthenticatedProfile()
                    stage = "doctor_profile_lookup_after_recovery"
                    userSnapshot = users.document(uid).get().await()
                    doctorSnapshot = doctors.document(uid).get().await()
                }
                if (!doctorSnapshot.exists()) error("Your doctor profile is missing at doctors/$uid. Recovery could not complete; your account was not recreated.")
                val doctor = doctorSnapshot.toObject(Doctor::class.java)
                    ?: error("Your doctor profile is malformed. Contact support to repair it.")
                if (doctorSnapshot.getString("uid")?.let { it != uid } == true) {
                    error("Your doctor profile UID does not match your authenticated UID. The account was not modified.")
                }
                val status = when {
                    doctor.verificationStatus == Config.VERIFICATION_REJECTED -> Config.VERIFICATION_REJECTED
                    doctor.verificationStatus == Config.VERIFICATION_APPROVED && doctor.verified && doctor.active -> Config.VERIFICATION_APPROVED
                    else -> Config.VERIFICATION_PENDING
                }
                stage = "role_resolution_doctor"
                Log.i(AUTH_DIAGNOSTICS, "stage=$stage uid=$uid role=doctor verificationStatus=$status")
                AuthenticatedAccount.Doctor(profile, doctor, status)
            }
            else -> error("Your account has an unsupported role. Contact support to repair it.")
        }
        } catch (failure: Throwable) {
            Log.e(AUTH_DIAGNOSTICS, "stage=$stage uid=$diagnosticUid code=${failure.authDiagnosticCode()}")
            throw failure
        }
    }.onSuccess { account ->
        val role = when (account) {
            is AuthenticatedAccount.Patient -> Config.ROLE_PATIENT
            is AuthenticatedAccount.Doctor -> Config.ROLE_DOCTOR
            is AuthenticatedAccount.Admin -> Config.ROLE_ADMIN
        }
        Log.i(AUTH_DIAGNOSTICS, "stage=role_resolution result=success uid=${account.profile.uid} role=$role")
    }

    private suspend fun recoverAuthenticatedProfile() {
        val uid = currentUid() ?: error("Your sign-in session has ended.")
        Log.i(AUTH_DIAGNOSTICS, "stage=profile_recovery result=started uid=$uid function=recoverMyAccountProfile")
        try {
            functions.getHttpsCallable("recoverMyAccountProfile").call().await()
            Log.i(AUTH_DIAGNOSTICS, "stage=profile_recovery result=success uid=$uid")
        } catch (failure: Throwable) {
            Log.e(AUTH_DIAGNOSTICS, "stage=profile_recovery result=failure uid=$uid code=${failure.authDiagnosticCode()}")
            throw failure
        }
    }

    private fun roleLabel(claims: Map<String, Any>): String = when {
        claims["admin"] == true -> "administrator"
        else -> "account"
    }

    override suspend fun isCurrentUserAdmin(): Result<Boolean> = runCatching {
        val user = auth.currentUser ?: return@runCatching false
        val claims = user.getIdToken(true).await().claims
        val allowed = user.uid == Config.INITIAL_SUPER_ADMIN_UID && claims["admin"] == true
        Log.i(AUTH_DIAGNOSTICS, "stage=admin_authorization uid=${user.uid} adminClaim=${claims["admin"] == true} designatedAdmin=${user.uid == Config.INITIAL_SUPER_ADMIN_UID} result=$allowed")
        allowed
    }

    override suspend fun getAdminDashboard(): Result<AdminDashboardSummary> = runCatching {
        val payload = functions.getHttpsCallable("getAdminDashboard").call().await().data.asMap()
        AdminDashboardSummary(
            totalPatients = payload.int("totalPatients"),
            totalDoctors = payload.int("totalDoctors"),
            pendingApplications = payload.int("pendingApplications"),
            approvedDoctors = payload.int("approvedDoctors"),
            rejectedApplications = payload.int("rejectedApplications"),
            recentActivity = payload.list("recentActivity").mapNotNull { it.asNullableMap() }.map { item ->
                AdminActivity(
                    id = item.string("id"), doctorUid = item.string("doctorUid"),
                    title = item.string("title"), name = item.string("name"),
                    status = item.string("status"), createdAt = item.long("createdAt")
                )
            }
        )
    }

    override suspend fun getDoctorApplications(status: String): Result<List<DoctorApplication>> = runCatching {
        require(status == Config.VERIFICATION_PENDING || status == Config.VERIFICATION_APPROVED) {
            "Unsupported doctor application status."
        }
        val payload = functions.getHttpsCallable("listDoctorApplications")
            .call(mapOf("status" to status)).await().data.asList()
        payload.mapNotNull { it.asNullableMap() }.map(::doctorApplicationFromMap)
    }

    override suspend fun getDoctorApplication(doctorUid: String): Result<DoctorApplication> = runCatching {
        require(doctorUid.isNotBlank()) { "Doctor account not found." }
        val payload = functions.getHttpsCallable("getDoctorApplication")
            .call(mapOf("doctorUid" to doctorUid)).await().data.asMap()
        doctorApplicationFromMap(payload)
    }

    override suspend fun getAdminPatients(): Result<List<AdminPatientSummary>> = runCatching {
        functions.getHttpsCallable("listAdminPatients").call().await().data.asList()
            .mapNotNull { it.asNullableMap() }
            .map { item ->
                AdminPatientSummary(
                    uid = item.string("uid"), fullName = item.string("fullName"),
                    email = item.string("email"), phoneNumber = item.string("phoneNumber"),
                    city = item.string("city"), createdAt = item.long("createdAt")
                )
            }
    }

    override suspend fun reviewDoctorApplication(
        doctorUid: String, approved: Boolean, reason: String
    ): Result<Unit> = runCatching {
        require(doctorUid.isNotBlank()) { "Doctor account not found." }
        if (approved) {
            functions.getHttpsCallable("setDoctorVerification")
                .call(mapOf("doctorUid" to doctorUid)).await()
        } else {
            require(reason.trim().length >= 5) { "Enter a rejection reason of at least 5 characters." }
            functions.getHttpsCallable("rejectDoctorApplication")
                .call(mapOf("doctorUid" to doctorUid, "reason" to reason.trim())).await()
        }
    }

    override suspend fun getDoctorVerificationAudit(
        doctorUid: String
    ): Result<List<DoctorVerificationAudit>> = runCatching {
        functions.getHttpsCallable("listDoctorVerificationAudit")
            .call(mapOf("doctorUid" to doctorUid)).await().data.asList()
            .mapNotNull { it.asNullableMap() }
            .map { item ->
                DoctorVerificationAudit(
                    id = item.string("id"), doctorUid = item.string("doctorUid"),
                    adminUid = item.string("adminUid"), previousStatus = item.string("previousStatus"),
                    newStatus = item.string("newStatus"), decidedAt = item.long("decidedAt"),
                    rejectionReason = item.string("rejectionReason")
                )
            }
    }

    class DoctorProfileSaveException(val uid: String, cause: Throwable) :
        Exception("Your sign-in account was created, but the doctor profile could not be saved. Retry profile setup.", cause)

    override suspend fun login(email: String, password: String): Result<Unit> = runCatching {
        Log.i(AUTH_DIAGNOSTICS, "stage=firebase_auth_sign_in result=started")
        val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
        val uid = result.user?.uid
        Log.i(AUTH_DIAGNOSTICS, "stage=firebase_auth_sign_in result=success uid=${uid ?: "missing"}")
        uid?.let { updateFcmTokenFor(it) }
        Unit
    }.onFailure { failure ->
        Log.e(AUTH_DIAGNOSTICS, "stage=firebase_auth_sign_in result=failure code=${failure.authDiagnosticCode()}")
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> = runCatching {
        require(isValidEmail(email)) { "Enter a valid email address." }
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    override fun currentEmail(): String? = auth.currentUser?.email

    override suspend fun sendEmailVerification(): Result<Unit> = runCatching {
        val user = auth.currentUser ?: error("Sign in to verify your email address.")
        user.sendEmailVerification().await()
    }

    override suspend fun refreshEmailVerification(): Result<Boolean> = runCatching {
        val user = auth.currentUser ?: error("Your session has ended. Sign in again.")
        user.reload().await()
        auth.currentUser?.isEmailVerified == true
    }

    override fun logout() = auth.signOut()

    override suspend fun updateProfile(profile: UserProfile): Result<Unit> = runCatching {
        val uid = requireUid()
        require(profile.fullName.isNotBlank()) { "Enter your full name." }
        val existing = profileOnce(uid) ?: error("Profile not found.")
        db.collection(Config.COLLECTION_USERS).document(uid).set(
            mapOf(
                "fullName" to profile.fullName.trim(),
                "phone" to profile.phone.trim(),
                "city" to profile.city.trim(),
                "bio" to profile.bio.trim(),
                "specialization" to profile.specialization.trim(),
                "qualifications" to profile.qualifications.trim(),
                "updatedAt" to System.currentTimeMillis(),
                "role" to existing.role,
                "verified" to existing.verified
            ),
            SetOptions.merge()
        ).await()
        if (existing.isDoctor()) {
            db.collection(Config.COLLECTION_DOCTORS).document(uid).set(
                mapOf(
                    "name" to profile.fullName.trim(),
                    "specialization" to profile.specialization.trim(),
                    "qualifications" to profile.qualifications.trim(),
                    "bio" to profile.bio.trim(),
                    "city" to profile.city.trim()
                ),
                SetOptions.merge()
            ).await()
        }
    }

    private inline fun <reified T : Any> collectionFlow(
        query: Query, crossinline transform: (List<T>) -> List<T> = { it }
    ): Flow<List<T>> = callbackFlow {
        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                reportListenerError("data", error)
                trySend(transform(emptyList()))
                return@addSnapshotListener
            }
            val items = snapshot?.documents?.mapNotNull { it.toObject(T::class.java) }.orEmpty()
            trySend(transform(items))
        }
        awaitClose { listener.remove() }
    }

    private inline fun <reified T : Any> documentFlow(ref: DocumentReference): Flow<T?> = callbackFlow {
        val listener = ref.addSnapshotListener { snapshot, error ->
            if (error != null) {
                reportListenerError("document", error)
                trySend(null)
                return@addSnapshotListener
            }
            trySend(snapshot?.toObject(T::class.java))
        }
        awaitClose { listener.remove() }
    }

    override fun observeMyProfile(): Flow<UserProfile?> {
        val uid = currentUid() ?: return callbackFlow { trySend(null); awaitClose { } }
        return documentFlow(db.collection(Config.COLLECTION_USERS).document(uid))
    }

    override fun observeUser(uid: String): Flow<UserProfile?> =
        documentFlow(db.collection(Config.COLLECTION_USERS).document(uid))

    override fun observeDoctors(
        search: String, specialization: String, availableOnly: Boolean
    ): Flow<List<Doctor>> {
        var query: Query = db.collection(Config.COLLECTION_DOCTORS)
            .whereEqualTo("verified", true).whereEqualTo("active", true)
        if (availableOnly) query = query.whereGreaterThan("availableSlots", 0)
        return collectionFlow<Doctor>(query) { doctors ->
            val term = search.trim()
            doctors.filter { doctor ->
                (specialization.isBlank() || doctor.specialization.equals(specialization, ignoreCase = true)) &&
                    (term.isBlank() || listOf(doctor.name, doctor.specialization, doctor.city, doctor.clinicName)
                        .any { it.contains(term, ignoreCase = true) })
            }.sortedBy { it.name }
        }
    }

    override fun observeDoctor(uid: String): Flow<Doctor?> =
        documentFlow(db.collection(Config.COLLECTION_DOCTORS).document(uid))

    override fun observeAvailability(doctorId: String): Flow<List<AvailabilitySlot>> =
        collectionFlow<AvailabilitySlot>(
            db.collection(Config.COLLECTION_DOCTORS).document(doctorId)
                .collection(Config.COLLECTION_AVAILABILITY).orderBy("startAt")
        ) { slots -> slots.sortedBy { it.startAt } }

    override suspend fun addAvailabilitySlot(slot: AvailabilitySlot): Result<Unit> = runCatching {
        val uid = requireUid()
        val profile = profileOnce(uid) ?: error("Profile not found.")
        require(profile.isDoctor()) { "Only verified doctors can manage availability." }
        require(profile.verified) { "Your doctor account is pending verification." }
        require(slot.endAt > slot.startAt && slot.startAt > System.currentTimeMillis()) {
            "Choose a valid future time range."
        }
        val id = slot.id.ifBlank { UUID.randomUUID().toString() }
        db.collection(Config.COLLECTION_DOCTORS).document(uid)
            .collection(Config.COLLECTION_AVAILABILITY).document(id)
            .set(slot.copy(id = id, doctorId = uid, available = true, appointmentId = null)).await()
    }

    override suspend fun updateAvailabilitySlot(slot: AvailabilitySlot): Result<Unit> = runCatching {
        val uid = requireUid()
        val ref = db.collection(Config.COLLECTION_DOCTORS).document(uid)
            .collection(Config.COLLECTION_AVAILABILITY).document(slot.id)
        val existing = ref.get().await().toObject(AvailabilitySlot::class.java)
            ?: error("Slot not found.")
        require(existing.appointmentId.isNullOrBlank()) { "Booked slots cannot be edited here. Reschedule the appointment instead." }
        require(slot.endAt > slot.startAt && slot.startAt > System.currentTimeMillis()) { "Choose a valid future time range." }
        ref.set(slot.copy(id = slot.id, doctorId = uid, available = true, appointmentId = null)).await()
    }

    override suspend fun deleteAvailabilitySlot(doctorId: String, slotId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        require(uid == doctorId) { "You can only manage your own availability." }
        val ref = db.collection(Config.COLLECTION_DOCTORS).document(uid)
            .collection(Config.COLLECTION_AVAILABILITY).document(slotId)
        val slot = ref.get().await().toObject(AvailabilitySlot::class.java) ?: error("Slot not found.")
        require(slot.appointmentId.isNullOrBlank()) { "Cancel the appointment before deleting this slot." }
        ref.delete().await()
    }

    override fun observeClinics(
        type: String?, latitude: Double?, longitude: Double?
    ): Flow<List<Clinic>> {
        val query = if (type.isNullOrBlank()) {
            db.collection(Config.COLLECTION_CLINICS).limit(200)
        } else {
            db.collection(Config.COLLECTION_CLINICS).whereEqualTo("type", type).limit(200)
        }
        return collectionFlow<Clinic>(query) { clinics ->
            clinics.map { clinic ->
                val distance = if (latitude != null && longitude != null) {
                    distanceKm(latitude, longitude, clinic.latitude, clinic.longitude)
                } else null
                clinic.copy(distanceKm = distance)
            }.sortedBy { it.distanceKm ?: Double.MAX_VALUE }
        }
    }

    /**
     * Appointments are private to the two participants. Wait for Auth to report
     * a signed-in UID before attaching the Firestore listener; a Flow created
     * before token restoration must reattach when the auth state changes.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeAppointments(): Flow<List<Appointment>> =
        authState().flatMapLatest { state ->
            if (state !is AuthState.SignedIn) {
                flowOf(emptyList())
            } else {
                appointmentsFor(state.uid)
            }
        }

    private fun appointmentsFor(uid: String): Flow<List<Appointment>> = callbackFlow {
        val profile = runCatching { profileOnce(uid) }.getOrElse { error ->
            if (error is Exception) reportListenerError("profile", error)
            null
        }
        if (profile == null) {
            // Never guess patient vs. doctor and run a query the rules would reject.
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val query = if (profile.isDoctor()) {
            db.collection(Config.COLLECTION_APPOINTMENTS).whereEqualTo("doctorId", uid)
        } else {
            db.collection(Config.COLLECTION_APPOINTMENTS).whereEqualTo("patientId", uid)
        }
        val listener = query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                reportListenerError("appointments", error)
                trySend(emptyList())
                return@addSnapshotListener
            }
            val items = snapshot?.documents?.mapNotNull { it.toObject(Appointment::class.java) }
                ?.sortedBy { it.startAt }.orEmpty()
            trySend(items)
        }
        awaitClose { listener.remove() }
    }

    override fun observeAppointment(appointmentId: String): Flow<Appointment?> =
        documentFlow(db.collection(Config.COLLECTION_APPOINTMENTS).document(appointmentId))

    private fun addNotification(
        transaction: Transaction, userId: String, title: String, body: String,
        route: String, type: String, referenceId: String = ""
    ) {
        val ref = db.collection(Config.COLLECTION_USERS).document(userId)
            .collection(Config.COLLECTION_NOTIFICATIONS).document()
        transaction.set(
            ref,
            AppNotification(
                id = ref.id, userId = userId, type = type, title = title, body = body,
                route = route, referenceId = referenceId, createdAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun bookAppointment(doctorId: String, slotId: String, reason: String): Result<Appointment> = runCatching {
        val uid = requireUid()
        val profile = profileOnce(uid) ?: error("Profile not found.")
        require(!profile.isDoctor()) { "Doctors cannot book consultations." }
        val doctor = db.collection(Config.COLLECTION_DOCTORS).document(doctorId).get().await()
            .toObject(Doctor::class.java) ?: error("Doctor not found.")
        require(doctor.verified && doctor.active) { "This doctor is not currently available." }
        val appointmentRef = db.collection(Config.COLLECTION_APPOINTMENTS).document()
        val slotRef = db.collection(Config.COLLECTION_DOCTORS).document(doctorId)
            .collection(Config.COLLECTION_AVAILABILITY).document(slotId)
        db.runTransaction { transaction ->
            val slot = transaction.get(slotRef).toObject(AvailabilitySlot::class.java)
                ?: throw IllegalStateException("This time slot is no longer available.")
            if (!slot.available || !slot.appointmentId.isNullOrBlank() || slot.startAt <= System.currentTimeMillis()) {
                throw IllegalStateException("This time slot is no longer available.")
            }
            val appointment = Appointment(
                id = appointmentRef.id, patientId = uid, doctorId = doctorId,
                patientName = profile.fullName, doctorName = doctor.name, slotId = slotId,
                startAt = slot.startAt, endAt = slot.endAt, status = Config.APPOINTMENT_REQUESTED,
                reason = reason.trim(), fee = doctor.fee, createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            transaction.set(appointmentRef, appointment)
            transaction.update(slotRef, mapOf("available" to false, "appointmentId" to appointmentRef.id))
            addNotification(transaction, uid, "Appointment requested", "With ${doctor.name}", "appointments", "appointment", appointmentRef.id)
            addNotification(transaction, doctorId, "New appointment request", "From ${profile.fullName}", "appointments", "appointment", appointmentRef.id)
            appointment
        }.await()
    }

    override suspend fun confirmAppointment(appointmentId: String): Result<Unit> = runCatching {
        functions.getHttpsCallable("confirmAppointment").call(mapOf("appointmentId" to appointmentId)).await()
    }

    override suspend fun rescheduleAppointment(appointmentId: String, newSlotId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val appointmentRef = db.collection(Config.COLLECTION_APPOINTMENTS).document(appointmentId)
        val doctorSlotCollection = { doctorId: String ->
            db.collection(Config.COLLECTION_DOCTORS).document(doctorId).collection(Config.COLLECTION_AVAILABILITY)
        }
        db.runTransaction { transaction ->
            val appointment = transaction.get(appointmentRef).toObject(Appointment::class.java)
                ?: throw IllegalStateException("Appointment not found.")
            require(uid == appointment.patientId || uid == appointment.doctorId) { "You cannot reschedule this appointment." }
            require(!Config.isTerminalAppointmentStatus(appointment.status)) { "This appointment cannot be rescheduled." }
            val newSlotRef = doctorSlotCollection(appointment.doctorId).document(newSlotId)
            val newSlot = transaction.get(newSlotRef).toObject(AvailabilitySlot::class.java)
                ?: throw IllegalStateException("Selected slot is no longer available.")
            if (!newSlot.available || !newSlot.appointmentId.isNullOrBlank() || newSlot.startAt <= System.currentTimeMillis()) {
                throw IllegalStateException("Selected slot is no longer available.")
            }
            if (appointment.slotId.isNotBlank()) {
                transaction.update(
                    doctorSlotCollection(appointment.doctorId).document(appointment.slotId),
                    mapOf("available" to true, "appointmentId" to null)
                )
            }
            transaction.update(
                appointmentRef,
                mapOf(
                    "slotId" to newSlotId, "startAt" to newSlot.startAt, "endAt" to newSlot.endAt,
                    "status" to Config.APPOINTMENT_REQUESTED, "meetingId" to null,
                    "updatedAt" to System.currentTimeMillis()
                )
            )
            transaction.update(newSlotRef, mapOf("available" to false, "appointmentId" to appointmentId))
            addNotification(transaction, appointment.patientId, "Appointment rescheduled", "Check your appointment details", "appointments", "appointment", appointmentId)
            addNotification(transaction, appointment.doctorId, "Appointment rescheduled", "Check your appointment details", "appointments", "appointment", appointmentId)
        }.await()
    }

    override suspend fun cancelAppointment(appointmentId: String, reason: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val appointmentRef = db.collection(Config.COLLECTION_APPOINTMENTS).document(appointmentId)
        db.runTransaction { transaction ->
            val appointment = transaction.get(appointmentRef).toObject(Appointment::class.java)
                ?: throw IllegalStateException("Appointment not found.")
            require(uid == appointment.patientId || uid == appointment.doctorId) { "You cannot cancel this appointment." }
            require(!Config.isTerminalAppointmentStatus(appointment.status)) { "This appointment is already closed." }
            transaction.update(
                appointmentRef,
                mapOf(
                    "status" to Config.APPOINTMENT_CANCELLED, "meetingId" to null,
                    "cancellationReason" to reason.trim(), "updatedAt" to System.currentTimeMillis()
                )
            )
            if (appointment.slotId.isNotBlank()) {
                transaction.update(
                    db.collection(Config.COLLECTION_DOCTORS).document(appointment.doctorId)
                        .collection(Config.COLLECTION_AVAILABILITY).document(appointment.slotId),
                    mapOf("available" to true, "appointmentId" to null)
                )
            }
            val recipient = if (uid == appointment.patientId) appointment.doctorId else appointment.patientId
            addNotification(transaction, recipient, "Appointment cancelled", reason.ifBlank { "The appointment was cancelled." }, "appointments", "appointment", appointmentId)
        }.await()
    }

    override suspend fun completeAppointment(appointmentId: String): Result<Unit> = runCatching {
        functions.getHttpsCallable("completeAppointment").call(mapOf("appointmentId" to appointmentId)).await()
    }

    override suspend fun getVideoMeetingInfo(appointmentId: String): Result<VideoMeetingInfo> = runCatching {
        val uid = requireUid()
        val appointment = db.collection(Config.COLLECTION_APPOINTMENTS).document(appointmentId).get().await()
            .toObject(Appointment::class.java) ?: error("Appointment not found.")
        require(uid == appointment.patientId || uid == appointment.doctorId) { "You are not a participant in this consultation." }
        require(appointment.status == Config.APPOINTMENT_CONFIRMED) { "The doctor must confirm this appointment first." }
        val room = appointment.meetingId ?: error("A secure meeting room has not been created yet.")
        val profile = profileOnce(uid)
        VideoMeetingInfo(
            appointmentId = appointment.id, roomName = room,
            displayName = profile?.displayName() ?: "TeleHealth user",
            subject = "TeleHealth consultation with ${appointment.doctorName}"
        )
    }

    override fun observeConversations(): Flow<List<Conversation>> {
        val uid = currentUid() ?: return callbackFlow { trySend(emptyList()); awaitClose { } }
        return collectionFlow<Conversation>(
            db.collection(Config.COLLECTION_CONVERSATIONS).whereArrayContains("participantIds", uid)
        ) { conversations -> conversations.sortedByDescending { it.lastMessageAt } }
    }

    override suspend fun startConversation(doctorId: String): Result<String> = runCatching {
        val uid = requireUid()
        require(doctorId != uid) { "You cannot message yourself." }
        val current = profileOnce(uid) ?: error("Profile not found.")
        val other = profileOnce(doctorId) ?: error("Doctor not found.")
        val patientProfile = if (current.isDoctor()) other else current
        val doctorProfile = if (current.isDoctor()) current else other
        require(patientProfile.role == Config.ROLE_PATIENT && doctorProfile.isDoctor()) {
            "Chat is available between patients and doctors only."
        }
        val patientId = if (current.isDoctor()) doctorId else uid
        val actualDoctorId = if (current.isDoctor()) uid else doctorId
        val id = "${patientId}_${actualDoctorId}"
        val ref = db.collection(Config.COLLECTION_CONVERSATIONS).document(id)
        db.runTransaction { transaction ->
            if (!transaction.get(ref).exists()) {
                transaction.set(
                    ref,
                    Conversation(
                        id = id, patientId = patientId, doctorId = actualDoctorId,
                        participantIds = listOf(patientId, actualDoctorId), updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }.await()
        id
    }

    override fun observeConversation(conversationId: String): Flow<Conversation?> =
        documentFlow(db.collection(Config.COLLECTION_CONVERSATIONS).document(conversationId))

    override fun observeMessages(conversationId: String): Flow<List<ChatMessage>> =
        collectionFlow<ChatMessage>(
            db.collection(Config.COLLECTION_CONVERSATIONS).document(conversationId)
                .collection(Config.COLLECTION_MESSAGES).orderBy("createdAt")
        ) { messages -> messages.sortedBy { it.createdAt } }

    override suspend fun sendMessage(conversationId: String, text: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val body = text.trim()
        require(body.isNotBlank() && body.length <= Config.MAX_MESSAGE_LENGTH) { "Enter a message of up to ${Config.MAX_MESSAGE_LENGTH} characters." }
        val conversationRef = db.collection(Config.COLLECTION_CONVERSATIONS).document(conversationId)
        val conversation = conversationRef.get().await().toObject(Conversation::class.java)
            ?: error("Conversation not found.")
        require(uid in conversation.participantIds) { "You are not a participant in this conversation." }
        val profile = profileOnce(uid)
        val messageRef = conversationRef.collection(Config.COLLECTION_MESSAGES).document()
        val otherId = conversation.participantIds.firstOrNull { it != uid } ?: uid
        db.runBatch { batch ->
            batch.set(
                messageRef,
                ChatMessage(
                    id = messageRef.id, conversationId = conversationId, senderId = uid,
                    senderName = profile?.displayName() ?: "User", text = body,
                    createdAt = System.currentTimeMillis()
                )
            )
            batch.update(
                conversationRef,
                mapOf(
                    "lastMessage" to body, "lastMessageAt" to System.currentTimeMillis(),
                    "updatedAt" to System.currentTimeMillis(),
                    "unreadCounts.$otherId" to FieldValue.increment(1)
                )
            )
        }.await()
    }

    override suspend fun markConversationRead(conversationId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val ref = db.collection(Config.COLLECTION_CONVERSATIONS).document(conversationId)
        val conversation = ref.get().await().toObject(Conversation::class.java)
            ?: error("Conversation not found.")
        require(uid in conversation.participantIds) { "You are not a participant in this conversation." }
        ref.update("unreadCounts.$uid", 0).await()
    }

    private fun doctorAuthorizations(patientId: String) =
        db.collection(Config.COLLECTION_USERS).document(patientId)
            .collection(Config.COLLECTION_DOCTOR_AUTHORIZATIONS)

    private suspend fun authorizationIsValid(
        patientId: String, doctorId: String, authorization: DoctorAuthorization?
    ): Boolean {
        if (authorization == null || authorization.doctorId != doctorId || !authorization.active) return false
        if (authorization.source != "appointment") return true
        if (authorization.appointmentId.isBlank()) return false
        val appointment = db.collection(Config.COLLECTION_APPOINTMENTS)
            .document(authorization.appointmentId).get().await()
            .toObject(Appointment::class.java) ?: return false
        return appointment.patientId == patientId && appointment.doctorId == doctorId &&
            appointment.status in setOf(Config.APPOINTMENT_CONFIRMED, Config.APPOINTMENT_COMPLETED)
    }

    private suspend fun canAccessPatientRecords(patientId: String): Boolean {
        val uid = currentUid() ?: return false
        if (uid == patientId) return true
        val profile = profileOnce(uid) ?: return false
        if (!profile.isDoctor()) return false
        val doctor = db.collection(Config.COLLECTION_DOCTORS).document(uid).get().await()
            .toObject(Doctor::class.java) ?: return false
        if (!doctor.verified || !doctor.active) return false
        val authorization = doctorAuthorizations(patientId).document(uid).get().await()
            .toObject(DoctorAuthorization::class.java)
        if (authorizationIsValid(patientId, uid, authorization)) return true
        val appointment = db.collection(Config.COLLECTION_APPOINTMENTS)
            .whereEqualTo("patientId", patientId)
            .whereEqualTo("doctorId", uid)
            .whereIn(
                "status",
                listOf(Config.APPOINTMENT_CONFIRMED, Config.APPOINTMENT_COMPLETED)
            )
            .limit(1)
            .get().await().documents.firstOrNull()
            ?.toObject(Appointment::class.java) ?: return false
        // Materialize/repair appointment-derived consent so rules (which cannot
        // query) can authorize record access without a separate manual grant.
        doctorAuthorizations(patientId).document(uid).set(
            DoctorAuthorization(
                id = uid, patientId = patientId, doctorId = uid,
                doctorName = profile.displayName(),
                createdAt = System.currentTimeMillis(),
                source = "appointment", appointmentId = appointment.id, active = true
            )
        ).await()
        return true
    }

    override fun observeDoctorAuthorizations(): Flow<List<DoctorAuthorization>> {
        val uid = currentUid() ?: return callbackFlow { trySend(emptyList()); awaitClose { } }
        return collectionFlow<DoctorAuthorization>(doctorAuthorizations(uid)) {
            it.sortedByDescending { authorization -> authorization.createdAt }
        }
    }

    override suspend fun authorizeDoctor(doctorId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val doctor = profileOnce(doctorId) ?: error("Doctor not found.")
        require(doctor.isDoctor()) { "This user is not a doctor." }
        doctorAuthorizations(uid).document(doctorId).set(
            DoctorAuthorization(
                id = doctorId, patientId = uid, doctorId = doctorId,
                doctorName = doctor.displayName(), createdAt = System.currentTimeMillis()
            )
        ).await()
    }

    override suspend fun revokeDoctorAuthorization(doctorId: String): Result<Unit> = runCatching {
        doctorAuthorizations(requireUid()).document(doctorId).delete().await()
    }

    override fun observeMedicalRecords(patientId: String): Flow<List<MedicalRecord>> = callbackFlow {
        val allowed = runCatching { canAccessPatientRecords(patientId) }.getOrElse { error ->
            if (error is Exception) reportListenerError("record access", error)
            false
        }
        if (!allowed) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val listener = db.collection(Config.COLLECTION_MEDICAL_RECORDS)
            .whereEqualTo("patientId", patientId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    reportListenerError("medical records", error)
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                trySend(snapshot?.documents?.mapNotNull { it.toObject(MedicalRecord::class.java) }
                    ?.sortedByDescending { it.createdAt }.orEmpty())
            }
        awaitClose { listener.remove() }
    }

    override suspend fun addMedicalRecord(
        record: MedicalRecord, documentUri: Uri?, fileName: String
    ): Result<Unit> = runCatching {
        val uid = requireUid()
        require(record.title.isNotBlank()) { "Enter a title." }
        val targetPatient = record.patientId.ifBlank { uid }
        require(canAccessPatientRecords(targetPatient)) { "You are not authorized to add records for this patient." }
        var url = ""
        var mime = ""
        if (documentUri != null) {
            mime = context.contentResolver.getType(documentUri).orEmpty()
            require(mime == "application/pdf" || mime.startsWith("image/")) {
                "Only PDF and image documents can be attached."
            }
            val ref = storage.reference.child("users/$targetPatient/medical/${UUID.randomUUID()}")
            val metadata = StorageMetadata.Builder().setContentType(mime).build()
            ref.putFile(documentUri, metadata).await()
            url = ref.downloadUrl.await().toString()
        }
        val id = record.id.ifBlank { UUID.randomUUID().toString() }
        val profile = profileOnce(uid)
        db.collection(Config.COLLECTION_MEDICAL_RECORDS).document(id).set(
            record.copy(
                id = id, patientId = targetPatient,
                createdBy = uid, createdByName = profile?.displayName() ?: "User",
                documentUrl = url, documentName = fileName.ifBlank { record.documentName },
                mimeType = mime.ifBlank { record.mimeType },
                createdAt = if (record.createdAt == 0L) System.currentTimeMillis() else record.createdAt
            )
        ).await()
    }

    override suspend fun deleteMedicalRecord(record: MedicalRecord): Result<Unit> = runCatching {
        val uid = requireUid()
        require(record.patientId == uid) { "Only the patient can delete a medical record." }
        if (record.documentUrl.isNotBlank()) {
            runCatching { storage.getReferenceFromUrl(record.documentUrl).delete().await() }
        }
        db.collection(Config.COLLECTION_MEDICAL_RECORDS).document(record.id).delete().await()
    }

    override fun observeVitalReadings(type: String?): Flow<List<VitalReading>> {
        val uid = currentUid() ?: return callbackFlow { trySend(emptyList()); awaitClose { } }
        val query = if (type.isNullOrBlank()) {
            db.collection(Config.COLLECTION_VITAL_READINGS).whereEqualTo("userId", uid)
        } else {
            db.collection(Config.COLLECTION_VITAL_READINGS).whereEqualTo("userId", uid).whereEqualTo("type", type)
        }
        return collectionFlow<VitalReading>(query) { readings -> readings.sortedByDescending { it.recordedAt } }
    }

    override suspend fun addVitalReading(reading: VitalReading): Result<Unit> = runCatching {
        val uid = requireUid()
        require(reading.type in setOf(Config.VITAL_HEART_RATE, Config.VITAL_BLOOD_PRESSURE)) { "Unsupported reading type." }
        val id = reading.id.ifBlank { UUID.randomUUID().toString() }
        db.collection(Config.COLLECTION_VITAL_READINGS).document(id).set(
            reading.copy(
                id = id, userId = uid,
                recordedAt = if (reading.recordedAt == 0L) System.currentTimeMillis() else reading.recordedAt
            )
        ).await()
    }

    override suspend fun deleteVitalReading(readingId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val ref = db.collection(Config.COLLECTION_VITAL_READINGS).document(readingId)
        val reading = ref.get().await().toObject(VitalReading::class.java) ?: error("Reading not found.")
        require(reading.userId == uid) { "You can only delete your own readings." }
        ref.delete().await()
    }

    override fun observeMedications(): Flow<List<Medication>> {
        val uid = currentUid() ?: return callbackFlow { trySend(emptyList()); awaitClose { } }
        return collectionFlow<Medication>(
            db.collection(Config.COLLECTION_MEDICATIONS).whereEqualTo("userId", uid)
        ) { medications -> medications.sortedBy { it.name } }
    }

    override suspend fun getMedicationsOnce(): List<Medication> {
        val uid = currentUid() ?: return emptyList()
        return db.collection(Config.COLLECTION_MEDICATIONS).whereEqualTo("userId", uid).get().await()
            .documents.mapNotNull { it.toObject(Medication::class.java) }
    }

    override suspend fun saveMedication(medication: Medication): Result<Medication> = runCatching {
        val uid = requireUid()
        require(medication.name.isNotBlank()) { "Enter the medication name." }
        require(medication.dosage.isNotBlank()) { "Enter the dosage." }
        require(medication.reminderTimes.isNotEmpty()) { "Add at least one reminder time." }
        require(medication.startDate > 0 && medication.endDate >= medication.startDate) { "Check the start and end dates." }
        medication.reminderTimes.forEach { require(parseTimeOfDay(it) != null) { "Invalid reminder time: $it" } }
        val id = medication.id.ifBlank { UUID.randomUUID().toString() }
        val saved = medication.copy(
            id = id, userId = uid,
            timezone = medication.timezone.ifBlank { TimeZone.getDefault().id },
            createdAt = if (medication.createdAt == 0L) System.currentTimeMillis() else medication.createdAt
        )
        db.collection(Config.COLLECTION_MEDICATIONS).document(id).set(saved).await()
        saved
    }

    override suspend fun deleteMedication(medicationId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val ref = db.collection(Config.COLLECTION_MEDICATIONS).document(medicationId)
        val medication = ref.get().await().toObject(Medication::class.java) ?: error("Medication not found.")
        require(medication.userId == uid) { "You can only delete your own reminders." }
        ref.delete().await()
    }

    override fun observeDoseHistory(medicationId: String): Flow<List<MedicationDose>> =
        collectionFlow<MedicationDose>(
            db.collection(Config.COLLECTION_MEDICATIONS).document(medicationId)
                .collection(Config.COLLECTION_DOSES).orderBy("takenAt", Query.Direction.DESCENDING)
        ) { doses -> doses.sortedByDescending { it.takenAt } }

    override suspend fun recordDose(medication: Medication): Result<Unit> = runCatching {
        val uid = requireUid()
        require(medication.userId == uid) { "You can only record doses for your own reminders." }
        val ref = db.collection(Config.COLLECTION_MEDICATIONS).document(medication.id)
            .collection(Config.COLLECTION_DOSES).document()
        ref.set(
            MedicationDose(
                id = ref.id, medicationId = medication.id, userId = uid,
                medicationName = medication.name, takenAt = System.currentTimeMillis()
            )
        ).await()
    }

    override fun observeEmergencyContacts(): Flow<List<EmergencyContact>> {
        val uid = currentUid() ?: return callbackFlow { trySend(emptyList()); awaitClose { } }
        return collectionFlow<EmergencyContact>(
            db.collection(Config.COLLECTION_USERS).document(uid)
                .collection(Config.COLLECTION_EMERGENCY_CONTACTS)
        ) { contacts -> contacts.sortedBy { it.name } }
    }

    override suspend fun saveEmergencyContact(contact: EmergencyContact): Result<Unit> = runCatching {
        val uid = requireUid()
        require(contact.name.isNotBlank()) { "Enter a contact name." }
        require(isValidPhone(contact.phone)) { "Enter a valid phone number." }
        val id = contact.id.ifBlank { UUID.randomUUID().toString() }
        db.collection(Config.COLLECTION_USERS).document(uid)
            .collection(Config.COLLECTION_EMERGENCY_CONTACTS).document(id)
            .set(contact.copy(id = id, userId = uid)).await()
    }

    override suspend fun deleteEmergencyContact(contactId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        db.collection(Config.COLLECTION_USERS).document(uid)
            .collection(Config.COLLECTION_EMERGENCY_CONTACTS).document(contactId).delete().await()
    }

    override fun observeNotifications(): Flow<List<AppNotification>> {
        val uid = currentUid() ?: return callbackFlow { trySend(emptyList()); awaitClose { } }
        return collectionFlow<AppNotification>(
            db.collection(Config.COLLECTION_USERS).document(uid)
                .collection(Config.COLLECTION_NOTIFICATIONS).orderBy("createdAt", Query.Direction.DESCENDING)
        ) { it }
    }

    override suspend fun markNotificationRead(notificationId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        db.collection(Config.COLLECTION_USERS).document(uid)
            .collection(Config.COLLECTION_NOTIFICATIONS).document(notificationId)
            .update("read", true).await()
    }

    override suspend fun markAllNotificationsRead(): Result<Unit> = runCatching {
        val uid = requireUid()
        val batch = db.batch()
        db.collection(Config.COLLECTION_USERS).document(uid)
            .collection(Config.COLLECTION_NOTIFICATIONS).whereEqualTo("read", false).get().await()
            .documents.forEach { batch.update(it.reference, "read", true) }
        batch.commit().await()
    }

    override suspend fun updateFcmToken(token: String): Result<Unit> = runCatching {
        val uid = requireUid()
        db.collection(Config.COLLECTION_USERS).document(uid)
            .collection(Config.COLLECTION_FCM_TOKENS).document(token)
            .set(mapOf("createdAt" to System.currentTimeMillis())).await()
    }

    override suspend fun sendEmergencyAlert(alert: EmergencyAlert): Result<Unit> = runCatching {
        val uid = requireUid()
        val id = alert.id.ifBlank { UUID.randomUUID().toString() }
        db.collection(Config.COLLECTION_EMERGENCY_ALERTS).document(id).set(
            alert.copy(
                id = id, userId = uid,
                createdAt = if (alert.createdAt == 0L) System.currentTimeMillis() else alert.createdAt
            )
        ).await()
    }
}

private val EXPERIENCE_RANGES = setOf(
    "Less than 1 year", "1–2 years", "3–5 years", "6–10 years",
    "11–15 years", "16–20 years", "More than 20 years"
)

private const val AUTH_DIAGNOSTICS = "TeleHealthAuth"

private fun Throwable.authDiagnosticCode(): String = when (this) {
    is com.google.firebase.auth.FirebaseAuthException -> errorCode.ifBlank { "FIREBASE_AUTH_ERROR" }
    is FirebaseFirestoreException -> code.name
    is com.google.firebase.functions.FirebaseFunctionsException -> code.name
    is java.net.UnknownHostException -> "NETWORK_DNS_FAILURE"
    is java.io.IOException -> "NETWORK_IO_FAILURE"
    else -> when {
        message.orEmpty().contains("administrator", ignoreCase = true) && message.orEmpty().contains("claim", ignoreCase = true) -> "ADMIN_CLAIM_MISSING_OR_MISMATCHED"
        message.orEmpty().contains("different document ID", ignoreCase = true) -> "PROFILE_DOCUMENT_ID_MISMATCH"
        message.orEmpty().contains("profile is missing", ignoreCase = true) -> "PROFILE_DOCUMENT_MISSING"
        message.orEmpty().contains("doctor profile", ignoreCase = true) -> "DOCTOR_PROFILE_INVALID"
        else -> this::class.java.simpleName.ifBlank { "UNKNOWN_AUTH_FAILURE" }
    }
}

private fun Any?.asMap(): Map<String, Any?> = this as? Map<String, Any?> ?: emptyMap()
private fun Any?.asNullableMap(): Map<String, Any?>? = this as? Map<String, Any?>
private fun Any?.asList(): List<Any?> = this as? List<Any?> ?: emptyList()
private fun Map<String, Any?>.string(key: String): String = this[key] as? String ?: ""
private fun Map<String, Any?>.list(key: String): List<Any?> = this[key].asList()
private fun Map<String, Any?>.long(key: String): Long = (this[key] as? Number)?.toLong() ?: 0L
private fun Map<String, Any?>.int(key: String): Int = (this[key] as? Number)?.toInt() ?: 0

private fun doctorApplicationFromMap(item: Map<String, Any?>) = DoctorApplication(
    uid = item.string("uid"), fullName = item.string("fullName"), email = item.string("email"),
    phoneNumber = item.string("phoneNumber"), specialization = item.string("specialization"),
    qualification = item.string("qualification"), licenseNumber = item.string("licenseNumber"),
    experienceRange = item.string("experienceRange"), hospital = item.string("hospital"),
    biography = item.string("biography"), licenseDocumentUrl = item.string("licenseDocumentUrl"),
    createdAt = item.long("createdAt"), verificationStatus = item.string("verificationStatus")
)
