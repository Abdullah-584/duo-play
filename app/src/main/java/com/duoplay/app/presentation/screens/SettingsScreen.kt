package com.duoplay.app.presentation.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.duoplay.app.BuildConfig
import com.duoplay.app.R
import com.duoplay.app.core.util.AppLinks
import com.duoplay.app.core.util.DeleteConfirmation
import com.duoplay.app.presentation.components.NotificationPermissionDialogs
import com.duoplay.app.presentation.components.rememberNotificationPermissionState
import com.duoplay.app.presentation.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val themeMode by viewModel.themeMode.collectAsState()
    val notifications by viewModel.notificationsEnabled.collectAsState()
    val haptics by viewModel.hapticsEnabled.collectAsState()
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val deleteAccountError by viewModel.deleteAccountError.collectAsState()
    val isDeletingAccount by viewModel.isDeletingAccount.collectAsState()
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteAccount by rememberSaveable { mutableStateOf(false) }
    var deleteConfirmText by rememberSaveable { mutableStateOf("") }
    // Phase 5: turning notifications on asks for the system
    // POST_NOTIFICATIONS permission (Android 13+, targetSdk 36).
    val context = LocalContext.current
    val notificationPermission = rememberNotificationPermissionState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            Text(text = stringResource(R.string.appearance), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf(
                    "system" to stringResource(R.string.settings_theme_system),
                    "light" to stringResource(R.string.settings_theme_light),
                    "dark" to stringResource(R.string.settings_theme_dark),
                ).forEach { (value, label) ->
                    OutlinedButton(
                        onClick = { viewModel.setThemeMode(value) },
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    ) {
                        Text(if (themeMode == value) stringResource(R.string.settings_theme_on, label) else label)
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(text = stringResource(R.string.preferences), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            SettingRow(
                title = stringResource(R.string.notifications),
                // Phase 5: reminders are local to this device only.
                // Nothing here promises partner push notifications,
                // because none exist.
                description = stringResource(R.string.settings_notifications_description),
                checked = notifications,
                onCheckedChange = {
                    if (it) notificationPermission.request(context)
                    viewModel.setNotificationsEnabled(it)
                },
            )
            SettingRow(
                title = stringResource(R.string.haptics),
                description = stringResource(R.string.settings_haptics_description),
                checked = haptics,
                onCheckedChange = { viewModel.setHapticsEnabled(it) },
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(text = stringResource(R.string.online_play), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (onlineConfigured) {
                    stringResource(R.string.supabase_configured)
                } else {
                    stringResource(R.string.supabase_not_configured)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))
            // Phase 7: privacy — the policy link. The policy URL is a
            // placeholder until Muhammad hosts the real policy (see
            // AppLinks).
            Text(text = stringResource(R.string.privacy), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            LinkRow(
                title = stringResource(R.string.privacy_policy),
                description = stringResource(R.string.privacy_policy_description),
                onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(AppLinks.PRIVACY_POLICY_URL)),
                    )
                },
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(text = stringResource(R.string.about), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.settings_about_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))
            OutlinedButton(
                onClick = { confirmSignOut = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.sign_out))
            }
            Spacer(modifier = Modifier.height(24.dp))
            // Phase 7: account deletion. Type-to-confirm (DELETE) so
            // an accidental tap can never delete the account. The
            // server removes the caller's rows and the auth user
            // (supabase/migration_phase5.sql); the app then signs out
            // and wipes local storage.
            Text(text = stringResource(R.string.danger_zone), style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    deleteConfirmText = ""
                    viewModel.clearDeleteAccountError()
                    confirmDeleteAccount = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.delete_account))
            }
            if (deleteAccountError != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = deleteAccountError ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    NotificationPermissionDialogs(notificationPermission)

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text(stringResource(R.string.sign_out_confirm)) },
            text = { Text(stringResource(R.string.settings_sign_out_message)) },
            confirmButton = {
                Button(onClick = {
                    confirmSignOut = false
                    viewModel.signOut(onSignedOut)
                }) { Text(stringResource(R.string.sign_out)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmSignOut = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    if (confirmDeleteAccount) {
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) confirmDeleteAccount = false },
            title = { Text(stringResource(R.string.delete_account_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.delete_account_warning))
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.delete_account_type_to_confirm))
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it },
                        label = { Text(stringResource(R.string.delete_account_confirm_word)) },
                        singleLine = true,
                        enabled = !isDeletingAccount,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = DeleteConfirmation.isConfirmed(deleteConfirmText) && !isDeletingAccount,
                    onClick = {
                        confirmDeleteAccount = false
                        viewModel.deleteAccount(onSignedOut)
                    },
                ) {
                    Text(
                        if (isDeletingAccount) stringResource(R.string.delete_account_deleting)
                        else stringResource(R.string.delete_account),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeletingAccount,
                    onClick = { confirmDeleteAccount = false },
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun LinkRow(
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
