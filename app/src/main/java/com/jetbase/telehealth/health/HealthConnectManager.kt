package com.jetbase.telehealth.health

import android.content.Context
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Pressure
import com.jetbase.telehealth.data.Config
import com.jetbase.telehealth.data.VitalReading
import java.time.Instant
import java.time.ZoneOffset

class HealthConnectManager(private val context: Context) {
    private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    val permissions: Set<String> = setOf(
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(BloodPressureRecord::class),
        HealthPermission.getWritePermission(BloodPressureRecord::class)
    )

    fun isAvailable(): Boolean = runCatching {
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }.getOrDefault(false)

    fun permissionRequest(): ActivityResultContract<Set<String>, Set<String>> =
        PermissionController.createRequestPermissionResultContract()

    suspend fun hasPermissions(): Boolean = runCatching {
        client.permissionController.getGrantedPermissions().containsAll(permissions)
    }.getOrDefault(false)

    suspend fun readHeartRateSince(since: Long, limit: Int = 50): List<VitalReading> = runCatching {
        val response = client.readRecords(
            ReadRecordsRequest<HeartRateRecord>(
                timeRangeFilter = TimeRangeFilter.after(Instant.ofEpochMilli(since)),
                ascendingOrder = false, pageSize = limit
            )
        )
        response.records.flatMap { record ->
            record.samples.map { sample ->
                VitalReading(
                    type = Config.VITAL_HEART_RATE,
                    heartRate = sample.beatsPerMinute.toInt(),
                    recordedAt = sample.time.toEpochMilli(),
                    source = "health_connect"
                )
            }
        }.take(limit)
    }.getOrDefault(emptyList())

    suspend fun readBloodPressureSince(since: Long, limit: Int = 50): List<VitalReading> = runCatching {
        val response = client.readRecords(
            ReadRecordsRequest<BloodPressureRecord>(
                timeRangeFilter = TimeRangeFilter.after(Instant.ofEpochMilli(since)),
                ascendingOrder = false, pageSize = limit
            )
        )
        response.records.map { record ->
            VitalReading(
                type = Config.VITAL_BLOOD_PRESSURE,
                systolic = record.systolic.inMillimetersOfMercury.toInt(),
                diastolic = record.diastolic.inMillimetersOfMercury.toInt(),
                recordedAt = record.time.toEpochMilli(),
                source = "health_connect"
            )
        }.take(limit)
    }.getOrDefault(emptyList())

    suspend fun writeHeartRate(beatsPerMinute: Int, atMillis: Long): Result<Unit> = runCatching {
        val instant = Instant.ofEpochMilli(atMillis)
        client.insertRecords(
            listOf(
                HeartRateRecord(
                    startTime = instant, startZoneOffset = ZoneOffset.UTC,
                    endTime = instant, endZoneOffset = ZoneOffset.UTC,
                    samples = listOf(HeartRateRecord.Sample(instant, beatsPerMinute.toLong()))
                )
            )
        )
    }

    suspend fun writeBloodPressure(systolic: Int, diastolic: Int, atMillis: Long): Result<Unit> = runCatching {
        client.insertRecords(
            listOf(
                BloodPressureRecord(
                    time = Instant.ofEpochMilli(atMillis), zoneOffset = ZoneOffset.UTC,
                    systolic = Pressure.millimetersOfMercury(systolic.toDouble()),
                    diastolic = Pressure.millimetersOfMercury(diastolic.toDouble())
                )
            )
        )
    }
}
