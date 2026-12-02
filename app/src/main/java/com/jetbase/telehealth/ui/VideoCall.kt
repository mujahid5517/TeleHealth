package com.jetbase.telehealth.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.jetbase.telehealth.ui.theme.ErrorRed
import com.jetbase.telehealth.ui.theme.Success
import com.jetbase.telehealth.ui.theme.TealPrimary
import com.jetbase.telehealth.ui.theme.Warning
import kotlinx.coroutines.delay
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

    fun complete(onCompleted: () -> Unit) = viewModelScope.launch {
        repo.completeAppointment(appointmentId)
            .onSuccess { message = "Consultation marked complete."; onCompleted() }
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

    var micMuted by remember { mutableStateOf(false) }
    var cameraOff by remember { mutableStateOf(false) }
    var frontCamera by remember { mutableStateOf(true) }
    var callActive by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var permissionDenied by remember { mutableStateOf(false) }
    var jitsiWasLaunched by remember { mutableStateOf(false) }

    val conferenceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (jitsiWasLaunched) {
            jitsiWasLaunched = false
            callActive = false
            navController.navigate("call-ended/$appointmentId/$callSeconds") {
                popUpTo("video/$appointmentId") { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(callActive) {
        if (callActive) {
            while (true) {
                delay(1000L)
                callSeconds++
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allowed = results.values.all { it }
        if (allowed) {
            permissionDenied = false
            connecting = true
            scope.launch {
                val intent = joinMeeting(vm, context, micMuted, cameraOff, frontCamera)
                connecting = false
                if (intent != null) {
                    jitsiWasLaunched = true
                    callActive = true
                    conferenceLauncher.launch(intent)
                }
            }
        } else {
            permissionDenied = true
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "callPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "pulseScale"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A141B), Color(0xFF0F222B), Color(0xFF091117))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (appointment == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator("Preparing consultation room…")
            }
        } else {
            val a = appointment!!
            val isDoctorUser = repo.currentUid() == a.doctorId
            val counterpartName = if (isDoctorUser) a.patientName else a.doctorName
            val isConfirmed = a.status == Config.APPOINTMENT_CONFIRMED
            val statusText = when {
                a.status == Config.APPOINTMENT_COMPLETED -> "Consultation Ended"
                a.status == Config.APPOINTMENT_CANCELLED -> "Cancelled"
                !isConfirmed -> "Awaiting Confirmation"
                connecting -> "Connecting to Jitsi…"
                callActive -> "Connected • Encrypted"
                else -> "Ready to Join"
            }
            val statusColor = when {
                callActive || isConfirmed -> Success
                a.status == Config.APPOINTMENT_CANCELLED -> ErrorRed
                else -> Warning
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Overlay Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { navController.navigateUp() },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = counterpartName.ifBlank { "Consultation" },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Text(
                                text = if (callActive) "$statusText • ${formatDuration(callSeconds)}" else statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Encrypted room",
                                tint = TealPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Full-screen Video Viewport Stage
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 18.dp),
                    shape = RoundedCornerShape(28.dp),
                    color = Color(0xFF13242E),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size(124.dp)
                                        .scale(if (isConfirmed) pulseScale else 1f)
                                        .clip(CircleShape)
                                        .background(TealPrimary.copy(alpha = 0.16f))
                                )
                                ProfileAvatar(
                                    name = counterpartName,
                                    size = 94.dp,
                                    verified = !isDoctorUser
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = counterpartName.ifBlank { "TeleHealth Clinician" },
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = formatDateTime(a.startAt),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }

                            // Audio / Video Readiness Pills
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                StagePill(
                                    icon = if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    label = if (micMuted) "Mic muted" else "Mic on",
                                    active = !micMuted
                                )
                                StagePill(
                                    icon = if (cameraOff) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                                    label = if (cameraOff) "Camera off" else if (frontCamera) "Front cam" else "Rear cam",
                                    active = !cameraOff
                                )
                            }

                            Text(
                                text = when {
                                    !isConfirmed -> "The doctor must confirm this appointment before the video consultation can start."
                                    callActive -> "Jitsi video session launched. Return here anytime to finish or rejoin."
                                    else -> "Your encrypted Jitsi Meet video room is ready. Tap Join Video Call below to enter full-screen video."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.75f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )

                            vm.error?.let { err ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ErrorRed.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = err,
                                        color = Color(0xFFFFB4B6),
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }

                            vm.message?.let { msg ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Success.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = msg,
                                        color = Color(0xFFA7F3D0),
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }

                            if (permissionDenied) {
                                Text(
                                    text = "Camera and microphone permissions are required. Please grant access to join.",
                                    color = Color(0xFFFFB4B6),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Bottom Control Bar
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color(0xFF152630),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CallControlButton(
                                icon = if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                label = if (micMuted) "Unmute" else "Mute",
                                active = !micMuted,
                                onClick = { micMuted = !micMuted }
                            )
                            CallControlButton(
                                icon = if (cameraOff) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                                label = if (cameraOff) "Start Cam" else "Stop Cam",
                                active = !cameraOff,
                                onClick = { cameraOff = !cameraOff }
                            )
                            CallControlButton(
                                icon = Icons.Rounded.Cameraswitch,
                                label = if (frontCamera) "Front" else "Rear",
                                active = true,
                                onClick = { frontCamera = !frontCamera }
                            )
                            CallControlButton(
                                icon = Icons.Rounded.CallEnd,
                                label = if (isDoctorUser && isConfirmed) "Complete" else "Leave",
                                active = false,
                                isDestructive = true,
                                onClick = {
                                    if (isDoctorUser && isConfirmed && callActive) {
                                        vm.complete {
                                            callActive = false
                                            navController.navigate("call-ended/${a.id}/$callSeconds") {
                                                popUpTo("video/${a.id}") { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        }
                                    } else {
                                        callActive = false
                                        if (callSeconds > 0) {
                                            navController.navigate("call-ended/${a.id}/$callSeconds") {
                                                popUpTo("video/${a.id}") { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        } else navController.navigateUp()
                                    }
                                }
                            )
                        }

                        if (isConfirmed) {
                            Button(
                                onClick = {
                                    vm.clearError()
                                    permissionLauncher.launch(
                                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                                    )
                                },
                                enabled = !connecting,
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (callActive) Success else TealPrimary,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.Videocam, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text(
                                    text = when {
                                        connecting -> "Connecting…"
                                        callActive -> "Rejoin Active Video Call"
                                        else -> "Join Video Consultation"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (isDoctorUser && isConfirmed) {
                            Button(
                                onClick = {
                                    vm.complete {
                                        navController.navigate("call-ended/${a.id}/$callSeconds") {
                                            popUpTo("video/${a.id}") { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White.copy(alpha = 0.1f),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Mark Consultation Complete", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StagePill(icon: ImageVector, label: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (active) Color.White.copy(alpha = 0.12f) else ErrorRed.copy(alpha = 0.2f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) Color.White else Color(0xFFFFB4B6),
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White
            )
        }
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = when {
            isDestructive -> ErrorRed
            active -> Color.White.copy(alpha = 0.15f)
            else -> Color.White.copy(alpha = 0.06f)
        },
        label = "callCtrlBg"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = bgColor,
            modifier = Modifier.size(54.dp)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (isDestructive || active) Color.White else Color(0xFFFFB4B6),
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f)
        )
    }
}

private fun formatDuration(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%02d:%02d".format(mins, secs)
}

private suspend fun joinMeeting(
    vm: VideoViewModel,
    context: Context,
    micMuted: Boolean,
    cameraOff: Boolean,
    frontCamera: Boolean
): Intent? {
    val info = vm.meetingInfo()
    var launchIntent: Intent? = null
    info.onSuccess { meeting ->
        val options = JitsiMeetConferenceOptions.Builder()
            .setServerURL(URL(meeting.serverUrl))
            .setRoom(meeting.roomName)
            .setSubject(meeting.subject)
            .setAudioMuted(micMuted)
            .setVideoMuted(cameraOff)
            .setConfigOverride("facingMode", if (frontCamera) "user" else "environment")
            .setFeatureFlag("welcomepage.enabled", false)
            .setFeatureFlag("prejoinpage.enabled", false)
            .setUserInfo(JitsiMeetUserInfo().apply { displayName = meeting.displayName })
            .build()
        launchIntent = Intent(context, JitsiMeetActivity::class.java)
            .setAction("org.jitsi.meet.CONFERENCE")
            .putExtra("JitsiMeetConferenceOptions", options)
    }.onFailure { error ->
        vm.error = error.message ?: "Unable to join the consultation."
    }
    return launchIntent
}
