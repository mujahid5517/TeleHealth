package com.jetbase.telehealth.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.Appointment
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.VideoMeetingInfo
import com.jetbase.telehealth.data.formatDateTime
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.jitsi.meet.sdk.JitsiMeetActivity
import org.jitsi.meet.sdk.JitsiMeetConferenceOptions
import org.jitsi.meet.sdk.JitsiMeetUserInfo
import java.net.URL

class VideoViewModel(private val repo: TeleHealthRepository, private val appointmentId: String) : ViewModel() {
    val appointment: StateFlow<Appointment?> = repo.observeAppointment(appointmentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
        private set

    suspend fun meetingInfo(): Result<VideoMeetingInfo> = repo.getVideoMeetingInfo(appointmentId)

    fun complete() = viewModelScope.launch {
        repo.completeAppointment(appointmentId)
            .onSuccess { message = "Consultation marked complete." }
            .onFailure { error = it.message ?: "Could not complete the consultation." }
    }

    fun clearError() { error = null }
}

@Composable
fun VideoCallScreen(navController: NavController, repo: TeleHealthRepository, appointmentId: String) {
    val vm: VideoViewModel = viewModel(factory = AppViewModelFactory { VideoViewModel(repo, appointmentId) })
    val appointment by vm.appointment.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissionDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allowed = results.values.all { it }
        if (allowed) scope.launch { joinMeeting(vm, context, navController) } else permissionDenied = true
    }

    Scaffold(topBar = { AppTopBar("Video consultation", "Secure Jitsi meeting", onBack = { navController.navigateUp() }) }) { padding ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (appointment == null) LoadingBox("Loading consultation…")
            else {
                val a = appointment!!
                SectionCard(title = "Consultation details") {
                    Text("Patient: ${a.patientName}", style = MaterialTheme.typography.bodyLarge)
                    Text("Doctor: ${a.doctorName}", style = MaterialTheme.typography.bodyLarge)
                    Text(formatDateTime(a.startAt), style = MaterialTheme.typography.bodyMedium)
                    StatusChip(a.status.replaceFirstChar { it.uppercase() },
                        if (a.status == Config.APPOINTMENT_CONFIRMED) com.jetbase.telehealth.ui.theme.Green
                        else com.jetbase.telehealth.ui.theme.Amber)
                }
                SectionCard(title = "Before you join") {
                    Text("Microphone and camera access are required. The meeting room is private and its identifier is never displayed.",
                        style = MaterialTheme.typography.bodyMedium)
                    if (a.status != Config.APPOINTMENT_CONFIRMED) {
                        Text("The doctor must confirm this appointment before the consultation can start.",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    if (permissionDenied) Text("Camera and microphone permissions were denied. Enable them in system settings.",
                        color = MaterialTheme.colorScheme.error)
                }
                androidx.compose.material3.Button(onClick = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }, enabled = a.status == Config.APPOINTMENT_CONFIRMED,
                    modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.material3.Icon(Icons.Filled.VideoCall, contentDescription = null)
                    Text(" Join consultation")
                }
                if (repo.currentUid() == a.doctorId && a.status == Config.APPOINTMENT_CONFIRMED) {
                    SecondaryButton("End consultation", { vm.complete() })
                }
            }
        }
    }
}

private suspend fun joinMeeting(vm: VideoViewModel, context: android.content.Context, navController: NavController) {
    val info = vm.meetingInfo()
    info.onSuccess { meeting ->
        val options = JitsiMeetConferenceOptions.Builder()
            .setServerURL(URL(meeting.serverUrl))
            .setRoom(meeting.roomName)
            .setSubject(meeting.subject)
            .setUserInfo(JitsiMeetUserInfo().apply { displayName = meeting.displayName })
            .build()
        JitsiMeetActivity.launch(context, options)
    }.onFailure { error ->
        vm.error = error.message ?: "Unable to join the consultation."
    }
}
