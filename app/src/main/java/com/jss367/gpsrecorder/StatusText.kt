package com.jss367.gpsrecorder

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.max

/** Say whether fixes are fresh; the radius is an estimate, never a guarantee. */
fun signalText(recorder: RecorderState, nowRealtime: Long, intervalSeconds: Int): String {
    if (!recorder.locationOn) return "Location is off, so no points are being saved. Turn it on in the phone's settings."
    val point = recorder.lastPoint
    val age = nowRealtime - recorder.lastPointRealtime
    val since = if (point == null) "" else " Last saved fix: ${duration(age)} ago."
    val satellites = satelliteText(recorder, nowRealtime)
    recorder.rejectedAccuracyMeters?.let { meters ->
        val estimate = if (meters.isFinite()) " (estimated radius ${formatAccuracy(meters)})" else ""
        return "Position too uncertain to save$estimate. Needs a reported radius of 50 m or less.$since $satellites"
    }
    if (point == null || age > overdueMillis(intervalSeconds)) {
        return "Waiting for a usable fix.$since $satellites"
    }
    val accuracy = recorder.lastAccuracyMeters?.let { " · estimated radius ${formatAccuracy(it)}" }.orEmpty()
    val source = if (point.approximate) "Approximate (Wi-Fi/cell)" else "Satellite fix"
    return "$source$accuracy · fix ${duration(age)} ago. $satellites"
}

private fun satelliteText(recorder: RecorderState, nowRealtime: Long): String {
    val heard = recorder.satellites ?: return "Satellite status unavailable."
    val reported = recorder.satelliteStatusRealtime
    if (reported != null && nowRealtime - reported > 15_000) return "Satellite status stale."
    val used = recorder.satellitesUsed
    return if (used == null) "$heard satellites heard." else "$used satellites used · $heard heard."
}

fun formatAccuracy(meters: Float): String =
    String.format(Locale.getDefault(), "%.1f m", meters)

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

/** Say how much of a track did not come from GPS. */
fun approximateNote(summary: TrackSummary): String = when (summary.approximatePoints) {
    0 -> ""
    summary.points -> "All approximate, from Wi-Fi and cell towers\n"
    else -> "${summary.approximatePoints} approximate, from Wi-Fi and cell towers\n"
}
