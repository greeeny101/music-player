package io.github.greeeny101.musicplayer.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import java.net.Inet4Address
import java.security.MessageDigest
import java.security.SecureRandom

private val Context.phoneDataStore by preferencesDataStore(name = "phone")

/**
 * What a phone needs to reach the tablet (decided 2026-12-20): the tablet's Wi-Fi address and a hidden
 * code, both in the QR code. The code is random and saved on the tablet; a new one (PIN) locks out
 * every phone that had the old one.
 */
class PhoneLink(private val context: Context) {

    private val secretKey = stringPreferencesKey("secret")

    @Volatile
    private var current: String? = null

    /** The code phones must show, made the first time it's needed. */
    suspend fun secret(): String {
        current?.let { return it }
        val saved = context.phoneDataStore.data.first()[secretKey]
        return saved?.also { current = it } ?: newSecret()
    }

    /** Replaces the code: phones with the old one have to scan again. */
    suspend fun newSecret(): String {
        val bytes = ByteArray(SECRET_BYTES).also { SecureRandom().nextBytes(it) }
        val made = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        context.phoneDataStore.edit { it[secretKey] = made }
        current = made
        return made
    }

    /** Whether [given] is the code. Takes the same time however much of it is right. */
    fun matches(given: String?): Boolean {
        val code = current ?: return false
        if (given.isNullOrEmpty()) return false
        return MessageDigest.isEqual(code.toByteArray(), given.toByteArray())
    }

    /**
     * The tablet's address on the Wi-Fi (or a wired network), e.g. 192.168.1.23; null when it isn't on one.
     * The router can change it, and then phones have to scan again.
     */
    fun address(): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network)
        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return null
        return cm.getLinkProperties(network)?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }

    /** The page's address without the code, to show on screen. */
    fun pageAddress(address: String) = "http://$address:$PORT"

    /** What the QR code holds: the page's address with the code. [upload]: opens on Upload songs, else on Basic. */
    fun pageLink(address: String, secret: String, upload: Boolean) = "${pageAddress(address)}/?k=$secret" + if (upload) "#upload" else ""

    companion object {
        const val PORT = 8765
        private const val SECRET_BYTES = 16
    }
}
