package com.jetbase.telehealth.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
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
import com.jetbase.telehealth.data.formatDate
import com.jetbase.telehealth.data.formatTime
import com.jetbase.telehealth.data.isDoctor
import com.jetbase.telehealth.ui.theme.TeleHealthThemeTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ChatListViewModel(private val repo: TeleHealthRepository) : ViewModel() {
    val conversations: StateFlow<List<Conversation>> = repo.observeConversations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val profile: StateFlow<UserProfile?> = repo.observeMyProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val participants: StateFlow<Map<String, UserProfile>> = conversations.flatMapLatest { list ->
        val otherIds = list.mapNotNull { conv ->
            conv.participantIds.firstOrNull { it != repo.currentUid() }
        }.distinct()
        if (otherIds.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(otherIds.map { id -> repo.observeUser(id).map { id to it } }) { pairs ->
                pairs.mapNotNull { (id, user) -> user?.let { id to it } }.toMap()
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
}

@OptIn(ExperimentalCoroutinesApi::class)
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

    fun markRead() = viewModelScope.launch {
        runCatching { repo.markConversationRead(conversationId) }
    }

    fun send(text: String) = viewModelScope.launch {
        val body = text.trim()
        if (body.isBlank()) return@launch
        error = null
        repo.sendMessage(conversationId, body)
            .onFailure { error = it.message ?: "Message could not be sent." }
    }

    fun clearError() { error = null }
}

@Composable
fun ChatListScreen(navController: NavController, repo: TeleHealthRepository) {
    val vm: ChatListViewModel = viewModel(factory = AppViewModelFactory { ChatListViewModel(repo) })
    val conversations by vm.conversations.collectAsStateWithLifecycle()
    val participants by vm.participants.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }

    val filtered = remember(conversations, participants, query) {
        val term = query.trim()
        if (term.isBlank()) conversations
        else conversations.filter { conv ->
            val otherId = conv.participantIds.firstOrNull { it != repo.currentUid() }.orEmpty()
            val name = participants[otherId]?.displayName().orEmpty()
            name.contains(term, ignoreCase = true) || conv.lastMessage.contains(term, ignoreCase = true)
        }
    }

    TeleHealthScaffold(
        title = "Messages",
        subtitle = if (profile?.isDoctor() == true) "Patient consultations" else "Secure doctor messaging",
        currentRoute = "messages",
        navController = navController,
        showBottomBar = false,
        onBack = { navController.navigateUp() }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (conversations.isNotEmpty()) {
                TeleHealthSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "Search conversations…"
                )
            }

            if (filtered.isEmpty()) {
                SectionCard {
                    EmptyState(
                        title = "No conversations yet",
                        message = if (profile?.isDoctor() == true) {
                            "Patient messages will appear here once a conversation starts."
                        } else {
                            "Open any doctor's profile to start a secure clinical conversation."
                        },
                        actionLabel = if (profile?.isDoctor() == true) null else "Find a Doctor",
                        onAction = { navController.navigate("care") },
                        icon = Icons.AutoMirrored.Rounded.Chat
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filtered, key = { it.id }) { conversation ->
                        val otherId = conversation.participantIds.firstOrNull { it != repo.currentUid() }.orEmpty()
                        val otherUser = participants[otherId]
                        val displayName = otherUser?.displayName()?.ifBlank { "Conversation" } ?: "Doctor"
                        val unread = conversation.unreadCounts[repo.currentUid()] ?: 0

                        SectionCard(
                            onClick = { navController.navigate("chat/${conversation.id}") },
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ProfileAvatar(
                                    name = displayName,
                                    size = 50.dp,
                                    verified = otherUser?.verified == true
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (conversation.lastMessageAt > 0) {
                                            Text(
                                                text = formatTime(conversation.lastMessageAt),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (unread > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (!otherUser?.specialization.isNullOrBlank()) {
                                        Text(
                                            text = otherUser!!.specialization,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = conversation.lastMessage.ifBlank { "Start messaging…" },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (unread > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = if (unread > 0) FontWeight.SemiBold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (unread > 0) {
                                            Spacer(Modifier.width(8.dp))
                                            Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                                Text(unread.toString())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(navController: NavController, repo: TeleHealthRepository, conversationId: String) {
    val vm: ChatViewModel = viewModel(factory = AppViewModelFactory { ChatViewModel(repo, conversationId) })
    val messages by vm.messages.collectAsStateWithLifecycle()
    val other by vm.other.collectAsStateWithLifecycle()
    val tokens = TeleHealthThemeTokens.colors
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
            vm.markRead()
        }
    }

    val otherName = other?.displayName()?.ifBlank { "Conversation" } ?: "Consultation Chat"
    val subtitleText = when {
        other == null -> "Encrypted clinical chat"
        other!!.isDoctor() && other!!.specialization.isNotBlank() ->
            "${other!!.specialization} • ${if (other!!.verified) "Verified" else "Clinician"}"
        other!!.verified -> "Verified account • Active"
        else -> "Encrypted messaging"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ProfileAvatar(
                            name = otherName,
                            size = 40.dp,
                            online = other?.verified == true
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = otherName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (other?.verified == true) tokens.success else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Private conversation",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 16.dp).size(18.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    vm.error?.let { err ->
                        Text(
                            text = err,
                            color = tokens.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 6.dp, start = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            placeholder = { Text("Write a secure message…") },
                            modifier = Modifier.weight(1f),
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (input.isNotBlank()) {
                                    vm.send(input)
                                    input = ""
                                }
                            }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedContainerColor = tokens.surfaceSecondary,
                                unfocusedContainerColor = tokens.surfaceSecondary
                            )
                        )
                        val canSend = input.isNotBlank()
                        Surface(
                            onClick = {
                                if (canSend) {
                                    vm.send(input)
                                    input = ""
                                }
                            },
                            enabled = canSend,
                            shape = CircleShape,
                            color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Send",
                                    tint = if (canSend) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    title = "Start the conversation",
                    message = "Messages with $otherName are delivered in real time. Share symptoms, follow-up questions, or updates.",
                    icon = Icons.AutoMirrored.Rounded.Chat
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                state = listState,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    val mine = message.senderId == repo.currentUid()
                    val index = messages.indexOf(message)
                    val prevDate = messages.getOrNull(index - 1)?.let { formatDate(it.createdAt) }
                    val currentDate = formatDate(message.createdAt)

                    if (index == 0 || prevDate != currentDate) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = tokens.surfaceSecondary
                            ) {
                                Text(
                                    text = currentDate,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    ChatBubble(
                        message = message,
                        mine = mine,
                        otherName = otherName
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    mine: Boolean,
    otherName: String
) {
    val bubbleShape = if (mine) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        if (!mine) {
            Text(
                text = message.senderName.ifBlank { otherName },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 3.dp)
            )
        }
        Surface(
            shape = bubbleShape,
            color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            border = if (mine) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = if (mine) 0.dp else 1.dp,
            modifier = Modifier.widthIn(max = 295.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = message.text,
                    color = if (mine) Color.White else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = formatTime(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (mine) Color.White.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (mine) {
                        Icon(
                            imageVector = if (message.readBy.size > 1) Icons.Rounded.DoneAll else Icons.Rounded.Done,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }
    }
}
