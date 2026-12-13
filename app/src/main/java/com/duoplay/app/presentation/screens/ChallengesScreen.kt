package com.duoplay.app.presentation.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_HEARTS
import com.duoplay.app.domain.model.ALL_TASKS_BONUS_XP
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.REASON_DAILY_ALL_TASKS_BONUS
import com.duoplay.app.domain.model.REASON_DAILY_CHALLENGE
import com.duoplay.app.domain.model.REASON_DAILY_TASK
import com.duoplay.app.presentation.components.DarkCard
import com.duoplay.app.presentation.components.HeartsPill
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.HomeViewModel
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Daily challenges — the Rewards landing (route "challenges", spec §4.7,
 * reference pg-09). Data comes from [HomeViewModel] (challenge + tasks)
 * and [HeartsViewModel] (balance + ledger, for the Claimed pills and the
 * claim buttons). Claims go through the existing
 * [HeartsViewModel.claimChallengeReward] / [HeartsViewModel.claimTaskReward].
 *
 * Assumed §2 component signatures (built by the components agent, see
 * REDESIGN_UXPILOT.md §2): HeartsPill(balance: Int);
 * RefHeader(eyebrow: String, title: String, trailing: @Composable (() -> Unit)?);
 * IconChip(icon: ImageVector, tint: Color);
 * DarkCard(content: @Composable () -> Unit) as a container.
 * Navigation uses plain route strings ("challenges" / "streak" /
 * "hearts" / "shop") — the nav agent registers "challenges" and "hearts";
 * "streak" and "shop" already exist with those route strings.
 */

/** One Rewards section, for the switcher row shared by Challenges and Hearts. */
internal enum class RewardsTab(val route: String, val labelRes: Int) {
    CHALLENGES("challenges", R.string.rewards_switcher_challenges),
    STREAK("streak", R.string.rewards_switcher_streak),
    HEARTS("hearts", R.string.rewards_switcher_hearts),
    THEMES("shop", R.string.rewards_switcher_themes),
}

/**
 * The Rewards switcher row (spec §3): four pills, the current section is
 * a white pill with dark text, the others are dark pills with muted text.
 * Tapping a pill navigates to that section's route.
 */
@Composable
internal fun RewardsSwitcher(
    current: RewardsTab,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs),
    ) {
        RewardsTab.entries.forEach { tab ->
            val selected = tab == current
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .background(
                        if (selected) colors.ink else colors.surfaceElevated,
                        DuoPlayShapes.chip,
                    )
                    .clickable { onNavigate(tab.route) }
                    .padding(horizontal = DuoPlaySpacing.xs, vertical = DuoPlaySpacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(tab.labelRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) colors.rewardText else colors.bodyText,
                )
            }
        }
    }
}

/** Real time until the daily content resets (UTC midnight — see DateUtils). */
@Composable
private fun resetInText(): String {
    val now = Instant.now().atZone(ZoneOffset.UTC)
    val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC)
    val minutes = ChronoUnit.MINUTES.between(now, nextMidnight).coerceAtLeast(0)
    val hours = minutes / 60
    val mins = minutes % 60
    return if (hours > 0) stringResource(R.string.rewards_challenges_h_m, hours, mins) else stringResource(R.string.rewards_challenges_m, mins)
}

/** UTC calendar date (yyyy-MM-dd) of a ledger timestamp, or "" when unset. */
private fun utcDateOf(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate().toString()
}

private enum class TaskStatus {
    CLAIMED,
    READY,
    IN_PROGRESS,
}

@Composable
fun ChallengesScreen(
    onNavigate: (String) -> Unit,
    homeViewModel: HomeViewModel = hiltViewModel(),
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
    val colors = DuoPlayThemeTokens.colors
    val homeState by homeViewModel.state.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()

    // Refresh on return: claims made elsewhere change the ledger (and
    // therefore the Claimed pills) and the balance.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        homeViewModel.refresh()
        heartsViewModel.refresh()
    }

    val today = DateUtils.todayString()
    val tasks = homeState.tasks
    val challenge = homeState.challenge
    val doneCount = tasks.count { it.isDone }
    val totalCount = tasks.size.coerceAtLeast(1)
    val completedFraction = doneCount.toFloat() / totalCount.toFloat()

    // Claimed state comes from the real hearts ledger. The server writes
    // "daily_challenge:<date>" / "daily_task:<id>:<date>" (see
    // EconomyServerRules.dailyReason); offline/local rows carry the bare
    // reason ("daily_challenge" / "daily_task") with the claim time, so
    // those are matched by their UTC date instead. A bare "daily_task"
    // row has no task id, so it can only be attributed when every done
    // task was claimed — otherwise the task stays "Ready" and tapping
    // Claim reports "already claimed" from the repository guard.
    val challengeClaimed = heartsState.transactions.any { tx ->
        (tx.reason == REASON_DAILY_CHALLENGE ||
            tx.reason == "$REASON_DAILY_CHALLENGE:$today") &&
            utcDateOf(tx.createdAtEpochMs) == today
    }
    val bareTaskClaimsToday = heartsState.transactions.count { tx ->
        tx.reason == REASON_DAILY_TASK && utcDateOf(tx.createdAtEpochMs) == today
    }
    val doneTasks = tasks.filter { it.isDone }
    fun isTaskClaimed(task: DailyTask): Boolean {
        val exact = heartsState.transactions.any { tx ->
            tx.reason == "$REASON_DAILY_TASK:${task.id}:$today"
        }
        if (exact) return true
        return bareTaskClaimsToday > 0 &&
            bareTaskClaimsToday >= doneTasks.size &&
            task.isDone
    }
    val claimedCount = tasks.count { isTaskClaimed(it) }

    // All-tasks bonus state (Fix 3, v1.19): claimed when the real
    // ledger carries the bonus row for today — the server writes
    // "daily_all_tasks_bonus:<date>"; offline/local rows carry the
    // bare reason with the claim time, matched by UTC date. The claim
    // button shows only when all three tasks are claimed and the
    // bonus is not yet claimed; tapping it calls the server function
    // and shows the real payout. The bonus is once per day per pair,
    // so a partner's claim is reported as "already claimed" by the
    // server when this phone taps Claim (there is no pair-level
    // ledger read to show it as claimed up front).
    val bonusClaimed = heartsState.transactions.any { tx ->
        (tx.reason == REASON_DAILY_ALL_TASKS_BONUS ||
            tx.reason == "$REASON_DAILY_ALL_TASKS_BONUS:$today") &&
            utcDateOf(tx.createdAtEpochMs) == today
    }
    val bonusClaimable = !bonusClaimed && tasks.isNotEmpty() && claimedCount >= 3

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = DuoPlaySpacing.xl),
        contentPadding = PaddingValues(top = DuoPlaySpacing.md, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(DuoPlaySpacing.md),
    ) {
        item {
            RefHeader(
                stringResource(R.string.rewards_challenges_reset_in, resetInText()),
                stringResource(R.string.rewards_challenges_title),
            ) {
                HeartsPill(heartsState.balance)
            }
        }
        item {
            RewardsSwitcher(current = RewardsTab.CHALLENGES, onNavigate = onNavigate)
        }
        // Challenge/tasks come from HomeViewModel: its failure must
        // banner too, not just the hearts ledger's.
        if (heartsState.loadError || homeState.loadError) {
            item {
                LoadErrorBanner(onRetry = {
                    heartsViewModel.refresh()
                    homeViewModel.refresh()
                })
            }
        }
        heartsState.message?.let { message ->
            item {
                DarkCard {
                    Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = message,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                            )
                            TextButton(onClick = { heartsViewModel.clearMessage() }) {
                                Text(stringResource(R.string.chat_dismiss))
                            }
                        }
                    }
                }
            }
        }
        // Summary card: "N of 3 tasks complete today", gold ring with the
        // real %, a 3-segment progress bar, and the bonus row inside.
        item {
            DarkCard {
                Column(modifier = Modifier.padding(DuoPlaySpacing.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.redesign_profile_achievements_of, doneCount, tasks.size.coerceAtLeast(3)),
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.rewards_challenges_tasks_complete),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                        // Gold ring with the real completion %.
                        val percent = (completedFraction * 100).toInt()
                        val percentDescription = stringResource(
                            R.string.rewards_challenges_percent_complete, percent,
                        )
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .semantics { contentDescription = percentDescription },
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(72.dp)) {
                                drawArc(
                                    color = colors.line,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                                )
                                drawArc(
                                    color = colors.reward,
                                    startAngle = -90f,
                                    sweepAngle = 360f * completedFraction,
                                    useCenter = false,
                                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                                )
                            }
                            Text(
                                text = "$percent%",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    // 3-segment progress bar: one gold segment per done task.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DuoPlaySpacing.xs),
                    ) {
                        repeat(3) { index ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                                    .background(
                                        if (index < doneCount) colors.reward else colors.line,
                                        RoundedCornerShape(50),
                                    ),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(DuoPlaySpacing.md))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceElevated, DuoPlayShapes.card)
                            .padding(DuoPlaySpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconChip(
                            Icons.Filled.CardGiftcard,
                            colors.goldTint,
                        )
                        Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                        Column {
                            Text(
                                text = stringResource(R.string.rewards_challenges_finish_bonus),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            Text(
                                text = stringResource(R.string.rewards_challenges_bonus_sub),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                    }
                }
            }
        }
        // The daily challenge card, above "Today's tasks".
        challenge?.let { daily ->
            item {
                val status = when {
                    challengeClaimed -> TaskStatus.CLAIMED
                    daily.isDone -> TaskStatus.READY
                    else -> TaskStatus.IN_PROGRESS
                }
                RewardTaskCard(
                    eyebrow = stringResource(R.string.rewards_challenges_daily_challenge),
                    title = daily.title,
                    progress = daily.progress,
                    targetCount = daily.targetCount,
                    heartsReward = HeartsEngine.DAILY_CHALLENGE,
                    xpReward = daily.xpReward,
                    icon = Icons.Filled.EmojiEvents,
                    status = status,
                    onClaim = if (status == TaskStatus.READY) {
                        { heartsViewModel.claimChallengeReward(today) }
                    } else {
                        null
                    },
                )
            }
        }
        item {
            Text(
                text = stringResource(R.string.rewards_challenges_todays_tasks),
                style = MaterialTheme.typography.headlineSmall,
                color = colors.ink,
            )
        }
        if (tasks.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.rewards_challenges_no_tasks),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        } else {
            tasks.forEach { task ->
                item(key = task.id) {
                    val status = when {
                        isTaskClaimed(task) -> TaskStatus.CLAIMED
                        task.isDone -> TaskStatus.READY
                        else -> TaskStatus.IN_PROGRESS
                    }
                    RewardTaskCard(
                        eyebrow = null,
                        title = task.title,
                        progress = task.progress,
                        targetCount = task.targetCount,
                        heartsReward = HeartsEngine.DAILY_TASK,
                        xpReward = task.xpReward,
                        icon = taskIcon(task.taskType),
                        status = status,
                        onClaim = if (status == TaskStatus.READY) {
                            { heartsViewModel.claimTaskReward(task.id, today) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        // Dashed-border bonus card: "N/3" is the real claimed count.
        // Locked: "Unlocks when all three tasks are claimed" + N/3.
        // Claimable (all three claimed): the real reward and a coral
        // "Claim bonus" button that calls the server function.
        // Claimed: a teal Claimed pill and the real payout. The reward
        // amounts are the server-paid ones (+30 Hearts, +50 XP) —
        // never a number the server does not pay.
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRoundRect(
                            color = colors.line,
                            style = Stroke(
                                width = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                            ),
                            cornerRadius = CornerRadius(24.dp.toPx()),
                        )
                    }
                    .padding(DuoPlaySpacing.md),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(colors.surfaceElevated, DuoPlayShapes.avatarSquare),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when {
                                bonusClaimed -> Icons.Filled.EmojiEvents
                                bonusClaimable -> Icons.Filled.CardGiftcard
                                else -> Icons.Filled.Lock
                            },
                            contentDescription = null,
                            tint = if (bonusClaimed) colors.playerTwo else colors.bodyText,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.rewards_challenges_bonus_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Text(
                            text = when {
                                bonusClaimed -> stringResource(
                                    R.string.rewards_challenges_bonus_claimed_reward,
                                    ALL_TASKS_BONUS_HEARTS,
                                    ALL_TASKS_BONUS_XP,
                                )
                                bonusClaimable -> stringResource(
                                    R.string.rewards_challenges_bonus_reward,
                                    ALL_TASKS_BONUS_HEARTS,
                                    ALL_TASKS_BONUS_XP,
                                )
                                else -> stringResource(R.string.rewards_challenges_bonus_unlocks)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    when {
                        bonusClaimed -> StatusPill(TaskStatus.CLAIMED)
                        bonusClaimable -> Button(
                            onClick = { heartsViewModel.claimAllTasksBonus(today) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = DuoPlayShapes.chip,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.buttonFill,
                                contentColor = colors.buttonFillText,
                            ),
                        ) {
                            Icon(
                                Icons.Filled.CardGiftcard,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                            Text(
                                text = stringResource(R.string.rewards_challenges_bonus_claim),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        else -> Text(
                            text = "$claimedCount/${tasks.size.coerceAtLeast(3)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                    }
                }
            }
        }
    }
}

/** Icon for a daily task, from its stable taskType key. */
private fun taskIcon(taskType: String): ImageVector = when (taskType) {
    "play_games", "play_game_type" -> Icons.Filled.SportsEsports
    "win_games", "win_game_type" -> Icons.Filled.EmojiEvents
    "send_message" -> Icons.Filled.Chat
    "score_points" -> Icons.Filled.Star
    "add_note" -> Icons.Filled.Note
    "streak" -> Icons.Filled.LocalFireDepartment
    else -> Icons.Filled.Star
}

/**
 * One challenge/task card: icon chip, title, "x of y complete", status
 * pill (Claimed teal / Ready gold / In progress dark), progress bar in
 * the matching colour, "Reward: +N Hearts · +M XP", and on the ready
 * card a coral "Claim reward" button — the ready card gets a gold border.
 */
@Composable
private fun RewardTaskCard(
    eyebrow: String?,
    title: String,
    progress: Int,
    targetCount: Int,
    heartsReward: Int,
    xpReward: Int,
    icon: ImageVector,
    status: TaskStatus,
    onClaim: (() -> Unit)?,
) {
    val colors = DuoPlayThemeTokens.colors
    val fraction = if (targetCount > 0) {
        progress.coerceIn(0, targetCount).toFloat() / targetCount.toFloat()
    } else {
        0f
    }
    val barColor = when (status) {
        TaskStatus.CLAIMED -> colors.playerTwo
        TaskStatus.READY -> colors.reward
        TaskStatus.IN_PROGRESS -> colors.ink
    }
    val chipTint = when (status) {
        TaskStatus.CLAIMED -> colors.tealTint
        TaskStatus.READY -> colors.goldTint
        TaskStatus.IN_PROGRESS -> colors.surfaceElevated
    }
    DarkCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (status == TaskStatus.READY) {
                        Modifier.border(1.dp, colors.reward, DuoPlayShapes.card)
                    } else {
                        Modifier
                    },
                )
                .padding(DuoPlaySpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconChip(icon, chipTint)
                Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                Column(modifier = Modifier.weight(1f)) {
                    if (eyebrow != null) {
                        Text(
                            text = eyebrow,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.sectionLabel,
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(
                            R.string.rewards_challenges_progress,
                            progress.coerceAtLeast(0),
                            targetCount.coerceAtLeast(0),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Spacer(modifier = Modifier.width(DuoPlaySpacing.sm))
                StatusPill(status)
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.sm))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(colors.line, RoundedCornerShape(50)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(8.dp)
                        .background(barColor, RoundedCornerShape(50)),
                )
            }
            Spacer(modifier = Modifier.height(DuoPlaySpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.rewards_challenges_reward,
                        heartsReward,
                        xpReward,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                    modifier = Modifier.weight(1f),
                )
                if (status == TaskStatus.READY && onClaim != null) {
                    Button(
                        onClick = onClaim,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = DuoPlayShapes.chip,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.buttonFill,
                            contentColor = colors.buttonFillText,
                        ),
                    ) {
                        Icon(
                            Icons.Filled.CardGiftcard,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(DuoPlaySpacing.xxs))
                        Text(
                            text = stringResource(R.string.rewards_challenges_claim_reward),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
}

/** Claimed = teal pill, Ready = gold pill, In progress = dark pill. */
@Composable
private fun StatusPill(status: TaskStatus) {
    val colors = DuoPlayThemeTokens.colors
    val (labelRes, background, textColor) = when (status) {
        TaskStatus.CLAIMED -> Triple(
            R.string.rewards_challenges_claimed,
            colors.tealTint,
            colors.playerTwoText,
        )
        TaskStatus.READY -> Triple(
            R.string.rewards_challenges_ready,
            colors.goldTint,
            colors.rewardText,
        )
        TaskStatus.IN_PROGRESS -> Triple(
            R.string.rewards_challenges_in_progress,
            colors.surfaceElevated,
            colors.bodyText,
        )
    }
    Box(
        modifier = Modifier
            .background(background, DuoPlayShapes.chip)
            .padding(
                horizontal = DuoPlaySpacing.sm,
                vertical = DuoPlaySpacing.xs,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
        )
    }
}
