package com.example.todowallapp.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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

/** How often a QUIET wall re-checks whether the sleep schedule has started. */
private const val SLEEP_SCHEDULE_CHECK_MS = 60_000L

/**
 * Where a wall that has gone ambient lands: SLEEP inside the sleep schedule, otherwise QUIET.
 */
private fun restingTier(inSleepSchedule: Boolean): AmbientTier =
    if (inSleepSchedule) AmbientTier.SLEEP else AmbientTier.QUIET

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

/**
 * Ambient state shared by the screen and [AmbientTierEffects]. It is a holder rather than
 * parameters because the light-sensor listener runs outside composition and has to read the
 * latest values the moment an event arrives.
 */
@Stable
internal class AmbientTierState(nowMs: Long) {
    var tier by mutableStateOf(AmbientTier.ACTIVE)
    var lastInteractionMs by mutableLongStateOf(nowMs)
    var lowLightStartMs by mutableStateOf<Long?>(null)

    /** Back to ACTIVE, with the idle clock and the dark spell both restarted. */
    fun wakeUp(nowMs: Long) {
        tier = AmbientTier.ACTIVE
        lastInteractionMs = nowMs
        lowLightStartMs = null
    }
}

@Composable
internal fun rememberAmbientTierState(): AmbientTierState =
    remember { AmbientTierState(System.currentTimeMillis()) }

/**
 * Moves [state] from ACTIVE to QUIET or SLEEP, from three triggers: the idle timer, the sleep
 * schedule (checked once a minute while QUIET) and, if [lightMonitoringEnabled], the light sensor.
 * Waking up is the screen's job, because it also touches the display brightness.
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
        val next = idleAmbientTier(
            nowMs = System.currentTimeMillis(),
            lastInteractionMs = state.lastInteractionMs,
            inSleepSchedule = isInSleepSchedule(sleepStartHour, sleepEndHour)
        )
        if (next != AmbientTier.ACTIVE) state.tier = next
    }

    // Periodic sleep schedule check, skipped while an overlay is open.
    LaunchedEffect(sleepStartHour, sleepEndHour, isAnyOverlayOpen) {
        if (isAnyOverlayOpen) return@LaunchedEffect
        while (true) {
            delay(SLEEP_SCHEDULE_CHECK_MS)
            if (state.tier == AmbientTier.QUIET && isInSleepSchedule(sleepStartHour, sleepEndHour)) {
                state.tier = AmbientTier.SLEEP
            }
        }
    }

    // The sensor effect lives as long as the screen, so the listener must read the sleep hours
    // through updated state. The settings panel can change them while the listener is registered.
    val currentSleepStartHour by rememberUpdatedState(sleepStartHour)
    val currentSleepEndHour by rememberUpdatedState(sleepEndHour)
    if (lightMonitoringEnabled) {
        DisposableEffect(Unit) {
            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
            if (lightSensor == null) return@DisposableEffect onDispose {}

            // Behaviour kept as it was: whether an overlay is open is read once, when the sensor
            // is registered, and not updated afterwards. Reading the live value would stop the
            // sensor from dimming the wall behind an overlay, but that is a separate decision.
            val overlayOpenWhenRegistered = isAnyOverlayOpen

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    val lux = event?.values?.firstOrNull() ?: return
                    val now = System.currentTimeMillis()
                    state.lowLightStartMs = nextLowLightStart(lux, state.lowLightStartMs, now)
                    if (state.tier != AmbientTier.ACTIVE) return
                    val next = nextAmbientTier(
                        nowMs = now,
                        lastInteractionMs = state.lastInteractionMs,
                        lowLightStartMs = state.lowLightStartMs,
                        lux = lux,
                        overlayOpen = overlayOpenWhenRegistered,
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
