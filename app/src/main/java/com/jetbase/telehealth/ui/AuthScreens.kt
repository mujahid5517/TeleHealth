package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.TeleHealthRepository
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
    var licenseNumber by mutableStateOf("")
        private set
    var qualifications by mutableStateOf("")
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
    fun onSpecialization(v: String) { specialization = v }
    fun onLicense(v: String) { licenseNumber = v }
    fun onQualifications(v: String) { qualifications = v }
    fun clearError() { error = null }

    fun login(onSuccess: () -> Unit) = execute {
        require(isValidEmail(email)) { "Enter a valid email address." }
        require(password.length >= 6) { "Password must be at least 6 characters." }
        repo.login(email, password).getOrThrow()
        onSuccess()
    }

    fun register(onSuccess: () -> Unit) = execute {
        require(name.isNotBlank()) { "Enter your full name." }
        require(isValidEmail(email)) { "Enter a valid email address." }
        require(isValidPhone(phone)) { "Enter a valid phone number." }
        require(password.length >= 6) { "Password must be at least 6 characters." }
        require(password == confirmPassword) { "Passwords do not match." }
        if (isDoctor) {
            repo.registerDoctor(name, email, password, phone, specialization, licenseNumber, qualifications).getOrThrow()
            message = "Doctor account created. An administrator must verify your credentials before you can see patients."
        } else {
            repo.registerPatient(name, email, password, phone).getOrThrow()
            onSuccess()
        }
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
            runCatching { block() }.onFailure { error = it.message ?: "Something went wrong." }
            loading = false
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
            PrimaryButton("Sign in", { vm.login { } }, enabled = !vm.loading)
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
                SecondaryButton("Patient", { vm.setRole(false) }, Modifier.weight(1f), enabled = !vm.isDoctor)
                SecondaryButton("Doctor", { vm.setRole(true) }, Modifier.weight(1f), enabled = vm.isDoctor)
            }
            LabelledField(vm.name, vm::onName, "Full name")
            LabelledField(vm.email, vm::onEmail, "Email", keyboardType = androidx.compose.ui.text.input.KeyboardType.Email)
            LabelledField(vm.phone, vm::onPhone, "Phone", keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone)
            PasswordField(vm.password, vm::onPassword)
            PasswordField(vm.confirmPassword, vm::onConfirm, "Confirm password")
            if (vm.isDoctor) {
                LabelledField(vm.specialization, vm::onSpecialization, "Specialization")
                LabelledField(vm.licenseNumber, vm::onLicense, "Medical license number")
                LabelledField(vm.qualifications, vm::onQualifications, "Qualifications", maxLines = 3, singleLine = false)
                Text("Doctor accounts remain pending until an administrator verifies your license.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AuthError(vm.error)
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
            PrimaryButton("Create account", { vm.register { } }, enabled = !vm.loading)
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
