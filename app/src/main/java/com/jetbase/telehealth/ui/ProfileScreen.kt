package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.AppNotification
import com.jetbase.telehealth.data.DoctorAuthorization
import com.jetbase.telehealth.data.EmergencyContact
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.isDoctor
import com.jetbase.telehealth.ui.theme.Amber
import com.jetbase.telehealth.ui.theme.Green
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ProfileViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    val profile: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val contacts: StateFlow<List<EmergencyContact>> = repo.observeEmergencyContacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val authorizations: StateFlow<List<DoctorAuthorization>> = repo.observeDoctorAuthorizations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val notifications: StateFlow<List<AppNotification>> = repo.observeNotifications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun saveProfile(profile: UserProfile) = viewModelScope.launch {
        repo.updateProfile(profile)
            .onSuccess { message = "Profile updated." }
            .onFailure { error = it.message ?: "Profile could not be updated." }
    }

    fun saveContact(contact: EmergencyContact) = viewModelScope.launch {
        repo.saveEmergencyContact(contact)
            .onSuccess { message = "Emergency contact saved." }
            .onFailure { error = it.message ?: "Contact could not be saved." }
    }

    fun deleteContact(id: String) = viewModelScope.launch {
        repo.deleteEmergencyContact(id)
            .onFailure { error = it.message ?: "Contact could not be removed." }
    }

    fun grantDoctorAccess(doctorId: String) = viewModelScope.launch {
        repo.authorizeDoctor(doctorId)
            .onSuccess { message = "Doctor can now view your treatment records." }
            .onFailure { error = it.message ?: "Access could not be granted." }
    }

    fun revokeDoctorAccess(doctorId: String) = viewModelScope.launch {
        repo.revokeDoctorAuthorization(doctorId)
            .onSuccess { message = "Record access revoked." }
            .onFailure { error = it.message ?: "Access could not be revoked." }
    }

    fun markRead(notification: AppNotification) = viewModelScope.launch {
        repo.markNotificationRead(notification.id)
    }

    fun markAllRead() = viewModelScope.launch { repo.markAllNotificationsRead() }
    fun logout() = repo.logout()
    fun clearMessages() { error = null; message = null }
}

@Composable
fun ProfileScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: ProfileViewModel = viewModel(factory = AppViewModelFactory { ProfileViewModel(repo) })
    val profile by vm.profile.collectAsStateWithLifecycle()
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val authorizations by vm.authorizations.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var fullName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var specialization by remember { mutableStateOf("") }
    var qualifications by remember { mutableStateOf("") }
    var contactName by remember { mutableStateOf("") }
    var contactPhone by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    var doctorId by remember { mutableStateOf("") }
    var darkTheme by remember { mutableStateOf(ThemeController.darkTheme.value) }
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffect(profile) {
        profile?.let {
            fullName = it.fullName; phone = it.phone; city = it.city; bio = it.bio
            specialization = it.specialization; qualifications = it.qualifications
        }
    }

    MainScaffold(title = "Profile", subtitle = "Account and preferences", currentRoute = "profile",
        navController = navController, isDoctor = profile?.isDoctor() == true) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            profile?.let { current ->
                SectionCard(title = "Account") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Avatar(current.fullName)
                        Column {
                            Text(current.fullName, style = MaterialTheme.typography.titleMedium)
                            Text(current.email, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusChip(current.role.replaceFirstChar { it.uppercase() }, MaterialTheme.colorScheme.primary)
                                StatusChip(if (current.verified) "Verified" else "Pending verification",
                                    if (current.verified) Green else Amber)
                            }
                        }
                    }
                    LabelledField(fullName, { fullName = it }, "Full name")
                    LabelledField(phone, { phone = it }, "Phone")
                    LabelledField(city, { city = it }, "City")
                    LabelledField(bio, { bio = it }, "About you", maxLines = 3, singleLine = false)
                    if (current.isDoctor()) {
                        LabelledField(specialization, { specialization = it }, "Specialization")
                        LabelledField(qualifications, { qualifications = it }, "Qualifications", maxLines = 3, singleLine = false)
                    }
                    vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    PrimaryButton("Save profile", {
                        vm.saveProfile(current.copy(fullName = fullName, phone = phone, city = city, bio = bio,
                            specialization = specialization, qualifications = qualifications))
                    })
                }
            }

            if (profile?.isDoctor() != true) {
                SectionCard(title = "Record access") {
                    Text("Only doctors you approve can view your treatment records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (authorizations.isEmpty()) {
                        Text("No doctors have been granted access.", style = MaterialTheme.typography.bodyMedium)
                    } else authorizations.forEach { authorization ->
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(authorization.doctorName.ifBlank { "Doctor" },
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(authorization.doctorId.take(12), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { vm.revokeDoctorAccess(authorization.doctorId) }) {
                                Text("Revoke", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    LabelledField(doctorId, { doctorId = it }, "Doctor account ID")
                    SecondaryButton("Grant record access", {
                        if (doctorId.isNotBlank()) {
                            vm.grantDoctorAccess(doctorId.trim())
                            doctorId = ""
                        }
                    })
                }
            }

            SectionCard(title = "Appearance") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Dark theme")
                    Switch(checked = darkTheme, onCheckedChange = {
                        darkTheme = it
                        ThemeController.setDarkTheme(it, context)
                    })
                }
            }

            SectionCard(title = "Emergency contacts") {
                contacts.forEach { contact ->
                    Row(horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("${contact.name} (${contact.relationship})", style = MaterialTheme.typography.bodyMedium)
                            Text(contact.phone, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { vm.deleteContact(contact.id) }) { Text("Remove") }
                    }
                }
                LabelledField(contactName, { contactName = it }, "Name")
                LabelledField(contactPhone, { contactPhone = it }, "Phone")
                LabelledField(relationship, { relationship = it }, "Relationship")
                SecondaryButton("Add contact", {
                    vm.saveContact(EmergencyContact(name = contactName.trim(), phone = contactPhone.trim(),
                        relationship = relationship.trim()))
                    contactName = ""; contactPhone = ""; relationship = ""
                })
            }

            SecondaryButton("Sign out", { confirmLogout = true })
        }
    }

    if (confirmLogout) {
        ConfirmDialog("Sign out?", "You will need to sign in again to access your records.",
            confirmLabel = "Sign out", onConfirm = { vm.logout() }, onDismiss = { confirmLogout = false })
    }
}

@Composable
fun NotificationsScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: ProfileViewModel = viewModel(factory = AppViewModelFactory { ProfileViewModel(repo) })
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    MainScaffold(title = "Notifications", subtitle = "Appointment, message and medication updates",
        currentRoute = "notifications", navController = navController) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (notifications.isEmpty()) EmptyState("No notifications yet.")
            else {
                TextButton(onClick = { vm.markAllRead() }) { Text("Mark all as read") }
                notifications.forEach { notification ->
                    androidx.compose.material3.Card(onClick = {
                        vm.markRead(notification)
                        if (isSupportedAppRoute(notification.route)) {
                            runCatching { navController.navigate(notification.route) }
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(notification.title, style = MaterialTheme.typography.titleMedium)
                                if (!notification.read) StatusChip("New", MaterialTheme.colorScheme.primary)
                            }
                            Text(notification.body, style = MaterialTheme.typography.bodyMedium)
                            Text(formatDateTime(notification.createdAt), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
