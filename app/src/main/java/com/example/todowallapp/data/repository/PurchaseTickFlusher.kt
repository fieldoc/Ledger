package com.example.todowallapp.data.repository

import com.example.todowallapp.util.suspendRunCatching
import com.google.api.client.http.HttpResponseException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Why a tick was given up on. */
enum class TickDropReason { NOT_FOUND, GAVE_UP }

data class DroppedTick(val tick: PurchaseTick, val reason: TickDropReason)

/** Why a sending pass ended before the end of the queue. */
enum class FlushStop { NONE, OFFLINE, AUTH }

/** What one pass did: ticks sent, ticks given up on (each reported once), and why it stopped early. */
data class FlushReport(
    val sent: List<PurchaseTick>,
    val dropped: List<DroppedTick>,
    val stop: FlushStop
)

/** The kinds of failure a tick can meet, each handled differently. */
enum class TickFailure { NETWORK, AUTH, NOT_FOUND, OTHER }

/**
 * Sorts a failed Google call. A sign-in problem is [TickFailure.AUTH]; 404 and 410 mean the task is
 * gone ([TickFailure.NOT_FOUND]); any other answer from Google (500, 429, 403) is [TickFailure.OTHER];
 * an I/O failure with no answer from Google (no signal, timeout, dropped connection) is [TickFailure.NETWORK].
 */
fun classifyTickFailure(error: Throwable): TickFailure {
    if (error is Exception && GoogleTasksRepository.isAuthError(error)) return TickFailure.AUTH
    val status = (error as? HttpResponseException)?.statusCode
    if (status == 404 || status == 410) return TickFailure.NOT_FOUND
    if (status != null) return TickFailure.OTHER
    if (error is IOException) return TickFailure.NETWORK
    return TickFailure.OTHER
}

/**
 * Sends the waiting purchase ticks to Google, one pass per call, never more than one pass at a time
 * (a second caller waits for the first, then makes its own pass, so a tick made during a pass is not left behind).
 *
 * - Sent: the entry is removed, but only if it is still the tick that was sent.
 * - No connection or sign-in problem: the entry stays and the pass stops.
 * - Task gone (404, 410): the entry is dropped and reported.
 * - Any other failure: the entry stays and the failure is counted. After [maxFailedPasses] it is dropped and
 *   reported. An entry that failed this way is not tried again for [retryGapMillis], so several quick
 *   triggers cannot use up its tries in a moment.
 *
 * [onSent] runs just before a sent entry is removed from the queue.
 */
class PurchaseTickFlusher(
    private val queue: PurchaseTickQueue,
    private val tasks: TasksRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val maxFailedPasses: Int = MAX_FAILED_PASSES,
    private val retryGapMillis: Long = RETRY_GAP_MILLIS,
    private val classify: (Throwable) -> TickFailure = ::classifyTickFailure,
    private val onSent: (PurchaseTick) -> Unit = {}
) {
    private val running = Mutex()

    suspend fun flush(): FlushReport = running.withLock { runPass() }

    private suspend fun runPass(): FlushReport {
        val sent = mutableListOf<PurchaseTick>()
        val dropped = mutableListOf<DroppedTick>()
        var stop = FlushStop.NONE
        for (queued in queue.snapshot()) {
            // Read again: the user may have ticked this item again since the pass began.
            val tick = queue.get(queued.taskId) ?: continue
            val lastFailure = tick.lastFailureAtMillis
            if (lastFailure != null && clock() - lastFailure < retryGapMillis) continue

            val outcome = suspendRunCatching {
                val call = if (tick.wantBought) {
                    tasks.completeTask(tick.taskListId, tick.taskId)
                } else {
                    tasks.uncompleteTask(tick.taskListId, tick.taskId)
                }
                call.getOrThrow()
            }
            val error = outcome.exceptionOrNull()
            if (error == null) {
                onSent(tick)
                queue.remove(tick.taskId, tick.sequence)
                sent += tick
                continue
            }
            when (classify(error)) {
                TickFailure.NETWORK -> {
                    stop = FlushStop.OFFLINE
                    break
                }
                TickFailure.AUTH -> {
                    stop = FlushStop.AUTH
                    break
                }
                TickFailure.NOT_FOUND -> {
                    queue.removeTask(tick.taskId)
                    dropped += DroppedTick(tick, TickDropReason.NOT_FOUND)
                }
                TickFailure.OTHER -> {
                    val updated = queue.recordFailure(tick.taskId, tick.sequence)
                    if (updated != null && updated.failedPasses >= maxFailedPasses) {
                        queue.remove(updated.taskId, updated.sequence)
                        dropped += DroppedTick(updated, TickDropReason.GAVE_UP)
                    }
                }
            }
        }
        return FlushReport(sent, dropped, stop)
    }

    companion object {
        const val MAX_FAILED_PASSES = 5
        const val RETRY_GAP_MILLIS = 30_000L
    }
}

/** A pass needs a refresh afterwards only if it gave up on a tick; a pass that drops nothing never does. */
fun FlushReport.needsRefresh(): Boolean = dropped.isNotEmpty()

/** The one plain sentence for ticks that were given up on, or null when there are none. */
fun droppedTickMessage(dropped: List<DroppedTick>): String? {
    if (dropped.isEmpty()) return null
    if (dropped.size == 1) {
        val name = "\"${dropped.single().tick.title}\""
        return when (dropped.single().reason) {
            TickDropReason.NOT_FOUND -> "Couldn't send the tick for $name: it was deleted elsewhere."
            TickDropReason.GAVE_UP -> "Couldn't send the tick for $name: Google kept refusing it. Tick it again to retry."
        }
    }
    val names = dropped.take(2).joinToString(", ") { "\"${it.tick.title}\"" }
    val more = dropped.size - 2
    val who = if (more > 0) "$names and $more more" else names.replace(", ", " and ")
    val why = when {
        dropped.all { it.reason == TickDropReason.NOT_FOUND } -> "they were deleted elsewhere."
        dropped.all { it.reason == TickDropReason.GAVE_UP } -> "Google kept refusing them. Tick them again to retry."
        else -> "some were deleted elsewhere and Google kept refusing the rest."
    }
    return "Couldn't send the ticks for $who: $why"
}
