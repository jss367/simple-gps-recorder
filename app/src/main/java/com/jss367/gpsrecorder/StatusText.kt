package com.jss367.gpsrecorder

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Say whether points are being saved right now, and if not, why. */
fun signalText(recorder: RecorderState, nowRealtime: Long, intervalSeconds: Int): String {
    if (!recorder.locationOn) return "Location is off, so no points are being saved. Turn it on in the phone's settings."
    recorder.rejectedAccuracyMeters?.let { meters ->
        val uncertainty = if (meters.isFinite()) " (within ${meters.roundToInt()} m)" else ""
        return "The GPS signal is too weak$uncertainty. Points are saved again once it is within " +
            "${MAX_ACCURACY_METERS.roundToInt()} m."
    }
    if (recorder.lastPoint == null) return "Waiting for a GPS signal. This can take a minute outdoors."
    val age = nowRealtime - recorder.lastPointRealtime
    if (age > max(30_000L, intervalSeconds * 3000L)) return "No GPS signal. Last point saved ${duration(age)} ago."
    val accuracy = recorder.lastAccuracyMeters?.let { ", within ${max(1, it.roundToInt())} m" }.orEmpty()
    return "Last point saved ${duration(age)} ago$accuracy"
}

fun duration(millis: Long): String {
    val seconds = max(0, millis / 1000)
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    return when {
        hours > 0 -> String.format(Locale.ROOT, "%d h %02d min", hours, minutes)
        minutes > 0 -> String.format(Locale.ROOT, "%d min %02d s", minutes, seconds % 60)
        else -> "$seconds s"
    }
}

fun startTime(summary: TrackSummary): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(Instant.ofEpochMilli(summary.startMillis).atZone(ZoneId.systemDefault()))

fun pointCount(points: Int): String = if (points == 1) "1 point" else "$points points"
