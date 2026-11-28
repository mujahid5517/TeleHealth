package com.jetbase.telehealth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.jetbase.telehealth.data.ChatMessage
import com.jetbase.telehealth.data.Conversation
import com.jetbase.telehealth.data.TeleHealthRepository
import com.jetbase.telehealth.data.UserProfile
import com.jetbase.telehealth.data.displayName
import com.jetbase.telehealth.data.formatDateTime
import com.jetbase.telehealth.data.formatTime
import com.jetbase.telehealth.data.isDoctor
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatListViewModel(repo: TeleHealthRepository) : ViewModel() {
    val conversations: StateFlow<List<Conversation>> = repo.observeConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val profile: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
}

class ChatViewModel(private val repo: TeleHealthRepository, private val conversationId: String) : ViewModel() {
    val conversation: StateFlow<Conversation?> = repo.observeConversation(conversationId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val messages: StateFlow<List<ChatMessage>> = repo.observeMessages(conversationId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val me: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val other: StateFlow<UserProfile?> = conversation.flatMapLatest { conversation ->
        val otherId = conversation?.participantIds?.firstOrNull { it != repo.currentUid() }
        if (otherId.isNullOrBlank()) flowOf(null) else repo.observeUser(otherId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    var error by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch { runCatching { repo.markConversationRead(conversationId) } }
    }

    fun send(text: String) = viewModelScope.launch {
        val body = text.trim()
        if (body.isBlank()) return@launch
        repo.sendMessage(conversationId, body)
            .onFailure { error = it.message ?: "Message could not be sent." }
    }

    fun clearError() { error = null }
}

@Composable
fun ChatListScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: ChatListViewModel = viewModel(factory = AppViewModelFactory { ChatListViewModel(repo) })
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    MainScaffold(title = "Messages", subtitle = "Patient–doctor conversations", currentRoute = "messages",
        navController = navController, isDoctor = profile?.isDoctor() == true) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            if (conversations.isEmpty()) {
                EmptyState("No conversations yet. Open a doctor profile to start one.", "Find care") {
                    navController.navigate("care")
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(conversations, key = { it.id }) { conversation ->
                        val unread = conversation.unreadCounts[repo.currentUid()] ?: 0
                        androidx.compose.material3.Card(
                            onClick = { navController.navigate("chat/${conversation.id}") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                        ) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Avatar(conversation.participantIds.joinToString(" "))
                                Column(Modifier.weight(1f)) {
                                    val otherId = conversation.participantIds.firstOrNull { it != repo.currentUid() }.orEmpty()
                                    Text(if (otherId.isBlank()) "Conversation" else otherId.take(8),
                                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                    Text(conversation.lastMessage.ifBlank { "No messages yet" },
                                        maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (unread > 0) StatusChip(unread.toString(), MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatScreen(navController: NavController, repo: TeleHealthRepository, conversationId: String) {
    val vm: ChatViewModel = viewModel(factory = AppViewModelFactory { ChatViewModel(repo, conversationId) })
    val messages by vm.messages.collectAsStateWithLifecycle()
    val other by vm.other.collectAsStateWithLifecycle()
    val me by vm.me.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Scaffold(topBar = {
        AppTopBar(other?.displayName() ?: "Conversation", " secure messaging", onBack = { navController.navigateUp() })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
            LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages, key = { it.id }) { message ->
                    val mine = message.senderId == repo.currentUid()
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = if (mine) 32.dp else 0.dp),
                        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
                    ) {
                        androidx.compose.material3.Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                            color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(message.text, modifier = Modifier.padding(12.dp),
                                color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(formatTime(message.createdAt), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            vm.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LabelledField(input, { input = it }, "Message", modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.send(input); input = "" }) {
                    Icon(Icons.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}
