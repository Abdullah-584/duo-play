package com.duoplay.app.presentation.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SportsEsports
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.duoplay.app.R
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
            shape = DuoPlayShapes.button,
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
            shape = DuoPlayShapes.button,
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
    val chipDescription = stringResource(R.string.duo_player_chip_description, name, player.mark, score)
    Row(
        modifier = modifier
            .semantics { contentDescription = chipDescription }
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
            text = stringResource(R.string.duo_to_move, playerName),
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
                    .heightIn(min = 148.dp),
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
                modifier = modifier.heightIn(min = 132.dp),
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
    val scoreBarDescription = stringResource(
        R.string.duo_score_bar_description, playerOneName, scoreOne, playerTwoName, scoreTwo,
    )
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
                    .semantics { contentDescription = scoreBarDescription },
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
    label: String? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    val pillDescription = stringResource(
        R.string.duo_reward_pill_description,
        hearts,
        label ?: stringResource(R.string.duo_hearts_label),
    )
    Row(
        modifier = modifier
            .background(colors.reward, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.sm, vertical = DuoPlaySpacing.xs)
            .heightIn(min = 32.dp)
            .semantics { contentDescription = pillDescription },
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

/**
 * v1.18 redesign (UX Pilot, spec §2): shared components for the whole
 * app. Every colour comes from the tokens — no hardcoded colours —
 * so shop themes still restyle the components. Touch targets are
 * >= 48 dp; every Icon has a contentDescription (decorative = null).
 */

// ---------------------------------------------------------------------------
// Bottom nav tabs
// ---------------------------------------------------------------------------

/** Tab ids for [DuoBottomNav] and the MainActivity shell mapping. */
object DuoBottomNavTabs {
    const val HOME: String = "home"
    const val GAMES: String = "games"
    const val TOGETHER: String = "together"
    const val REWARDS: String = "rewards"
    const val PROFILE: String = "profile"
}

private data class BottomNavTab(val id: String, val label: String, val icon: ImageVector)

/**
 * Gold hearts pill (spec §2): gold fill, heart icon, dark count text.
 * The count is plum on gold (10.08:1 light, 10.89:1 dark).
 */
@Composable
fun HeartsPill(balance: Int) {
    val colors = DuoPlayThemeTokens.colors
    val pillDescription = stringResource(R.string.duo_hearts_pill_description, balance)
    Row(
        modifier = Modifier
            .background(colors.reward, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.sm, vertical = DuoPlaySpacing.xs)
            .heightIn(min = 32.dp)
            .semantics { contentDescription = pillDescription },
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
            text = "$balance",
            style = MaterialTheme.typography.titleMedium,
            color = colors.rewardText,
        )
    }
}

/**
 * Reference screen header (spec §2): letterspaced muted eyebrow
 * (e.g. "LIBRARY") over a big bold title, with an optional trailing
 * slot (usually [HeartsPill] or a circle icon button).
 */
@Composable
fun RefHeader(
    eyebrow: String,
    title: String,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = eyebrow.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp),
                color = colors.sectionLabel,
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                color = colors.ink,
            )
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
            Box(contentAlignment = Alignment.Center) { trailing() }
        }
    }
}

/**
 * Floating pill bottom nav (spec §2/§3, pg-03/09/19): dark surface
 * pill with five tabs. The active tab gets a coral circle with a
 * white icon and an ink label; inactive tabs are muted. The whole
 * item (icon + label) is the touch target (>= 56 dp tall).
 */
@Composable
fun DuoBottomNav(currentTab: String, onTabSelected: (String) -> Unit) {
    val colors = DuoPlayThemeTokens.colors
    val tabs = listOf(
        BottomNavTab(DuoBottomNavTabs.HOME, stringResource(R.string.home), Icons.Filled.Home),
        BottomNavTab(DuoBottomNavTabs.GAMES, stringResource(R.string.nav_games), Icons.Filled.SportsEsports),
        BottomNavTab(DuoBottomNavTabs.TOGETHER, stringResource(R.string.nav_together), Icons.Filled.Group),
        BottomNavTab(DuoBottomNavTabs.REWARDS, stringResource(R.string.nav_rewards), Icons.Filled.CardGiftcard),
        BottomNavTab(DuoBottomNavTabs.PROFILE, stringResource(R.string.profile), Icons.Filled.AccountCircle),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, DuoPlayShapes.chip)
            .border(1.dp, colors.hairline, DuoPlayShapes.chip)
            .padding(horizontal = DuoPlaySpacing.xs, vertical = DuoPlaySpacing.xs),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (tab in tabs) {
            val isSelected = tab.id == currentTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .clip(DuoPlayShapes.chip)
                    .clickable(role = Role.Tab) { onTabSelected(tab.id) }
                    .semantics {
                        contentDescription = tab.label
                        selected = isSelected
                    }
                    .padding(vertical = DuoPlaySpacing.xxs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .then(
                            if (isSelected) {
                                Modifier.background(colors.playerOne, CircleShape)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        tint = if (isSelected) Color.White else colors.navigationInactiveLabel,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isSelected) colors.ink else colors.navigationInactiveLabel,
                )
            }
        }
    }
}

/**
 * Pill chip row (spec §2): selected = white pill with dark text,
 * unselected = dark surface with muted text. Scrolls horizontally
 * when the options do not fit.
 */
@Composable
fun ChipRow(options: List<String>, selected: String, onSelected: (String) -> Unit) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs),
    ) {
        for (option in options) {
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .background(
                        if (isSelected) Color.White else colors.surface,
                        DuoPlayShapes.chip,
                    )
                    .border(
                        1.dp,
                        if (isSelected) colors.line else colors.hairline,
                        DuoPlayShapes.chip,
                    )
                    .clip(DuoPlayShapes.chip)
                    .clickable(role = Role.RadioButton) { onSelected(option) }
                    .semantics { this.selected = isSelected }
                    .padding(horizontal = DuoPlaySpacing.md, vertical = DuoPlaySpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) DuoInk else colors.bodyText,
                )
            }
        }
    }
}

/** Which fill the selected segment of a [SegmentedControl] uses. */
enum class SegmentedStyle {
    /** White pill (e.g. Week / Month / All time). */
    White,

    /** Coral fill (e.g. Treats / Dares). */
    Coral,
}

/**
 * Segmented control (spec §2): dark pill container; the selected
 * segment is filled — white pill for [SegmentedStyle.White], coral
 * for [SegmentedStyle.Coral]. The coral fill is the token button
 * fill (deepened coral) with its white text (5.50:1), and the white
 * fill uses plum text, so both styles pass AA in both modes.
 */
@Composable
fun SegmentedControl(
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
    selectedStyle: SegmentedStyle = SegmentedStyle.White,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, DuoPlayShapes.chip)
            .border(1.dp, colors.hairline, DuoPlayShapes.chip)
            .padding(DuoPlaySpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xxs),
    ) {
        for (option in options) {
            val isSelected = option == selected
            val segmentBackground: Modifier = if (!isSelected) {
                Modifier
            } else if (selectedStyle == SegmentedStyle.White) {
                Modifier
                    .background(Color.White, DuoPlayShapes.chip)
                    .border(1.dp, colors.line, DuoPlayShapes.chip)
            } else {
                Modifier.background(colors.buttonFill, DuoPlayShapes.chip)
            }
            val segmentTextColor: Color = when {
                !isSelected -> colors.bodyText
                selectedStyle == SegmentedStyle.White -> DuoInk
                else -> colors.buttonFillText
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .then(segmentBackground)
                    .clip(DuoPlayShapes.chip)
                    .clickable(role = Role.RadioButton) { onSelected(option) }
                    .semantics { this.selected = isSelected },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    style = MaterialTheme.typography.labelLarge,
                    color = segmentTextColor,
                )
            }
        }
    }
}

/**
 * Tinted rounded-square chip behind an icon (spec §2), as on the
 * game tiles and task rows. [tint] is the chip background (a token
 * tint). The icon is drawn with [Color.Unspecified] on purpose: the
 * game drawables carry their own fill/stroke colours, and tinting
 * them would flatten them to a single colour.
 */
@Composable
fun IconChip(icon: Int, tint: Color) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .background(tint, DuoPlayShapes.avatarSquare),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = icon),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(28.dp),
        )
    }
}

/**
 * ImageVector overload of [IconChip] for Material icons (settings
 * rows, task rows, restore card, ...). The vector is drawn in the
 * theme ink, which passes AA on every token tint (the tints are
 * 90–95% blends toward the background/paper, so ink reads on all
 * of them in both modes).
 */
@Composable
fun IconChip(icon: ImageVector, tint: Color) {
    val colors = DuoPlayThemeTokens.colors
    Box(
        modifier = Modifier
            .size(48.dp)
            .background(tint, DuoPlayShapes.avatarSquare),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.ink,
            modifier = Modifier.size(28.dp),
        )
    }
}

/**
 * Gold hero card (spec §2): solid gold card with dark text. Content
 * should use [DuoPlayColors.rewardText] (plum) for text — plum on
 * gold is 10.08:1 light, 10.89:1 dark.
 */
@Composable
fun GoldHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = DuoPlayShapes.hero,
        colors = CardDefaults.cardColors(containerColor = colors.reward),
    ) {
        Column(
            modifier = Modifier.padding(DuoPlaySpacing.lg),
            content = content,
        )
    }
}

/** Dark hero/surface card (spec §2): dark surface card with a hairline border. */
@Composable
fun DarkCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(DuoPlaySpacing.md),
            content = content,
        )
    }
}

/**
 * Primary button (spec §2): coral fill with dark (plum) text,
 * 16dp radius. Plum on pure coral is 4.65:1 in dark mode and
 * 4.66:1 in light mode, so the same pairing passes AA in both.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = DuoPlayThemeTokens.colors
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = DuoPlayShapes.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.playerOne,
            contentColor = DuoInk,
            disabledContainerColor = colors.line,
            disabledContentColor = colors.bodyText,
        ),
    ) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Ghost button (spec §2): dark surface with a hairline border and
 * ink text, 16dp radius.
 */
@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = DuoPlayThemeTokens.colors
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = DuoPlayShapes.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.surface,
            contentColor = colors.ink,
        ),
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Dark pill button (spec §2): dark surface pill (fully rounded),
 * e.g. "Mark done" / "View".
 */
@Composable
fun DarkPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = DuoPlayShapes.chip,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.surface,
            contentColor = colors.ink,
        ),
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Stat mini-card (spec §2): dark card with a small muted label over
 * a big bold value. Wrap in a weighted Box to share a row evenly.
 */
@Composable
fun StatMiniCard(label: String, value: String) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = colors.ink,
            )
        }
    }
}

/**
 * Mode row (spec §2, game details): dark card with an icon chip,
 * title, subtitle and a radio circle on the right. Selected =
 * coral border + coral filled check circle. The whole row is the
 * touch target (>= 72 dp tall). [icon] is a Material [ImageVector]
 * (the mode icons are vectors, not drawables). [tint] defaults to
 * the coral tint when selected, the elevated surface otherwise.
 * [content] is an optional slot rendered below the row (the bot
 * row's difficulty pills) — null renders nothing.
 */
@Composable
fun ModeRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    tint: Color? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = if (selected) {
            BorderStroke(1.dp, colors.playerOne)
        } else {
            BorderStroke(1.dp, colors.hairline)
        },
    ) {
        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconChip(
                    icon = icon,
                    tint = tint ?: if (selected) colors.coralTint else colors.surfaceElevated,
                )
                Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .background(colors.playerOne, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .border(2.dp, colors.line, CircleShape),
                    )
                }
            }
            if (content != null) {
                Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
                content()
            }
        }
    }
}

/**
 * Single-player score card (spec §2, pg-05/06/07) — the overload
 * used by the game scaffold, two of them side by side. This is a
 * different component from the two-player [ScoreCard] above (kept
 * for the existing game scaffold and WinScreen callers, which pass
 * both players by name): this one renders one player — avatar,
 * big score, "Name · X/O", and the caller-supplied [turnText]
 * ("Your turn" / "Waiting"). The active card gets the coral border;
 * the active turn line uses that player's text colour (coral for
 * One, teal for Two), the inactive line is muted.
 *
 * The mandated signature carries no player side: the local user
 * ([isYou]) is Player One (coral rounded-square X) and the partner
 * is Player Two (teal circle O), matching the reference and the
 * app's convention that the signed-in user plays as One.
 */
@Composable
fun ScoreCard(
    playerName: String,
    score: Int,
    isActive: Boolean,
    isYou: Boolean,
    turnText: String,
) {
    val colors = DuoPlayThemeTokens.colors
    val side = if (isYou) PlayerSide.ONE else PlayerSide.TWO
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = if (isActive) {
            BorderStroke(1.dp, colors.playerOne)
        } else {
            BorderStroke(1.dp, colors.hairline)
        },
    ) {
        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(playerFill(colors, side), avatarShape(side)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = side.mark,
                        style = MaterialTheme.typography.titleLarge,
                        color = DuoInk,
                    )
                }
                Text(
                    text = "$score",
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.ink,
                )
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            Text(
                text = "$playerName · ${side.mark}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = turnText,
                style = MaterialTheme.typography.labelMedium,
                color = if (isActive) playerText(colors, side) else colors.bodyText,
            )
        }
    }
}

/**
 * Hint bar (spec §2): dark pill with a bold hint and an optional
 * muted subtext. No timer is shown here — a game with a real timer
 * renders it separately from its own state, never an invented
 * countdown.
 */
@Composable
fun HintBar(text: String, subtext: String? = null) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.button,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = DuoPlaySpacing.md,
                vertical = DuoPlaySpacing.sm,
            ),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            if (subtext != null) {
                Spacer(modifier = Modifier.height(DuoPlaySpacing.xxs))
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
    }
}
