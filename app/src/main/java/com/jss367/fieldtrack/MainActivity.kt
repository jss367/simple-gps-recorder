package com.jss367.fieldtrack

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var store: TrackStore
    private var library by mutableStateOf(Library())
    private var dialog by mutableStateOf<Dialog?>(null)

    private val permissions = registerForActivityResult(RequestMultiplePermissions()) {
        if (hasPreciseLocation()) RecordingService.start(this) else dialog = Dialog.PermissionDenied
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = TrackStore(this)
        lifecycleScope.launch {
            RecordingService.state.distinctUntilChangedBy { it.recording to it.tracksClosed }.collect { refresh() }
        }
        setContent {
            val recorder by RecordingService.state.collectAsState()
            FieldtrackTheme {
                MainScreen(
                    recorder, library,
                    onStart = ::start,
                    onStop = { RecordingService.stop(this) },
                    onInterval = {
                        store.intervalSeconds = it
                        library = library.copy(intervalSeconds = it)
                    },
                    onShare = ::share,
                    onDelete = { dialog = Dialog.Delete(it) },
                )
                dialog?.let { shown ->
                    MainDialog(shown, onDismiss = { dialog = null }, onConfirm = {
                        dialog = null
                        confirm(shown)
                    })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        refresh()
    }

    private fun refresh() {
        lifecycleScope.launch {
            library = withContext(Dispatchers.IO) {
                Library(store.saved(), store.openId != null, store.intervalSeconds)
            }
        }
    }

    private fun hasPreciseLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun neededPermissions() = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun start() {
        if (hasPreciseLocation()) RecordingService.start(this) else dialog = Dialog.LocationDisclosure
    }

    private fun confirm(confirmed: Dialog) {
        when (confirmed) {
            Dialog.LocationDisclosure -> permissions.launch(neededPermissions())
            Dialog.PermissionDenied -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
            is Dialog.Delete -> {
                store.delete(confirmed.track.id)
                refresh()
            }
            Dialog.ExportFailed -> Unit
        }
    }

    private fun share(track: SavedTrack) {
        lifecycleScope.launch {
            val file = try {
                withContext(Dispatchers.IO) { store.export(track) }
            } catch (_: IOException) {
                dialog = Dialog.ExportFailed
                return@launch
            }
            val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/gpx+xml")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(file.name, uri)
            startActivity(Intent.createChooser(send, null))
        }
    }
}
