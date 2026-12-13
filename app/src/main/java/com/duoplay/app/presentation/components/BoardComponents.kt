package com.duoplay.app.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.theme.DuoInk
import com.duoplay.app.core.theme.DuoPlayColors
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlaySpacing
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.theme.DuoTextDark
import com.duoplay.app.core.util.contrastRatio
import com.duoplay.app.domain.engine.LetterResult

/**
 * Shared board components (Phase 6, Workstream D). The Tic Tac Toe
 * board in Workstream C is the pattern: a paper card, token colours,
 * pieces told apart by shape + mark as well as colour. These helpers
 * are what the other 15 boards compose from, so a shop theme restyles
 * boards and pieces by supplying different tokens — no board reads a
 * hardcoded coral/teal.
 *
 * Face marks (X / O) on a player fill use [markColorOn]: the more
 * readable of plum and near-white on that fill. Plum wins on the
 * brand fills (4.65:1 on coral, 5.29:1 on teal); the helper recomputes
 * per theme accent, so a pale theme accent still gets a readable mark.
 */

/** Fill colour for a player side, from the active tokens. */
fun PlayerSide.fill(colors: DuoPlayColors): Color =
    if (this == PlayerSide.ONE) colors.playerOne else colors.playerTwo

/** Small-text colour for a player side, from the active tokens. */
fun PlayerSide.text(colors: DuoPlayColors): Color =
    if (this == PlayerSide.ONE) colors.playerOneText else colors.playerTwoText

/** Tint (pale wash) for a player side, from the active tokens. */
fun PlayerSide.tint(colors: DuoPlayColors): Color =
    if (this == PlayerSide.ONE) colors.coralTint else colors.tealTint

/**
 * The readable mark colour on a player [fill]: plum or near-white,
 * whichever has the better contrast on that fill. Player fills vary
 * by shop theme (a pale gold accent, a light teal), so the mark colour
 * is computed, not assumed.
 */
fun markColorOn(fill: Color): Color {
    val fillArgb = fill.toArgb().toLong() and 0xFFFFFFFFL
    val plum = DuoInk.toArgb().toLong() and 0xFFFFFFFFL
    val light = DuoTextDark.toArgb().toLong() and 0xFFFFFFFFL
    return if (contrastRatio(plum, fillArgb) >= contrastRatio(light, fillArgb)) DuoInk else DuoTextDark
}

/**
 * The paper board card (DESIGN_NOTE.md): the board/table everything
 * is played on. Paper surface, 28 dp corners, soft shadow, token
 * padding inside. Canvas boards and tile grids sit inside this.
 */
@Composable
fun PaperBoardCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = modifier,
        shape = DuoPlayShapes.sheet,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(DuoPlaySpacing.md),
            content = content,
        )
    }
}

/**
 * The light board card (v1.18 redesign, spec §1/§4.5): a white
 * `#FFFFFF` card for the light-paper family (Tic Tac Toe). White in
 * both modes — the reference shows the white board on the dark plum
 * background — with the same 28 dp corners and shadow as
 * [PaperBoardCard]. Pieces on it always use the theme's P1/P2
 * colours, so shop themes still restyle the board.
 */
@Composable
fun LightBoardCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        shape = DuoPlayShapes.sheet,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(DuoPlaySpacing.md),
            content = content,
        )
    }
}

/**
 * The dark board card (v1.18 redesign, spec §4.5): the dark surface
 * for the disc-board family (Four in a Row, Reversi, Checkers), with
 * a hairline border where the reference shows one. Empty holes/cells
 * on it use the background token, which is darker than the surface in
 * both modes.
 */
@Composable
fun DarkBoardCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Card(
        modifier = modifier,
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(
            modifier = Modifier.padding(DuoPlaySpacing.md),
            content = content,
        )
    }
}

/**
 * A token-styled filter chip (mode pickers, brush sizes, card
 * filters). Selected: player-one tint with player-one text; unselected:
 * paper with body text and a line border. Replaces the default
 * Material 3 chip colours, which do not follow the shop theme.
 */
@Composable
fun DuoFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
            )
        },
        modifier = modifier.heightIn(min = 48.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.paper,
            labelColor = colors.bodyText,
            selectedContainerColor = colors.coralTint,
            selectedLabelColor = colors.playerOneText,
            disabledContainerColor = colors.line,
            disabledLabelColor = colors.bodyText,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = colors.line,
            selectedBorderColor = colors.playerOne,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp,
        ),
    )
}

/** Visual state of an answer button (Quiz Duel, Couple Quiz). */
enum class AnswerState {
    Default,
    Selected,
    Correct,
    Wrong,
}

/**
 * A token-styled answer option. Default: paper with a line border and
 * ink text. Correct: teal tint with deepened teal text. Wrong: coral
 * tint with deepened coral text. Selected (before the result is
 * known): coral tint with deepened coral text. The state is shown by
 * tint + text, never by colour alone — the Correct/Wrong words travel
 * with it in the screens that use this.
 */
@Composable
fun AnswerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    state: AnswerState = AnswerState.Default,
) {
    val colors = DuoPlayThemeTokens.colors
    val (container, content, border) = when (state) {
        AnswerState.Correct -> Triple(colors.tealTint, colors.playerTwoText, colors.playerTwo)
        AnswerState.Wrong -> Triple(colors.coralTint, colors.playerOneText, colors.playerOne)
        AnswerState.Selected -> Triple(colors.coralTint, colors.playerOneText, colors.playerOne)
        AnswerState.Default -> Triple(colors.paper, colors.ink, colors.line)
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = DuoPlayShapes.chip,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container,
            disabledContentColor = content,
        ),
        border = BorderStroke(1.dp, border),
    ) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * One Wordle letter tile (Word Duel): a filled square whose colour
 * and letter carry the feedback — correct is the P2 fill with a plum
 * mark, present is the marigold fill with plum text, absent is the
 * line fill with body text. The tile is a square that scales with the
 * row width, so five tiles always fit without clipping.
 */
@Composable
fun WordTile(
    letter: Char,
    result: LetterResult,
    modifier: Modifier = Modifier,
) {
    val colors = DuoPlayThemeTokens.colors
    val (background, content) = when (result) {
        LetterResult.CORRECT -> colors.playerTwo to markColorOn(colors.playerTwo)
        LetterResult.PRESENT -> colors.reward to colors.rewardText
        LetterResult.ABSENT -> colors.line to colors.bodyText
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(background, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = content,
            textAlign = TextAlign.Center,
        )
    }
}

/** Visual state of a Hangman alphabet key. */
enum class LetterKeyState {
    Unused,
    Correct,
    Wrong,
}

/**
 * One Hangman alphabet key. 44 dp tall (a 7-across keyboard grid
 * cannot reach 48 dp wide on a small phone, so the keys are compact
 * but still full-width rows). Unused: paper with a line border.
 * Correct: teal tint with deepened teal letter. Wrong: coral tint
 * with deepened coral letter. Disabled once used.
 */
@Composable
fun LetterKeyButton(
    letter: Char,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    state: LetterKeyState = LetterKeyState.Unused,
) {
    val colors = DuoPlayThemeTokens.colors
    val (container, content) = when (state) {
        LetterKeyState.Correct -> colors.tealTint to colors.playerTwoText
        LetterKeyState.Wrong -> colors.coralTint to colors.playerOneText
        LetterKeyState.Unused -> colors.paper to colors.ink
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container,
            disabledContentColor = content,
        ),
        border = BorderStroke(1.dp, colors.line),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) {
        Text(text = letter.toString(), style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Token colours for an [androidx.compose.material3.OutlinedTextField]
 * (Word Duel guesses, Draw and Guess guesses, custom dares): ink text,
 * section-label placeholder, player-one focus border, line idle border.
 */
@Composable
fun tokenTextFieldColors(): TextFieldColors {
    val colors = DuoPlayThemeTokens.colors
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = colors.ink,
        unfocusedTextColor = colors.ink,
        disabledTextColor = colors.bodyText,
        focusedBorderColor = colors.playerOneText,
        unfocusedBorderColor = colors.line,
        disabledBorderColor = colors.line,
        focusedLabelColor = colors.playerOneText,
        unfocusedLabelColor = colors.sectionLabel,
        cursorColor = colors.playerOneText,
        focusedPlaceholderColor = colors.sectionLabel,
        unfocusedPlaceholderColor = colors.sectionLabel,
    )
}
