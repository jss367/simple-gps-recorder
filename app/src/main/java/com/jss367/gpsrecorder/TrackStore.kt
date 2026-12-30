package com.jss367.gpsrecorder

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

data class SavedTrack(val id: String, val summary: TrackSummary)

/** The tracks on this phone, and which one is still open. */
class TrackStore(private val context: Context) {
    private val directory = File(context.filesDir, "tracks").apply { mkdirs() }
    private val preferences = context.getSharedPreferences("recorder", Context.MODE_PRIVATE)

    /** The track being recorded, or the one a stopped process left open. */
    val openId: String? get() = preferences.getString("open", null)

    var intervalSeconds: Int
        get() = preferences.getInt("interval_seconds", 5)
        set(value) = preferences.edit { putInt("interval_seconds", value) }

    fun log(id: String) = TrackLog(File(directory, "$id.track"))

    fun open(): TrackLog {
        val id = openId ?: System.currentTimeMillis().toString().also {
            preferences.edit(commit = true) { putString("open", it) }
        }
        return log(id)
    }

    /** Close the open track. Returns false if it held no points and was dropped. */
    fun close(): Boolean {
        val id = openId ?: return true
        val hasPoints = log(id).summary() != null
        if (!hasPoints) delete(id)
        preferences.edit(commit = true) { remove("open") }
        return hasPoints
    }

    fun saved(): List<SavedTrack> = directory.listFiles().orEmpty()
        .map { it.nameWithoutExtension }
        .filter { it != openId }
        .mapNotNull { id -> log(id).summary()?.let { SavedTrack(id, it) } }
        .sortedByDescending { it.summary.startMillis }

    fun delete(id: String) {
        log(id).file.delete()
    }

    /** Write the track as a GPX file in the folder other apps can be given access to. */
    fun export(track: SavedTrack): File {
        val shared = File(context.cacheDir, "shared")
        // An app that received an earlier file may still be reading it, so keep recent ones.
        shared.listFiles().orEmpty()
            .filter { System.currentTimeMillis() - it.lastModified() > EXPORT_LIFETIME_MILLIS }
            .forEach { it.deleteRecursively() }
        val folder = File(shared, UUID.randomUUID().toString()).apply { mkdirs() }
        val stamp = FILE_STAMP.format(Instant.ofEpochMilli(track.summary.startMillis).atZone(ZoneId.systemDefault()))
        return File(folder, "track-$stamp.gpx").also { file ->
            file.bufferedWriter().use { writeGpx(log(track.id).segments(), "Track $stamp", it) }
        }
    }

    private companion object {
        const val EXPORT_LIFETIME_MILLIS = 24 * 60 * 60 * 1000L
        val FILE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")
    }
}
