package com.akshat.staffregister.ui.billing

import com.akshat.staffregister.ui.common.LedgerAlertDialog
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import com.akshat.staffregister.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.akshat.staffregister.ui.common.rememberContainer

/**
 * Android 8 and 9 only: one explanation before Android's storage permission dialog, so bill images
 * can go to the gallery (scope 10.3). Asked once; after that, Settings, Bill images offers it.
 */
@Composable
fun StoragePermissionPrompt() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return
    val container = rememberContainer()
    val settings = container.billingSettings
    val gallery = container.billOutput.gallery
    var show by remember {
        val c = settings.state.value
        mutableStateOf(c.saveImages && !c.storageAsked && gallery.needsPermission())
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    if (show) {
        LedgerAlertDialog(
            onDismissRequest = { settings.markStorageAsked(); show = false },
            title = { Text("Save bills in the gallery?") },
            text = {
                Text("Every bill is saved as a picture in the gallery, in a folder for each day. Android needs your permission to save pictures. You can change this in Settings, Bill images.")
            },
            confirmButton = {
                TextButton(onClick = {
                    settings.markStorageAsked()
                    show = false
                    launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { settings.markStorageAsked(); show = false }) { Text("Not now") }
            }
        )
    }
}
