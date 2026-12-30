package com.jss367.gpsrecorder

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** GPS needs this many satellites to work out a position. */
private const val SATELLITES_NEEDED = 4

/** Say whether points are being saved right now, and if not, why. */
fun signalText(recorder: RecorderState, nowRealtime: Long, intervalSeconds: Int): String {
    if (!recorder.locationOn) return "Location is off, so no points are being saved. Turn it on in the phone's settings."
    val point = recorder.lastPoint
    val age = nowRealtime - recorder.lastPointRealtime
    if (point != null && age <= max(30_000L, overdueMillis(intervalSeconds))) {
        val accuracy = recorder.lastAccuracyMeters?.let { ", within ${max(1, it.roundToInt())} m" }.orEmpty()
        val saved = "Last point saved ${duration(age)} ago$accuracy"
        return if (point.approximate) "$saved. It's approximate, from Wi-Fi and cell towers. ${satelliteText(recorder)}" else saved
    }
    val since = if (point == null) "" else " Last point saved ${duration(age)} ago."
    recorder.rejectedAccuracyMeters?.let { meters ->
        val uncertainty = if (meters.isFinite()) " (within ${meters.roundToInt()} m)" else ""
        return "Your position is too uncertain to save$uncertainty. Points are saved once it is within " +
            "${MAX_ACCURACY_METERS.roundToInt()} m.$since ${satelliteText(recorder)}"
    }
    return "Waiting for a position.$since ${satelliteText(recorder)}"
}

private fun satelliteText(recorder: RecorderState): String {
    val heard = recorder.satellites ?: return "GPS is starting."
    val count = if (heard == 1) "1 satellite" else "$heard satellites"
    return if (heard < SATELLITES_NEEDED) {
        "GPS hears $count and needs at least $SATELLITES_NEEDED. It works best outdoors."
    } else {
        "GPS hears $count and is still working out your position."
    }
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

/** Say how much of a track did not come from GPS. */
fun approximateNote(summary: TrackSummary): String = when (summary.approximatePoints) {
    0 -> ""
    summary.points -> "All approximate, from Wi-Fi and cell towers\n"
    else -> "${summary.approximatePoints} approximate, from Wi-Fi and cell towers\n"
}
