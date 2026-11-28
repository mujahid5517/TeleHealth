package com.jetbase.telehealth.services

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.jetbase.telehealth.MainActivity
import com.jetbase.telehealth.R
import com.jetbase.telehealth.data.Config

object Notifications {
    private data class ChannelInfo(val id: String, val name: String, val description: String)

    private val channels = listOf(
        ChannelInfo(Config.CHANNEL_APPOINTMENTS, "Appointments", "Appointment confirmations, reminders and changes"),
        ChannelInfo(Config.CHANNEL_MESSAGES, "Messages", "New chat messages from doctors"),
        ChannelInfo(Config.CHANNEL_MEDICATIONS, "Medication reminders", "Reminders to take medication"),
        ChannelInfo(Config.CHANNEL_EMERGENCY, "Emergency alerts", "Emergency alerts and responses"),
        ChannelInfo(Config.CHANNEL_UPDATES, "Updates", "Doctor availability and general updates")
    )

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        channels.forEach { info ->
            val existing = manager.getNotificationChannel(info.id)
            val channel = existing ?: NotificationChannel(info.id, info.name, NotificationManager.IMPORTANCE_HIGH).apply {
                description = info.description
            }
            if (existing == null) manager.createNotificationChannel(channel)
        }
    }

    fun show(
        context: Context,
        channelId: String,
        title: String,
        body: String,
        route: String? = null,
        notificationId: Int = System.currentTimeMillis().toInt()
    ) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (route != null) putExtra("route", route)
        }
        val pendingIntent = PendingIntent.getActivity(
            context, notificationId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(if (channelId == Config.CHANNEL_EMERGENCY) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        manager.notify(notificationId, notification)
    }
}
