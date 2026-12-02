package com.jetbase.telehealth.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assignment
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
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

private val RECORD_CATEGORIES = listOf(
    null to "All",
    Config.RECORD_NOTE to "Medical History",
    Config.RECORD_PRESCRIPTION to "Prescriptions",
    Config.RECORD_CONSULTATION to "Consultations",
    Config.RECORD_LAB_RESULT to "Lab Results",
    Config.RECORD_DOCUMENT to "Documents"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordsScreen(navController: NavController, repo: TeleHealthRepository, patientId: String? = null) {
    val targetPatient = patientId ?: repo.currentUid().orEmpty()
    val vm: RecordsViewModel = viewModel(factory = AppViewModelFactory { RecordsViewModel(repo, targetPatient) })
    val records by vm.records.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val tokens = TeleHealthThemeTokens.colors

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<MedicalRecord?>(null) }
    var showAddSheet by remember { mutableStateOf(false) }
    var patientLookup by remember { mutableStateOf("") }

    var title by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(Config.RECORD_NOTE) }
    var summary by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var fileUri by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf("") }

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

    val filteredRecords = remember(records, searchQuery, selectedCategory) {
        val term = searchQuery.trim()
        records.filter { record ->
            (selectedCategory == null || record.type == selectedCategory) &&
                (term.isBlank() || listOf(record.title, record.summary, record.body, record.createdByName, record.documentName)
                    .any { it.contains(term, ignoreCase = true) })
        }
    }

    TeleHealthScaffold(
        title = "Medical Records",
        subtitle = if (patientId != null && patientId != repo.currentUid()) "Authorized patient view" else "Private clinical archive",
        currentRoute = "records",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() },
        actions = {
            IconButton(onClick = { showAddSheet = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Add medical record")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Privacy notice
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = tokens.primarySoft,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Protected medical records. Only you and doctors you explicitly authorize can view these files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (profile?.isDoctor() == true) {
                item {
                    SectionCard(
                        title = "Open Patient Records",
                        subtitle = "Enter a patient account ID where access was granted"
                    ) {
                        CustomTextField(
                            value = patientLookup,
                            onValueChange = { patientLookup = it },
                            label = "Patient account ID"
                        )
                        PrimaryButton(
                            text = "Load Patient Records",
                            onClick = {
                                if (patientLookup.isNotBlank()) {
                                    navController.navigate("records/${patientLookup.trim()}")
                                }
                            },
                            enabled = patientLookup.isNotBlank()
                        )
                    }
                }
            }

            item {
                TeleHealthSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search prescriptions, notes, labs…"
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RECORD_CATEGORIES.forEach { (cat, label) ->
                        TeleHealthFilterChip(
                            label = label,
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat }
                        )
                    }
                }
            }

            vm.message?.let { msg ->
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = tokens.successContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            color = tokens.success,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
            vm.error?.let { err ->
                item { ErrorState(err, onRetry = { vm.clearMessages() }) }
            }

            if (filteredRecords.isEmpty()) {
                item {
                    SectionCard {
                        EmptyState(
                            title = if (records.isEmpty()) "No medical records yet" else "No matching records",
                            message = if (records.isEmpty()) {
                                "Upload lab results, prescriptions, or clinical notes to keep everything organized."
                            } else {
                                "Try clearing your search or selecting another category."
                            },
                            actionLabel = "Add Medical Record",
                            onAction = { showAddSheet = true },
                            icon = Icons.Rounded.Description
                        )
                    }
                }
            } else {
                items(filteredRecords, key = { it.id }) { record ->
                    val isExpanded = expandedId == record.id
                    val meta = recordCategoryMeta(record.type, tokens)

                    SectionCard(
                        onClick = { expandedId = if (isExpanded) null else record.id }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = meta.color.copy(alpha = 0.13f),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Icon(
                                    imageVector = meta.icon,
                                    contentDescription = null,
                                    tint = meta.color,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = record.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StatusBadge(text = meta.label, color = meta.color, showDot = false)
                                    Text(
                                        text = formatDateTime(record.createdAt, withTime = false),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (record.summary.isNotBlank()) {
                                    Text(
                                        text = record.summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (isExpanded) 10 else 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                if (record.createdByName.isNotBlank()) {
                                    Text(
                                        text = "Recorded by ${record.createdByName} • ${formatDateTime(record.createdAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (record.body.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = tokens.surfaceSecondary,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = record.body,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (record.documentUrl.isNotBlank()) {
                                        TextButton(onClick = {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(record.documentUrl)))
                                            }.onFailure { vm.error = "No app is available to open this document." }
                                        }) {
                                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.size(6.dp))
                                            Text(record.documentName.ifBlank { "Open Attachment" })
                                        }
                                    } else {
                                        Spacer(Modifier.size(1.dp))
                                    }
                                    if (record.patientId == repo.currentUid()) {
                                        TextButton(onClick = { deleteTarget = record }) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = null,
                                                tint = tokens.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.size(4.dp))
                                            Text("Delete", color = tokens.error)
                                        }
                                    }
                                }
                                TextButton(onClick = {
                                    navController.navigate("record/$targetPatient/${record.id}")
                                }) {
                                    Text("Open full record")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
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
                Text("Add Medical Record", style = MaterialTheme.typography.titleLarge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RECORD_CATEGORIES.drop(1).forEach { (cat, label) ->
                        TeleHealthFilterChip(
                            label = label,
                            selected = type == cat,
                            onClick = { if (cat != null) type = cat }
                        )
                    }
                }
                CustomTextField(title, { title = it }, "Title", placeholder = "e.g., Blood panel results")
                CustomTextField(summary, { summary = it }, "Summary (optional)", maxLines = 2, singleLine = false)
                CustomTextField(body, { body = it }, "Clinical notes / details", maxLines = 4, singleLine = false)
                SecondaryButton(
                    text = if (fileName.isBlank()) "Attach PDF or Image" else "Attached: $fileName",
                    onClick = { fileLauncher.launch("*/*") },
                    icon = Icons.Rounded.UploadFile
                )
                PrimaryButton(
                    text = "Save Record",
                    onClick = {
                        vm.add(
                            MedicalRecord(
                                type = type,
                                title = title.trim(),
                                summary = summary.trim(),
                                body = body.trim()
                            ),
                            fileUri,
                            fileName
                        )
                        title = ""; summary = ""; body = ""; fileUri = null; fileName = ""
                        showAddSheet = false
                    },
                    enabled = title.isNotBlank(),
                    loading = vm.busy
                )
            }
        }
    }

    deleteTarget?.let { target ->
        ConfirmationDialog(
            title = "Delete medical record?",
            message = "This permanently removes \"${target.title}\" and any attached document.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                vm.delete(target)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

private data class RecordCategoryMeta(val label: String, val icon: ImageVector, val color: Color)

@Composable
private fun recordCategoryMeta(type: String, tokens: com.jetbase.telehealth.ui.theme.TeleHealthExtendedColors): RecordCategoryMeta =
    when (type) {
        Config.RECORD_PRESCRIPTION -> RecordCategoryMeta("Prescription", Icons.Rounded.Medication, tokens.warning)
        Config.RECORD_LAB_RESULT -> RecordCategoryMeta("Lab Result", Icons.Rounded.Science, MaterialTheme.colorScheme.secondary)
        Config.RECORD_CONSULTATION -> RecordCategoryMeta("Consultation", Icons.Rounded.MedicalServices, tokens.success)
        Config.RECORD_DOCUMENT -> RecordCategoryMeta("Document", Icons.Rounded.Description, MaterialTheme.colorScheme.primary)
        else -> RecordCategoryMeta("Medical Note", Icons.Rounded.Assignment, MaterialTheme.colorScheme.primary)
    }

private fun Uri.displayName(context: Context): String? {
    context.contentResolver.query(this, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) return cursor.getString(index)
    }
    return lastPathSegment
}
