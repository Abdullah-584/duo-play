package com.duoplay.app.presentation.components

import android.Manifest
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * POST_NOTIFICATIONS runtime permission flow (Phase 5).
 *
 * targetSdk is 36, so on Android 13+ the system permission must be
 * requested — declaring it in the manifest is not enough, and a
 * reminder scheduled without it is silently never shown. The flow:
 * granted -> [request] calls back true immediately; first denial
 * with rationale available -> a dialog explains what notifications
 * are for, then re-requests; permanently denied ("Don't ask again")
 * -> a dialog offers to open the app settings. The caller's action
 * (saving a note, turning a reminder on) always proceeds regardless
 * of the result — the permission only decides whether the
 * notification can display.
 */
class NotificationPermissionState internal constructor() {
    internal var launchRequest: (() -> Unit)? = null
    private var pendingResult: ((Boolean) -> Unit)? = null

    var showRationale by mutableStateOf(false)
        private set
    var showSettings by mutableStateOf(false)
        private set

    /** True when no runtime permission is needed (below Android 13) or it is already granted. */
    fun isGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    /** Asks for the permission if needed; [onResult] always runs exactly once. */
    fun request(context: Context, onResult: (Boolean) -> Unit = {}) {
        if (isGranted(context)) {
            onResult(true)
            return
        }
        pendingResult = onResult
        val activity = context as? Activity
        if (activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        ) {
            showRationale = true
        } else {
            launchRequest?.invoke()
        }
    }

    internal fun onPermissionResult(context: Context, granted: Boolean) {
        if (!granted) {
            val activity = context as? Activity
            // No rationale left to show means the user denied
            // permanently: only the system settings can re-enable it.
            val permanentlyDenied = activity == null ||
                !ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            if (permanentlyDenied) showSettings = true
        }
        pendingResult?.invoke(granted)
        pendingResult = null
    }

    /** User accepted the rationale dialog: request the permission now. */
    fun proceedAfterRationale() {
        showRationale = false
        launchRequest?.invoke()
    }

    /** User dismissed the rationale dialog: the action proceeds without notifications. */
    fun dismissRationale() {
        showRationale = false
        pendingResult?.invoke(false)
        pendingResult = null
    }

    fun dismissSettings() {
        showSettings = false
    }

    /** Opens this app's page in the system settings (for the permanently-denied case). */
    fun openAppSettings(context: Context) {
        showSettings = false
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        context.startActivity(intent)
    }
}

/** Creates the permission state, wiring the system launcher into it. */
@Composable
fun rememberNotificationPermissionState(): NotificationPermissionState {
    val context = LocalContext.current
    val state = remember { NotificationPermissionState() }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> state.onPermissionResult(context, granted) }
    state.launchRequest = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    return state
}

/** Renders the rationale / settings dialogs for [state]; no-op when neither is showing. */
@Composable
fun NotificationPermissionDialogs(state: NotificationPermissionState) {
    val context = LocalContext.current
    if (state.showRationale) {
        AlertDialog(
            onDismissRequest = { state.dismissRationale() },
            title = { Text(stringResource(R.string.notify_allow_notifications)) },
            text = {
                Text(
                    "DuoPlay uses notifications only for note reminders and " +
                        "the daily play reminder. Without them, reminders are " +
                        "saved but never shown.",
                )
            },
            confirmButton = {
                TextButton(onClick = { state.proceedAfterRationale() }) { Text(stringResource(R.string.notify_allow)) }
            },
            dismissButton = {
                TextButton(onClick = { state.dismissRationale() }) { Text(stringResource(R.string.notify_not_now)) }
            },
        )
    }
    if (state.showSettings) {
        AlertDialog(
            onDismissRequest = { state.dismissSettings() },
            title = { Text(stringResource(R.string.notify_notifications_are_off)) },
            text = {
                Text(
                    "Notifications are turned off for DuoPlay in system " +
                        "settings, so reminders cannot be shown. You can turn " +
                        "them on in the app settings.",
                )
            },
            confirmButton = {
                TextButton(onClick = { state.openAppSettings(context) }) { Text(stringResource(R.string.notify_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { state.dismissSettings() }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
