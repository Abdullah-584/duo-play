package com.duoplay.app.presentation.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.semantics.Role
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.REASON_BOT_WIN
import com.duoplay.app.domain.model.REASON_DAILY_CHALLENGE
import com.duoplay.app.domain.model.REASON_DAILY_TASK
import com.duoplay.app.domain.model.REASON_DARE_REWARD
import com.duoplay.app.domain.model.REASON_DARE_SEND
import com.duoplay.app.domain.model.REASON_MATCH_DRAW
import com.duoplay.app.domain.model.REASON_MATCH_LOSS
import com.duoplay.app.domain.model.REASON_MATCH_WIN
import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7
import com.duoplay.app.domain.model.REASON_STREAK_RESTORE
import com.duoplay.app.domain.model.REASON_THEME_PURCHASE
import com.duoplay.app.domain.model.REASON_TREAT
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.GoldHeroCard
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Hearts — virtual balance (route "hearts", spec §4.11, reference pg-13).
 * Data comes from [HeartsViewModel] (balance + the real hearts ledger).
 * The partner name comes from [HomeViewModel.partnerDisplayName].
 *
 * Monthly sums are computed here from the ledger's dated rows: each
 * transaction's [HeartTransaction.createdAtEpochMs] is read in UTC, rows
 * from the current UTC month are summed, positive amounts as earned and
 * negative amounts (as a positive total) as spent. The ledger the
 * ViewModel exposes is capped at its latest 50 rows, so a very active
 * month could undercount — the sums are honest for the rows exposed.
 *
 * The history circle scrolls to the Recent activity list (there is no
 * separate ledger screen). "See all" expands the list to every exposed
 * row; collapsed it shows the latest four.
 *
 * Assumed §2 component signatures (built by the components agent, see
 * REDESIGN_UXPILOT.md §2): RefHeader(eyebrow: String, title: String,
 * trailing: @Composable (() -> Unit)?); IconChip(icon: ImageVector,
 * tint: Color); GoldHeroCard / DarkCard as containers with a content
 * lambda. All "How to earn" amounts come from [HeartsEngine] constants,
 * never hardcoded numbers — win 10 / draw 3 / loss 1 / bot win 5 /
 * daily challenge 15 / daily task 5 / streak 7-day 25 / streak 30-day 100.
 */

/** Index of the "Recent activity" header item in the LazyColumn below. */
private const val ACTIVITY_HEADER_INDEX = 5

@Composable
fun HeartsScreen(
    onNavigate: (String) -> Unit,
    heartsViewModel: HeartsViewModel = hiltViewModel(),
    homeViewModel: HomeViewModel = hiltViewModel(),
) {
    val colors = DuoPlayThemeTokens.colors
    val heartsState by heartsViewModel.state.collectAsState()
    val homeState by homeViewModel.state.collectAsState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var showAllActivity by remember { mutableStateOf(false) }

    // Refresh on return: a game, claim or purchase elsewhere changes the
    // balance and the ledger.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        heartsViewModel.refresh()
        homeViewModel.refresh()
    }

    val transactions = heartsState.transactions
    val currentMonth = YearMonth.now(ZoneOffset.UTC)
    val (earnedThisMonth, spentThisMonth) = remember(transactions) {
        var earned = 0
        var spent = 0
        for (tx in transactions) {
            if (tx.createdAtEpochMs <= 0L) continue
            val month = YearMonth.from(
                Instant.ofEpochMilli(tx.createdAtEpochMs).atZone(ZoneOffset.UTC),
            )
            if (month != currentMonth) continue
            if (tx.amount > 0) earned += tx.amount
            if (tx.amount < 0) spent += -tx.amount
        }
        earned to spent
    }
    val partnerName = homeState.partnerDisplayName
        ?: stringResource(R.string.rewards_hearts_partner_fallback)
    val visibleTransactions = if (showAllActivity) transactions else transactions.take(4)

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = DuoPlaySpacing.xl),
        contentPadding = PaddingValues(top = DuoPlaySpacing.md, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.md),
    ) {
        item {
            RefHeader(
                stringResource(R.string.rewards_hearts_eyebrow),
                stringResource(R.string.rewards_hearts_title),
            ) {
                IconButton(
                    onClick = {
                        scope.launch { listState.animateScrollToItem(ACTIVITY_HEADER_INDEX) }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .background(colors.surfaceElevated, CircleShape),
                ) {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = stringResource(R.string.rewards_hearts_history),
                        tint = colors.ink,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        item {
            RewardsSwitcher(current = RewardsTab.HEARTS, onNavigate = onNavigate)
        }
        if (heartsState.loadError || homeState.loadError) {
            item {
                LoadErrorBanner(onRetry = {
                    heartsViewModel.refresh()
                    homeViewModel.refresh()
                })
            }
        }
        // Gold hero card: balance, shared-with pill, monthly sums.
        item {
            GoldHeroCard {
                Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Dark heart chip on the gold card.
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(colors.rewardText, DuoPlayShapes.avatarSquare),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = colors.reward,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .background(
                                    Color.Black.copy(alpha = 0.08f),
                                    DuoPlayShapes.chip,
                                )
                                .padding(
                                    horizontal = DuoPlaySpacing.sm,
                                    vertical = DuoPlaySpacing.xs,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.rewards_hearts_shared_with,
                                    partnerName,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.rewardText,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    Text(
                        text = NumberFormat.getNumberInstance(Locale.getDefault())
                            .format(heartsState.balance),
                        style = MaterialTheme.typography.displayLarge,
                        color = colors.rewardText,
                    )
                    Text(
                        text = stringResource(R.string.rewards_hearts_available),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.rewardText,
                    )
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.sm),
                    ) {
                        MonthSumBox(
                            label = stringResource(R.string.rewards_hearts_earned_month),
                            value = "+${NumberFormat.getNumberInstance(Locale.getDefault()).format(earnedThisMonth)}",
                            modifier = Modifier.weight(1f),
                        )
                        MonthSumBox(
                            label = stringResource(R.string.rewards_hearts_spent_month),
                            value = if (spentThisMonth == 0) {
                                "0"
                            } else {
                                "-${NumberFormat.getNumberInstance(Locale.getDefault()).format(spentThisMonth)}"
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.rewards_hearts_how_to_earn),
                style = MaterialTheme.typography.headlineSmall,
                color = colors.ink,
            )
        }
        // "How to earn Hearts": one dark card with divided rows, real
        // economy amounts from HeartsEngine.
        item {
            DarkCard {
                Column(modifier = Modifier.padding(vertical = DuoPlaySpacing.xs)) {
                    earnRows().forEachIndexed { index, row ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.line),
                            )
                        }
                        EarnRow(row)
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.rewards_hearts_recent),
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.ink,
                )
                if (transactions.size > 4) {
                    Text(
                        text = stringResource(
                            if (showAllActivity) {
                                R.string.rewards_hearts_show_less
                            } else {
                                R.string.rewards_hearts_see_all
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.buttonFill,
                        modifier = Modifier
                            .clickable(role = Role.Button) { showAllActivity = !showAllActivity }
                            .heightIn(min = 48.dp)
                            .padding(DuoPlaySpacing.xs),
                    )
                }
            }
        }
        if (transactions.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.rewards_hearts_no_activity),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        } else {
            item {
                DarkCard {
                    Column(modifier = Modifier.padding(vertical = DuoPlaySpacing.xs)) {
                        visibleTransactions.forEachIndexed { index, tx ->
                            if (index > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(colors.line),
                                )
                            }
                            ActivityRow(tx)
                        }
                    }
                }
            }
        }
    }
}

/** One of the two monthly-sum boxes inside the gold hero card. */
@Composable
private fun MonthSumBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.08f), DuoPlayShapes.card)
            .padding(DuoPlaySpacing.sm),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.rewardText.copy(alpha = 0.75f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.rewardText,
        )
    }
}

private data class EarnRowData(
    val icon: ImageVector,
    val tint: Color,
    val titleRes: Int,
    val subRes: Int,
    val amount: Int,
)

/**
 * The "How to earn" rows. Amounts are [HeartsEngine] constants — the
 * real economy: win 10 / draw 3 / loss 1 / bot win 5 / daily challenge
 * 15 / daily task 5 / streak 7-day 25 / streak 30-day 100.
 */
@Composable
private fun earnRows(): List<EarnRowData> {
    val colors = DuoPlayThemeTokens.colors
    return listOf(
        EarnRowData(
            Icons.Filled.EmojiEvents,
            colors.coralTint,
            R.string.rewards_hearts_earn_match_win,
            R.string.rewards_hearts_earn_match_win_sub,
            HeartsEngine.WIN_VS_PARTNER,
        ),
        EarnRowData(
            Icons.Filled.Balance,
            colors.tealTint,
            R.string.rewards_hearts_earn_draw,
            R.string.rewards_hearts_earn_draw_sub,
            HeartsEngine.DRAW,
        ),
        EarnRowData(
            Icons.Filled.SportsEsports,
            colors.goldTint,
            R.string.rewards_hearts_earn_bot_win,
            R.string.rewards_hearts_earn_bot_win_sub,
            HeartsEngine.WIN_VS_BOT,
        ),
        EarnRowData(
            Icons.Filled.Group,
            colors.surfaceElevated,
            R.string.rewards_hearts_earn_participation,
            R.string.rewards_hearts_earn_participation_sub,
            HeartsEngine.LOSS,
        ),
        EarnRowData(
            Icons.Filled.Flag,
            colors.goldTint,
            R.string.rewards_hearts_earn_daily_challenge,
            R.string.rewards_hearts_earn_daily_challenge_sub,
            HeartsEngine.DAILY_CHALLENGE,
        ),
        EarnRowData(
            Icons.Filled.CheckCircle,
            colors.tealTint,
            R.string.rewards_hearts_earn_daily_task,
            R.string.rewards_hearts_earn_daily_task_sub,
            HeartsEngine.DAILY_TASK,
        ),
        EarnRowData(
            Icons.Filled.LocalFireDepartment,
            colors.goldTint,
            R.string.rewards_hearts_earn_streak_7,
            R.string.rewards_hearts_earn_streak_7_sub,
            HeartsEngine.STREAK_7_BONUS,
        ),
        EarnRowData(
            Icons.Filled.Star,
            colors.goldTint,
            R.string.rewards_hearts_earn_streak_30,
            R.string.rewards_hearts_earn_streak_30_sub,
            HeartsEngine.STREAK_30_BONUS,
        ),
    )
}

@Composable
private fun EarnRow(row: EarnRowData) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(
                horizontal = DuoPlaySpacing.md,
                vertical = DuoPlaySpacing.sm,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconChip(row.icon, row.tint)
        Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(row.titleRes),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = stringResource(row.subRes),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        Text(
            text = "+${row.amount}",
            style = MaterialTheme.typography.titleMedium,
            color = colors.reward,
            textAlign = TextAlign.End,
        )
    }
}

/** Ledger reason code -> title. Reasons carry a ":<date>" / ":<id>:<date>" suffix. */
private fun txTitleRes(reason: String): Int {
    return when (reason.substringBefore(":")) {
        REASON_MATCH_WIN -> R.string.rewards_hearts_tx_match_win
        REASON_MATCH_DRAW -> R.string.rewards_hearts_tx_match_draw
        REASON_MATCH_LOSS -> R.string.rewards_hearts_tx_match_participation
        REASON_BOT_WIN -> R.string.rewards_hearts_tx_bot_win
        REASON_DAILY_CHALLENGE -> R.string.rewards_hearts_tx_daily_challenge
        REASON_DAILY_TASK -> R.string.rewards_hearts_tx_daily_task
        REASON_STREAK_7 -> R.string.rewards_hearts_tx_streak_7
        REASON_STREAK_30 -> R.string.rewards_hearts_tx_streak_30
        REASON_THEME_PURCHASE -> R.string.rewards_hearts_tx_theme
        REASON_TREAT -> R.string.rewards_hearts_tx_treat
        REASON_DARE_SEND -> R.string.rewards_hearts_tx_dare_sent
        REASON_DARE_REWARD -> R.string.rewards_hearts_tx_dare_reward
        REASON_STREAK_RESTORE -> R.string.rewards_hearts_tx_restore
        else -> R.string.rewards_hearts_tx_unknown
    }
}

/** "Today · 8:24 PM" / "Yesterday · …" / "Mon, 10 Mar · …", device-local time. */
@Composable
private fun txTimeText(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val zone = ZoneId.systemDefault()
    val dateTime = Instant.ofEpochMilli(epochMs).atZone(zone)
    val today = LocalDate.now(zone)
    val time = dateTime.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))
    return when (dateTime.toLocalDate()) {
        today -> stringResource(R.string.rewards_hearts_time_today, time)
        today.minusDays(1) -> stringResource(R.string.rewards_hearts_time_yesterday, time)
        else -> dateTime.format(
            DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()),
        ) + " · $time"
    }
}

@Composable
private fun ActivityRow(tx: HeartTransaction) {
    val colors = DuoPlayThemeTokens.colors
    val earned = tx.amount > 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(
                horizontal = DuoPlaySpacing.md,
                vertical = DuoPlaySpacing.sm,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (earned) colors.goldTint else colors.coralTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (earned) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                contentDescription = null,
                tint = if (earned) colors.reward else colors.playerOne,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(txTitleRes(tx.reason)),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = txTimeText(tx.createdAtEpochMs),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        Text(
            text = if (earned) "+${tx.amount}" else "${tx.amount}",
            style = MaterialTheme.typography.titleMedium,
            color = if (earned) colors.reward else colors.ink,
            textAlign = TextAlign.End,
        )
    }
}
