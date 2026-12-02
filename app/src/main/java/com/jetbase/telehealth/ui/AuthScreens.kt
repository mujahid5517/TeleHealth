package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.MenuAnchorType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.AuthenticatedAccount
import com.jetbase.telehealth.data.isValidEmail
import com.jetbase.telehealth.data.isValidPhone
import kotlinx.coroutines.launch

class AuthViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    var isDoctor by mutableStateOf(false)
        private set
    var name by mutableStateOf("")
        private set
    var email by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set
    var confirmPassword by mutableStateOf("")
        private set
    var phone by mutableStateOf("")
        private set
    var specialization by mutableStateOf("")
        private set
    var customSpecialization by mutableStateOf("")
        private set
    var licenseNumber by mutableStateOf("")
        private set
    var qualifications by mutableStateOf("")
        private set
    var customQualification by mutableStateOf("")
        private set
    var yearsExperience by mutableStateOf("")
        private set
    var hospital by mutableStateOf("")
        private set
    var biography by mutableStateOf("")
        private set
    var customBiography by mutableStateOf("")
        private set
    var canRetryDoctorProfile by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun setRole(doctor: Boolean) { isDoctor = doctor; error = null }
    fun onName(v: String) { name = v }
    fun onEmail(v: String) { email = v }
    fun onPassword(v: String) { password = v }
    fun onConfirm(v: String) { confirmPassword = v }
    fun onPhone(v: String) { phone = v }
    fun onSpecialization(v: String) { specialization = v; error = null }
    fun onCustomSpecialization(v: String) { customSpecialization = v }
    fun onLicense(v: String) { licenseNumber = v }
    fun onQualifications(v: String) { qualifications = v; error = null }
    fun onCustomQualification(v: String) { customQualification = v }
    fun onYearsExperience(v: String) { yearsExperience = v; error = null }
    fun onHospital(v: String) { hospital = v }
    fun onBiography(v: String) { biography = v; error = null }
    fun onCustomBiography(v: String) { customBiography = v }

    private val submittedSpecialization: String
        get() = if (specialization == "Other") customSpecialization.trim() else specialization
    private val submittedQualification: String
        get() = if (qualifications == "Other") customQualification.trim() else qualifications
    private val submittedBiography: String
        get() = if (biography == "Other") customBiography.trim() else biography
    fun clearError() { error = null }

    fun login(onSuccess: (AuthenticatedAccount) -> Unit, onRecoveryRequired: (Throwable) -> Unit) = execute {
        require(isValidEmail(email)) { "Enter a valid email address." }
        repo.login(email, password).getOrThrow()
        val resolved = repo.resolveAuthenticatedAccount()
        resolved.onFailure { onRecoveryRequired(it) }
        onSuccess(resolved.getOrThrow())
    }

    fun register(onSuccess: () -> Unit) = execute {
        require(name.isNotBlank()) { "Enter your full name." }
        require(isValidEmail(email)) { "Enter a valid email address." }
        require(isValidPhone(phone)) { "Enter a valid phone number." }
        require(password.length >= 6) { "Password must be at least 6 characters." }
        require(password == confirmPassword) { "Passwords do not match." }
        if (isDoctor) {
            require(specialization.isNotBlank()) { "Select your medical specialization." }
            require(submittedSpecialization.isNotBlank()) { "Enter your specialization." }
            require(licenseNumber.isNotBlank()) { "Enter your professional license number." }
            require(qualifications.isNotBlank()) { "Select your medical qualification." }
            require(submittedQualification.isNotBlank()) { "Enter your medical qualification." }
            require(yearsExperience in EXPERIENCE_OPTIONS) { "Select your years of experience." }
            require(biography.isNotBlank()) { "Select a professional biography." }
            require(submittedBiography.isNotBlank()) { "Enter your professional biography." }
            canRetryDoctorProfile = false
            repo.registerDoctor(name, email, password, phone, submittedSpecialization, licenseNumber,
                submittedQualification, yearsExperience, hospital, submittedBiography).getOrThrow()
            message = "Doctor account created. An administrator must verify your credentials before you can see patients."
            onSuccess()
        } else {
            repo.registerPatient(name, email, password, phone).getOrThrow()
            onSuccess()
        }
    }

    fun retryDoctorProfile(onSuccess: () -> Unit) = execute {
        require(isDoctor && canRetryDoctorProfile) { "There is no doctor profile setup to retry." }
        repo.retryDoctorProfile(name, email, phone, submittedSpecialization, licenseNumber,
            submittedQualification, yearsExperience, hospital, submittedBiography).getOrThrow()
        canRetryDoctorProfile = false
        message = "Doctor profile saved. It is pending professional verification."
        onSuccess()
    }

    fun resetPassword() = execute {
        repo.sendPasswordReset(email).getOrThrow()
        message = "Password reset instructions were sent to $email."
    }

    private fun execute(block: suspend () -> Unit) {
        if (loading) return
        viewModelScope.launch {
            loading = true
            error = null
            message = null
            runCatching { block() }.onFailure { failure ->
                canRetryDoctorProfile = failure is com.jetbase.telehealth.data.FirebaseRepository.DoctorProfileSaveException
                error = when {
                    failure is com.google.firebase.auth.FirebaseAuthInvalidUserException -> "No active account was found for that email. Check the address or create an account."
                    failure is com.google.firebase.auth.FirebaseAuthInvalidCredentialsException -> "The email or password is incorrect. Check your details and try again."
                    failure is com.google.firebase.auth.FirebaseAuthException && failure.errorCode.contains("network", ignoreCase = true) -> "Firebase Authentication could not reach the network. Check your connection and retry."
                    failure is com.google.firebase.firestore.FirebaseFirestoreException && failure.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Your account signed in, but Firestore denied access to its profile. Deploy the current secure firestore.rules for this Firebase project."
                    failure is com.google.firebase.functions.FirebaseFunctionsException && failure.code == com.google.firebase.functions.FirebaseFunctionsException.Code.PERMISSION_DENIED -> "Secure account recovery was denied. Administrator roles require the trusted Firebase Auth claim; contact support if this is your account."
                    failure is java.net.UnknownHostException || failure is java.io.IOException -> "Network unavailable. Check your connection and retry."
                    failure is com.jetbase.telehealth.data.FirebaseRepository.DoctorProfileSaveException &&
                        failure.cause is com.google.firebase.firestore.FirebaseFirestoreException &&
                        (failure.cause as com.google.firebase.firestore.FirebaseFirestoreException).code ==
                        com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Your sign-in account exists, but Firestore denied profile creation. The app's Firebase project must have the current secure firestore.rules deployed. Retry after the rules are corrected."
                    failure is com.jetbase.telehealth.data.FirebaseRepository.DoctorProfileSaveException -> failure.message
                    failure is com.google.firebase.auth.FirebaseAuthUserCollisionException -> "An account already exists for this email. Sign in or reset your password."
                    failure is com.google.firebase.auth.FirebaseAuthWeakPasswordException -> "Choose a stronger password (at least 6 characters)."
                    failure is com.google.firebase.auth.FirebaseAuthInvalidCredentialsException -> "Check that the email address and password are valid."
                    failure is java.net.UnknownHostException -> "No network connection. Check your internet and try again."
                    else -> failure.message ?: "Could not create the account. Please try again."
                }
            }
            loading = false
        }
    }
}

private val SPECIALIZATION_OPTIONS = listOf(
    "General Practitioner", "Cardiology", "Dermatology", "Pediatrics", "Neurology",
    "Psychiatry", "Gynecology and Obstetrics", "Internal Medicine", "Surgery",
    "Orthopedics", "Ophthalmology", "Dentistry", "ENT", "Radiology",
    "Anesthesiology", "Emergency Medicine", "Family Medicine", "Other"
)

private val QUALIFICATION_OPTIONS = listOf(
    "Medical Doctor (MD)", "Bachelor of Medicine and Bachelor of Surgery (MBBS)",
    "Doctor of Dental Surgery (DDS)", "Bachelor of Science in Nursing (BSc Nursing)",
    "Master of Science (MSc)", "Doctor of Philosophy (PhD)", "Specialist Certification", "Other"
)

private val EXPERIENCE_OPTIONS = listOf(
    "Less than 1 year", "1–2 years", "3–5 years", "6–10 years",
    "11–15 years", "16–20 years", "More than 20 years"
)

private val BIOGRAPHY_OPTIONS = listOf(
    "Experienced Healthcare Professional", "Patient-Centered Medical Practitioner",
    "Specialist in Diagnosis and Treatment", "Preventive Healthcare Specialist",
    "Experienced Clinical Practitioner", "Academic and Research-Oriented Doctor",
    "Community Healthcare Practitioner", "Other"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RegistrationDropdown(
    label: String,
    value: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(14.dp)
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
            shape = fieldShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedTrailingIconColor = MaterialTheme.colorScheme.primary,
                unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
            shape = RoundedCornerShape(14.dp),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option, color = MaterialTheme.colorScheme.onSurface) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 16.dp,
                        vertical = 8.dp
                    )
                )
            }
        }
    }
}

@Composable
private fun AuthHeader(title: String, subtitle: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.HealthAndSafety, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary, modifier = androidx.compose.ui.Modifier.padding(8.dp))
        Text(title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AuthError(error: String?) {
    if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun LoginScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: AuthViewModel = viewModel(factory = AppViewModelFactory { AuthViewModel(repo) })
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            AuthHeader("Welcome back", "Sign in to continue to your care.")
            LabelledField(vm.email, vm::onEmail, "Email", keyboardType = androidx.compose.ui.text.input.KeyboardType.Email)
            PasswordField(vm.password, vm::onPassword)
            AuthError(vm.error)
            PrimaryButton("Sign in", {
                vm.login(onSuccess = { account ->
                    val destination = authenticatedAccountDestination(account)
                    navController.navigate(destination) {
                        popUpTo("auth_graph") { inclusive = true }
                        launchSingleTop = true
                    }
                }, onRecoveryRequired = { failure ->
                    navController.navigate("account-recovery") { launchSingleTop = true }
                    navController.currentBackStackEntry?.savedStateHandle?.set(ACCOUNT_RECOVERY_MESSAGE, accountFailureMessage(failure))
                    navController.currentBackStackEntry?.savedStateHandle?.set(ACCOUNT_RECOVERY_CODE, accountFailureCode(failure))
                })
            }, enabled = !vm.loading)
            TextButton(onClick = { navController.navigate("forgot") }) { Text("Forgot password?") }
            TextButton(onClick = { navController.navigate("register") }) { Text("New here? Create an account") }
        }
    }
}

@Composable
fun RegisterScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: AuthViewModel = viewModel(factory = AppViewModelFactory { AuthViewModel(repo) })
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AuthHeader("Create account", "Patient and doctor accounts are supported.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    text = "Patient",
                    onClick = { vm.setRole(false) },
                    modifier = Modifier.weight(1f),
                    enabled = !vm.loading,
                    selected = !vm.isDoctor
                )
                SecondaryButton(
                    text = "Doctor",
                    onClick = { vm.setRole(true) },
                    modifier = Modifier.weight(1f),
                    enabled = !vm.loading,
                    selected = vm.isDoctor
                )
            }
            LabelledField(vm.name, vm::onName, "Full name")
            LabelledField(vm.email, vm::onEmail, "Email", keyboardType = androidx.compose.ui.text.input.KeyboardType.Email)
            LabelledField(vm.phone, vm::onPhone, "Phone", keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone)
            PasswordField(vm.password, vm::onPassword)
            PasswordField(vm.confirmPassword, vm::onConfirm, "Confirm password")
            if (vm.isDoctor) {
                RegistrationDropdown("Specialization", vm.specialization, SPECIALIZATION_OPTIONS, vm::onSpecialization)
                if (vm.specialization == "Other") {
                    LabelledField(vm.customSpecialization, vm::onCustomSpecialization, "Enter specialization")
                }
                LabelledField(vm.licenseNumber, vm::onLicense, "Medical license number")
                RegistrationDropdown("Medical qualification", vm.qualifications, QUALIFICATION_OPTIONS, vm::onQualifications)
                if (vm.qualifications == "Other") {
                    LabelledField(vm.customQualification, vm::onCustomQualification, "Enter medical qualification")
                }
                RegistrationDropdown("Years of experience", vm.yearsExperience, EXPERIENCE_OPTIONS, vm::onYearsExperience)
                LabelledField(vm.hospital, vm::onHospital, "Hospital or clinic (optional)")
                RegistrationDropdown("Professional biography", vm.biography, BIOGRAPHY_OPTIONS, vm::onBiography)
                if (vm.biography == "Other") {
                    LabelledField(vm.customBiography, vm::onCustomBiography,
                        "Write your professional biography", maxLines = 4, singleLine = false)
                }
                Text("Doctor accounts remain pending until an administrator verifies your license.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AuthError(vm.error)
            if (vm.canRetryDoctorProfile) {
                PrimaryButton("Retry saving doctor profile", {
                    vm.retryDoctorProfile {
                        navController.navigate("verify") { launchSingleTop = true }
                    }
                }, enabled = !vm.loading)
            }
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
            PrimaryButton("Create account", {
                vm.register {
                    navController.navigate("verify") { launchSingleTop = true }
                }
            }, enabled = !vm.loading)
            TextButton(onClick = { navController.navigateUp() }) { Text("Already have an account? Sign in") }
        }
    }
}

@Composable
fun ForgotPasswordScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: AuthViewModel = viewModel(factory = AppViewModelFactory { AuthViewModel(repo) })
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AuthHeader("Reset password", "We will email you a secure reset link.")
            LabelledField(vm.email, vm::onEmail, "Email", keyboardType = androidx.compose.ui.text.input.KeyboardType.Email)
            AuthError(vm.error)
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            PrimaryButton("Send reset link", { vm.resetPassword() }, enabled = !vm.loading)
            TextButton(onClick = { navController.navigateUp() }) { Text("Back to sign in") }
        }
    }
}
