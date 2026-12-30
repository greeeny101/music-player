package io.github.greeeny101.musicplayer.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Keeps the tablet easy to reach for phones while MusicPlayer is on screen. Between messages Android lets the Wi-Fi
 * doze, and a phone opening the phone page then got no answer, sometimes for a minute or two (2026-12-30, on two
 * different networks). So the Wi-Fi is held awake, and the router hears from the tablet every few seconds, which also
 * keeps the network aware of where it is.
 */
class WifiAwake(private val context: Context, private val scope: CoroutineScope) {

    private val lock: WifiManager.WifiLock? =
        context.applicationContext.getSystemService(WifiManager::class.java)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "MusicPlayer:phones")
            ?.apply { setReferenceCounted(false) }
    private var hello: Job? = null

    fun setOnScreen(onScreen: Boolean) {
        // A tablet that won't give the lock must still play music.
        runCatching { if (onScreen) lock?.acquire() else lock?.release() }
            .onFailure { Log.w(TAG, "Wi-Fi lock: ${it.javaClass.simpleName}") }
        if (!onScreen) {
            hello?.cancel()
            hello = null
        } else if (hello?.isActive != true) {
            Log.i(TAG, "Keeping the Wi-Fi awake (held: ${lock?.isHeld})")
            hello = scope.launch(Dispatchers.IO) {
                var worked: Boolean? = null
                while (isActive) {
                    val works = runCatching { sayHello() }.getOrDefault(false)
                    if (works != worked) Log.i(TAG, if (works) "The router hears from the tablet" else "No router to talk to")
                    worked = works
                    delay(EVERY_MS)
                }
            }
        }
    }

    /** One empty message to the router, on the port meant for messages to throw away. False without a router. */
    private fun sayHello(): Boolean {
        val router = router() ?: return false
        DatagramSocket().use { it.send(DatagramPacket(ByteArray(1), 1, router, DISCARD_PORT)) }
        return true
    }

    private fun router(): InetAddress? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.getLinkProperties(cm.activeNetwork ?: return null)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
    }

    private companion object {
        const val TAG = "WifiAwake"
        const val EVERY_MS = 15_000L
        const val DISCARD_PORT = 9
    }
}
