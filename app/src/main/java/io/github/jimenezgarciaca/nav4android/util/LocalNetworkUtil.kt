package io.github.jimenezgarciaca.nav4android.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress
import java.util.Locale

/**
 * Decide si hace falta pedir ACCESS_LOCAL_NETWORK (Android 17+): solo cuando alguna de las
 * direcciones del servidor apunta a la red local. No resuelve nombres por DNS; un dominio
 * público que en casa resuelve a una IP privada no se detecta, y en ese caso el permiso se
 * puede conceder desde la pantalla de permisos del inicio de sesión.
 */
object LocalNetworkUtil {
    private const val LOCAL_NETWORK_SDK = 37

    private val LOCAL_SUFFIXES = listOf(
        ".local", ".lan", ".home", ".internal", ".home.arpa", ".localdomain", ".intranet"
    )
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    @JvmStatic
    fun needsPermission(context: Context, vararg urls: String?): Boolean {
        if (Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK)
            == PackageManager.PERMISSION_GRANTED
        ) return false
        return urls.any { isLocalUrl(it) }
    }

    @JvmStatic
    fun isLocalUrl(url: String?): Boolean {
        val host = url?.trim()?.toHttpUrlOrNull()?.host ?: return false
        return isLocalHost(host)
    }

    @JvmStatic
    fun isLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().trim('[', ']').trimEnd('.').lowercase(Locale.ROOT)
        if (host.isEmpty()) return false
        if (host == "localhost") return true
        if (IPV4.matches(host) || host.contains(':')) return isLocalAddress(host)
        if (!host.contains('.')) return true
        return LOCAL_SUFFIXES.any { host.endsWith(it) }
    }

    // Solo se llama con literales IP, que InetAddress interpreta sin consultar DNS.
    private fun isLocalAddress(literal: String): Boolean {
        val address = try {
            InetAddress.getByName(literal)
        } catch (e: Exception) {
            return false
        }
        if (address.isLoopbackAddress || address.isSiteLocalAddress ||
            address.isLinkLocalAddress || address.isAnyLocalAddress
        ) return true
        val bytes = address.address
        return when (bytes.size) {
            // 100.64.0.0/10: CGNAT, usado también por VPN como Tailscale.
            4 -> (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
            // fc00::/7: direcciones IPv6 locales únicas.
            16 -> (bytes[0].toInt() and 0xFE) == 0xFC
            else -> false
        }
    }
}
