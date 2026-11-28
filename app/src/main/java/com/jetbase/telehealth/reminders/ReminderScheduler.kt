package com.jetbase.telehealth.reminders

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.jetbase.telehealth.TeleHealthApp
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.Medication
import com.jetbase.telehealth.data.parseTimeOfDay
import com.jetbase.telehealth.services.Notifications
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

object ReminderScheduler {
    const val TAG = "medication_reminder"
    const val KEY_ID = "medication_id"
    const val KEY_NAME = "medication_name"
    const val KEY_DOSAGE = "medication_dosage"
    const val KEY_TIME = "medication_time"
    const val SYNC_WORK = "medication_sync"

    fun schedule(context: Context, medication: Medication) {
        if (!medication.enabled) {
            cancel(context, medication.id)
            return
        }
        medication.reminderTimes.forEach { time ->
            scheduleNext(context, medication, time, System.currentTimeMillis())
        }
    }

    fun scheduleNext(context: Context, medication: Medication, time: String, afterMillis: Long) {
        if (!medication.enabled || !isActive(medication, afterMillis)) return
        val minutes = parseTimeOfDay(time) ?: return
        val calendar = Calendar.getInstance().apply {
            timeInMillis = afterMillis
            set(Calendar.HOUR_OF_DAY, minutes / 60)
            set(Calendar.MINUTE, minutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (calendar.timeInMillis <= afterMillis) calendar.add(Calendar.DAY_OF_YEAR, 1)
        val delay = calendar.timeInMillis - afterMillis
        val dateKey = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(calendar.timeInMillis))
        val request = OneTimeWorkRequestBuilder<MedicationReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    KEY_ID to medication.id, KEY_NAME to medication.name,
                    KEY_DOSAGE to medication.dosage, KEY_TIME to time
                )
            )
            .addTag(TAG)
            .addTag(medication.id)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "med_${medication.id}_${time}_$dateKey", ExistingWorkPolicy.KEEP, request
        )
    }

    fun cancel(context: Context, medicationId: String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(medicationId)
    }

    fun enqueueSync(context: Context) {
        val request = PeriodicWorkRequestBuilder<MedicationSyncWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    suspend fun rescheduleAll(context: Context) {
        val work = WorkManager.getInstance(context)
        work.cancelAllWorkByTag(TAG)
        runCatching { TeleHealthApp.instance.repository.getMedicationsOnce() }
            .getOrNull()?.forEach { schedule(context, it) }
    }

    private fun isActive(medication: Medication, atMillis: Long): Boolean {
        val day = Calendar.getInstance().apply { timeInMillis = atMillis }
        day.set(Calendar.HOUR_OF_DAY, 0)
        day.set(Calendar.MINUTE, 0)
        day.set(Calendar.SECOND, 0)
        day.set(Calendar.MILLISECOND, 0)
        val start = Calendar.getInstance().apply { timeInMillis = medication.startDate }
        start.set(Calendar.HOUR_OF_DAY, 0)
        start.set(Calendar.MINUTE, 0)
        start.set(Calendar.SECOND, 0)
        start.set(Calendar.MILLISECOND, 0)
        val end = Calendar.getInstance().apply { timeInMillis = medication.endDate }
        end.set(Calendar.HOUR_OF_DAY, 23)
        end.set(Calendar.MINUTE, 59)
        end.set(Calendar.SECOND, 59)
        end.set(Calendar.MILLISECOND, 999)
        return atMillis in start.timeInMillis..end.timeInMillis && day.timeInMillis <= end.timeInMillis
    }
}

class MedicationReminderWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(ReminderScheduler.KEY_ID)
        val name = inputData.getString(ReminderScheduler.KEY_NAME) ?: "Medication"
        val dosage = inputData.getString(ReminderScheduler.KEY_DOSAGE).orEmpty()
        val time = inputData.getString(ReminderScheduler.KEY_TIME).orEmpty()
        if (id.isNullOrBlank()) return Result.success()
        Notifications.show(
            context = applicationContext, channelId = Config.CHANNEL_MEDICATIONS,
            title = "Medication reminder", body = listOf(name, dosage).filter { it.isNotBlank() }.joinToString(" • "),
            route = "medications", notificationId = UUID.randomUUID().hashCode()
        )
        runCatching { TeleHealthApp.instance.repository.getMedicationsOnce() }
            .getOrNull()?.firstOrNull { it.id == id }?.let { medication ->
                ReminderScheduler.scheduleNext(applicationContext, medication, time, System.currentTimeMillis())
            }
        return Result.success()
    }
}

class MedicationSyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        ReminderScheduler.rescheduleAll(applicationContext)
        return Result.success()
    }
}
