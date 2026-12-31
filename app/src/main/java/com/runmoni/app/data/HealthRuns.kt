package com.runmoni.app.data

import android.content.Context
import android.health.connect.*
import android.health.connect.datatypes.*
import android.health.connect.datatypes.units.Length
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import com.runmoni.app.domain.WatchWorkout
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

@RequiresApi(34)
internal object HealthRuns {
    private suspend fun <T : Any> request(start: (OutcomeReceiver<T,HealthConnectException>) -> Unit) =
        suspendCancellableCoroutine<T> { continuation ->
            start(object : OutcomeReceiver<T,HealthConnectException> {
                override fun onResult(result: T) { continuation.resume(result) }
                override fun onError(error: HealthConnectException) { continuation.resumeWithException(error) }
            })
        }

    suspend fun recent(context: Context): List<WatchWorkout> {
        val manager = checkNotNull(context.getSystemService(HealthConnectManager::class.java))
        val now = Instant.now()
        val window = TimeInstantRangeFilter.Builder().setStartTime(now.minus(30,ChronoUnit.DAYS)).setEndTime(now).build()
        val filter = ReadRecordsRequestUsingFilters.Builder(ExerciseSessionRecord::class.java)
            .setTimeRangeFilter(window).setAscending(false).setPageSize(500).build()
        val response = request<ReadRecordsResponse<ExerciseSessionRecord>> { manager.readRecords(filter,context.mainExecutor,it) }
        return response.records.filter { it.exerciseType == ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING ||
            it.exerciseType == ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING_TREADMILL }.take(30).mapNotNull { exercise ->
            val from = exercise.startTime
            val to = exercise.endTime
            if (!from.isBefore(to) || to.isAfter(now)) return@mapNotNull null
            val range = TimeInstantRangeFilter.Builder().setStartTime(from).setEndTime(to).build()
            val total = DistanceRecord.DISTANCE_TOTAL
            val query = AggregateRecordsRequest.Builder<Length>(range)
                .addDataOriginsFilter(exercise.metadata.dataOrigin).addAggregationType(total).build()
            val distance = request<AggregateRecordsResponse<Length>> { manager.aggregate(query,context.mainExecutor,it) }
                .get(total)?.inMeters?.takeIf { it > 0.0 }
            WatchWorkout("hc-"+exercise.metadata.id,from.toEpochMilli(),to.toEpochMilli(),distance,
                exercise.exerciseType == ExerciseSessionType.EXERCISE_SESSION_TYPE_RUNNING_TREADMILL).takeIf { it.valid(now.toEpochMilli()) }
        }
    }
}
