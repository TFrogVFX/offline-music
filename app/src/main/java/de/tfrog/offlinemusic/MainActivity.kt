package de.tfrog.offlinemusic

import android.app.RecoverableSecurityException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import de.tfrog.offlinemusic.ui.Doors
import de.tfrog.offlinemusic.ui.Root

class MainActivity : ComponentActivity() {
    private val model: Model by viewModels()
    private var deleting: Song? = null

    private val permission = registerForActivityResult(RequestPermission()) { ok ->
        model.refused = !ok && !shouldShowRequestPermissionRationale(Library.PERMISSION)
        model.start()
    }
    private val files = registerForActivityResult(OpenMultipleDocuments()) { model.add(it) }
    private val save = registerForActivityResult(CreateDocument("application/json")) { if (it != null) model.saveBackup(it) }
    private val load = registerForActivityResult(OpenDocument()) { if (it != null) model.loadBackup(it) }
    private val confirm = registerForActivityResult(StartIntentSenderForResult()) { r ->
        val song = deleting
        deleting = null
        if (r.resultCode == RESULT_OK && song != null) {
            // Android 10 only gives the permission, newer versions have already deleted the file
            if (Build.VERSION.SDK_INT < 30) runCatching { contentResolver.delete(song.uri, null, null) }
            model.deleted(song)
        }
    }

    /** What the screens ask Android for. */
    private val doors = Doors(
        allow = {
            if (model.refused) startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            else permission.launch(Library.PERMISSION)
        },
        addFiles = { files.launch(arrayOf("audio/*")) },
        delete = { remove(it) },
        saveBackup = { save.launch("Offline Music backup.json") },
        loadBackup = { load.launch(arrayOf("application/json", "text/*", "application/octet-stream")) },
        web = { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }.onFailure { model.say("No browser found") } },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Root(model, doors) }
        if (savedInstanceState == null) take(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    override fun onStart() {
        super.onStart()
        model.start()
    }

    private fun take(i: Intent) {
        when (i.action) {
            PlaybackService.OPEN -> model.player = true
            Intent.ACTION_SEND -> model.add(listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)))
            Intent.ACTION_SEND_MULTIPLE -> model.add(IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty())
        }
    }

    private fun remove(song: Song) {
        deleting = song
        if (Build.VERSION.SDK_INT >= 30) {
            confirm.launch(IntentSenderRequest.Builder(MediaStore.createDeleteRequest(contentResolver, listOf(song.uri)).intentSender).build())
            return
        }
        try {
            contentResolver.delete(song.uri, null, null)
            deleting = null
            model.deleted(song)
        } catch (e: RecoverableSecurityException) {
            confirm.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
        } catch (e: SecurityException) {
            deleting = null
            model.say("This file can't be deleted")
        }
    }
}
