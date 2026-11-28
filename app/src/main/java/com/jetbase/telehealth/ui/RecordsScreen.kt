package com.jetbase.telehealth.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.MedicalRecord
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.isDoctor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RecordsViewModel(private val repo: TeleHealthRepository, private val patientId: String) : ViewModel() {
    val records: StateFlow<List<MedicalRecord>> = repo.observeMedicalRecords(patientId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val profile: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    fun add(record: MedicalRecord, uri: Uri?, fileName: String) = viewModelScope.launch {
        busy = true
        error = null
        message = null
        repo.addMedicalRecord(record.copy(patientId = patientId), uri, fileName)
            .onSuccess { message = "Record saved securely." }
            .onFailure { error = it.message ?: "The record could not be saved." }
        busy = false
    }

    fun delete(record: MedicalRecord) = viewModelScope.launch {
        repo.deleteMedicalRecord(record)
            .onSuccess { message = "Record deleted." }
            .onFailure { error = it.message ?: "The record could not be deleted." }
    }

    fun clearMessages() { error = null; message = null }
}

@Composable
fun RecordsScreen(navController: NavController, repo: TeleHealthRepository, patientId: String? = null) {
    val targetPatient = patientId ?: repo.currentUid().orEmpty()
    val vm: RecordsViewModel = viewModel(factory = AppViewModelFactory { RecordsViewModel(repo, targetPatient) })
    val records by vm.records.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(Config.RECORD_NOTE) }
    var summary by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var fileUri by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var patientLookup by remember { mutableStateOf("") }

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri)
            if (mime == "application/pdf" || mime?.startsWith("image/") == true) {
                fileUri = uri
                fileName = uri.displayName(context) ?: "document"
            } else {
                vm.error = "Only PDF and image documents are supported."
            }
        }
    }

    MainScaffold(title = "Health records", subtitle = "Secure medical information", currentRoute = "records",
        navController = navController) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (profile?.isDoctor() == true) {
                SectionCard(title = "Patient records") {
                    Text("Enter a patient account ID to view records they have authorized.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LabelledField(patientLookup, { patientLookup = it }, "Patient account ID")
                    PrimaryButton("Open records", {
                        if (patientLookup.isNotBlank()) {
                            navController.navigate("records/${patientLookup.trim()}")
                        }
                    })
                }
            }
            TextButton(onClick = { showAdd = !showAdd }) { Text(if (showAdd) "Hide form" else "+ Add record") }
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            vm.error?.let { ErrorBox(it) { vm.clearMessages() } }

            if (showAdd) {
                SectionCard(title = "New record") {
                    LabelledField(title, { title = it }, "Title")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Config.RECORD_NOTE, Config.RECORD_PRESCRIPTION, Config.RECORD_LAB_RESULT,
                            Config.RECORD_CONSULTATION, Config.RECORD_DOCUMENT).forEach { option ->
                            TextButton(onClick = { type = option }) {
                                Text(if (type == option) "✓ ${option.replace('_', ' ')}" else option.replace('_', ' '),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    LabelledField(summary, { summary = it }, "Summary", maxLines = 2, singleLine = false)
                    LabelledField(body, { body = it }, "Details", maxLines = 4, singleLine = false)
                    TextButton(onClick = { fileLauncher.launch("*/*") }) {
                        Icon(Icons.Filled.Description, contentDescription = null)
                        Text(if (fileName.isBlank()) "Attach PDF/image" else "Attached: $fileName")
                    }
                    PrimaryButton("Save record", {
                        vm.add(
                            MedicalRecord(
                                type = type, title = title.trim(), summary = summary.trim(),
                                body = body.trim()
                            ), fileUri, fileName
                        )
                        title = ""; summary = ""; body = ""; fileUri = null; fileName = ""; showAdd = false
                    }, enabled = title.isNotBlank() && !vm.busy)
                }
            }

            if (records.isEmpty()) EmptyState("No health records have been added yet.")
            else records.forEach { record ->
                SectionCard(title = record.title, trailing = {
                    Text(formatDateTime(record.createdAt), style = MaterialTheme.typography.labelSmall)
                }) {
                    StatusChip(record.type.replace('_', ' ').replaceFirstChar { it.uppercase() }, MaterialTheme.colorScheme.primary)
                    if (record.summary.isNotBlank()) Text(record.summary, style = MaterialTheme.typography.bodyMedium)
                    if (expanded == record.id) {
                        if (record.body.isNotBlank()) Text(record.body, style = MaterialTheme.typography.bodyMedium)
                        if (record.documentUrl.isNotBlank()) TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(record.documentUrl)))
                            }.onFailure { vm.error = "No app is available to open this document." }
                        }) {
                            Text("Open: ${record.documentName}")
                        }
                        Row {
                            TextButton(onClick = { deleteId = record.id }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                            TextButton(onClick = { expanded = null }) { Text("Collapse") }
                        }
                    } else {
                        TextButton(onClick = { expanded = record.id }) { Text("View") }
                    }
                }
            }
        }
    }

    if (deleteId != null) {
        ConfirmDialog("Delete record?", "This removes the record and any attached document.",
            confirmLabel = "Delete", destructive = true,
            onConfirm = {
                records.firstOrNull { it.id == deleteId }?.let { vm.delete(it) }
                deleteId = null
            }, onDismiss = { deleteId = null })
    }
}

private fun Uri.displayName(context: Context): String? {
    context.contentResolver.query(this, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) return cursor.getString(index)
    }
    return lastPathSegment
}
