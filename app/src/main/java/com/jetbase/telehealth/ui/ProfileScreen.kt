package com.jetbase.telehealth.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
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
        error = null; message = null
        repo.updateProfile(profile)
            .onSuccess { message = "Profile updated." }
            .onFailure { error = it.message ?: "Profile could not be updated." }
    }

    fun saveContact(contact: EmergencyContact) = viewModelScope.launch {
        error = null; message = null
        repo.saveEmergencyContact(contact)
            .onSuccess { message = "Emergency contact saved." }
            .onFailure { error = it.message ?: "Contact could not be saved." }
    }

    fun deleteContact(id: String) = viewModelScope.launch {
        error = null; message = null
        repo.deleteEmergencyContact(id)
            .onFailure { error = it.message ?: "Contact could not be removed." }
    }

    fun grantDoctorAccess(doctorId: String) = viewModelScope.launch {
        error = null; message = null
        repo.authorizeDoctor(doctorId)
            .onSuccess { message = "Doctor can now view your treatment records." }
            .onFailure { error = it.message ?: "Access could not be granted." }
    }

    fun revokeDoctorAccess(doctorId: String) = viewModelScope.launch {
        error = null; message = null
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: ProfileViewModel = viewModel(factory = AppViewModelFactory { ProfileViewModel(repo) })
    val profile by vm.profile.collectAsStateWithLifecycle()
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val authorizations by vm.authorizations.collectAsStateWithLifecycle()
    val darkTheme by ThemeController.darkTheme.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val tokens = TeleHealthThemeTokens.colors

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

    var showEditProfile by remember { mutableStateOf(false) }
    var showAddContact by remember { mutableStateOf(false) }
    var showPrivacySheet by remember { mutableStateOf(false) }
    var showHelpSheet by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    LaunchedEffect(profile) {
        profile?.let {
            fullName = it.fullName; phone = it.phone; city = it.city; bio = it.bio
            specialization = it.specialization; qualifications = it.qualifications
        }
    }

    TeleHealthScaffold(
        title = "Profile",
        subtitle = "Account, privacy & preferences",
        currentRoute = "profile",
        navController = navController,
        actions = {
            IconButton(onClick = { navController.navigate("edit-profile") }) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit profile")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 20.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Profile Summary Card
            val current = profile
            if (current == null) {
                LoadingIndicator("Loading profile…")
            } else {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileAvatar(name = current.fullName, size = 68.dp, verified = current.verified)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = current.fullName.ifBlank { "TeleHealth User" },
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = current.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusBadge(
                                    text = current.role.replaceFirstChar { it.uppercase() },
                                    color = MaterialTheme.colorScheme.primary,
                                    showDot = false
                                )
                                StatusBadge(
                                    text = if (current.verified) "Verified" else "Standard",
                                    color = if (current.verified) tokens.success else tokens.warning
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    InfoRow(Icons.Rounded.Email, "Email", current.email.ifBlank { "Not set" })
                    InfoRow(Icons.Rounded.Phone, "Phone Number", current.phone.ifBlank { "Not set" })
                    if (current.city.isNotBlank()) {
                        InfoRow(Icons.Rounded.LocationCity, "City", current.city)
                    }

                    SecondaryButton(
                        text = "Edit Profile",
                        onClick = { navController.navigate("edit-profile") },
                        icon = Icons.Rounded.Edit
                    )
                }
            }

            vm.message?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tokens.successContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, color = tokens.success, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                }
            }
            vm.error?.let { ErrorState(it, onRetry = { vm.clearMessages() }) }

            // Emergency Contacts
            SectionCard(
                title = "Emergency Contacts",
                subtitle = "Notified during Emergency SOS",
                trailing = {
                    Row {
                        TextButton(onClick = { showAddContact = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Add")
                        }
                        TextButton(onClick = { navController.navigate("emergency-contacts") }) {
                            Text("Manage")
                        }
                    }
                }
            ) {
                if (contacts.isEmpty()) {
                    Text(
                        text = "No emergency contacts saved yet. Add someone you trust for SOS alerts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    contacts.forEach { contact ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Contacts, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column {
                                    Text(
                                        text = "${contact.name}${if (contact.relationship.isNotBlank()) " • ${contact.relationship}" else ""}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = contact.phone,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            IconButton(onClick = { vm.deleteContact(contact.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = tokens.error)
                            }
                        }
                    }
                }
            }

            // Account Settings, Theme, Notifications, Privacy & Support
            SectionCard(title = "Settings & Preferences", contentPadding = PaddingValues(12.dp)) {
                ClickableRow(
                    title = "Dark Theme",
                    subtitle = if (darkTheme) "Dark healthcare palette active" else "Light healthcare palette active",
                    icon = Icons.Rounded.DarkMode,
                    trailing = {
                        Switch(
                            checked = darkTheme,
                            onCheckedChange = { ThemeController.setDarkTheme(it, context) }
                        )
                    },
                    onClick = { ThemeController.setDarkTheme(!darkTheme, context) }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ClickableRow(
                    title = "Notifications & Inbox",
                    subtitle = "View alerts and manage system notification settings",
                    icon = Icons.Rounded.Notifications,
                    onClick = { navController.navigate("notifications") }
                )
                ClickableRow(
                    title = "System Notification Preferences",
                    subtitle = "Configure Android channels & permissions",
                    icon = Icons.Rounded.Badge,
                    onClick = {
                        runCatching {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                            context.startActivity(intent)
                        }
                    }
                )
                if (current?.isDoctor() != true) {
                    ClickableRow(
                        title = "Privacy & Record Access",
                        subtitle = "${authorizations.size} authorized doctor${if (authorizations.size == 1) "" else "s"}",
                        icon = Icons.Rounded.Shield,
                        onClick = { showPrivacySheet = true }
                    )
                }
                ClickableRow(
                    title = "Help & Support",
                    subtitle = "Consultation guide, privacy policy & emergency info",
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    onClick = { showHelpSheet = true }
                )
                ClickableRow(
                    title = "Open all settings",
                    subtitle = "Account security, preferences, and privacy",
                    icon = Icons.Rounded.Lock,
                    onClick = { navController.navigate("settings") }
                )
            }

            SecondaryButton(
                text = "Sign Out",
                onClick = { confirmLogout = true },
                icon = Icons.AutoMirrored.Rounded.Logout,
                contentColor = tokens.error
            )
        }
    }

    // Edit Profile Sheet
    if (showEditProfile && profile != null) {
        ModalBottomSheet(
            onDismissRequest = { showEditProfile = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val current = profile!!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Edit Profile", style = MaterialTheme.typography.titleLarge)
                CustomTextField(fullName, { fullName = it }, "Full name", leadingIcon = Icons.Rounded.Person)
                CustomTextField(phone, { phone = it }, "Phone number", keyboardType = KeyboardType.Phone, leadingIcon = Icons.Rounded.Phone)
                CustomTextField(city, { city = it }, "City", leadingIcon = Icons.Rounded.LocationCity)
                CustomTextField(bio, { bio = it }, "About you", maxLines = 3, singleLine = false)
                if (current.isDoctor()) {
                    CustomTextField(specialization, { specialization = it }, "Specialization")
                    CustomTextField(qualifications, { qualifications = it }, "Qualifications", maxLines = 3, singleLine = false)
                }
                PrimaryButton(
                    text = "Save Changes",
                    onClick = {
                        vm.saveProfile(
                            current.copy(
                                fullName = fullName,
                                phone = phone,
                                city = city,
                                bio = bio,
                                specialization = specialization,
                                qualifications = qualifications
                            )
                        )
                        showEditProfile = false
                    },
                    enabled = fullName.isNotBlank()
                )
            }
        }
    }

    // Add Emergency Contact Sheet
    if (showAddContact) {
        ModalBottomSheet(
            onDismissRequest = { showAddContact = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Add Emergency Contact", style = MaterialTheme.typography.titleLarge)
                CustomTextField(contactName, { contactName = it }, "Contact name", leadingIcon = Icons.Rounded.Person)
                CustomTextField(contactPhone, { contactPhone = it }, "Phone number", keyboardType = KeyboardType.Phone, leadingIcon = Icons.Rounded.Phone)
                CustomTextField(relationship, { relationship = it }, "Relationship (e.g., Spouse, Parent)")
                PrimaryButton(
                    text = "Save Contact",
                    onClick = {
                        vm.saveContact(
                            EmergencyContact(
                                name = contactName.trim(),
                                phone = contactPhone.trim(),
                                relationship = relationship.trim()
                            )
                        )
                        contactName = ""; contactPhone = ""; relationship = ""
                        showAddContact = false
                    },
                    enabled = contactName.isNotBlank() && contactPhone.isNotBlank()
                )
            }
        }
    }

    // Privacy & Record Access Sheet
    if (showPrivacySheet) {
        ModalBottomSheet(
            onDismissRequest = { showPrivacySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Privacy & Record Access", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    "Only doctors you explicitly authorize (or book confirmed consultations with) can view your medical records.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (authorizations.isEmpty()) {
                    Text("No doctors currently have manual record access.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    authorizations.forEach { auth ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = tokens.surfaceSecondary,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(auth.doctorName.ifBlank { "Doctor" }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("ID: ${auth.doctorId.take(12)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { vm.revokeDoctorAccess(auth.doctorId) }) {
                                    Text("Revoke", color = tokens.error)
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                CustomTextField(doctorId, { doctorId = it }, "Grant access by Doctor Account ID")
                PrimaryButton(
                    text = "Grant Record Access",
                    onClick = {
                        if (doctorId.isNotBlank()) {
                            vm.grantDoctorAccess(doctorId.trim())
                            doctorId = ""
                        }
                    },
                    enabled = doctorId.isNotBlank()
                )
            }
        }
    }

    // Help & Support Sheet
    if (showHelpSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHelpSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Help & Support", style = MaterialTheme.typography.titleLarge)
                InfoRow(
                    icon = Icons.Rounded.Shield,
                    label = "Privacy & Security",
                    value = "All appointments, chats, and medical records are protected by strict user-scoped access rules."
                )
                InfoRow(
                    icon = Icons.Rounded.Notifications,
                    label = "Video Consultations",
                    value = "Once a doctor confirms your booking, join securely from Appointments or Home up to 15 minutes before start time."
                )
                InfoRow(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    label = "Medical Disclaimer",
                    value = "Symptom Checker provides general triage guidance only and never replaces clinical evaluation. In emergencies, call local emergency services immediately."
                )
            }
        }
    }

    if (confirmLogout) {
        ConfirmationDialog(
            title = "Sign out?",
            message = "You will need to sign in again to access your appointments and records.",
            confirmLabel = "Sign out",
            destructive = true,
            onConfirm = {
                confirmLogout = false
                vm.logout()
            },
            onDismiss = { confirmLogout = false }
        )
    }
}

@Composable
fun NotificationsScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: ProfileViewModel = viewModel(factory = AppViewModelFactory { ProfileViewModel(repo) })
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors

    TeleHealthScaffold(
        title = "Notifications",
        subtitle = "Appointments, messages & reminders",
        currentRoute = "notifications",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() },
        actions = {
            if (notifications.any { !it.read }) {
                TextButton(onClick = { vm.markAllRead() }) {
                    Text("Mark all read")
                }
            }
        }
    ) { padding ->
        if (notifications.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                EmptyState(
                    title = "All caught up",
                    message = "Appointment confirmations, chat alerts, and updates will appear here.",
                    icon = Icons.Rounded.Notifications
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding()),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(notifications, key = { it.id }) { notification ->
                    SectionCard(
                        containerColor = if (!notification.read) tokens.primarySoft.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surface,
                        onClick = {
                            vm.markRead(notification)
                            if (isSupportedAppRoute(notification.route)) {
                                runCatching { navController.navigate(notification.route) }
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = notification.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            if (!notification.read) {
                                StatusBadge(text = "New", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Text(
                            text = notification.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatDateTime(notification.createdAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
