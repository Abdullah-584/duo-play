package com.duoplay.app.presentation.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.layout.heightIn
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.GhostButton
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.viewmodel.PairingViewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Pairing (v1.18 restyle, no reference page — same dark language as
 * the auth screens: dark bg, dark cards, coral primary button, QR in
 * a light card). All wiring is unchanged.
 */
@Composable
fun PairingScreen(
    viewModel: PairingViewModel,
    onPaired: () -> Unit,
    onSkip: () -> Unit,
    /**
     * Invite code from a `duoplay://join/CODE` deep link (Phase 5).
     * Blank for a normal visit. When non-blank the code is prefilled
     * and the join runs once automatically.
     */
    initialCode: String = "",
) {
    val state by viewModel.state.collectAsState()
    val colors = DuoPlayThemeTokens.colors
    var joinCode by rememberSaveable { mutableStateOf(initialCode) }
    var partnerName by rememberSaveable { mutableStateOf("") }
    var confirmUnpair by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    // Phase 5: a duoplay://join/CODE link lands here with the code.
    // Join once (LaunchedEffect keyed on the code, so rotation and
    // recomposition cannot double-join). An invalid, expired or used
    // code is a real error from the view model, shown on this screen
    // — never silently dropped.
    LaunchedEffect(initialCode) {
        if (initialCode.isNotBlank()) {
            joinCode = initialCode
            viewModel.joinWithCode(initialCode)
        }
    }
    // An archived pair is NOT a live pairing: it only means the user
    // unpaired and the history is kept. Only a live pair navigates on
    // and shows the Unpair button. NOTE: `pair?.archivedAtEpochMs == null`
    // alone is WRONG here — it is also true when there is no pair at
    // all (null), which crashed this screen for every unpaired user:
    // the status text below read `pair!!` on a null pair the moment
    // the screen opened. The null check must come first.
    val pair = state.pair
    val isPaired = pair != null && pair.archivedAtEpochMs == null

    // Fallback to the live Realtime subscription in the ViewModel: if
    // the app was backgrounded when the partner joined (or the
    // subscription dropped), coming back to this screen re-reads the
    // pair. The refresh is invisible — the screen shows no spinner
    // for it — and a no-op when nothing changed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    LaunchedEffect(state.pair) {
        if (isPaired) onPaired()
    }

    // Unpair confirmation (Phase 4 item 8): unpairing used to run on
    // one tap and delete the pair row — and with it every shared match,
    // message and note. It now archives instead, but the tap still asks
    // first, and the dialog says what is kept.
    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = {
                Text(
                    text = stringResource(R.string.pairing_unpair_from_your_partner),
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.ink,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.redesign_pairing_unpair_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            },
            confirmButton = {
                GhostButton(
                    text = stringResource(R.string.unpair),
                    onClick = {
                        confirmUnpair = false
                        viewModel.unpair()
                    },
                )
            },
            dismissButton = {
                PrimaryButton(
                    text = stringResource(R.string.pairing_keep_pairing),
                    onClick = { confirmUnpair = false },
                )
            },
            containerColor = colors.paper,
            shape = DuoPlayShapes.card,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (state.onlineConfigured) {
                stringResource(R.string.redesign_pairing_title_online)
            } else {
                stringResource(R.string.redesign_pairing_title_offline)
            },
            style = MaterialTheme.typography.displayLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (state.onlineConfigured) {
                stringResource(R.string.redesign_pairing_subtitle_online)
            } else {
                stringResource(R.string.redesign_pairing_subtitle_offline)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
        )
        Spacer(modifier = Modifier.height(24.dp))

        if (!state.onlineConfigured) {
            // Offline flow: the partner is added by name on this phone.
            // The invite-code cards below are online-only.
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        text = stringResource(R.string.pairing_add_your_partner_by_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    DuoAuthTextField(
                        value = partnerName,
                        onValueChange = { partnerName = it },
                        label = stringResource(R.string.pairing_partner_s_name),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        onDone = {
                            if (partnerName.isNotBlank()) viewModel.addLocalPartner(partnerName)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (state.addingPartner) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = colors.playerOne)
                        }
                    } else {
                        PrimaryButton(
                            text = stringResource(R.string.pairing_add_partner),
                            onClick = { viewModel.addLocalPartner(partnerName) },
                            enabled = partnerName.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        } else {
            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        text = stringResource(R.string.pairing_create_an_invite_code),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val code = state.inviteCode
                    if (code != null) {
                        val qrDescription = stringResource(R.string.redesign_cd_qr_code)
                        Text(
                            text = code,
                            style = MaterialTheme.typography.displayLarge,
                            color = colors.playerOne,
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .background(Color.White, RoundedCornerShape(16.dp))
                                .padding(12.dp)
                                .semantics { contentDescription = qrDescription },
                        ) {
                            QrCodeImage(
                                text = "duoplay://join/$code",
                                modifier = Modifier.size(200.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        GhostButton(
                            text = stringResource(R.string.share_invite_link),
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        context.getString(R.string.pairing_share_invite_text, code),
                                    )
                                }
                                context.startActivity(
                                    Intent.createChooser(intent, context.getString(R.string.share_invite_link)),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        if (state.creating) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = colors.playerOne)
                            }
                        } else {
                            PrimaryButton(
                                text = stringResource(R.string.create_invite_code),
                                onClick = { viewModel.createInviteCode() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            DarkCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text(
                        text = stringResource(R.string.join_with_code),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    DuoAuthTextField(
                        value = joinCode,
                        onValueChange = {
                            joinCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6)
                        },
                        label = stringResource(R.string.invite_code_label),
                        placeholder = stringResource(R.string.invite_code_hint),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done,
                        ),
                        onDone = {
                            if (joinCode.length == 6) viewModel.joinWithCode(joinCode)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (state.joining) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = colors.playerOne)
                        }
                    } else {
                        PrimaryButton(
                            text = stringResource(R.string.join),
                            onClick = { viewModel.joinWithCode(joinCode) },
                            enabled = joinCode.length == 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (state.loadError) {
            Spacer(modifier = Modifier.height(12.dp))
            LoadErrorBanner(onRetry = { viewModel.refresh() })
        }

        state.error?.let { error ->
            Spacer(modifier = Modifier.height(12.dp))
            AuthErrorBanner(
                title = stringResource(R.string.redesign_pairing_error_title),
                message = error,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            GhostButton(
                text = stringResource(R.string.skip_for_now),
                onClick = onSkip,
                modifier = Modifier.weight(1f),
            )
            if (isPaired) {
                GhostButton(
                    text = stringResource(R.string.unpair),
                    onClick = { confirmUnpair = true },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isPaired && pair != null) {
                val partner = pair.playerTwoDisplayName?.takeIf { it.isNotBlank() }
                if (partner != null) {
                    stringResource(
                        R.string.redesign_pairing_paired_with,
                        partner,
                        pair.streakDays,
                    )
                } else {
                    stringResource(R.string.redesign_pairing_paired, pair.streakDays)
                }
            } else if (state.pair != null) {
                stringResource(R.string.redesign_pairing_unpaired_note)
            } else {
                stringResource(R.string.redesign_pairing_not_paired)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/** QR code drawn from the invite code with ZXing BitMatrix, rendered in Canvas. */
@Composable
fun QrCodeImage(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) {
        runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 25, 25)
        }.getOrNull()
    }
    Canvas(
        modifier = modifier
            .background(Color.White, RoundedCornerShape(8.dp))
            .padding(8.dp),
        onDraw = {
            if (matrix == null) return@Canvas
            val module = size.minDimension / matrix.width
            for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(x * module, y * module),
                            size = Size(module, module),
                        )
                    }
                }
            }
        },
    )
}
