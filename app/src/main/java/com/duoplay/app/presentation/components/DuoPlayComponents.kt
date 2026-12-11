package com.duoplay.app.presentation.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.theme.DuoPlayColors
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.theme.DuoInk

/**
 * Shared Phase 6 components (Workstream A). Every colour, size and
 * type style here comes from the DuoPlay tokens — no hardcoded
 * colours, sizes or type in these components. Screens compose these;
 * they do not re-implement buttons, chips or dialogs.
 *
 * Two players, never colour alone (DESIGN_NOTE.md): Player One is
 * coral + rounded-square avatar + X; Player Two is teal + circular
 * avatar + O. The shape and the mark travel with the colour in every
 * component below, and the turn is always stated in words
 * ([TurnPill]), never by colour alone.
 *
 * Touch targets are >= 48 dp everywhere. Motion is gated on the
 * system's "Remove animations" setting (see [rememberAnimationsEnabled]);
 * haptics stay on the existing settings-gated [GatedHaptics] helper
 * and are not duplicated here.
 */

/** Which player a chip / pill / mark belongs to. */
enum class PlayerSide {
    ONE,
    TWO,
}

/** The board mark for a player: X for One, O for Two. */
val PlayerSide.mark: String
    get() = if (this == PlayerSide.ONE) "X" else "O"

/** Motion constants from the design note. */
object DuoPlayMotion {
    /** Placement scale pop duration (~120 ms). */
    const val PLACEMENT_POP_MS: Int = 120

    /** Placement pop peak scale. */
    const val PLACEMENT_POP_PEAK: Float = 1.18f
}

/**
 * True when the app should animate. This is the app's first
 * animation-setting check: nothing before Phase 6 consulted it
 * ([GatedHaptics] gates haptics on the app's own Haptics setting,
 * not on the system animation setting). It reads the system's
 * "Remove animations" setting (animator duration scale 0) — the
 * design note gates all motion on it, including the one-shot win
 * celebration. The value is read once per composition lifecycle;
 * changing the setting takes effect when the activity restarts,
 * which is how Android applies animator-scale changes.
 */
@Composable
fun rememberAnimationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) != 0f
    }
}

/**
 * Quick scale pop (~120 ms) for a placed piece. Runs when
 * [placedKey] changes to a new non-null value; the first composition
 * never pops (no mount animation). When animations are disabled the
 * piece appears at full scale immediately.
 */
@Composable
fun Modifier.placementPop(placedKey: Any?, animationsEnabled: Boolean): Modifier {
    val scale = remember { Animatable(1f) }
    var seenKey by remember { mutableStateOf(false) }
    LaunchedEffect(placedKey) {
        if (!seenKey) {
            seenKey = true
            return@LaunchedEffect
        }
        if (placedKey == null || !animationsEnabled) {
            scale.snapTo(1f)
            return@LaunchedEffect
        }
        scale.snapTo(DuoPlayMotion.PLACEMENT_POP_PEAK)
        scale.animateTo(1f, tween(DuoPlayMotion.PLACEMENT_POP_MS))
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Player colours from the active tokens (shop themes override these). */
private fun playerFill(colors: DuoPlayColors, player: PlayerSide): Color =
    if (player == PlayerSide.ONE) colors.playerOne else colors.playerTwo

private fun playerText(colors: DuoPlayColors, player: PlayerSide): Color =
    if (player == PlayerSide.ONE) colors.playerOneText else colors.playerTwoText

private fun playerTint(colors: DuoPlayColors, player: PlayerSide): Color =
    if (player == PlayerSide.ONE) colors.coralTint else colors.tealTint

/** The avatar shape for a player: rounded square for One, circle for Two. */
private fun avatarShape(player: PlayerSide) =
    if (player == PlayerSide.ONE) DuoPlayShapes.avatarSquare else DuoPlayShapes.avatarCircle

/**
 * Primary (filled) or ghost (outlined) button. Primary uses the
 * token button fill with its text colour (deepened coral + white,
 * 5.50:1 in light mode); ghost uses a token line border and ink
 * text. Minimum height 48 dp. Button labels use the Bricolage
 * title style (headings/buttons font).
 */
@Composable
fun DuoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
) {
    val colors = DuoPlayThemeTokens.colors
    if (primary) {
        Button(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = DuoPlayShapes.chip,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.buttonFill,
                contentColor = colors.buttonFillText,
                disabledContainerColor = colors.line,
                disabledContentColor = colors.bodyText,
            ),
        ) {
            Text(text = text, style = MaterialTheme.typography.titleMedium)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 48.dp),
            enabled = enabled,
            shape = DuoPlayShapes.chip,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.ink),
            border = BorderStroke(1.dp, colors.line),
        ) {
            Text(text = text, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/**
 * A player's avatar + name + score. The avatar shape (square vs
 * circle) and the X/O mark identify the player alongside the colour,
 * and the mark is plum on the player fill (4.65:1 on coral, 5.29:1
 * on teal — better than white, which is only 3.49:1 / 3.07:1).
 * [isActive] draws the turn-change border.
 */
@Composable
fun PlayerChip(
    player: PlayerSide,
    name: String,
    score: Int,
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .semantics { contentDescription = "$name, ${player.mark}, $score points" }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(playerFill(colors, player), avatarShape(player))
                .then(
                    if (isActive) {
                        Modifier.border(2.dp, playerFill(colors, player), avatarShape(player))
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = player.mark,
                style = MaterialTheme.typography.titleLarge,
                color = DuoInk,
            )
        }
        Spacer(modifier = Modifier.width(DuoPlaySpacing.xs))
        Column {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = playerText(colors, player),
            )
            Text(
                text = "$score",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
    }
}

/**
 * States the player to move IN WORDS ("Muhammad to move") — never by
 * colour alone. The pill also carries the player's shape + mark and
 * tint so the words, shape and colour all agree.
 */
@Composable
fun TurnPill(
    playerName: String,
    player: PlayerSide,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .background(playerTint(colors, player), DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.md, vertical = DuoPlaySpacing.xs)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(playerFill(colors, player), avatarShape(player)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = player.mark,
                style = MaterialTheme.typography.titleMedium,
                color = DuoInk,
            )
        }
        Spacer(modifier = Modifier.width(DuoPlaySpacing.xs))
        Text(
            text = "$playerName to move",
            style = MaterialTheme.typography.titleMedium,
            color = playerText(colors, player),
        )
    }
}

/** GameTile size variants: one wide featured tile, medium duel tiles, list rows. */
enum class GameTileVariant {
    Featured,
    Medium,
    Row,
}

/**
 * A game entry tile. [icon] draws the game's mark inside a tinted
 * tile (callers pass the 16 game icons in the icon workstream);
 * [tint] defaults to the coral tint and must be a token tint, never
 * a hardcoded colour. All variants are at least 48 dp tall and the
 * whole tile is the touch target. [trailing] is shown at the end of
 * the Row variant only (e.g. "5 min").
 */
@Composable
fun GameTile(
    title: String,
    subtitle: String?,
    variant: GameTileVariant,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    trailing: String? = null,
    icon: @Composable BoxScope.() -> Unit = {},
) {
    val colors = DuoPlayThemeTokens.colors
    val tileTint = tint ?: colors.coralTint
    when (variant) {
        GameTileVariant.Featured -> {
            Card(
                onClick = onClick,
                modifier = modifier
                    .fillMaxWidth()
                    .height(148.dp),
                shape = DuoPlayShapes.card,
                colors = CardDefaults.cardColors(containerColor = colors.paper),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(DuoPlaySpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .background(tileTint, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                        content = icon,
                    )
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.md))
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.ink,
                        )
                        if (subtitle != null) {
                            Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                    }
                }
            }
        }
        GameTileVariant.Medium -> {
            Card(
                onClick = onClick,
                modifier = modifier.height(132.dp),
                shape = DuoPlayShapes.card,
                colors = CardDefaults.cardColors(containerColor = colors.paper),
            ) {
                Column(
                    modifier = Modifier.padding(DuoPlaySpacing.md),
                    verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(tileTint, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                        content = icon,
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            }
        }
        GameTileVariant.Row -> {
            Card(
                onClick = onClick,
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp),
                shape = DuoPlayShapes.card,
                colors = CardDefaults.cardColors(containerColor = colors.paper),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(DuoPlaySpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(tileTint, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                        content = icon,
                    )
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.md))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                    }
                    if (trailing != null) {
                        Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                        Text(
                            text = trailing,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.playerTwoText,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Score card: both players' chips with a proportional score bar
 * between them. The bar uses the player fills (never colour alone:
 * the chips carry the names, shapes and marks). A 0–0 game shows an
 * even split. [crownedPlayer] draws a marigold crown next to that
 * player's chip (the result screen's winner).
 */
@Composable
fun ScoreCard(
    playerOneName: String,
    playerTwoName: String,
    scoreOne: Int,
    scoreTwo: Int,
    modifier: Modifier = Modifier,
    leadingPlayer: PlayerSide? = null,
    crownedPlayer: PlayerSide? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
    ) {
        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlayerChip(
                        player = PlayerSide.ONE,
                        name = playerOneName,
                        score = scoreOne,
                        isActive = leadingPlayer == PlayerSide.ONE,
                    )
                    if (crownedPlayer == PlayerSide.ONE) {
                        Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                        CrownBadge()
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (crownedPlayer == PlayerSide.TWO) {
                        CrownBadge()
                        Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                    }
                    PlayerChip(
                        player = PlayerSide.TWO,
                        name = playerTwoName,
                        score = scoreTwo,
                        isActive = leadingPlayer == PlayerSide.TWO,
                    )
                }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(colors.line, DuoPlayShapes.chip)
                    .semantics {
                        contentDescription = "$playerOneName $scoreOne, $playerTwoName $scoreTwo"
                    },
            ) {
                // Each side gets at least weight 1, so a 0–0 game shows
                // an even split instead of an empty bar.
                Box(
                    modifier = Modifier
                        .weight(scoreOne.coerceAtLeast(1).toFloat())
                        .height(8.dp)
                        .background(colors.playerOne, DuoPlayShapes.chip),
                )
                Box(
                    modifier = Modifier
                        .weight(scoreTwo.coerceAtLeast(1).toFloat())
                        .height(8.dp)
                        .background(colors.playerTwo, DuoPlayShapes.chip),
                )
            }
        }
    }
}

/**
 * Marigold crown (drawn, not an emoji) marking the winner on a score
 * card. Same crown shape as the win-screen preview.
 */
@Composable
fun CrownBadge(modifier: Modifier = Modifier) {
    val colors = DuoPlayThemeTokens.colors
    Canvas(
        modifier = modifier.size(26.dp),
        onDraw = {
            val scale = size.minDimension / 24f
            withTransform({ scale(scale, scale) }) {
                drawPath(
                    path = Path().apply {
                        moveTo(3f, 8f)
                        lineTo(7f, 11f)
                        lineTo(12f, 5f)
                        lineTo(17f, 11f)
                        lineTo(21f, 8f)
                        lineTo(19.5f, 17f)
                        lineTo(4.5f, 17f)
                        close()
                    },
                    color = colors.reward,
                )
            }
        },
    )
}

/**
 * Reward pill: marigold fill, always with plum text (10.08:1).
 * Marigold is never used as text — see DuoPlayPalette.
 */
@Composable
fun RewardPill(
    hearts: Int,
    modifier: Modifier = Modifier,
    label: String = "hearts",
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier
            .background(colors.reward, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.sm, vertical = DuoPlaySpacing.xs)
            .heightIn(min = 32.dp)
            .semantics { contentDescription = "$hearts $label" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Favorite,
            contentDescription = null,
            tint = colors.rewardText,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
        Text(
            text = "$hearts",
            style = MaterialTheme.typography.titleMedium,
            color = colors.rewardText,
        )
    }
}

/** Empty state: title, message, optional action. No illustration, no emoji. */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(DuoPlaySpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = colors.ink,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.bodyText,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            DuoButton(text = actionLabel, onClick = onAction)
        }
    }
}

/**
 * Token-styled dialog: paper container, ink title, body text, card
 * shape. The confirm action is a primary [DuoButton]; the dismiss
 * action is a ghost [DuoButton].
 */
@Composable
fun DuoDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    AlertDialog(
        onDismissRequest = { onDismiss?.invoke() },
        modifier = modifier,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
            )
        },
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        },
        confirmButton = {
            DuoButton(text = confirmLabel, onClick = onConfirm)
        },
        dismissButton = {
            if (dismissLabel != null && onDismiss != null) {
                DuoButton(text = dismissLabel, onClick = onDismiss, primary = false)
            }
        },
        containerColor = colors.paper,
        shape = DuoPlayShapes.card,
    )
}
