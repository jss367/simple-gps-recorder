package com.jss367.gpsrecorder

/** Fixes less certain than this can sit a street or a ridge away from the truth. */
const val MAX_ACCURACY_METERS = 50f

/**
 * Decides which fixes belong in a track.
 *
 * Times must strictly increase over the whole track, because programs that
 * match photos to a track look positions up by time.
 */
class PointFilter(private var lastTimeMillis: Long = Long.MIN_VALUE) {

    enum class Result { SAVE, TOO_UNCERTAIN, OUT_OF_ORDER }

    fun check(timeMillis: Long, accuracyMeters: Float?): Result = when {
        accuracyMeters == null || accuracyMeters > MAX_ACCURACY_METERS -> Result.TOO_UNCERTAIN
        timeMillis <= lastTimeMillis -> Result.OUT_OF_ORDER
        else -> {
            lastTimeMillis = timeMillis
            Result.SAVE
        }
    }
}
