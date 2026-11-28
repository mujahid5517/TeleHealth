package com.jetbase.telehealth.services

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.jetbase.telehealth.TeleHealthApp
import com.jetbase.telehealth.data.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FcmService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        scope.launch {
            Notifications.createChannels(applicationContext)
            runCatching { TeleHealthApp.instance.repository.updateFcmToken(token) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val title = message.notification?.title ?: data["title"] ?: "TeleHealth"
        val body = message.notification?.body ?: data["body"] ?: "You have a new update."
        val channel = channelFor(data["type"] ?: data["channel"])
        Notifications.show(
            context = applicationContext,
            channelId = channel,
            title = title,
            body = body,
            route = data["route"]
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun channelFor(type: String?): String = when (type) {
        "appointment" -> Config.CHANNEL_APPOINTMENTS
        "message" -> Config.CHANNEL_MESSAGES
        "medication" -> Config.CHANNEL_MEDICATIONS
        "emergency" -> Config.CHANNEL_EMERGENCY
        else -> Config.CHANNEL_UPDATES
    }
}
