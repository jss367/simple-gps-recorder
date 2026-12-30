package com.jss367.gpsrecorder

import android.os.SystemClock
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay

/** What the screen reads from storage. */
data class Library(
    val tracks: List<SavedTrack> = emptyList(),
    val hasOpenTrack: Boolean = false,
    val intervalSeconds: Int = 5,
)

sealed interface Dialog {
    data object LocationDisclosure : Dialog
    data object PermissionDenied : Dialog
    data object ExportFailed : Dialog
    data class Delete(val track: SavedTrack) : Dialog
}

private val INTERVALS = listOf(1, 5, 15, 30)

@Composable
fun RecorderTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun MainScreen(
    recorder: RecorderState,
    library: Library,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onInterval: (Int) -> Unit,
    onShare: (SavedTrack) -> Unit,
    onDelete: (SavedTrack) -> Unit,
) {
    Scaffold { insets ->
        LazyColumn(
            Modifier.padding(horizontal = 16.dp),
            contentPadding = insets,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Simple GPS Recorder", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineMedium)
            }
            item {
                when {
                    recorder.recording -> RecordingCard(recorder, library.intervalSeconds, onStop)
                    library.hasOpenTrack -> InterruptedCard(onStart, onStop)
                    else -> ReadyCard(library.intervalSeconds, onStart, onInterval)
                }
            }
            recorder.problem?.let { problem ->
                item { Text(problem, color = MaterialTheme.colorScheme.error) }
            }
            item {
                Text("Saved tracks", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            }
            if (library.tracks.isEmpty()) {
                item { Text("Tracks you record are kept here until you delete them.") }
            }
            items(library.tracks, key = { it.id }) { TrackRow(it, onShare, onDelete) }
            item {
                Text(
                    "Tracks stay on this phone until you share them. This app has no internet access.",
                    Modifier.padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
private fun ReadyCard(intervalSeconds: Int, onStart: () -> Unit, onInterval: (Int) -> Unit) = StatusCard {
    Text("Save a point every", style = MaterialTheme.typography.titleMedium)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        INTERVALS.forEachIndexed { index, seconds ->
            SegmentedButton(
                selected = seconds == intervalSeconds,
                onClick = { onInterval(seconds) },
                shape = SegmentedButtonDefaults.itemShape(index, INTERVALS.size),
                icon = {},
            ) { Text("$seconds s") }
        }
    }
    BigButton("Start recording", onStart)
}

@Composable
private fun RecordingCard(recorder: RecorderState, intervalSeconds: Int, onStop: () -> Unit) = StatusCard {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    Text("Recording", style = MaterialTheme.typography.titleMedium)
    Text(duration(now - recorder.startedRealtime), style = MaterialTheme.typography.displayMedium)
    Text(signalText(recorder, now, intervalSeconds))
    Text("${pointCount(recorder.points)} saved")
    recorder.lastPoint?.let {
        Text(
            String.format(Locale.getDefault(), "%.5f, %.5f", it.latitude, it.longitude),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Button(
        onStop,
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
        ),
    ) { Text("Stop and save", style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun InterruptedCard(onResume: () -> Unit, onFinish: () -> Unit) = StatusCard {
    Text("Your last recording was interrupted", style = MaterialTheme.typography.titleMedium)
    Text("The points saved before it stopped are safe. Resuming adds to the same track and leaves a gap for the missing time.")
    BigButton("Resume recording", onResume)
    OutlinedButton(onFinish, Modifier.fillMaxWidth()) { Text("Finish this track") }
}

@Composable
private fun BigButton(label: String, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun TrackRow(track: SavedTrack, onShare: (SavedTrack) -> Unit, onDelete: (SavedTrack) -> Unit) = StatusCard {
    val summary = track.summary
    Text(startTime(summary), style = MaterialTheme.typography.titleMedium)
    Text(
        "${duration(summary.endMillis - summary.startMillis)} long, ${pointCount(summary.points)}\n" +
            approximateNote(summary) +
            "Longest gap between points: ${duration(summary.longestGapMillis)}",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ onShare(track) }) { Text("Share GPX") }
        TextButton({ onDelete(track) }) { Text("Delete") }
    }
}

@Composable
fun MainDialog(dialog: Dialog, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val (title, text, action) = when (dialog) {
        Dialog.LocationDisclosure -> Triple(
            "Simple GPS Recorder needs your location",
            "Simple GPS Recorder collects your precise location to record a track. While you are recording, it keeps " +
                "collecting it when the app is closed or the screen is off, and shows a notification the whole " +
                "time. The track stays on this phone until you share it.",
            "Continue",
        )
        Dialog.PermissionDenied -> Triple(
            "Precise location is off",
            "Simple GPS Recorder can't record a track without precise location. In the app's settings, open Permissions, " +
                "then Location, choose \"Allow only while using the app\" and turn on precise location.",
            "Open settings",
        )
        Dialog.ExportFailed -> Triple(
            "Couldn't create the GPX file",
            "Check the phone's free storage and try again. The track itself is unchanged.",
            "OK",
        )
        is Dialog.Delete -> Triple(
            "Delete this track?",
            "The track from ${startTime(dialog.track.summary)} will be removed from this phone. This can't be undone.",
            "Delete",
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(action) } },
        dismissButton = { if (dialog != Dialog.ExportFailed) TextButton(onDismiss) { Text("Cancel") } },
    )
}
