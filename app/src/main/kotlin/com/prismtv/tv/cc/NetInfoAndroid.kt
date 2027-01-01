package com.prismtv.tv.cc

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.prismtv.core.net.NetDetails
import com.prismtv.core.net.NetMath
import java.io.File
import java.net.Inet4Address

/**
 * The network panel's details as Android tells them (the launcher's NetInfo): Wi-Fi or Ethernet, signal, band, link
 * rate, addresses. Blocking: call off the main thread. Nothing of it is logged.
 */
object NetInfoAndroid {

    fun read(ctx: Context): NetDetails {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return NetDetails.Offline
        val caps = cm.getNetworkCapabilities(net) ?: return NetDetails.Offline
        val lp = cm.getLinkProperties(net)
        val ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val wifi = !ethernet && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val signIn = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val ip = lp?.let(::address)
        val router = lp?.let(::gateway)
        val dns = lp?.let(::dns)
        if (!wifi) {
            return NetDetails(
                connected = true, ethernet = ethernet, name = if (ethernet) "Ethernet" else "Network",
                linkMbps = if (ethernet) lp?.interfaceName?.let(::ethernetMbps) else null,
                ip = ip, router = router, dns = dns, validated = validated, signIn = signIn,
            )
        }
        val info = wifiInfo(ctx, caps)
        var rssi = info?.rssi ?: Int.MIN_VALUE
        if (rssi <= -127 || rssi >= 0) rssi = caps.signalStrength
        val freq = info?.frequency ?: -1
        val link = info?.let {
            val rx = it.rxLinkSpeedMbps
            if (rx > 0) rx else it.linkSpeed
        }?.takeIf { it > 0 }
        val standard = info?.let { NetMath.wifiStandard(it.wifiStandard, freq) }
        return NetDetails(
            connected = true, ethernet = false,
            name = info?.let { ssid(it) } ?: "Wi-Fi",
            rssi = rssi.takeIf { it > -127 && it < 0 },
            band = NetMath.band(freq),
            standard = standard,
            linkMbps = link,
            ip = ip, router = router, dns = dns, validated = validated, signIn = signIn,
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiInfo(ctx: Context, caps: NetworkCapabilities): WifiInfo? {
        if (Build.VERSION.SDK_INT >= 31) (caps.transportInfo as? WifiInfo)?.let { return it }
        return runCatching { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo }.getOrNull()
    }

    /** The network's name, when Android shares it (it needs location access on Android 8.1 and later). */
    private fun ssid(info: WifiInfo): String? {
        val s = info.ssid?.trim()?.removeSurrounding("\"") ?: return null
        return s.takeIf { it.isNotBlank() && s != "<unknown ssid>" && s != "0x" }
    }

    private fun address(lp: LinkProperties): String? {
        val all = lp.linkAddresses.map { it.address }
        return (all.firstOrNull { it is Inet4Address } ?: all.firstOrNull { !it.isLinkLocalAddress && !it.isLoopbackAddress })?.hostAddress
    }

    private fun gateway(lp: LinkProperties): String? {
        val gws = lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }.filter { !it.isAnyLocalAddress }
        return (gws.firstOrNull { it is Inet4Address } ?: gws.firstOrNull())?.hostAddress?.substringBefore('%')
    }

    private fun dns(lp: LinkProperties): String? {
        if (lp.isPrivateDnsActive) {
            return lp.privateDnsServerName?.let { "$it (Private)" } ?: "Private DNS"
        }
        val servers = lp.dnsServers
        val shown = servers.filterIsInstance<Inet4Address>().ifEmpty { servers }.take(2)
        return shown.mapNotNull { it.hostAddress?.substringBefore('%') }.joinToString(", ").ifBlank { null }
    }

    /** The Ethernet port's negotiated speed. Many boxes don't let apps read it: then nothing is shown. */
    private fun ethernetMbps(iface: String): Int? = runCatching {
        File("/sys/class/net/$iface/speed").readText().trim().toInt()
    }.getOrNull()?.takeIf { it > 0 }
}
