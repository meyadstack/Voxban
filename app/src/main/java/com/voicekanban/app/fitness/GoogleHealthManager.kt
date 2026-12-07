package com.voicekanban.app.fitness

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import com.voicekanban.app.data.WorkoutSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

enum class HealthConnectAvailability {
    AVAILABLE,
    INSTALL_OR_UPDATE_REQUIRED,
    UNAVAILABLE,
}

data class GoogleHealthSnapshot(
    val availability: HealthConnectAvailability = HealthConnectAvailability.UNAVAILABLE,
    val connected: Boolean = false,
    val grantedPermissions: Set<String> = emptySet(),
    val todaySteps: Long = 0L,
    val todayCalories: Double = 0.0,
    val todayDistanceKm: Double = 0.0,
    val latestHeartRateBpm: Long? = null,
    val latestWeightKg: Double? = null,
    val lastSyncedAt: Long = 0L,
    val syncing: Boolean = false,
    val error: String? = null,
)

data class HealthSyncSummary(
    val importedWorkouts: Int,
    val uploadedWorkouts: Int,
    val todaySteps: Long,
    val todayCalories: Double,
    val todayDistanceKm: Double,
    val latestWeightKg: Double?,
)

/**
 * Bi-directional Google Health Connect integration.
 *
 * - Reads daily steps, distance, calories, heart rate, body weight, and external workouts (last 30 days)
 * - Writes Voxban workouts (with steps, distance, calories) idempotently using clientRecordId
 * - Guarantees zero data loss: never deletes or overwrites existing Voxban workouts
 */
object GoogleHealthManager {
    private const val TAG = "GoogleHealthManager"
    const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

    val CORE_PERMISSIONS: Set<String> = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class),
    )

    val ALL_PERMISSIONS: Set<String> = CORE_PERMISSIONS + setOf(
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
    )

    private val _snapshot = MutableStateFlow(GoogleHealthSnapshot())
    val snapshot: StateFlow<GoogleHealthSnapshot> = _snapshot.asStateFlow()

    fun checkAvailability(context: Context): HealthConnectAvailability = runCatching {
        when (HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.INSTALL_OR_UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }
    }.getOrDefault(HealthConnectAvailability.UNAVAILABLE)

    /** Opens Google Play Store to install/update Health Connect on Android 9-13 devices. */
    fun openInstallHealthConnect(context: Context) {
        val playIntent = Intent(Intent.ACTION_VIEW).apply {
            setPackage("com.android.vending")
            data = Uri.parse("market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding")
            putExtra("overlay", true)
            putExtra("callerId", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(playIntent) }.onFailure {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$PROVIDER_PACKAGE"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(webIntent) }
        }
    }

    /** Opens Android's native Health Connect permissions/settings screen. */
    fun openHealthConnectSettings(context: Context) {
        val action = if (android.os.Build.VERSION.SDK_INT >= 34) {
            "android.health.connect.action.HEALTH_HOME_SETTINGS"
        } else {
            HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS
        }
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            val fallback = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }

    /** Refreshes availability, granted permissions, and today's summary metrics if connected. */
    suspend fun refreshStatus(context: Context, savedLastSyncAt: Long = 0L): GoogleHealthSnapshot = withContext(Dispatchers.IO) {
        val avail = checkAvailability(context)
        if (avail != HealthConnectAvailability.AVAILABLE) {
            val st = GoogleHealthSnapshot(
                availability = avail,
                connected = false,
                lastSyncedAt = savedLastSyncAt,
            )
            _snapshot.value = st
            return@withContext st
        }
        try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            val hasAnyCore = granted.any { it in CORE_PERMISSIONS }
            var todaySteps = _snapshot.value.todaySteps
            var todayCal = _snapshot.value.todayCalories
            var todayDist = _snapshot.value.todayDistanceKm
            var latestHr = _snapshot.value.latestHeartRateBpm
            var latestWeight = _snapshot.value.latestWeightKg

            if (hasAnyCore) {
                val daily = readDailySummary(client, granted)
                todaySteps = daily.todaySteps
                todayCal = daily.todayCalories
                todayDist = daily.todayDistanceKm
                latestHr = daily.latestHeartRateBpm
                latestWeight = daily.latestWeightKg
            }

            val st = GoogleHealthSnapshot(
                availability = avail,
                connected = hasAnyCore,
                grantedPermissions = granted,
                todaySteps = todaySteps,
                todayCalories = todayCal,
                todayDistanceKm = todayDist,
                latestHeartRateBpm = latestHr,
                latestWeightKg = latestWeight,
                lastSyncedAt = maxOf(savedLastSyncAt, _snapshot.value.lastSyncedAt),
                syncing = false,
                error = null,
            )
            _snapshot.value = st
            st
        } catch (e: Exception) {
            Log.w(TAG, "Failed to inspect Health Connect status", e)
            val st = _snapshot.value.copy(
                availability = avail,
                syncing = false,
                error = e.message,
            )
            _snapshot.value = st
            st
        }
    }

    /** Writes a single completed Voxban workout to Google Health Connect (idempotent via clientRecordId). */
    suspend fun pushWorkout(context: Context, session: WorkoutSession): Boolean = withContext(Dispatchers.IO) {
        if (checkAvailability(context) != HealthConnectAvailability.AVAILABLE) return@withContext false
        if (session.durationSec < 10L) return@withContext false
        try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            val canWriteExercise = HealthPermission.getWritePermission(ExerciseSessionRecord::class) in granted
            if (!canWriteExercise) return@withContext false

            val records = buildHealthRecordsForSession(session)
            val permitted = records.filter { rec ->
                when (rec) {
                    is ExerciseSessionRecord -> canWriteExercise
                    is StepsRecord -> HealthPermission.getWritePermission(StepsRecord::class) in granted
                    is DistanceRecord -> HealthPermission.getWritePermission(DistanceRecord::class) in granted
                    is TotalCaloriesBurnedRecord -> HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class) in granted
                    else -> false
                }
            }
            if (permitted.isEmpty()) return@withContext false
            client.insertRecords(permitted)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not push workout ${session.id} to Google Health", e)
            false
        }
    }

    /**
     * Full two-way sync:
     * 1. Uploads recent Voxban workouts (that didn't originate from Health Connect) to Google Health.
     * 2. Reads daily totals (steps, calories, distance, heart rate, weight) + last 30 days of external workouts.
     * 3. Returns new workouts ready to merge non-destructively into Voxban.
     */
    suspend fun syncTwoWay(
        context: Context,
        existingWorkouts: List<WorkoutSession>,
    ): Pair<HealthSyncSummary, List<WorkoutSession>> = withContext(Dispatchers.IO) {
        val avail = checkAvailability(context)
        if (avail != HealthConnectAvailability.AVAILABLE) {
            throw IllegalStateException("Google Health Connect is not available on this device.")
        }

        _snapshot.value = _snapshot.value.copy(syncing = true, error = null)
        try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (granted.none { it in CORE_PERMISSIONS }) {
                throw IllegalStateException("Grant Google Health Connect permissions first.")
            }

            // 1. Push recent local Voxban workouts (last 30 days)
            var uploaded = 0
            val cutoffMs = System.currentTimeMillis() - 30L * 86_400_000L
            val canWriteExercise = HealthPermission.getWritePermission(ExerciseSessionRecord::class) in granted
            if (canWriteExercise) {
                val localToPush = existingWorkouts.filter { !it.id.startsWith("hc-") && it.durationSec >= 10L && it.startedAt >= cutoffMs }
                for (w in localToPush) {
                    if (pushWorkout(context, w)) uploaded++
                }
            }

            // 2. Read external workouts from Health Connect (last 30 days)
            val imported = mutableListOf<WorkoutSession>()
            val canReadExercise = HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted
            if (canReadExercise) {
                val now = Instant.now()
                val start = now.minusSeconds(30L * 86_400L)
                val response = client.readRecords(
                    ReadRecordsRequest(
                        recordType = ExerciseSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start, now),
                    ),
                )
                val canReadSteps = HealthPermission.getReadPermission(StepsRecord::class) in granted
                val canReadDist = HealthPermission.getReadPermission(DistanceRecord::class) in granted
                val canReadCal = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted

                for (rec in response.records) {
                    if (rec.metadata.dataOrigin.packageName == context.packageName) continue
                    if (rec.metadata.clientRecordId?.startsWith("voxban-") == true) continue
                    val durSec = (rec.endTime.epochSecond - rec.startTime.epochSecond).coerceAtLeast(0L)
                    if (durSec < 10L) continue

                    val metrics = buildSet {
                        if (canReadSteps) add(StepsRecord.COUNT_TOTAL)
                        if (canReadDist) add(DistanceRecord.DISTANCE_TOTAL)
                        if (canReadCal) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
                    }
                    var steps = 0
                    var distM = 0.0
                    var kcal = 0.0
                    if (metrics.isNotEmpty()) {
                        runCatching {
                            val agg = client.aggregate(
                                AggregateRequest(
                                    metrics = metrics,
                                    timeRangeFilter = TimeRangeFilter.between(rec.startTime, rec.endTime),
                                ),
                            )
                            steps = (agg[StepsRecord.COUNT_TOTAL] ?: 0L).toInt()
                            distM = agg[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0
                            kcal = agg[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0
                        }
                    }
                    val (typeId, defaultName, emoji) = mapFromHealthExerciseType(rec.exerciseType)
                    val title = rec.title?.trim().takeIf { !it.isNullOrBlank() } ?: defaultName
                    imported += WorkoutSession(
                        id = "hc-${rec.metadata.id}",
                        typeId = typeId,
                        name = title,
                        emoji = emoji,
                        startedAt = rec.startTime.toEpochMilli(),
                        durationSec = durSec,
                        distanceM = distM,
                        steps = steps,
                        calories = kcal,
                    )
                }
            }

            // 3. Read today's daily summary + latest HR / weight
            val daily = readDailySummary(client, granted)
            val merged = mergeImportedWorkouts(existingWorkouts, imported)
            val newlyAddedCount = (merged.size - existingWorkouts.size).coerceAtLeast(0)
            val syncedAt = System.currentTimeMillis()

            _snapshot.value = GoogleHealthSnapshot(
                availability = avail,
                connected = true,
                grantedPermissions = granted,
                todaySteps = daily.todaySteps,
                todayCalories = daily.todayCalories,
                todayDistanceKm = daily.todayDistanceKm,
                latestHeartRateBpm = daily.latestHeartRateBpm,
                latestWeightKg = daily.latestWeightKg,
                lastSyncedAt = syncedAt,
                syncing = false,
                error = null,
            )

            HealthSyncSummary(
                importedWorkouts = newlyAddedCount,
                uploadedWorkouts = uploaded,
                todaySteps = daily.todaySteps,
                todayCalories = daily.todayCalories,
                todayDistanceKm = daily.todayDistanceKm,
                latestWeightKg = daily.latestWeightKg,
            ) to merged
        } catch (e: Exception) {
            _snapshot.value = _snapshot.value.copy(syncing = false, error = e.message)
            throw e
        }
    }

    private data class DailySummary(
        val todaySteps: Long,
        val todayCalories: Double,
        val todayDistanceKm: Double,
        val latestHeartRateBpm: Long?,
        val latestWeightKg: Double?,
    )

    private suspend fun readDailySummary(
        client: HealthConnectClient,
        granted: Set<String>,
    ): DailySummary {
        val zone = ZoneId.systemDefault()
        val startOfDay = LocalDate.now(zone).atStartOfDay(zone).toInstant()
        val now = Instant.now()

        val aggMetrics = buildSet {
            if (HealthPermission.getReadPermission(StepsRecord::class) in granted) add(StepsRecord.COUNT_TOTAL)
            if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) add(DistanceRecord.DISTANCE_TOTAL)
            if (HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) in granted) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
        }
        var steps = 0L
        var distKm = 0.0
        var kcal = 0.0
        if (aggMetrics.isNotEmpty() && now.isAfter(startOfDay)) {
            runCatching {
                val res = client.aggregate(
                    AggregateRequest(
                        metrics = aggMetrics,
                        timeRangeFilter = TimeRangeFilter.between(startOfDay, now),
                    ),
                )
                steps = res[StepsRecord.COUNT_TOTAL] ?: 0L
                distKm = (res[DistanceRecord.DISTANCE_TOTAL]?.inMeters ?: 0.0) / 1000.0
                kcal = res[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: 0.0
            }
        }

        var latestHr: Long? = null
        if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) {
            runCatching {
                val hrRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(now.minusSeconds(7L * 86_400L), now),
                    ),
                )
                latestHr = hrRes.records
                    .flatMap { it.samples }
                    .maxByOrNull { it.time }
                    ?.beatsPerMinute
            }
        }

        var latestWeight: Double? = null
        if (HealthPermission.getReadPermission(WeightRecord::class) in granted) {
            runCatching {
                val wRes = client.readRecords(
                    ReadRecordsRequest(
                        recordType = WeightRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(now.minusSeconds(365L * 86_400L), now),
                    ),
                )
                latestWeight = wRes.records.maxByOrNull { it.time }?.weight?.inKilograms
            }
        }

        return DailySummary(steps, kcal, distKm, latestHr, latestWeight)
    }

    private fun buildHealthRecordsForSession(session: WorkoutSession): List<androidx.health.connect.client.records.Record> {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(session.startedAt)
        val end = Instant.ofEpochMilli(session.startedAt + session.durationSec.coerceAtLeast(1L) * 1000L)
        val startOffset = zone.rules.getOffset(start)
        val endOffset = zone.rules.getOffset(end)
        val device = Device(type = Device.TYPE_PHONE)

        val list = mutableListOf<androidx.health.connect.client.records.Record>()
        list += ExerciseSessionRecord(
            startTime = start,
            startZoneOffset = startOffset,
            endTime = end,
            endZoneOffset = endOffset,
            exerciseType = mapToHealthExerciseType(session.typeId, session.name),
            title = session.name,
            metadata = Metadata.activelyRecorded(
                device = device,
                clientRecordId = "voxban-${session.id}",
                clientRecordVersion = 1L,
            ),
        )
        if (session.steps > 0) {
            list += StepsRecord(
                startTime = start,
                startZoneOffset = startOffset,
                endTime = end,
                endZoneOffset = endOffset,
                count = session.steps.toLong(),
                metadata = Metadata.activelyRecorded(
                    device = device,
                    clientRecordId = "voxban-steps-${session.id}",
                    clientRecordVersion = 1L,
                ),
            )
        }
        if (session.distanceM > 1.0) {
            list += DistanceRecord(
                startTime = start,
                startZoneOffset = startOffset,
                endTime = end,
                endZoneOffset = endOffset,
                distance = Length.meters(session.distanceM),
                metadata = Metadata.activelyRecorded(
                    device = device,
                    clientRecordId = "voxban-dist-${session.id}",
                    clientRecordVersion = 1L,
                ),
            )
        }
        if (session.calories > 0.5) {
            list += TotalCaloriesBurnedRecord(
                startTime = start,
                startZoneOffset = startOffset,
                endTime = end,
                endZoneOffset = endOffset,
                energy = Energy.kilocalories(session.calories),
                metadata = Metadata.activelyRecorded(
                    device = device,
                    clientRecordId = "voxban-kcal-${session.id}",
                    clientRecordVersion = 1L,
                ),
            )
        }
        return list
    }

    /** Maps a Voxban workout type to an Android Health Connect ExerciseSessionRecord exerciseType constant. */
    fun mapToHealthExerciseType(typeId: String, name: String): Int {
        val key = "${typeId.lowercase()} ${name.lowercase()}"
        return when {
            "walk" in key -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            "run" in key || "jog" in key -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            "cycl" in key || "bik" in key -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            "yoga" in key -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
            "pilates" in key -> ExerciseSessionRecord.EXERCISE_TYPE_PILATES
            "stretch" in key -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING
            "strength" in key || "weight" in key || "gym" in key || "lift" in key -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            "hiit" in key || "interval" in key || "circuit" in key -> ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
            "swim" in key -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
            "hik" in key -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
            "badminton" in key -> ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON
            "soccer" in key || "football" in key -> ExerciseSessionRecord.EXERCISE_TYPE_SOCCER
            "basketball" in key -> ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL
            "box" in key -> ExerciseSessionRecord.EXERCISE_TYPE_BOXING
            "danc" in key -> ExerciseSessionRecord.EXERCISE_TYPE_DANCING
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }

    /** Maps a Health Connect exerciseType integer back to a Voxban (typeId, displayName, emoji) triple. */
    fun mapFromHealthExerciseType(exerciseType: Int): Triple<String, String, String> = when (exerciseType) {
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> Triple("walking", "Walking", "🚶")
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> Triple("running", "Running", "🏃")
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> Triple("cycling", "Cycling", "🚴")
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA,
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES,
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> Triple("yoga", "Yoga", "🧘")
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> Triple("strength", "Strength", "🏋️")
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP -> Triple("hiit", "HIIT", "🔥")
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> Triple("swimming", "Swimming", "🏊")
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> Triple("hiking", "Hiking", "🥾")
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON -> Triple("badminton", "Badminton", "🏸")
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> Triple("soccer", "Soccer", "⚽")
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> Triple("basketball", "Basketball", "⛹️")
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING,
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> Triple("boxing", "Boxing", "🥊")
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> Triple("dancing", "Dancing", "🕺")
        else -> Triple("workout", "Workout", "💪")
    }

    /**
     * Merges [imported] Google Health workouts into [existing] without ever removing or modifying existing sessions.
     * Skips exact ID matches and near-duplicate sessions (same type within 90 seconds of start time).
     */
    fun mergeImportedWorkouts(
        existing: List<WorkoutSession>,
        imported: List<WorkoutSession>,
    ): List<WorkoutSession> {
        val result = existing.toMutableList()
        for (inc in imported) {
            val isDuplicate = result.any { cur ->
                cur.id == inc.id ||
                    (abs(cur.startedAt - inc.startedAt) <= 90_000L &&
                        (cur.typeId.equals(inc.typeId, true) || cur.name.equals(inc.name, true)))
            }
            if (!isDuplicate) {
                result += inc
            }
        }
        return result.sortedByDescending { it.startedAt }
    }
}
