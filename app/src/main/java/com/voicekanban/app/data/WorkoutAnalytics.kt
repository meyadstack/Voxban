package com.voicekanban.app.data

/** Derived full details for a completed [WorkoutSession] (computed dynamically from existing data). */
data class WorkoutSessionDetails(
    val session: WorkoutSession,
    val type: WorkoutType?,
    val endedAt: Long,
    val goalMin: Int,
    val goalProgress: Float,
    val goalReached: Boolean,
    val distanceKm: Double,
    val avgSpeedKmh: Double?,
    val avgPaceMinPerKm: Double?,
    val formattedPace: String?,
    val caloriesPerMin: Double,
    val stepsPerMin: Double?,
    val avgStrideMeters: Double?,
    val met: Double,
    val intensityLabel: String,
    val sameTypeCount: Int,
    val sameTypeOrdinal: Int,
    val avgDurationSecForType: Long,
    val durationDiffVsAvgSec: Long,
    val isLongestForType: Boolean,
    val isFarthestForType: Boolean,
    val isHighestCaloriesForType: Boolean,
)

object WorkoutAnalytics {
    fun inspect(
        session: WorkoutSession,
        allWorkouts: List<WorkoutSession>,
        types: List<WorkoutType>,
    ): WorkoutSessionDetails {
        val matchedType = types.firstOrNull { it.id == session.typeId }
            ?: types.firstOrNull { it.name.equals(session.name, ignoreCase = true) }

        val durationSec = session.durationSec.coerceAtLeast(0L)
        val durationMin = durationSec / 60.0
        val endedAt = session.startedAt + durationSec * 1000L
        val goalMin = (matchedType?.goalMin ?: 30).coerceAtLeast(1)
        val goalProgress = (durationMin / goalMin).toFloat().coerceAtLeast(0f)
        val goalReached = durationMin >= goalMin

        val distanceKm = session.distanceM / 1000.0
        val hasDistance = session.distanceM > 10.0 && durationSec > 0L
        val avgSpeedKmh = if (hasDistance) distanceKm / (durationSec / 3600.0) else null
        val avgPace = if (hasDistance && distanceKm > 0.01) durationMin / distanceKm else null
        val formattedPace = avgPace?.takeIf { it > 0.0 && it < 120.0 }?.let { p ->
            val mins = p.toInt()
            val secs = ((p - mins) * 60.0).toInt().coerceIn(0, 59)
            "%d:%02d /km".format(mins, secs)
        }

        val caloriesPerMin = if (durationMin > 0.0) session.calories / durationMin else 0.0
        val stepsPerMin = if (session.steps > 0 && durationMin > 0.0) session.steps / durationMin else null
        val avgStrideMeters = if (session.steps > 0 && session.distanceM > 10.0) session.distanceM / session.steps else null

        val met = matchedType?.met ?: 5.0
        val intensityLabel = when {
            met < 4.0 -> "Light"
            met < 7.0 -> "Moderate"
            else -> "Hard"
        }

        val sameType = allWorkouts
            .filter { it.typeId == session.typeId || it.name.equals(session.name, ignoreCase = true) }
            .sortedBy { it.startedAt }
        val sameTypeCount = sameType.size.coerceAtLeast(1)
        val ordinal = (sameType.indexOfFirst { it.id == session.id } + 1).coerceAtLeast(1)
        val avgDur = if (sameType.isNotEmpty()) sameType.sumOf { it.durationSec } / sameType.size else durationSec
        val diffVsAvg = durationSec - avgDur

        val maxDur = sameType.maxOfOrNull { it.durationSec } ?: durationSec
        val maxDist = sameType.maxOfOrNull { it.distanceM } ?: session.distanceM
        val maxCal = sameType.maxOfOrNull { it.calories } ?: session.calories

        return WorkoutSessionDetails(
            session = session,
            type = matchedType,
            endedAt = endedAt,
            goalMin = goalMin,
            goalProgress = goalProgress,
            goalReached = goalReached,
            distanceKm = distanceKm,
            avgSpeedKmh = avgSpeedKmh,
            avgPaceMinPerKm = avgPace,
            formattedPace = formattedPace,
            caloriesPerMin = caloriesPerMin,
            stepsPerMin = stepsPerMin,
            avgStrideMeters = avgStrideMeters,
            met = met,
            intensityLabel = intensityLabel,
            sameTypeCount = sameTypeCount,
            sameTypeOrdinal = ordinal,
            avgDurationSecForType = avgDur,
            durationDiffVsAvgSec = diffVsAvg,
            isLongestForType = sameTypeCount >= 2 && durationSec > 0 && durationSec >= maxDur,
            isFarthestForType = sameTypeCount >= 2 && session.distanceM > 50.0 && session.distanceM >= maxDist,
            isHighestCaloriesForType = sameTypeCount >= 2 && session.calories > 10.0 && session.calories >= maxCal,
        )
    }
}
