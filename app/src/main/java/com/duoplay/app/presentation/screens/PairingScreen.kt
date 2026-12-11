package com.duoplay.app.presentation.screens

import android.content.Intent
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.presentation.viewmodel.PairingViewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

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
    // and shows the Unpair button.
    val isPaired = state.pair?.archivedAtEpochMs == null

    // Fallback to the live Realtime subscription in the ViewModel: if
    // the app was backgrounded when the partner joined (or the
    // subscription dropped), coming back to this screen re-reads the
    // pair. The refresh is invisible — the screen shows no spinner
    // for it — and a no-op when nothing changed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    androidx.compose.runtime.LaunchedEffect(state.pair) {
        if (isPaired) onPaired()
    }

    // Unpair confirmation (Phase 4 item 8): unpairing used to run on
    // one tap and delete the pair row — and with it every shared match,
    // message and note. It now archives instead, but the tap still asks
    // first, and the dialog says what is kept.
    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text(stringResource(R.string.pairing_unpair_from_your_partner)) },
            text = {
                Text(
                    "You will stop playing new games together. Your shared " +
                        "matches, notes and chat stay saved and you can both " +
                        "still read them.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnpair = false
                        viewModel.unpair()
                    },
                ) {
                    Text(stringResource(R.string.unpair))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpair = false }) {
                    Text(stringResource(R.string.pairing_keep_pairing))
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (state.onlineConfigured) "Pair with your partner" else "Add your partner",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (state.onlineConfigured) {
                "One of you creates an invite code. The other enters it or scans the QR code. That is the whole setup."
            } else {
                "You share one phone, so no invite code is needed. Add your partner by name and you are paired."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))

        if (!state.onlineConfigured) {
            // Offline flow: the partner is added by name on this phone.
            // The invite-code cards below are online-only.
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(stringResource(R.string.pairing_add_your_partner_by_name), style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = partnerName,
                        onValueChange = { partnerName = it },
                        label = { Text(stringResource(R.string.pairing_partner_s_name)) },
                        placeholder = { Text("Alex") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.addLocalPartner(partnerName) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.addingPartner && partnerName.isNotBlank(),
                    ) {
                        if (state.addingPartner) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        else Text(stringResource(R.string.pairing_add_partner))
                    }
                }
            }
        } else {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(stringResource(R.string.pairing_create_an_invite_code), style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                val code = state.inviteCode
                if (code != null) {
                    Text(
                        text = code,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    QrCodeImage(text = "duoplay://join/$code", modifier = Modifier.size(200.dp).align(Alignment.CenterHorizontally))
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Join me on DuoPlay: duoplay://join/$code")
                            }
                            context.startActivity(Intent.createChooser(intent, "Share invite link"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.share_invite_link))
                    }
                } else {
                    Button(
                        onClick = { viewModel.createInviteCode() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.creating,
                    ) {
                        if (state.creating) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        else Text(stringResource(R.string.create_invite_code))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(stringResource(R.string.join_with_code), style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = { joinCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6) },
                    label = { Text(stringResource(R.string.invite_code_label)) },
                    placeholder = { Text(stringResource(R.string.invite_code_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.joinWithCode(joinCode) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.joining && joinCode.length == 6,
                ) {
                    if (state.joining) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    else Text(stringResource(R.string.join))
                }
            }
        }
        }

        state.error?.let { error ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = error, color = MaterialTheme.colorScheme.error)
        }

        Spacer(modifier = Modifier.height(24.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.skip_for_now))
            }
            if (isPaired) {
                OutlinedButton(onClick = { confirmUnpair = true }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.unpair))
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (isPaired) {
                val partner = state.pair!!.playerTwoDisplayName?.takeIf { it.isNotBlank() }
                if (partner != null) "Paired with $partner. Streak: ${state.pair!!.streakDays} days."
                else "Paired. Streak: ${state.pair!!.streakDays} days."
            } else if (state.pair != null) {
                "You unpaired. Your shared matches, notes and chat are still saved."
            } else "Not paired yet. You can still play local games on this phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
        modifier = modifier.background(Color.White, RoundedCornerShape(8.dp)).padding(8.dp),
    ) {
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
    }
}
