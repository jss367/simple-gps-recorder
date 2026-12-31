package com.jss367.gpsrecorder

import kotlin.math.max

/** Fixes less certain than this can sit a street or a ridge away from the truth. */
const val MAX_ACCURACY_METERS = 50f

/** How long GPS may go without a usable fix before a point counts as overdue. */
fun overdueMillis(intervalSeconds: Int): Long = max(15_000L, intervalSeconds * 3000L)

/**
 * Decides which fixes belong in a track.
 *
 * GPS comes first. An approximate position, worked out from Wi-Fi and cell
 * towers, is used only while GPS has nothing.
 *
 * Times must strictly increase over the whole track, because programs that
 * match photos to a track look positions up by time.
 */
class PointFilter(
    private val intervalSeconds: Int,
    startedRealtime: Long,
    private var lastTimeMillis: Long = Long.MIN_VALUE,
) {
    private var lastGpsRealtime = startedRealtime

    enum class Result { SAVE, TOO_UNCERTAIN, OUT_OF_ORDER, GPS_IS_ENOUGH }

    fun check(timeMillis: Long, accuracyMeters: Float?, approximate: Boolean, nowRealtime: Long): Result {
        if (approximate && nowRealtime - lastGpsRealtime < overdueMillis(intervalSeconds)) return Result.GPS_IS_ENOUGH
        if (accuracyMeters == null || !accuracyMeters.isFinite() || accuracyMeters < 0 || accuracyMeters > MAX_ACCURACY_METERS) return Result.TOO_UNCERTAIN
        if (!approximate) lastGpsRealtime = nowRealtime
        if (timeMillis <= lastTimeMillis) return Result.OUT_OF_ORDER
        lastTimeMillis = timeMillis
        return Result.SAVE
    }
}
