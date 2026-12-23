package cn.edu.sicnu.scnujw.core.wsl.auth

import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 找一个本机可被同机微信访问的局域网 IPv4。
 *
 * 微信 WebView 对 `127.0.0.1` 经常直接判「无法加载此页面」；换成手机 Wi-Fi 的
 * 站点本地地址（192.168/10/172.16-31）通常能正常打开。纯 JVM 实现，便于单测/复用。
 */
object WslLanAddress {
    fun firstSiteLocalIpv4(): String? = runCatching {
        val raw = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
        val ifaces = java.util.Collections.list(raw)
            .filter { it.isUp && !it.isLoopback }
            // 优先 Wi-Fi/有线；p2p/vgate/tun/rmnet 是热点、VPN 或蜂窝隧道，微信同机也未必可达
            .sortedByDescending {
                when {
                    it.name.startsWith("wlan") -> 3
                    it.name.startsWith("eth") -> 2
                    it.name.startsWith("p2p") ||
                        it.name.startsWith("vgate") ||
                        it.name.startsWith("tun") ||
                        it.name.startsWith("rmnet") -> 0
                    else -> 1
                }
            }
        ifaces.asSequence()
            .flatMap { it.inetAddresses.asSequence() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }.getOrNull()
}
