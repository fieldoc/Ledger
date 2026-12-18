package com.example.todowallapp.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * The wall's three brightness tiers (design spec #9). ACTIVE is normal use, QUIET shows only the
 * next few tasks as faint text, SLEEP is true black. Any encoder input wakes the screen from
 * either of the other two.
 */
internal enum class AmbientTier { ACTIVE, QUIET, SLEEP }

/** Idle time, and low-light time, before the wall leaves ACTIVE. */
internal const val AMBIENT_MODE_THRESHOLD_MS = 30_000L

/** Below this many lux the room counts as dark. */
internal const val AMBIENT_LOW_LIGHT_LUX = 10f

/** How often a dimmed wall re-checks whether the sleep schedule has started or ended. */
private const val SLEEP_SCHEDULE_CHECK_MS = 60_000L

/**
 * Where a wall that has gone ambient lands: SLEEP inside the sleep schedule, otherwise QUIET.
 */
private fun restingTier(inSleepSchedule: Boolean): AmbientTier =
    if (inSleepSchedule) AmbientTier.SLEEP else AmbientTier.QUIET

/**
 * What the once-a-minute schedule check does to a dimmed wall: QUIET goes to SLEEP when the sleep
 * hours start, and SLEEP goes back to QUIET when they end, so the next tasks are on show again at
 * the start of the day without anyone touching the encoder. ACTIVE is never changed here.
 */
internal fun tierAfterScheduleCheck(tier: AmbientTier, inSleepSchedule: Boolean): AmbientTier = when {
    tier == AmbientTier.QUIET && inSleepSchedule -> AmbientTier.SLEEP
    tier == AmbientTier.SLEEP && !inSleepSchedule -> AmbientTier.QUIET
    else -> tier
}

/**
 * The tier the light sensor asks for, given the current reading. This describes the move out of
 * ACTIVE, so callers apply a result other than ACTIVE only while the screen is ACTIVE; a screen
 * that is already QUIET or SLEEP is never woken by it.
 *
 * Leaves ACTIVE only when the room is dark (lux below [AMBIENT_LOW_LIGHT_LUX]), it has been dark
 * for at least [AMBIENT_MODE_THRESHOLD_MS], nobody has touched the wall for at least as long, and
 * no overlay (settings, voice, day planner) is open.
 *
 * @param lowLightStartMs when the current dark spell began, or null if it hasn't (yet).
 */
internal fun nextAmbientTier(
    nowMs: Long,
    lastInteractionMs: Long,
    lowLightStartMs: Long?,
    lux: Float,
    overlayOpen: Boolean,
    inSleepSchedule: Boolean
): AmbientTier {
    if (overlayOpen || lux >= AMBIENT_LOW_LIGHT_LUX) return AmbientTier.ACTIVE
    val lowLightDurationMs = nowMs - (lowLightStartMs ?: nowMs)
    val inactivityDurationMs = nowMs - lastInteractionMs
    return if (lowLightDurationMs >= AMBIENT_MODE_THRESHOLD_MS &&
        inactivityDurationMs >= AMBIENT_MODE_THRESHOLD_MS
    ) {
        restingTier(inSleepSchedule)
    } else {
        AmbientTier.ACTIVE
    }
}

/**
 * The tier the idle timer asks for: after [AMBIENT_MODE_THRESHOLD_MS] without input the wall goes
 * QUIET, or SLEEP inside the schedule. Returns ACTIVE while the idle time hasn't been reached.
 */
internal fun idleAmbientTier(
    nowMs: Long,
    lastInteractionMs: Long,
    inSleepSchedule: Boolean
): AmbientTier =
    if (nowMs - lastInteractionMs >= AMBIENT_MODE_THRESHOLD_MS) restingTier(inSleepSchedule)
    else AmbientTier.ACTIVE

/**
 * Tracks when the current dark spell began. Bright light ends it; a dark reading keeps the start
 * it already had, or starts one now.
 */
internal fun nextLowLightStart(lux: Float, lowLightStartMs: Long?, nowMs: Long): Long? =
    if (lux < AMBIENT_LOW_LIGHT_LUX) lowLightStartMs ?: nowMs else null

/** Logcat tag for the wall's idle timer: one line per tier change and per restart that is not routine input. */
internal const val WALL_IDLE_LOG_TAG = "WallIdle"

/** Pager index of the calendar page in WALL mode. */
internal const val WALL_CALENDAR_PAGE = 1

/**
 * Why the wall's idle timer restarted. Real input on either page and a page change are the only
 * reasons. A focus request, a recomposition, a sync, the clock or the calendar loading are not
 * input and have no reason here, so they cannot restart it.
 */
internal enum class WallIdleReset { TASKS_INPUT, CALENDAR_KEY, CALENDAR_TOUCH, PAGE_CHANGE }

/**
 * How long after an input that woke the dimmed wall every further key-down is swallowed, so the
 * rest of the same gesture (the other detents of a turn, the second click of a double-click)
 * cannot act on something the owner could not see. Both pages use it.
 */
internal const val WALL_WAKE_GUARD_MS = 400L

/** What a key-down on the calendar page does. */
internal enum class WallKeyDecision {
    /** The wall is dimmed: the key only wakes it. */
    WAKE_ONLY,
    /** The rest of the gesture that just woke the wall (the second click of a double-click). */
    SWALLOW_TAIL,
    /** The wall is awake: the calendar gets the key. */
    ACT
}

/** The wall-level rules for dimming and waking, kept free of Compose so they can be tested. */
internal object WallIdleRules {
    /** QUIET and SLEEP are both dimmed: the page in front fades and the first input only wakes. */
    fun isDimmed(tier: AmbientTier): Boolean = tier != AmbientTier.ACTIVE

    /** The calendar draws its veil, and swallows a wake input, only while it is the page in front. */
    fun showsCalendarVeil(tier: AmbientTier, currentPage: Int): Boolean =
        isDimmed(tier) && currentPage == WALL_CALENDAR_PAGE

    fun keyDown(tier: AmbientTier, eventTimeMs: Long, wakeGuardUntilMs: Long): WallKeyDecision = when {
        isDimmed(tier) -> WallKeyDecision.WAKE_ONLY
        eventTimeMs < wakeGuardUntilMs -> WallKeyDecision.SWALLOW_TAIL
        else -> WallKeyDecision.ACT
    }
}

/**
 * The wall's one idle state, shared by both pages. MainActivity owns it, outside the pager, so it
 * keeps running whichever page is in front. (It used to live inside the tasks page, which the
 * pager stops composing while the calendar is in front, taking the timer with it.)
 *
 * It is a holder rather than parameters because the light-sensor listener runs outside
 * composition and has to read the latest values the moment an event arrives.
 */
@Stable
internal class AmbientTierState(nowMs: Long) {
    private var tierValue by mutableStateOf(AmbientTier.ACTIVE)
    var tier: AmbientTier
        get() = tierValue
        set(value) {
            if (value != tierValue) Log.d(WALL_IDLE_LOG_TAG, "tier ${tierValue.name} -> ${value.name}")
            tierValue = value
        }
    var lastInteractionMs by mutableLongStateOf(nowMs)
    var lowLightStartMs by mutableStateOf<Long?>(null)

    /**
     * Whether the light sensor's latest reading was below [AMBIENT_LOW_LIGHT_LUX]. It is kept
     * across a wake (which clears [lowLightStartMs]) so the daytime photos can tell a dark room
     * even when the sensor has nothing new to report. Only the crossing is state, not the lux
     * itself, so screens reading it are redrawn when the room goes dark or light, not on every
     * reading. It plays no part in the idle timer.
     */
    var lastReadingDark by mutableStateOf(false)
        private set

    /** Called for every light sensor reading. */
    fun onLuxReading(lux: Float) {
        lastReadingDark = lux < AMBIENT_LOW_LIGHT_LUX
    }
    private var shownPage: Int? = null

    /** Back to ACTIVE, with the idle clock and the dark spell both restarted. */
    fun wakeUp(nowMs: Long) {
        tier = AmbientTier.ACTIVE
        lastInteractionMs = nowMs
        lowLightStartMs = null
    }

    /** Real input, or a page change: logs the reason and restarts the idle clock. */
    fun reset(reason: WallIdleReset, nowMs: Long) {
        // Routine input while awake restarts the timer on every detent; only log what is news.
        if (tier != AmbientTier.ACTIVE || reason == WallIdleReset.PAGE_CHANGE) {
            Log.d(WALL_IDLE_LOG_TAG, "reset ${reason.name} (tier was ${tier.name})")
        }
        wakeUp(nowMs)
    }

    /**
     * [page] is the page in front. Restarts the clock once when the page really changed, and
     * returns whether it did. The first report, and repeats of the same page, change nothing.
     */
    fun onPageShown(page: Int, nowMs: Long): Boolean {
        val changed = shownPage != null && shownPage != page
        shownPage = page
        if (changed) reset(WallIdleReset.PAGE_CHANGE, nowMs)
        return changed
    }

    /**
     * The idle timer's check: after [AMBIENT_MODE_THRESHOLD_MS] with no reset the wall goes QUIET,
     * or SLEEP inside the schedule. Nothing moves while [holdAwake] (an overlay owns the encoder),
     * and this never wakes a dimmed wall. Which page is in front plays no part.
     */
    fun onIdleCheck(nowMs: Long, holdAwake: Boolean, inSleepSchedule: Boolean) {
        if (holdAwake || tier != AmbientTier.ACTIVE) return
        val next = idleAmbientTier(nowMs, lastInteractionMs, inSleepSchedule)
        if (next != AmbientTier.ACTIVE) tier = next
    }
}

@Composable
internal fun rememberAmbientTierState(): AmbientTierState =
    remember { AmbientTierState(System.currentTimeMillis()) }

/**
 * Moves [state] from ACTIVE to QUIET or SLEEP, from three triggers: the idle timer, the sleep
 * schedule (checked once a minute while QUIET) and, if [lightMonitoringEnabled], the light sensor.
 * Waking up is the job of the input handlers, through [AmbientTierState.reset].
 *
 * Both the idle timer and the schedule check stay paused while an overlay is open.
 */
@Composable
internal fun AmbientTierEffects(
    state: AmbientTierState,
    isAnyOverlayOpen: Boolean,
    sleepStartHour: Int,
    sleepEndHour: Int,
    lightMonitoringEnabled: Boolean
) {
    val context = LocalContext.current

    // Ambient mode timeout. Paused while an overlay (settings / voice / day organizer) is open,
    // since the user is actively driving an overlay even if not interacting with the wall behind it.
    LaunchedEffect(state.lastInteractionMs, isAnyOverlayOpen) {
        if (isAnyOverlayOpen) return@LaunchedEffect
        delay(AMBIENT_MODE_THRESHOLD_MS)
        state.onIdleCheck(
            nowMs = System.currentTimeMillis(),
            holdAwake = false,
            inSleepSchedule = isInSleepSchedule(sleepStartHour, sleepEndHour)
        )
    }

    // Periodic sleep schedule check (start and end of the sleep hours), skipped while an overlay is open.
    LaunchedEffect(sleepStartHour, sleepEndHour, isAnyOverlayOpen) {
        if (isAnyOverlayOpen) return@LaunchedEffect
        while (true) {
            delay(SLEEP_SCHEDULE_CHECK_MS)
            val next = tierAfterScheduleCheck(state.tier, isInSleepSchedule(sleepStartHour, sleepEndHour))
            if (next != state.tier) state.tier = next
        }
    }

    // The sensor effect lives as long as the screen, so the listener must read the sleep hours
    // and the overlay flag through updated state. Both change while the listener is registered,
    // and the wall must not dim behind an open overlay.
    val currentSleepStartHour by rememberUpdatedState(sleepStartHour)
    val currentSleepEndHour by rememberUpdatedState(sleepEndHour)
    val currentOverlayOpen by rememberUpdatedState(isAnyOverlayOpen)
    if (lightMonitoringEnabled) {
        DisposableEffect(Unit) {
            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
            if (lightSensor == null) return@DisposableEffect onDispose {}

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    val lux = event?.values?.firstOrNull() ?: return
                    val now = System.currentTimeMillis()
                    state.onLuxReading(lux)
                    state.lowLightStartMs = nextLowLightStart(lux, state.lowLightStartMs, now)
                    if (state.tier != AmbientTier.ACTIVE) return
                    val next = nextAmbientTier(
                        nowMs = now,
                        lastInteractionMs = state.lastInteractionMs,
                        lowLightStartMs = state.lowLightStartMs,
                        lux = lux,
                        overlayOpen = currentOverlayOpen,
                        inSleepSchedule = isInSleepSchedule(currentSleepStartHour, currentSleepEndHour)
                    )
                    if (next != AmbientTier.ACTIVE) state.tier = next
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            sensorManager.registerListener(listener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL)
            onDispose { sensorManager.unregisterListener(listener) }
        }
    }
}
