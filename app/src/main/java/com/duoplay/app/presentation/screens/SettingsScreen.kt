package com.duoplay.app.presentation.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duoplay.app.BuildConfig
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.AppLinks
import com.duoplay.app.core.util.DeleteConfirmation
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.components.SegmentedControl
import com.duoplay.app.presentation.components.NotificationPermissionDialogs
import com.duoplay.app.presentation.components.rememberNotificationPermissionState
import com.duoplay.app.presentation.viewmodel.SettingsViewModel

/**
 * Settings (v1.18, pg-18). All wiring is the existing
 * [SettingsViewModel] wiring: theme mode, notifications (+ the
 * Android 13+ permission flow), the 8 PM reminder, haptics, the
 * delete-account flow and sign-out.
 *
 * [onChangePassword] opens the reset-password flow; it is optional
 * so the existing call site keeps compiling until the nav agent
 * wires it, and the row is only shown when it is provided, so no
 * button is ever dead.
 *
 * No email row: no email address is stored anywhere in the app
 * (Profile has no email field and AuthRepository exposes none), so
 * there is no real email to show. There is also no "last synced"
 * timestamp anywhere in the app, so the Supabase card shows the
 * real configured state only — never a made-up time.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onSignedOut: () -> Unit,
    onChangePassword: (() -> Unit)? = null,
) {
    val themeMode by viewModel.themeMode.collectAsState()
    val notifications by viewModel.notificationsEnabled.collectAsState()
    val reminder8pm by viewModel.reminder8pm.collectAsState()
    val haptics by viewModel.hapticsEnabled.collectAsState()
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val deleteAccountError by viewModel.deleteAccountError.collectAsState()
    val isDeletingAccount by viewModel.isDeletingAccount.collectAsState()
    val colors = DuoPlayThemeTokens.colors
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteAccount by rememberSaveable { mutableStateOf(false) }
    var deleteConfirmText by rememberSaveable { mutableStateOf("") }
    // Phase 5: turning notifications on asks for the system
    // POST_NOTIFICATIONS permission (Android 13+, targetSdk 36).
    val context = LocalContext.current
    val notificationPermission = rememberNotificationPermissionState()
    val lightLabel = stringResource(R.string.settings_theme_light)
    val darkLabel = stringResource(R.string.settings_theme_dark)
    val systemLabel = stringResource(R.string.settings_theme_system)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(modifier = Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.surface, CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = colors.ink,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.settings),
                style = MaterialTheme.typography.displayLarge,
                color = colors.ink,
            )
        }
        Spacer(modifier = Modifier.height(24.dp))

        SectionEyebrow(text = stringResource(R.string.appearance))
        Spacer(modifier = Modifier.height(8.dp))
        SegmentedControl(
            options = listOf(lightLabel, darkLabel, systemLabel),
            selected = when (themeMode) {
                "light" -> lightLabel
                "dark" -> darkLabel
                else -> systemLabel
            },
            onSelected = { option ->
                viewModel.setThemeMode(
                    when (option) {
                        lightLabel -> "light"
                        darkLabel -> "dark"
                        else -> "system"
                    },
                )
            },
        )
        Spacer(modifier = Modifier.height(24.dp))

        SectionEyebrow(text = stringResource(R.string.notifications))
        Spacer(modifier = Modifier.height(8.dp))
        DarkCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                SettingToggleRow(
                    icon = Icons.Filled.Notifications,
                    iconTint = colors.coralTint,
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
                HorizontalDivider(color = colors.line)
                SettingToggleRow(
                    icon = Icons.Filled.Schedule,
                    iconTint = colors.goldTint,
                    title = stringResource(R.string.redesign_settings_daily_reminder),
                    description = stringResource(
                        R.string.streak_get_reminded_at_8pm_if_you_have_not_play,
                    ),
                    checked = reminder8pm,
                    onCheckedChange = { viewModel.setReminder8pm(it) },
                )
                HorizontalDivider(color = colors.line)
                SettingToggleRow(
                    icon = Icons.Filled.PhoneAndroid,
                    iconTint = colors.tealTint,
                    title = stringResource(R.string.haptics),
                    description = stringResource(R.string.settings_haptics_description),
                    checked = haptics,
                    onCheckedChange = { viewModel.setHapticsEnabled(it) },
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))

        SectionEyebrow(text = stringResource(R.string.redesign_settings_account))
        Spacer(modifier = Modifier.height(8.dp))
        DarkCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                if (onChangePassword != null) {
                    AccountRow(
                        icon = Icons.Filled.Lock,
                        iconTint = colors.coralTint,
                        title = stringResource(R.string.redesign_settings_change_password),
                        description = null,
                        onClick = onChangePassword,
                    )
                    HorizontalDivider(color = colors.line)
                }
                AccountRow(
                    icon = Icons.Filled.People,
                    iconTint = colors.tealTint,
                    title = stringResource(R.string.redesign_settings_account_management),
                    description = null,
                    onClick = {
                        deleteConfirmText = ""
                        viewModel.clearDeleteAccountError()
                        confirmDeleteAccount = true
                    },
                )
                HorizontalDivider(color = colors.line)
                AccountRow(
                    icon = Icons.Filled.Shield,
                    iconTint = colors.goldTint,
                    title = stringResource(R.string.privacy_policy),
                    description = stringResource(R.string.privacy_policy_description),
                    onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(AppLinks.PRIVACY_POLICY_URL)),
                        )
                    },
                )
            }
        }
        if (deleteAccountError != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = deleteAccountError ?: "",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.playerOne,
            )
        }
        Spacer(modifier = Modifier.height(24.dp))

        DarkCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(
                            if (onlineConfigured) colors.playerTwo else colors.bodyText,
                            CircleShape,
                        ),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (onlineConfigured) {
                            stringResource(R.string.redesign_settings_supabase_connected)
                        } else {
                            stringResource(R.string.redesign_settings_supabase_not_connected)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (onlineConfigured) {
                            stringResource(R.string.redesign_settings_supabase_connected_sub)
                        } else {
                            stringResource(R.string.supabase_not_configured)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))

        // Coral-outline sign out. The text stays white (coral on this
        // background is below the 4.5:1 bar); the coral border and
        // icon carry the accent.
        OutlinedButton(
            onClick = { confirmSignOut = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            shape = DuoPlayShapes.chip,
            border = BorderStroke(1.dp, colors.playerOne),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink),
        ) {
            Icon(
                imageVector = Icons.Filled.Logout,
                contentDescription = null,
                tint = colors.playerOne,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.sign_out),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(
                R.string.redesign_settings_version,
                BuildConfig.VERSION_NAME,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(24.dp))
    }

    NotificationPermissionDialogs(notificationPermission)

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = {
                Column {
                    IconChip(
                        icon = Icons.Filled.Logout,
                        tint = colors.coralTint,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.redesign_settings_sign_out_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.ink,
                    )
                }
            },
            text = {
                Text(
                    text = stringResource(R.string.settings_sign_out_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            },
            confirmButton = {
                PrimaryButton(
                    text = stringResource(R.string.sign_out),
                    onClick = {
                        confirmSignOut = false
                        viewModel.signOut(onSignedOut)
                    },
                )
            },
            dismissButton = {
                GhostButton(
                    text = stringResource(R.string.cancel),
                    onClick = { confirmSignOut = false },
                )
            },
            containerColor = colors.paper,
            shape = DuoPlayShapes.card,
        )
    }

    if (confirmDeleteAccount) {
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) confirmDeleteAccount = false },
            title = {
                Text(
                    text = stringResource(R.string.delete_account_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.ink,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.delete_account_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.delete_account_type_to_confirm),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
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
                PrimaryButton(
                    text = if (isDeletingAccount) {
                        stringResource(R.string.delete_account_deleting)
                    } else {
                        stringResource(R.string.delete_account)
                    },
                    enabled = DeleteConfirmation.isConfirmed(deleteConfirmText) && !isDeletingAccount,
                    onClick = {
                        confirmDeleteAccount = false
                        viewModel.deleteAccount(onSignedOut)
                    },
                )
            },
            dismissButton = {
                if (!isDeletingAccount) {
                    GhostButton(
                        text = stringResource(R.string.cancel),
                        onClick = { confirmDeleteAccount = false },
                    )
                }
            },
            containerColor = colors.paper,
            shape = DuoPlayShapes.card,
        )
    }
}

@Composable
private fun SectionEyebrow(text: String) {
    val colors = DuoPlayThemeTokens.colors
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
        color = colors.bodyText,
    )
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(icon = icon, tint = iconTint)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.playerOne,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = colors.bodyText,
                uncheckedTrackColor = colors.line,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun AccountRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    description: String?,
    onClick: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(icon = icon, tint = iconTint)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = colors.bodyText,
            modifier = Modifier.size(20.dp),
        )
    }
}
