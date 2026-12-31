package com.jss367.gpsrecorder

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.Locale
import kotlin.math.ceil

/**
 * One saved position. GPS points carry the satellites' time. [approximate]
 * points come from Wi-Fi and cell towers and carry the phone's own time.
 */
data class TrackPoint(
    val timeMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val seaLevelMeters: Double? = null,
    val approximate: Boolean = false,
    val horizontalAccuracyMeters: Float? = null,
)

data class TrackSummary(
    val startMillis: Long,
    val endMillis: Long,
    val points: Int,
    val longestGapMillis: Long,
    val approximatePoints: Int = 0,
    val accuracySamples: Int = 0,
    val medianAccuracyMeters: Float? = null,
    val p95AccuracyMeters: Float? = null,
    /** Maximum reported radius in each time bin; null means no reported estimate. */
    val accuracyBins: List<Float?> = emptyList(),
    val interruptedGapMillis: Long = 0,
)

/**
 * An append-only file holding one track.
 *
 * Each point is written as soon as it arrives, so a crash or a killed process
 * loses at most the point being written. Every record ends with [END]; a record
 * without it was cut off partway and is ignored, because a truncated number
 * can still look like a valid one.
 *
 * The first point written through each instance starts a new segment, so a
 * resumed track keeps the gap from the time it was not recording.
 */
class TrackLog(val file: File) {
    private var inSegment = false

    fun startSegment() {
        inSegment = false
    }

    fun append(point: TrackPoint) {
        val boundary = if (inSegment) "" else "\n$SEGMENT$END\n"
        val record = listOf(
            point.timeMillis, point.latitude, point.longitude, point.seaLevelMeters ?: "",
            if (point.approximate) APPROXIMATE else "",
            point.horizontalAccuracyMeters?.takeIf(::validAccuracy) ?: "",
        ).joinToString(",", postfix = "$END\n")
        // If this write fails partway, the next point must start on a new line and after a gap.
        inSegment = false
        write(boundary + record)
        inSegment = true
    }

    /** The points grouped by segment, with empty segments left out. */
    fun segments(): List<List<TrackPoint>> {
        val segments = mutableListOf(mutableListOf<TrackPoint>())
        if (file.exists()) {
            file.forEachLine { line ->
                if (!line.endsWith(END)) return@forEachLine
                val record = line.dropLast(END.length)
                if (record == SEGMENT) segments += mutableListOf<TrackPoint>()
                else parse(record)?.let { segments.last() += it }
            }
        }
        return segments.filter { it.isNotEmpty() }
    }

    fun summary(): TrackSummary? {
        val segments = segments()
        val points = segments.flatten()
        if (points.isEmpty()) return null
        val accuracy = points.mapNotNull { it.horizontalAccuracyMeters?.takeIf(::validAccuracy) }.sorted()
        val span = points.last().timeMillis - points.first().timeMillis
        val bins = if (accuracy.isEmpty()) emptyList() else MutableList<Float?>(60) { null }.apply {
            for (point in points) {
                val value = point.horizontalAccuracyMeters?.takeIf(::validAccuracy) ?: continue
                val index = if (span <= 0) 0 else ((point.timeMillis - points.first().timeMillis).toDouble() / span * lastIndex).toInt().coerceIn(indices)
                this[index] = maxOf(this[index] ?: value, value)
            }
        }
        return TrackSummary(
            startMillis = points.first().timeMillis,
            endMillis = points.last().timeMillis,
            points = points.size,
            longestGapMillis = points.zipWithNext { a, b -> b.timeMillis - a.timeMillis }.maxOrNull() ?: 0,
            approximatePoints = points.count { it.approximate },
            accuracySamples = accuracy.size,
            medianAccuracyMeters = if (accuracy.isEmpty()) null else
                (accuracy[(accuracy.size - 1) / 2] + accuracy[accuracy.size / 2]) / 2,
            p95AccuracyMeters = if (accuracy.isEmpty()) null else accuracy[ceil(accuracy.size * 0.95).toInt() - 1],
            accuracyBins = bins,
            interruptedGapMillis = segments.zipWithNext { a, b -> b.first().timeMillis - a.last().timeMillis }.sum(),
        )
    }

    private fun write(text: String) = FileOutputStream(file, true).use { it.write(text.toByteArray()) }

    private fun parse(record: String): TrackPoint? {
        val fields = record.split(",")
        // Older tracks have four or five fields and no recorded uncertainty.
        if (fields.size !in 4..6) return null
        return TrackPoint(
            timeMillis = fields[0].toLongOrNull() ?: return null,
            latitude = fields[1].toDoubleOrNull() ?: return null,
            longitude = fields[2].toDoubleOrNull() ?: return null,
            seaLevelMeters = fields[3].toDoubleOrNull(),
            approximate = fields.getOrNull(4) == APPROXIMATE,
            horizontalAccuracyMeters = fields.getOrNull(5)?.toFloatOrNull()?.takeIf(::validAccuracy),
        )
    }

    private companion object {
        const val END = ";"
        const val SEGMENT = "segment"
        const val APPROXIMATE = "approximate"
    }
}

private fun validAccuracy(value: Float) = value.isFinite() && value >= 0
const val ACCURACY_NAMESPACE = "https://github.com/jss367/simple-gps-recorder/gpx/1"

/** Write segments as GPX 1.1. */
fun writeGpx(segments: List<List<TrackPoint>>, name: String, out: Appendable) {
    out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    out.append("<gpx version=\"1.1\" creator=\"Simple GPS Recorder\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:recorder=\"$ACCURACY_NAMESPACE\">\n")
    out.append("<trk><name>").append(escapeXml(name)).append("</name>\n")
    for (segment in segments) {
        out.append("<trkseg>\n")
        for (point in segment) {
            out.append(String.format(Locale.ROOT, "<trkpt lat=\"%.7f\" lon=\"%.7f\">", point.latitude, point.longitude))
            point.seaLevelMeters?.let { out.append(String.format(Locale.ROOT, "<ele>%.1f</ele>", it)) }
            out.append("<time>").append(Instant.ofEpochMilli(point.timeMillis).toString()).append("</time>")
            if (point.approximate) out.append("<src>Wi-Fi and cell towers</src>")
            point.horizontalAccuracyMeters?.takeIf(::validAccuracy)?.let {
                out.append("<extensions><recorder:horizontalAccuracyMeters>")
                    .append(java.math.BigDecimal(it.toString()).toPlainString())
                    .append("</recorder:horizontalAccuracyMeters></extensions>")
            }
            out.append("</trkpt>\n")
        }
        out.append("</trkseg>\n")
    }
    out.append("</trk>\n</gpx>\n")
}

private fun escapeXml(text: String) =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
