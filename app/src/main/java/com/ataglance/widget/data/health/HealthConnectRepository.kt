package com.ataglance.widget.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.ataglance.widget.model.SleepQualitySummary
import com.ataglance.widget.model.StepProgressSnapshot
import com.ataglance.widget.model.WidgetSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Reads overnight sleep apnea-relevant metrics (sleep duration, awakenings, Deep/REM,
 * overnight SpO2 %, respiratory rate) and daily step totals from Android Health Connect,
 * populated automatically by Pixel Watch / Fitbit on-device.
 */
class HealthConnectRepository(private val context: Context) {

    fun isAvailable(): Boolean {
        return runCatching {
            HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
        }.getOrDefault(false)
    }

    suspend fun hasAnyReadPermissions(): Boolean = withContext(Dispatchers.IO) {
        if (!isAvailable()) return@withContext false
        runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            granted.contains(HealthPermission.getReadPermission(SleepSessionRecord::class)) ||
                granted.contains(HealthPermission.getReadPermission(StepsRecord::class))
        }.getOrDefault(false)
    }

    suspend fun fetchLatestSleepSummary(now: Instant = Instant.now()): SleepQualitySummary? =
        withContext(Dispatchers.IO) {
            if (!isAvailable()) return@withContext null
            return@withContext runCatching {
                val client = HealthConnectClient.getOrCreate(context)
                val granted = client.permissionController.getGrantedPermissions()
                if (!granted.contains(HealthPermission.getReadPermission(SleepSessionRecord::class))) {
                    return@withContext null
                }

                val lookbackStart = now.minus(Duration.ofHours(30))
                val response = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(lookbackStart, now)
                    )
                )

                // Pick the longest sleep session that ended within the last 20 hours (main overnight sleep)
                val recentCutoff = now.minus(Duration.ofHours(20))
                val session = response.records
                    .filter { it.endTime.isAfter(recentCutoff) }
                    .maxByOrNull { Duration.between(it.startTime, it.endTime).toMinutes() }
                    ?: return@withContext null

                var asleepMinutes = 0
                var awakeMinutes = 0
                var remMinutes = 0
                var deepMinutes = 0
                var awakeCount = 0

                if (session.stages.isNotEmpty()) {
                    for (stage in session.stages) {
                        val mins = Duration.between(stage.startTime, stage.endTime).toMinutes().toInt()
                            .coerceAtLeast(0)
                        when (stage.stage) {
                            SleepSessionRecord.STAGE_TYPE_AWAKE,
                            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
                            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> {
                                awakeMinutes += mins
                                if (mins >= 1) awakeCount++
                            }
                            SleepSessionRecord.STAGE_TYPE_REM -> {
                                remMinutes += mins
                                asleepMinutes += mins
                            }
                            SleepSessionRecord.STAGE_TYPE_DEEP -> {
                                deepMinutes += mins
                                asleepMinutes += mins
                            }
                            SleepSessionRecord.STAGE_TYPE_LIGHT,
                            SleepSessionRecord.STAGE_TYPE_SLEEPING,
                            SleepSessionRecord.STAGE_TYPE_UNKNOWN -> {
                                asleepMinutes += mins
                            }
                        }
                    }
                }

                if (asleepMinutes <= 0) {
                    asleepMinutes = Duration.between(session.startTime, session.endTime).toMinutes().toInt()
                        .coerceAtLeast(0)
                }

                // Read overnight SpO2 % during the sleep session window (crucial for sleep apnea monitoring)
                var avgSpO2: Int? = null
                var minSpO2: Int? = null
                if (granted.contains(HealthPermission.getReadPermission(OxygenSaturationRecord::class))) {
                    runCatching {
                        val spo2Resp = client.readRecords(
                            ReadRecordsRequest(
                                recordType = OxygenSaturationRecord::class,
                                timeRangeFilter = TimeRangeFilter.between(
                                    session.startTime.minus(Duration.ofMinutes(30)),
                                    session.endTime.plus(Duration.ofMinutes(30))
                                )
                            )
                        )
                        val values = spo2Resp.records
                            .map { it.percentage.value }
                            .filter { it in 50.0..100.0 }
                        if (values.isNotEmpty()) {
                            avgSpO2 = values.average().roundToInt()
                            minSpO2 = values.min().roundToInt()
                        }
                    }
                }

                // Read overnight Respiratory Rate (breaths/min) during sleep session
                var avgRespRate: Double? = null
                if (granted.contains(HealthPermission.getReadPermission(RespiratoryRateRecord::class))) {
                    runCatching {
                        val respRecords = client.readRecords(
                            ReadRecordsRequest(
                                recordType = RespiratoryRateRecord::class,
                                timeRangeFilter = TimeRangeFilter.between(
                                    session.startTime.minus(Duration.ofMinutes(30)),
                                    session.endTime.plus(Duration.ofMinutes(30))
                                )
                            )
                        )
                        val rates = respRecords.records.map { it.rate }.filter { it > 0.0 }
                        if (rates.isNotEmpty()) {
                            avgRespRate = (rates.average() * 10.0).roundToInt() / 10.0
                        }
                    }
                }

                SleepQualitySummary(
                    totalSleepMinutes = asleepMinutes,
                    awakeMinutes = awakeMinutes,
                    remMinutes = remMinutes,
                    deepMinutes = deepMinutes,
                    awakeCount = awakeCount,
                    avgSpO2Pct = avgSpO2,
                    minSpO2Pct = minSpO2,
                    avgRespiratoryRate = avgRespRate,
                    wakeEpochMs = session.endTime.toEpochMilli()
                )
            }.getOrNull()
        }

    suspend fun fetchTodaySteps(
        settings: WidgetSettings,
        zoneId: ZoneId = ZoneId.systemDefault(),
        now: Instant = Instant.now()
    ): StepProgressSnapshot? = withContext(Dispatchers.IO) {
        if (!isAvailable()) return@withContext null
        return@withContext runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (!granted.contains(HealthPermission.getReadPermission(StepsRecord::class))) {
                return@withContext null
            }

            val startOfDay = LocalDate.now(zoneId).atStartOfDay(zoneId).toInstant()
            val agg = client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, now)
                )
            )
            val totalSteps = (agg[StepsRecord.COUNT_TOTAL] ?: 0L).toInt()
            StepProgressSnapshot(
                stepsToday = totalSteps,
                goalSteps = settings.dailyStepGoal,
                updatedAtEpochMs = now.toEpochMilli()
            )
        }.getOrNull()
    }

    companion object {
        val REQUIRED_PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(OxygenSaturationRecord::class),
            HealthPermission.getReadPermission(RespiratoryRateRecord::class),
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        )
    }
}
