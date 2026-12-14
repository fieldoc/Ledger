package com.example.todowallapp.capture

import com.example.todowallapp.data.model.PlanBlock
import java.time.format.DateTimeFormatter

/**
 * Blocks he took out of the plan by hand. Claude is told about them in the next change, and
 * anything it sends back that matches one is dropped, so a block he removed does not come back.
 */
private val removalTimeFormat = DateTimeFormatter.ofPattern("HH:mm")

/** The line that goes after his words in a change request, or "" when nothing was removed. */
internal fun removedBlocksNote(removed: List<PlanBlock>): String {
    if (removed.isEmpty()) return ""
    val lines = removed.joinToString("\n") {
        "- ${it.title} (${it.startTime.format(removalTimeFormat)}-${it.endTime.format(removalTimeFormat)})"
    }
    return "\n\nI took these out of the plan by hand. Leave them out of the new plan:\n$lines"
}

private fun PlanBlock.sameAs(other: PlanBlock): Boolean {
    val task = sourceTaskId
    if (task != null && task == other.sourceTaskId) return true
    val event = existingEventId
    if (event != null && event == other.existingEventId) return true
    return title.trim().equals(other.title.trim(), ignoreCase = true) && startTime == other.startTime
}

/** [blocks] without any that match a block in [removed]. */
internal fun dropRemovedBlocks(blocks: List<PlanBlock>, removed: List<PlanBlock>): List<PlanBlock> =
    if (removed.isEmpty()) blocks else blocks.filterNot { block -> removed.any { block.sameAs(it) } }

/** The rows of the plan card below the blocks. */
enum class PlanReadyRow { BLOCK, ACCEPT, ADJUST, CANCEL }

/**
 * Where focus goes after the block at [removedIndex] is taken out, leaving [remainingBlocks]
 * blocks and [rowsAfterBlocks] rows below them (Adjust and Cancel, and Accept when something is
 * left to add). The next block takes the place, else the one before, else Cancel.
 */
internal fun focusAfterRemoval(removedIndex: Int, remainingBlocks: Int, rowsAfterBlocks: Int): Int = when {
    removedIndex < remainingBlocks -> removedIndex
    remainingBlocks > 0 -> remainingBlocks - 1
    else -> remainingBlocks + rowsAfterBlocks - 1
}
