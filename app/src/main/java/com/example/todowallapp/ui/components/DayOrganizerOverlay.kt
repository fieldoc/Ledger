package com.example.todowallapp.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.todowallapp.capture.DayOrganizerState
import com.example.todowallapp.capture.PLAN_ADJUST_EXAMPLES
import com.example.todowallapp.capture.PLAN_ADJUST_HINT
import com.example.todowallapp.capture.PLAN_ADJUST_LISTENING
import com.example.todowallapp.capture.dayPlanTitle
import com.example.todowallapp.capture.PlannerErrorRow
import com.example.todowallapp.data.model.DayPlan
import com.example.todowallapp.data.model.Flexibility
import com.example.todowallapp.data.model.PlanBlock
import com.example.todowallapp.ui.theme.LocalWallColors
import com.example.todowallapp.ui.theme.Spacing
import com.example.todowallapp.ui.utils.AppHapticPattern
import com.example.todowallapp.ui.utils.performAppHaptic
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun DayOrganizerOverlay(
    state: DayOrganizerState,
    onAccept: () -> Unit,
    onAdjust: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onPlanAnyway: () -> Unit = {},
    onRetryFailed: (List<PlanBlock>) -> Unit = {},
    onSetPendingRemove: (Int?) -> Unit = {},
    onConfirmRemoveBlock: (Int) -> Unit = {},
    taskNameById: Map<String, String> = emptyMap(),
    onAnswerQuestion: () -> Unit = {},
    onPlanWithoutAnswer: () -> Unit = {},
    /** True while the voice capture for an answer or an adjustment is listening. */
    isListening: Boolean = false,
    /** A short line about the last reply (not heard, change failed), shown in the card. */
    notice: String? = null
) {
    val view = LocalView.current
    val context = LocalContext.current

    // Track previous state to detect Confirming->Idle (acceptance complete)
    var previousState by remember { mutableStateOf<DayOrganizerState>(DayOrganizerState.Idle) }

    LaunchedEffect(state) {
        val prev = previousState
        when {
            state is DayOrganizerState.Processing && prev is DayOrganizerState.Idle ->
                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            state is DayOrganizerState.PlanReady && prev !is DayOrganizerState.PlanReady ->
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
            state is DayOrganizerState.AwaitingAnswer && prev !is DayOrganizerState.AwaitingAnswer ->
                performAppHaptic(view, context, AppHapticPattern.NAVIGATE)
            state is DayOrganizerState.Error ->
                performAppHaptic(view, context, AppHapticPattern.ERROR)
            state is DayOrganizerState.Idle && prev is DayOrganizerState.Confirming ->
                performAppHaptic(view, context, AppHapticPattern.CONFIRM)
        }
        previousState = state
    }

    AnimatedVisibility(
        visible = state !is DayOrganizerState.Idle,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(300))
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(LocalWallColors.current.scrim),
            contentAlignment = Alignment.Center
        ) {
            when (state) {
                is DayOrganizerState.Processing -> {
                    ProcessingContent(isAdjustment = state.isAdjustment, onCancel = onCancel)
                }
                is DayOrganizerState.AwaitingAnswer -> {
                    QuestionContent(
                        question = state.question,
                        focusedIndex = state.focusedIndex,
                        isListening = isListening,
                        notice = notice,
                        onAnswer = onAnswerQuestion,
                        onPlanWithoutAnswer = onPlanWithoutAnswer,
                        onCancel = onCancel
                    )
                }
                is DayOrganizerState.PlanReady -> {
                    PlanPreviewContent(
                        plan = state.plan,
                        focusedIndex = state.focusedIndex,
                        pendingRemoveIndex = state.pendingRemoveIndex,
                        canAccept = state.canAccept,
                        taskNameById = taskNameById,
                        notice = notice,
                        isListening = isListening,
                        onAccept = onAccept,
                        onAdjust = onAdjust,
                        onCancel = onCancel,
                        onSetPendingRemove = onSetPendingRemove,
                        onConfirmRemoveBlock = onConfirmRemoveBlock
                    )
                }
                is DayOrganizerState.Confirming -> {
                    val label = if (state.current > 0) {
                        "Creating event ${state.current} of ${state.total}..."
                    } else {
                        "Creating events..."
                    }
                    ProcessingContent(label = label)
                }
                is DayOrganizerState.PartialSuccess -> {
                    PartialSuccessContent(
                        createdCount = state.createdCount,
                        failedBlocks = state.failedBlocks,
                        focusedIndex = state.focusedIndex,
                        onRetryFailed = { onRetryFailed(state.failedBlocks) },
                        onDismiss = onCancel
                    )
                }
                is DayOrganizerState.Error -> {
                    ErrorContent(
                        message = state.message,
                        rows = state.rows,
                        focusedIndex = state.focusedIndex,
                        onRetry = onRetry,
                        onPlanAnyway = onPlanAnyway,
                        onDismiss = onCancel
                    )
                }
                else -> {}
            }
        }
    }
}

@Composable
private fun ProcessingContent(
    isAdjustment: Boolean = false,
    label: String? = null,
    onCancel: (() -> Unit)? = null
) {
    val colors = LocalWallColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(
            modifier = Modifier.size(48.dp),
            color = colors.onScrimMuted,
            strokeWidth = 3.dp
        )
        Spacer(Modifier.height(Spacing.m))
        // Drawn straight on the scrim, so it uses the scrim's own text colour.
        Text(
            text = label ?: if (isAdjustment) "Adjusting plan..." else "Planning your day...",
            color = colors.onScrim,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (onCancel != null) {
            // The one row, so the encoder can always leave: it is focused from the start.
            Spacer(Modifier.height(Spacing.l))
            OverlayActionButton(
                label = "Cancel",
                isPrimary = false,
                isFocused = true,
                onClick = onCancel
            )
        }
    }
}

@Composable
private fun PlanPreviewContent(
    plan: DayPlan,
    focusedIndex: Int,
    canAccept: Boolean,
    pendingRemoveIndex: Int?,
    taskNameById: Map<String, String>,
    notice: String?,
    isListening: Boolean,
    onAccept: () -> Unit,
    onAdjust: () -> Unit,
    onCancel: () -> Unit,
    onSetPendingRemove: (Int?) -> Unit,
    onConfirmRemoveBlock: (Int) -> Unit
) {
    val colors = LocalWallColors.current
    val blockCount = plan.blocks.size
    val panelShape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth(0.75f)
            .fillMaxHeight(0.85f)
            .clip(panelShape)
            .background(colors.surfaceElevated)
            .border(1.dp, colors.borderColor, panelShape)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xl, vertical = Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dayPlanTitle(plan.targetDate, LocalDate.now()),
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = plan.summary,
                color = colors.textSecondary,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Low-confidence warning
        plan.warning?.let { warning ->
            Text(
                text = warning,
                color = MaterialTheme.colorScheme.tertiary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xs)
            )
        }

        PlannerNotice(notice)

        // Timeline. The list has no header items, so a block's lazy index is its plan index.
        // Indexes at or past blockCount are the action bar, which sits outside the list.
        val listState = rememberLazyListState()
        LaunchedEffect(focusedIndex) {
            if (focusedIndex in 0 until blockCount) {
                val info = listState.layoutInfo
                val visible = info.visibleItemsInfo.firstOrNull { it.index == focusedIndex }
                val fullyVisible = visible != null &&
                    visible.offset >= info.viewportStartOffset &&
                    visible.offset + visible.size <= info.viewportEndOffset
                if (!fullyVisible) {
                    // Keep the block above in view as context.
                    listState.animateScrollToItem((focusedIndex - 1).coerceAtLeast(0))
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            itemsIndexed(plan.blocks) { index, block ->
                val isFocused = index == focusedIndex
                val isPendingRemove = pendingRemoveIndex == index
                PlanBlockRow(
                    block = block,
                    isFocused = isFocused,
                    isPendingRemove = isPendingRemove,
                    taskNameById = taskNameById,
                    onClick = {
                        if (isFocused) {
                            if (isPendingRemove) {
                                onConfirmRemoveBlock(index)
                            } else {
                                onSetPendingRemove(index)
                            }
                        }
                    }
                )
            }
        }

        // What Adjust can do: one line while Adjust has focus, the examples while the change is
        // being heard. Nothing otherwise, so the plan stays quiet.
        val adjustRow = blockCount + if (canAccept) 1 else 0
        AdjustGuide(isListening = isListening, adjustFocused = focusedIndex == adjustRow)

        HorizontalDivider(color = colors.dividerColor)

        // Action bar. Accept is the one filled button; focus on it shows as a ring so it stays
        // visible on the coral fill. The other two are outlined and take the row focus style.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Accept is only offered while the plan still adds something.
            val actions = if (canAccept) {
                listOf("Accept" to onAccept, "Adjust" to onAdjust, "Cancel" to onCancel)
            } else {
                listOf("Adjust" to onAdjust, "Cancel" to onCancel)
            }
            actions.forEachIndexed { index, (label, action) ->
                OverlayActionButton(
                    label = label,
                    isPrimary = label == "Accept",
                    isFocused = blockCount + index == focusedIndex,
                    onClick = action
                )
            }
        }
    }
}

/**
 * Claude's one clarifying question. Three rows in a line: Answer (the main action, starts a voice
 * answer), Just plan it and Cancel. Rotate moves between them, click acts; while the answer is
 * being heard a click stops listening.
 */
@Composable
private fun QuestionContent(
    question: String,
    focusedIndex: Int,
    isListening: Boolean,
    notice: String?,
    onAnswer: () -> Unit,
    onPlanWithoutAnswer: () -> Unit,
    onCancel: () -> Unit
) {
    val colors = LocalWallColors.current
    val cardShape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth(0.65f)
            .clip(cardShape)
            .background(colors.surfaceElevated)
            .border(1.dp, colors.borderColor, cardShape)
            .padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "One question first",
            color = colors.textSecondary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            text = question,
            color = colors.textPrimary,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(Spacing.m))
        Text(
            text = if (isListening) "Listening. Click when you're done." else "Answer by voice, or let Claude guess.",
            color = colors.textSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        PlannerNotice(notice)
        Spacer(Modifier.height(Spacing.l))
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val rows = listOf(
                DayOrganizerState.AwaitingAnswer.ROW_ANSWER to ("Answer" to onAnswer),
                DayOrganizerState.AwaitingAnswer.ROW_JUST_PLAN to ("Just plan it" to onPlanWithoutAnswer),
                DayOrganizerState.AwaitingAnswer.ROW_CANCEL to ("Cancel" to onCancel)
            )
            rows.forEach { (row, labelAndAction) ->
                OverlayActionButton(
                    label = labelAndAction.first,
                    isPrimary = row == DayOrganizerState.AwaitingAnswer.ROW_ANSWER,
                    isFocused = row == focusedIndex,
                    onClick = labelAndAction.second
                )
            }
        }
    }
}

/**
 * Says what a spoken change can do. While it is being heard: the listening line and four examples.
 * While Adjust only has focus: one line. Otherwise nothing.
 */
@Composable
private fun AdjustGuide(isListening: Boolean, adjustFocused: Boolean) {
    if (!isListening && !adjustFocused) return
    val colors = LocalWallColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.xl, vertical = Spacing.m),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        if (isListening) {
            Text(
                text = PLAN_ADJUST_LISTENING,
                color = colors.textPrimary,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
        Text(
            text = PLAN_ADJUST_HINT,
            color = colors.textSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
        if (isListening) {
            Spacer(Modifier.height(Spacing.xs))
            PLAN_ADJUST_EXAMPLES.forEach { example ->
                Text(
                    text = example,
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** The line about the last reply, such as "Didn't catch that". Quiet: no colour but the text's own. */
@Composable
private fun PlannerNotice(notice: String?) {
    if (notice == null) return
    Text(
        text = notice,
        color = LocalWallColors.current.textSecondary,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.xl, vertical = Spacing.xs)
    )
}

/**
 * A button in a day planner action row. The primary one is the screen's one coral fill, and its
 * focus shows as a ring so it stays visible on the fill. The others are outlined and take the row
 * focus style.
 */
@Composable
private fun OverlayActionButton(
    label: String,
    isPrimary: Boolean,
    isFocused: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val buttonShape = MaterialTheme.shapes.medium
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(buttonShape)
            .background(
                when {
                    isPrimary -> colors.accentPrimary
                    isFocused -> colors.accentPrimary.copy(alpha = 0.14f)
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (isPrimary && isFocused) 2.dp else 1.dp,
                color = when {
                    isPrimary && isFocused -> colors.textPrimary
                    isPrimary -> Color.Transparent
                    isFocused -> colors.accentPrimary
                    else -> colors.borderColor
                },
                shape = buttonShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.xl, vertical = Spacing.s),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = when {
                isPrimary -> colors.onAccent
                isFocused -> colors.textPrimary
                else -> colors.textSecondary
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isFocused || isPrimary) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PartialSuccessContent(
    createdCount: Int,
    failedBlocks: List<PlanBlock>,
    focusedIndex: Int,
    onRetryFailed: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalWallColors.current
    val cardShape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth(0.65f)
            .clip(cardShape)
            .background(colors.surfaceElevated)
            .border(1.dp, colors.borderColor, cardShape)
            .padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Partially created",
            color = colors.textPrimary,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            text = "$createdCount event${if (createdCount != 1) "s" else ""} created, ${failedBlocks.size} failed.",
            color = colors.textPrimary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = "Failed: ${failedBlocks.joinToString(", ") { it.title }}",
            color = colors.textSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(Spacing.l))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.m)) {
            OverlayActionButton(
                label = "Retry failed",
                isPrimary = true,
                isFocused = focusedIndex == DayOrganizerState.PartialSuccess.ROW_RETRY,
                onClick = onRetryFailed
            )
            OverlayActionButton(
                label = "Dismiss",
                isPrimary = false,
                isFocused = focusedIndex == DayOrganizerState.PartialSuccess.ROW_DISMISS,
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun PlanBlockRow(
    block: PlanBlock,
    isFocused: Boolean,
    isPendingRemove: Boolean,
    taskNameById: Map<String, String>,
    onClick: () -> Unit
) {
    val colors = LocalWallColors.current
    val scheme = MaterialTheme.colorScheme
    val isExisting = block.isExistingEvent
    val isLowConfidence = block.confidence < 0.6f
    val isRigid = block.flexibility == Flexibility.RIGID
    val cardShape = MaterialTheme.shapes.medium

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.Top
    ) {
        // Time label
        Text(
            text = block.startTime.format(timeFmt),
            color = colors.textSecondary,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier
                .width(52.dp)
                .padding(top = Spacing.s)
        )

        Spacer(Modifier.width(Spacing.s))

        // Block card
        val borderColor = when {
            isPendingRemove -> colors.danger
            isFocused -> colors.accentPrimary
            isExisting -> Color.Transparent
            else -> colors.planAccent.copy(alpha = 0.4f)
        }
        val bgColor = when {
            isPendingRemove -> colors.surfaceElevated
            isExisting && !isFocused -> colors.surfaceCard.copy(alpha = 0.5f)
            else -> colors.surfaceCard
        }
        val textOnCard = colors.textPrimary
        val subTextOnCard = colors.textSecondary

        Box(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(bgColor)
                    // A faint coral wash on the focused block, over its card colour.
                    .background(if (isFocused && !isPendingRemove) colors.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
                    .border(
                        width = if (isFocused || isPendingRemove) 1.5.dp else 1.dp,
                        color = borderColor,
                        shape = cardShape
                    )
                    .animateContentSize(animationSpec = tween(250))
            ) {
                Row(Modifier.fillMaxWidth()) {
                    // Left accent bar
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .background(
                                when {
                                    isLowConfidence -> scheme.tertiary
                                    isExisting -> colors.textMuted
                                    else -> colors.planAccent
                                }
                            )
                    )
                    Column(
                        modifier = Modifier
                            .padding(horizontal = Spacing.m, vertical = Spacing.s)
                    ) {
                        if (isFocused) {
                            // Expanded: title
                            Text(
                                text = block.title,
                                color = if (isExisting && !isPendingRemove) colors.textSecondary else textOnCard,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            // Expanded: time range + category + rigid marker
                            val timeRange = "${block.startTime.format(timeFmt)} - ${block.endTime.format(timeFmt)}"
                            val categoryLabel = block.category.name.lowercase()
                                .replaceFirstChar { it.uppercase() }
                            val rigidSuffix = if (isRigid) " \u00B7 Fixed" else ""
                            val lineLabel = if (isExisting) {
                                "$timeRange  \u00B7  Existing$rigidSuffix"
                            } else {
                                "$timeRange  \u00B7  $categoryLabel$rigidSuffix"
                            }
                            Text(
                                text = lineLabel,
                                color = subTextOnCard,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            // Expanded: notes
                            block.notes?.let { notes ->
                                Text(
                                    text = notes,
                                    color = subTextOnCard,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontStyle = FontStyle.Italic,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            // Expanded: source task name
                            block.sourceTaskId?.let { taskId ->
                                val taskName = taskNameById[taskId]
                                if (taskName != null) {
                                    Text(
                                        text = "from: $taskName",
                                        color = subTextOnCard,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontStyle = FontStyle.Italic,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            // Expanded: low-confidence indicator
                            if (isLowConfidence) {
                                Text(
                                    text = "Low confidence (${(block.confidence * 100).toInt()}%)",
                                    color = if (isPendingRemove) colors.textSecondary else scheme.tertiary,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            // Compact (unfocused): title + time only, single line
                            Text(
                                text = "${block.title}  ${block.startTime.format(timeFmt)}-${block.endTime.format(timeFmt)}",
                                color = if (isExisting) colors.textSecondary else colors.textPrimary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Pending remove overlay
            if (isPendingRemove) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(cardShape)
                        .background(colors.surfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Remove? Click to confirm",
                        color = colors.danger,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = Spacing.m)
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorContent(
    message: String,
    rows: List<PlannerErrorRow>,
    focusedIndex: Int,
    onRetry: () -> Unit,
    onPlanAnyway: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalWallColors.current
    val cardShape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth(0.65f)
            .clip(cardShape)
            .background(colors.surfaceElevated)
            .border(1.dp, colors.borderColor, cardShape)
            .padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Planning error",
            color = colors.danger,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(Spacing.s))
        Text(
            text = message,
            color = colors.textSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(Spacing.l))
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            rows.forEachIndexed { index, row ->
                when (row) {
                    PlannerErrorRow.RETRY -> OverlayActionButton(
                        label = "Try again",
                        isPrimary = true,
                        isFocused = index == focusedIndex,
                        onClick = onRetry
                    )
                    PlannerErrorRow.PLAN_ANYWAY -> OverlayActionButton(
                        label = "Plan anyway",
                        isPrimary = false,
                        isFocused = index == focusedIndex,
                        onClick = onPlanAnyway
                    )
                    PlannerErrorRow.DISMISS -> OverlayActionButton(
                        label = "Dismiss",
                        isPrimary = false,
                        isFocused = index == focusedIndex,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}
