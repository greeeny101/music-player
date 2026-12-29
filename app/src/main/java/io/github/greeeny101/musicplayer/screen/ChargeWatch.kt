package io.github.greeeny101.musicplayer.screen

import android.content.Context
import android.util.Log
import io.github.greeeny101.musicplayer.ui.components.Battery
import io.github.greeeny101.musicplayer.ui.components.watchBattery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The tablet's battery, and whether it's going down although the tablet is plugged in: on 2026-12-29 a weak charger let
 * it run out overnight with nothing on the screen to say so.
 */
class ChargeWatch(private val context: Context) {
    private val _battery = MutableStateFlow<Battery?>(null)
    val battery: StateFlow<Battery?> = _battery.asStateFlow()

    private val _losing = MutableStateFlow(false)
    val losing: StateFlow<Boolean> = _losing.asStateFlow()

    private var trend = ChargeTrend()

    fun start() {
        watchBattery(context) {
            trend = trend.next(it)
            if (trend.losing != _losing.value) Log.i(TAG, if (trend.losing) "Plugged in, but going down: ${it.percent}%" else "Charging again, or unplugged: ${it.percent}%")
            _battery.value = it
            _losing.value = trend.losing
        }
    }

    private companion object {
        const val TAG = "ChargeWatch"
    }
}

/** Follows the battery while it's plugged in. [high] and [low]: the most and the least since it last turned. */
internal data class ChargeTrend(val high: Int? = null, val low: Int? = null, val losing: Boolean = false) {

    fun next(battery: Battery): ChargeTrend {
        val now = battery.percent
        if (!battery.plugged || high == null || low == null) return ChargeTrend(now, now).takeIf { battery.plugged } ?: ChargeTrend()
        return if (losing) {
            val lowest = minOf(low, now)
            if (now >= lowest + RISE) ChargeTrend(now, now) else copy(low = lowest)
        } else {
            val highest = maxOf(high, now)
            copy(high = highest, low = now, losing = highest - now >= DROP && now < NEARLY_FULL)
        }
    }

    companion object {
        /** Going down by this much means it: a percent or two up and down is normal. */
        const val DROP = 5
        const val RISE = 2

        /** Some tablets let a full battery drop a little before they charge it again. */
        const val NEARLY_FULL = 90
    }
}
