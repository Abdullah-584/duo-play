package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.semantics.Role
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.themeColorsFor
import com.duoplay.app.domain.engine.ThemeShop
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.HeartsPill
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.viewmodel.HeartsViewModel

/**
 * Themes Shop (spec §4.12, reference pg-14): spend hearts on a theme,
 * equip an owned theme. The equipped theme is applied app-wide from
 * MainActivity via the equipped theme id. Buy/apply wiring is unchanged
 * from v1.17; only the layout changed. The 8 themes in
 * [ThemeShop.THEMES] are exactly the ones shown.
 *
 * Assumed §2 component signatures (built by the components agent, see
 * REDESIGN_UXPILOT.md §2): HeartsPill(balance: Int);
 * DarkCard(content: @Composable () -> Unit) as a container.
 * The preview card uses the selected theme's own paper colour
 * ([ThemeShop.ThemeDef.backgroundHex]) and its real P1/P2 colours from
 * [themeColorsFor].
 */
@Composable
fun ShopScreen(
    viewModel: HeartsViewModel = hiltViewModel(),
    onBack: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    val state by viewModel.state.collectAsState()

    // Refresh on return (Phase 4 item 10): a theme bought elsewhere, or
    // hearts earned in a game, changes the balance shown here.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    val currentTheme = ThemeShop.themeById(state.equippedTheme) ?: ThemeShop.THEMES[0]
    // The preview follows the selected theme; it resets to the equipped
    // theme whenever the equipped theme changes (buy/equip).
    var selectedId by remember(state.equippedTheme) { mutableStateOf(state.equippedTheme) }
    val selectedTheme = ThemeShop.themeById(selectedId) ?: currentTheme
    val selectedOwned = ThemeShop.isOwned(selectedTheme.id, state.ownedThemes)
    val selectedEquipped = state.equippedTheme == selectedTheme.id
    val selectedCanAfford = state.balance >= selectedTheme.price

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = DuoPlaySpacing.xl),
        contentPadding = PaddingValues(top = DuoPlaySpacing.md, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.md),
    ) {
        // Top bar: back circle, "Themes" centered, hearts pill right.
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .clickable(
                            onClickLabel = stringResource(R.string.back),
                            role = Role.Button,
                            onClick = onBack,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = colors.ink,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.rewards_themes_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                HeartsPill(state.balance)
            }
        }
        // Current theme card: swatch icon, eyebrow, name, "✓ Applied" pill.
        item {
            DarkCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(DuoPlaySpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ThemeSwatchIcon(theme = currentTheme, size = 56.dp)
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.rewards_themes_current),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.sectionLabel,
                        )
                        Text(
                            text = currentTheme.name,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.ink,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(colors.tealTint, DuoPlayShapes.chip)
                            .padding(
                                horizontal = DuoPlaySpacing.sm,
                                vertical = DuoPlaySpacing.xs,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.rewards_themes_applied),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.playerTwoText,
                        )
                    }
                }
            }
        }
        if (state.loadError) {
            item {
                LoadErrorBanner(onRetry = { viewModel.refresh() })
            }
        }
        state.message?.let { message ->
            item {
                DarkCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(DuoPlaySpacing.md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = message,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                        )
                        TextButton(onClick = { viewModel.clearMessage() }) {
                            Text(stringResource(R.string.chat_dismiss))
                        }
                    }
                }
            }
        }
        // Preview card for the SELECTED theme, in that theme's paper colour.
        item {
            ThemePreviewCard(
                theme = selectedTheme,
                owned = selectedOwned,
                equipped = selectedEquipped,
                canAfford = selectedCanAfford,
                onBuy = { viewModel.buyTheme(selectedTheme.id) },
                onApply = { viewModel.equipTheme(selectedTheme.id) },
            )
        }
        // "All themes" + count.
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.rewards_themes_all),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                Text(
                    text = stringResource(
                        R.string.rewards_themes_count,
                        ThemeShop.THEMES.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
        // Two-column grid of dark cards.
        ThemeShop.THEMES.chunked(2).forEach { rowThemes ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
                ) {
                    rowThemes.forEach { theme ->
                        val owned = ThemeShop.isOwned(theme.id, state.ownedThemes)
                        val equipped = state.equippedTheme == theme.id
                        Box(modifier = Modifier.weight(1f)) {
                            ThemeGridCard(
                                theme = theme,
                                owned = owned,
                                equipped = equipped,
                                selected = theme.id == selectedTheme.id,
                                onClick = { selectedId = theme.id },
                            )
                        }
                    }
                    // Keep the grid two-wide when the last row has one theme.
                    if (rowThemes.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * Swatch icon: a dark rounded square holding the theme's P1 square and
 * P2 circle, the same PlayerChip language as Phase 6 (square X player,
 * circle O player).
 */
@Composable
private fun ThemeSwatchIcon(theme: ThemeShop.ThemeDef, size: Dp) {
    val colors = DuoPlayThemeTokens.colors
    val themeColors = themeColorsFor(theme, true)
    Box(
        modifier = Modifier
            .size(size)
            .background(colors.surfaceElevated, DuoPlayShapes.avatarSquare),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(Color(themeColors.playerOne), RoundedCornerShape(5.dp)),
            )
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(Color(themeColors.playerTwo), CircleShape),
            )
        }
    }
}

/**
 * Preview card for the selected theme, in that theme's paper colour:
 * dark pill with the theme name, price top-right, three preview tiles
 * (X tile, O tile, trophy tile), title + description, colour dots, and
 * the buy button in the theme's dark colour ("Buy for N Hearts" /
 * "Apply" when owned).
 */
@Composable
private fun ThemePreviewCard(
    theme: ThemeShop.ThemeDef,
    owned: Boolean,
    equipped: Boolean,
    canAfford: Boolean,
    onBuy: () -> Unit,
    onApply: () -> Unit,
) {
    val themeColors = themeColorsFor(theme, true)
    val paper = Color(theme.backgroundHex)
    val dark = Color(theme.primaryHex)
    val p1 = Color(themeColors.playerOne)
    val reward = Color(theme.rewardHex)
    val rewardText = Color(themeColors.rewardText)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = paper),
    ) {
        Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .background(dark, DuoPlayShapes.chip)
                        .padding(
                            horizontal = DuoPlaySpacing.sm,
                            vertical = DuoPlaySpacing.xs,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = theme.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = paper,
                    )
                }
                if (owned) {
                    Text(
                        text = stringResource(R.string.rewards_themes_owned),
                        style = MaterialTheme.typography.titleMedium,
                        color = dark,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = dark,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                        Text(
                            text = "${theme.price}",
                            style = MaterialTheme.typography.titleMedium,
                            color = dark,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            // Three preview tiles: X tile, O tile, trophy tile.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(88.dp)
                        .background(Color.White, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "X",
                        style = MaterialTheme.typography.headlineLarge,
                        color = p1,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(88.dp)
                        .background(reward, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "O",
                        style = MaterialTheme.typography.headlineLarge,
                        color = rewardText,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(88.dp)
                        .background(dark, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.EmojiEvents,
                        contentDescription = stringResource(R.string.cd_trophy),
                        tint = reward,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            Text(
                text = theme.name,
                style = MaterialTheme.typography.titleLarge,
                color = dark,
            )
            Text(
                text = stringResource(R.string.rewards_themes_preview_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = dark.copy(alpha = 0.75f),
            )
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            // Colour dots: the theme's reward, P1, dark and paper colours.
            Row(horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs)) {
                listOf(theme.rewardHex, theme.accentHex, theme.primaryHex, theme.backgroundHex)
                    .forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(Color(hex), CircleShape)
                                .border(
                                    1.dp,
                                    dark.copy(alpha = 0.25f),
                                    CircleShape,
                                ),
                        )
                    }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
            Button(
                onClick = if (owned) onApply else onBuy,
                enabled = !equipped && (owned || canAfford),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = dark,
                    contentColor = paper,
                    disabledContainerColor = dark.copy(alpha = 0.5f),
                    disabledContentColor = paper.copy(alpha = 0.7f),
                ),
            ) {
                if (!owned) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                }
                Text(
                    text = when {
                        equipped -> stringResource(R.string.rewards_themes_applied_button)
                        owned -> stringResource(R.string.rewards_themes_apply)
                        canAfford -> stringResource(R.string.rewards_themes_buy, theme.price)
                        else -> stringResource(R.string.rewards_themes_not_enough)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/**
 * One grid card: coloured header swatch (theme dark colour with the P1
 * square + P2 circle), theme name, "♥ N Hearts" in gold or
 * "Owned · Applied" in teal. The current theme's card gets a teal border.
 * Tapping selects the theme for the preview card above.
 */
@Composable
private fun ThemeGridCard(
    theme: ThemeShop.ThemeDef,
    owned: Boolean,
    equipped: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    val themeColors = themeColorsFor(theme, true)
    DarkCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (equipped) {
                        Modifier.border(1.dp, colors.playerTwo, DuoPlayShapes.card)
                    } else if (selected) {
                        Modifier.border(1.dp, colors.line, DuoPlayShapes.card)
                    } else {
                        Modifier
                    },
                )
                .clickable(onClick = onClick)
                .padding(DuoPlaySpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .background(Color(theme.primaryHex), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .background(
                                Color(themeColors.playerOne),
                                RoundedCornerShape(5.dp),
                            ),
                    )
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .background(Color(themeColors.playerTwo), CircleShape),
                    )
                }
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            Text(
                text = theme.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            if (equipped) {
                Text(
                    text = stringResource(R.string.rewards_themes_owned_applied),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.playerTwoText,
                )
            } else if (owned) {
                Text(
                    text = stringResource(R.string.rewards_themes_owned),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.playerTwoText,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = colors.reward,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                    Text(
                        text = stringResource(R.string.rewards_themes_price, theme.price),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.reward,
                    )
                }
            }
        }
    }
}
