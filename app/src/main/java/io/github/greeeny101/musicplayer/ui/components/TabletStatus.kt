package io.github.greeeny101.musicplayer.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Battery0Bar
import androidx.compose.material.icons.filled.Battery1Bar
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.Battery3Bar
import androidx.compose.material.icons.filled.Battery4Bar
import androidx.compose.material.icons.filled.Battery5Bar
import androidx.compose.material.icons.filled.Battery6Bar
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.NetworkWifi1Bar
import androidx.compose.material.icons.filled.NetworkWifi2Bar
import androidx.compose.material.icons.filled.NetworkWifi3Bar
import androidx.compose.material.icons.filled.SignalWifi0Bar
import androidx.compose.material.icons.filled.SignalWifi4Bar
import androidx.compose.material.icons.filled.SignalWifiConnectedNoInternet4
import androidx.compose.material.icons.filled.SignalWifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** The tablet's battery. [plugged]: on the charger, even when it's full. */
internal data class Battery(val percent: Int, val plugged: Boolean) {
    val low: Boolean get() = percent <= LOW_PERCENT && !plugged

    /** 0 (empty) to 7 (full), for the icon. */
    val bars: Int get() = (percent * 7 + 50) / 100

    val spoken: String get() = "Battery $percent%" + if (plugged) ", plugged in" else if (low) ", low" else ""

    companion object {
        const val LOW_PERCENT = 20
    }
}

/** The tablet's Wi-Fi. [bars]: 0 to 4, null when it isn't on Wi-Fi. */
internal data class Wifi(val bars: Int?, val internet: Boolean) {
    val problem: Boolean get() = bars == null || !internet

    val spoken: String
        get() = when {
            bars == null -> "Not on Wi-Fi"
            !internet -> "Wi-Fi, but no internet"
            else -> "Wi-Fi, $bars of 4 bars"
        }

    companion object {
        val OFF = Wifi(null, internet = false)

        /** Android's own steps for the strength in dBm; full bars if it isn't known. */
        fun of(dbm: Int, internet: Boolean): Wifi {
            val bars = if (dbm == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED) 4 else listOf(-88, -77, -66, -55).count { dbm >= it }
            return Wifi(bars, internet)
        }
    }
}

/**
 * The tablet's Wi-Fi and battery, for the top bar (decided 2026-12-26): the app is full screen, so Android's own are
 * only seen by swiping in from an edge. Red when something needs looking at: no Wi-Fi, no internet, or a low battery.
 */
@Composable
fun TabletStatus(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val wifi by produceState(Wifi.OFF) {
        val stop = watchWifi(context) { value = it }
        awaitDispose(stop)
    }
    val battery by produceState<Battery?>(null) {
        val stop = watchBattery(context) { value = it }
        awaitDispose(stop)
    }
    val colors = MaterialTheme.colorScheme
    val spoken = listOfNotNull(wifi.spoken, battery?.spoken).joinToString(". ")
    Row(modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            when {
                wifi.bars == null -> Icons.Filled.SignalWifiOff
                !wifi.internet -> Icons.Filled.SignalWifiConnectedNoInternet4
                else -> WIFI_ICONS[wifi.bars ?: 0]
            },
            contentDescription = null,
            tint = if (wifi.problem) colors.error else colors.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        battery?.let {
            val tint = if (it.low) colors.error else colors.onSurfaceVariant
            Spacer(Modifier.width(10.dp))
            Icon(
                if (it.plugged) Icons.Filled.BatteryChargingFull else BATTERY_ICONS[it.bars],
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(2.dp))
            Text("${it.percent}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = tint, maxLines = 1)
        }
    }
}

private val WIFI_ICONS = listOf(
    Icons.Filled.SignalWifi0Bar,
    Icons.Filled.NetworkWifi1Bar,
    Icons.Filled.NetworkWifi2Bar,
    Icons.Filled.NetworkWifi3Bar,
    Icons.Filled.SignalWifi4Bar,
)

private val BATTERY_ICONS = listOf(
    Icons.Filled.Battery0Bar,
    Icons.Filled.Battery1Bar,
    Icons.Filled.Battery2Bar,
    Icons.Filled.Battery3Bar,
    Icons.Filled.Battery4Bar,
    Icons.Filled.Battery5Bar,
    Icons.Filled.Battery6Bar,
    Icons.Filled.BatteryFull,
)

/** Calls [onChange] now and whenever the battery changes; gives back what stops it. */
private fun watchBattery(context: Context, onChange: (Battery) -> Unit): () -> Unit {
    fun read(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return
        onChange(Battery((level * 100 / scale).coerceIn(0, 100), intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0))
    }
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = read(intent)
    }
    // Android keeps the last one, so it comes straight back.
    ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)?.let(::read)
    return { context.unregisterReceiver(receiver) }
}

/** Calls [onChange] whenever the Wi-Fi comes, goes, or changes; gives back what stops it. */
private fun watchWifi(context: Context, onChange: (Wifi) -> Unit): () -> Unit {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return {}
    val callback = object : ConnectivityManager.NetworkCallback() {
        private var current: Network? = null

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            current = network
            onChange(Wifi.of(capabilities.signalStrength, capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))
        }

        override fun onLost(network: Network) {
            // Moving to another access point can bring the new network before the old one goes.
            if (network == current) onChange(Wifi.OFF)
        }
    }
    val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
    manager.registerNetworkCallback(request, callback, Handler(Looper.getMainLooper()))
    return { manager.unregisterNetworkCallback(callback) }
}
